package dev.ranastudios.crystal.rules;

import dev.ranastudios.crystal.drills.DrillManager;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Delve combat on the integrated server (live crystal-combat DelveCombat,
 * IFrameListener, TotemListener, AppleListener, CrystalListener and
 * crystal-optimizer AirKnockbackListener). Server thread only.
 */
public final class DelveCombat {
    /** Bukkit's damage causes, as the live config names them. */
    enum Cause { ENTITY_ATTACK, ENTITY_SWEEP_ATTACK, PROJECTILE, ENTITY_EXPLOSION, BLOCK_EXPLOSION, ENVIRONMENT }

    private record AirHit(LivingEntity victim, @Nullable Vec3 attacker) {}

    /** Attack charge at the start of each player's current swing. */
    private static final Map<UUID, Float> charge = new HashMap<>();
    private static final Map<UUID, Long> lastEnvironmental = new HashMap<>();
    private static final List<AirHit> airHits = new ArrayList<>();
    private static final List<ServerPlayer> pops = new ArrayList<>();
    /** Set while a blast deals its own damage: that amount passes through untouched. */
    private static @Nullable Float dealing;
    private static boolean sweeping;

    private DelveCombat() {}

    // ------------------------------------------------------------------ hooks from mixins

    public static void swingStarts(Player attacker, float strength) {
        charge.put(attacker.getUUID(), strength);
    }

    public static void sweep(boolean on) {
        sweeping = on;
    }

    public static boolean dealing() {
        return dealing != null;
    }

    static Cause cause(DamageSource src) {
        if (src.is(DamageTypeTags.IS_EXPLOSION)) {
            return src.getEntity() != null || src.getDirectEntity() != null ? Cause.ENTITY_EXPLOSION : Cause.BLOCK_EXPLOSION;
        }
        if (src.is(DamageTypeTags.IS_PROJECTILE) || src.getDirectEntity() instanceof Projectile) {
            return Cause.PROJECTILE;
        }
        if (src.is(DamageTypes.PLAYER_ATTACK) || src.is(DamageTypes.MOB_ATTACK) || src.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                || src.is(DamageTypes.STING) || src.is(DamageTypes.MACE_SMASH)) {
            return sweeping ? Cause.ENTITY_SWEEP_ATTACK : Cause.ENTITY_ATTACK;
        }
        return Cause.ENVIRONMENT;
    }

    /**
     * Start of LivingEntity.hurtServer in a Delve world. Returns the raw damage
     * to continue with, or NaN to cancel the hit. Also lifts vanilla's
     * invulnerability: Delve has none, only a separate 0.5 s window between
     * environmental hits.
     */
    public static float beforeHurt(ServerLevel level, LivingEntity victim, DamageSource src, float amount) {
        DelveRules r = DelveRules.get();
        Cause cause = cause(src);
        if (dealing == null && !r.iframes.noIframeCauses.contains(cause.name())) {
            Long last = lastEnvironmental.get(victim.getUUID());
            long now = level.getGameTime();
            if (last != null && now - last < r.iframes.environmentalTicks) {
                return Float.NaN;
            }
            lastEnvironmental.put(victim.getUUID(), now);
        }
        dev.ranastudios.crystal.compat.Mc.setInvulnerableTime(victim, 0);
        if (!(victim instanceof Player)) {
            return amount;
        }
        if (dealing != null) {
            return dealing;
        }
        if ((cause == Cause.ENTITY_EXPLOSION || cause == Cause.BLOCK_EXPLOSION) && DelveExplosions.blocksOnly()) {
            return Float.NaN;
        }
        if (cause == Cause.ENTITY_ATTACK && src.is(DamageTypes.PLAYER_ATTACK) && src.getDirectEntity() instanceof Player attacker) {
            float c = charge.getOrDefault(attacker.getUUID(), 1.0f);
            double raw = DelveMath.melee(r.melee, BuiltInRegistries.ITEM.getKey(attacker.getMainHandItem().getItem()).getPath(), c);
            return raw <= 0.0 ? Float.NaN : (float) raw;
        }
        return amount;
    }

    /** End of hurtServer: no invulnerability window afterwards; queue the air knockback. */
    public static void afterHurt(LivingEntity victim, DamageSource src, boolean hurt) {
        dev.ranastudios.crystal.compat.Mc.setInvulnerableTime(victim, 0);
        DelveRules.AirKnockback k = DelveRules.get().airKnockback;
        if (!hurt || !k.enabled || (k.playersOnly && !(victim instanceof Player))) {
            return;
        }
        Cause cause = cause(src);
        if (cause == Cause.ENTITY_ATTACK || cause == Cause.ENTITY_SWEEP_ATTACK || (cause == Cause.ENTITY_EXPLOSION && k.onExplosion)) {
            Entity attacker = src.getEntity();
            airHits.add(new AirHit(victim, attacker == null ? null : attacker.position()));
        }
    }

    /** Delve armour: a flat share of every hit, ignoring enchantments. */
    public static float afterArmour(Player victim, float amount) {
        List<String> worn = new ArrayList<>(4);
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack s = victim.getItemBySlot(slot);
            worn.add(s.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(s.getItem()).getPath());
        }
        return (float) (amount * (1.0 - DelveMath.reduction(DelveRules.get().armour, worn)));
    }

    // ------------------------------------------------------------------ blasts

    /**
     * A Delve blast: every player in range takes {@code hits} separate blows of
     * damage × falloff × cover (no invulnerability, so each lethal one pops a
     * totem), then one push away from the blast.
     */
    public static void blast(ServerLevel level, Vec3 origin, @Nullable Entity credit, double damage, double full, double range, int hits) {
        Holder<DamageType> type = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
            .getOrThrow(credit instanceof Player ? DamageTypes.PLAYER_EXPLOSION : DamageTypes.EXPLOSION);
        DamageSource source = credit != null ? new DamageSource(type, credit, credit) : new DamageSource(type, origin);
        double knockback = DelveRules.get().knockback;
        AABB box = new AABB(origin, origin).inflate(range + 2.0);
        for (Player p : level.getEntitiesOfClass(Player.class, box)) {
            if (p.isDeadOrDying() || p.isCreative() || p.isSpectator()) {
                continue;
            }
            boolean shielded = DrillManager.protects(p);
            double d = p.position().distanceTo(origin);
            double falloff = DelveMath.falloff(d, full, range);
            if (falloff <= 0.0) {
                continue;
            }
            double cover = exposure(level, origin, p);
            if (cover <= 0.0) {
                continue;
            }
            float each = (float) (damage * falloff * cover);
            if (shielded) {
                // A drill protects them: no blows and no push, but the drill hears what they would have taken
                for (int i = 0; i < hits; i++) {
                    DrillManager.delveDamageBlocked(p, afterArmour(p, each));
                }
                continue;
            }
            for (int i = 0; i < hits && !p.isDeadOrDying(); i++) {
                dealing = each;
                try {
                    p.hurtServer(level, source, each);
                } finally {
                    dealing = null;
                }
            }
            if (!p.isDeadOrDying()) {
                Vec3 push = p.getEyePosition().subtract(origin);
                if (push.lengthSqr() > 1.0E-6) {
                    p.setDeltaMovement(p.getDeltaMovement().add(push.normalize().scale(knockback * falloff * cover)));
                    dev.ranastudios.crystal.compat.Mc.syncVelocity(p);
                }
            }
        }
    }

    /**
     * What a Delve crystal set off at {@code origin} would do to {@code p}, after Delve's armour:
     * the blast's damage, falloff and cover, as {@link #blast} deals it (the AI Combat bot judges
     * a crystal with this before placing it, D-54).
     */
    public static float crystalEstimate(ServerLevel level, Vec3 origin, Player p) {
        return crystalEstimate(level, origin, p, false);
    }

    /** {@code open}: as if nothing stood between the blast and the player. */
    public static float crystalEstimate(ServerLevel level, Vec3 origin, Player p, boolean open) {
        DelveRules.Crystal c = DelveRules.get().crystal;
        double falloff = DelveMath.falloff(p.position().distanceTo(origin), c.full, c.range);
        if (falloff <= 0.0) {
            return 0.0f;
        }
        double cover = open ? 1.0 : exposure(level, origin, p);
        return cover <= 0.0 ? 0.0f : afterArmour(p, (float) (c.damage * falloff * cover));
    }

    /** Share of 45 points on the body with a clear line to the blast (live DelveCombat.exposure). */
    static double exposure(ServerLevel level, Vec3 origin, Player p) {
        AABB box = p.getBoundingBox();
        int clear = 0;
        int total = 0;
        for (double x = 0; x <= 1.0; x += 0.5) {
            for (double y = 0; y <= 1.0; y += 0.25) {
                for (double z = 0; z <= 1.0; z += 0.5) {
                    Vec3 point = new Vec3(box.minX + box.getXsize() * x, box.minY + box.getYsize() * y, box.minZ + box.getZsize() * z);
                    total++;
                    if (point.distanceTo(origin) < 1.0E-3) {
                        clear++;
                        continue;
                    }
                    var hit = level.clip(new ClipContext(point, origin, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                    if (hit.getType() == HitResult.Type.MISS) {
                        clear++;
                    }
                }
            }
        }
        return (double) clear / total;
    }

    /** A crystal was hit: it detonates as a Delve blast plus a blocks-only explosion. */
    public static void crystalHit(ServerLevel level, Entity crystal, DamageSource src) {
        Entity credit = null;
        if (src.getDirectEntity() instanceof Player p) {
            credit = p;
        } else if (src.getDirectEntity() instanceof Projectile proj && proj.getOwner() instanceof Player shooter) {
            credit = shooter;
        }
        Vec3 origin = crystal.position();
        crystal.discard();
        DelveRules.Crystal c = DelveRules.get().crystal;
        blast(level, origin, credit, c.damage, c.full, c.range, 1);
        // Chains: the explosion still hits other crystals, which come back through here
        DelveExplosions.crystal(level, origin, null);
    }

    // ------------------------------------------------------------------ totems, apples, stacks

    /** A totem just popped: Delve's Ward Stone settles a tick later, like live. */
    public static void popped(LivingEntity entity) {
        if (entity instanceof ServerPlayer p) {
            pops.add(p);
        }
        if (!DelveRules.get().totem.absorption) {
            entity.removeEffect(MobEffects.ABSORPTION);
        }
    }

    /** Delve gapples, replacing vanilla's eating effects. True = handled. */
    public static boolean eat(ServerPlayer p, ItemStack stack) {
        DelveRules.Apples a = DelveRules.get().apples;
        List<List<Object>> effects;
        if (stack.is(Items.GOLDEN_APPLE)) {
            effects = a.golden;
        } else if (stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            effects = a.enchanted;
        } else {
            return false;
        }
        stack.consume(1, p);
        if (a.removeAbsorption) {
            p.removeEffect(MobEffects.ABSORPTION);
        }
        for (List<Object> e : effects) {
            Holder<MobEffect> effect = BuiltInRegistries.MOB_EFFECT
                .get(Identifier.withDefaultNamespace(e.get(0).toString().toLowerCase(java.util.Locale.ROOT)))
                .orElseThrow(() -> new IllegalStateException("unknown effect " + e.get(0)));
            int level = Math.max(1, ((Number) e.get(1)).intValue());
            int ticks = Math.max(1, ((Number) e.get(2)).intValue());
            p.addEffect(new MobEffectInstance(effect, ticks, level - 1, false, true, true));
        }
        p.getFoodData().setFoodLevel(Math.max(p.getFoodData().getFoodLevel(), a.food));
        p.getFoodData().setSaturation(Math.max(p.getFoodData().getSaturationLevel(), (float) a.saturation));
        ((dev.ranastudios.crystal.mixin.delve.FoodDataAccessor) p.getFoodData()).crystal$setExhaustion(0.0f);
        p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.5f, 1.0f);
        return true;
    }

    /** Totems and anchors stack to 16 in Delve: set on the stack itself, as live does. */
    public static void normalize(ItemStack stack) {
        DelveRules r = DelveRules.get();
        int size = stack.is(Items.TOTEM_OF_UNDYING) ? r.totem.maxStackSize : stack.is(Items.RESPAWN_ANCHOR) ? r.anchor.maxStackSize : 0;
        if (size > 0 && stack.getMaxStackSize() != size) {
            stack.set(DataComponents.MAX_STACK_SIZE, size);
        }
    }

    public static void crystalPlaced(Player p) {
        int ticks = DelveRules.get().crystal.placeCooldownTicks;
        if (ticks > 0 && !p.isCreative()) {
            // The placed stack may be empty by now; the cooldown belongs to the item
            p.getCooldowns().addCooldown(new ItemStack(Items.END_CRYSTAL), ticks);
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tick(MinecraftServer server) {
        DelveRules r = DelveRules.get();
        for (ServerPlayer p : pops) {
            if (p.isAlive()) {
                p.removeEffect(MobEffects.ABSORPTION);
                p.removeEffect(MobEffects.REGENERATION);
                p.removeEffect(MobEffects.FIRE_RESISTANCE);
                p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, r.totem.popFireResistanceTicks, 0, false, false, true));
                p.setHealth((float) Math.min(r.totem.popHealth, p.getMaxHealth()));
            }
        }
        pops.clear();
        for (AirHit h : airHits) {
            airKnockback(r.airKnockback, h);
        }
        airHits.clear();
        if (server.getTickCount() % 2 == 0) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                AttributeInstance speed = p.getAttribute(Attributes.ATTACK_SPEED);
                if (speed != null) {
                    double base = DelveMath.attackSpeedBase(r.melee, BuiltInRegistries.ITEM.getKey(p.getMainHandItem().getItem()).getPath());
                    if (Math.abs(speed.getBaseValue() - base) > 1.0E-6) {
                        speed.setBaseValue(base);
                    }
                }
                var inv = p.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    normalize(inv.getItem(i));
                }
            }
        }
    }

    /** Live AirKnockbackListener: a hit in the air always lifts and pushes at least this much. */
    private static void airKnockback(DelveRules.AirKnockback k, AirHit h) {
        LivingEntity v = h.victim();
        if (!v.isAlive() || (k.onlyInAir && v.onGround())) {
            return;
        }
        Vec3 vel = v.getDeltaMovement();
        double y = Math.min(Math.max(vel.y, k.vertical), k.maxVertical);
        boolean changed = y > vel.y;
        double x = vel.x;
        double z = vel.z;
        if (k.horizontal > 0.0 && h.attacker() != null) {
            double dx = v.getX() - h.attacker().x;
            double dz = v.getZ() - h.attacker().z;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 1.0E-4) {
                dx /= len;
                dz /= len;
                double along = x * dx + z * dz;
                double target = Math.min(Math.max(along, k.horizontal), k.maxHorizontal);
                if (target > along) {
                    x += dx * (target - along);
                    z += dz * (target - along);
                    changed = true;
                }
            }
        }
        if (changed) {
            v.setDeltaMovement(x, y, z);
            dev.ranastudios.crystal.compat.Mc.syncVelocity(v);
        }
    }
}
