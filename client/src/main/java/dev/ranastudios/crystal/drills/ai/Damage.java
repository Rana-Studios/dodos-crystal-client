package dev.ranastudios.crystal.drills.ai;

import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mixin.ai.LivingEntityHurtAccessor;
import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveMath;
import dev.ranastudios.crystal.rules.DelveRules;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * The AI Combat engine's damage maths (D-56): what a crystal, an anchor or a sword hit would do to
 * someone, after armour, in either ruleset, using the game's own formulas. The body can be where
 * the bot <em>sees</em> the player (a reaction time ago), not where they are. Vanilla's hit
 * protection counts: for 0.5 s after a blow only damage above that blow gets through.
 */
public final class Damage {
    private Damage() {}

    /** Someone to judge a blow against: where they are (as seen), their box there, the real entity for armour. */
    public record Body(Vec3 pos, AABB box, LivingEntity entity) {
        public static Body of(LivingEntity e) {
            return new Body(e.position(), e.getBoundingBox(), e);
        }

        public Body at(Vec3 p) {
            return new Body(p, entity.getBoundingBox().move(p.subtract(entity.position())), entity);
        }
    }

    /** A blow or several (Delve anchors: one per charge), each after armour. */
    public record Hit(float each, int blows) {
        static final Hit NONE = new Hit(0.0f, 0);

        public float total() {
            return each * blows;
        }
    }

    /** A crystal set off at {@code at} (its feet). {@code inTicks}: how long until it goes off, for hit protection. */
    public static Hit crystal(ServerLevel level, Vec3 at, Body b, int inTicks) {
        if (DelveWorld.on(level)) {
            DelveRules.Crystal c = DelveRules.get().crystal;
            double falloff = DelveMath.falloff(b.pos.distanceTo(at), c.full, c.range);
            if (falloff <= 0.0 || !(b.entity instanceof Player p)) {
                return Hit.NONE;
            }
            double cover = exposure(level, at, b.box, null);
            return cover <= 0.0 ? Hit.NONE : new Hit(DelveCombat.afterArmour(p, (float) (c.damage * falloff * cover)), 1);
        }
        float raw = vanillaRaw(level, at, 6.0f, b, null);
        return new Hit(afterVanilla(level, b.entity, level.damageSources().explosion(null, null), protect(b.entity, raw, inTicks)), raw > 0 ? 1 : 0);
    }

    /** An anchor at {@code pos} set off with {@code charges}. */
    public static Hit anchor(ServerLevel level, BlockPos pos, Body b, int charges, int inTicks) {
        Vec3 at = Vec3.atCenterOf(pos);
        if (DelveWorld.on(level)) {
            DelveRules.Anchor a = DelveRules.get().anchor;
            double falloff = DelveMath.falloff(b.pos.distanceTo(at), a.full, a.range);
            if (falloff <= 0.0 || !(b.entity instanceof Player p)) {
                return Hit.NONE;
            }
            double cover = exposure(level, at, b.box, pos);
            int blows = Math.max(1, Math.min(charges, a.maxCharges));
            return cover <= 0.0 ? Hit.NONE : new Hit(DelveCombat.afterArmour(p, (float) (a.damagePerCharge * falloff * cover)), blows);
        }
        float raw = vanillaRaw(level, at, 5.0f, b, pos);
        return new Hit(afterVanilla(level, b.entity, level.damageSources().badRespawnPointExplosion(at), protect(b.entity, raw, inTicks)), raw > 0 ? 1 : 0);
    }

    /** A full-strength sword hit with {@code sword} (Delve's sword rules aside: roughly the item's damage). */
    public static Hit sword(ServerLevel level, LivingEntity attacker, ItemStack sword, LivingEntity target) {
        double dmg = attacker.getAttributeBaseValue(Attributes.ATTACK_DAMAGE);
        ItemAttributeModifiers mods = sword.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        for (ItemAttributeModifiers.Entry e : mods.modifiers()) {
            if (e.attribute().is(Attributes.ATTACK_DAMAGE)) {
                dmg += e.modifier().amount();
            }
        }
        float raw = protect(target, (float) dmg, 0);
        DamageSource src = attacker instanceof Player p ? level.damageSources().playerAttack(p) : level.damageSources().mobAttack(attacker);
        return new Hit(DelveWorld.on(level) && target instanceof Player p ? DelveCombat.afterArmour(p, raw) : afterVanilla(level, target, src, raw), raw > 0 ? 1 : 0);
    }

    /** Vanilla hit protection: within 0.5 s of a blow only what's above that blow counts (Delve has none). */
    static float protect(LivingEntity e, float raw, int inTicks) {
        if (raw <= 0.0f || DelveWorld.on(e.level())) {
            return raw;
        }
        if (dev.ranastudios.crystal.compat.Mc.invulnerableTime(e) - inTicks > 10) {
            return Math.max(0.0f, raw - ((LivingEntityHurtAccessor) e).crystal$lastHurt());
        }
        return raw;
    }

    private static float afterVanilla(ServerLevel level, LivingEntity e, DamageSource src, float raw) {
        return raw <= 0.0f ? 0.0f : DrillManager.afterArmour(level, e, src, raw);
    }

    /** Vanilla's explosion damage before armour (ServerExplosion), with the box where the body is seen. */
    static float vanillaRaw(ServerLevel level, Vec3 center, float power, Body b, @Nullable BlockPos ignore) {
        double radius = power * 2.0;
        double dist = Math.sqrt(b.pos.distanceToSqr(center)) / radius;
        if (dist > 1.0) {
            return 0.0f;
        }
        double impact = (1.0 - dist) * seen(level, center, b.box, ignore);
        return (float) ((impact * impact + impact) / 2.0 * 7.0 * radius + 1.0);
    }

    /** Vanilla's seen percent (ServerExplosion.getSeenPercent) for a box, ignoring one block (the anchor itself). */
    static double seen(ServerLevel level, Vec3 center, AABB box, @Nullable BlockPos ignore) {
        double dx = 1.0 / ((box.maxX - box.minX) * 2.0 + 1.0);
        double dy = 1.0 / ((box.maxY - box.minY) * 2.0 + 1.0);
        double dz = 1.0 / ((box.maxZ - box.minZ) * 2.0 + 1.0);
        double ox = (1.0 - Math.floor(1.0 / dx) * dx) / 2.0;
        double oz = (1.0 - Math.floor(1.0 / dz) * dz) / 2.0;
        int clear = 0, total = 0;
        for (double a = 0.0; a <= 1.0; a += dx) {
            for (double c = 0.0; c <= 1.0; c += dy) {
                for (double e = 0.0; e <= 1.0; e += dz) {
                    Vec3 p = new Vec3(box.minX + (box.maxX - box.minX) * a + ox, box.minY + (box.maxY - box.minY) * c,
                        box.minZ + (box.maxZ - box.minZ) * e + oz);
                    if (!blocked(level, p, center, ignore)) {
                        clear++;
                    }
                    total++;
                }
            }
        }
        return total == 0 ? 0.0 : (double) clear / total;
    }

    /** Delve's exposure: share of 45 points on the body with a clear line to the blast. */
    static double exposure(ServerLevel level, Vec3 origin, AABB box, @Nullable BlockPos ignore) {
        int clear = 0, total = 0;
        for (double x = 0; x <= 1.0; x += 0.5) {
            for (double y = 0; y <= 1.0; y += 0.25) {
                for (double z = 0; z <= 1.0; z += 0.5) {
                    Vec3 p = new Vec3(box.minX + box.getXsize() * x, box.minY + box.getYsize() * y, box.minZ + box.getZsize() * z);
                    total++;
                    if (p.distanceTo(origin) < 1.0E-3 || !blocked(level, p, origin, ignore)) {
                        clear++;
                    }
                }
            }
        }
        return (double) clear / total;
    }

    /** A solid block between two points (collision shapes), skipping {@code ignore}. */
    static boolean blocked(ServerLevel level, Vec3 from, Vec3 to, @Nullable BlockPos ignore) {
        Boolean hit = BlockGetter.traverseBlocks(from, to, level, (lv, pos) -> {
            if (pos.equals(ignore)) {
                return null;
            }
            BlockState s = lv.getBlockState(pos);
            BlockHitResult r = s.getCollisionShape(lv, pos).clip(from, to, pos);
            return r != null ? Boolean.TRUE : null;
        }, lv -> Boolean.FALSE);
        return hit;
    }
}
