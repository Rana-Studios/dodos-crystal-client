package dev.ranastudios.crystal.drills;

import com.mojang.authlib.GameProfile;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.stats.Stat;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The practice dummy (D-16, D-49): a fake player on the integrated server, so
 * both rulesets treat it exactly like a player (Delve's rules apply to players
 * only). It never walks (knockback leaves it where it lands), its head follows the drill's player, it
 * wears the predefined Tier Test kit's armour and sword and holds a totem in
 * its off-hand, topped up from its own totem count after each pop. Shown to the
 * client like another player but kept out of the player list (no tab entry, no
 * saving); its skin is CC's (DummySkin). It never sends chat lines or drops
 * anything.
 */
public final class Dummy extends ServerPlayer {
    public static final UUID ID = UUID.nameUUIDFromBytes("crystal-dummy".getBytes(StandardCharsets.UTF_8));
    public static final String NAME = "Dummy";

    private final Vec3 home;
    /** Totems left after the one in its off-hand; -1 = infinite. */
    private int totemsLeft;
    private int pops;
    /** Damage taken in this life (a pop counts what it had left), and the tick of the first hit; -1 = untouched. */
    private float damage;
    private int firstHit = -1;
    /** Knockback its "game" received (see Silent), applied at the start of its next tick. */
    private @Nullable Vec3 knockbackSet;
    private Vec3 knockbackAdd = Vec3.ZERO;
    /** Blasts that reached it (crystal or anchor, either ruleset; counted even when vanilla hit protection blocks the damage). */
    private int blastHits;
    /** Hits from a player's own hand (not a blast). */
    private int meleeHits;
    /** Ticks from a pop to the next totem in the off-hand; 0 = at once (AI Combat: 5, D-54). */
    private int retotemDelay;
    /** When the next totem goes in, -1 = none waiting. */
    private int retotemAt = -1;
    private int popTick = -1;
    /** Ticks the last re-totem took, -1 = none yet; for the self test. */
    private int lastRetotemTicks = -1;

    /** CCC's second bot (D-57): its own player, so two can fight; Minecraft's own skin and a name tag tell it apart. */
    public static final UUID ID_B = UUID.nameUUIDFromBytes("crystal-dummy-b".getBytes(StandardCharsets.UTF_8));
    public static final String NAME_B = "Bot B";

    private Dummy(ServerLevel level, Vec3 home, float yaw, int totems, boolean doubleBlast) {
        this(level, home, yaw, totems, doubleBlast, new GameProfile(ID, NAME));
    }

    private Dummy(ServerLevel level, Vec3 home, float yaw, int totems, boolean doubleBlast, GameProfile profile) {
        super(level.getServer(), level, profile, ClientInformation.createDefault());
        this.connection = new Silent(this);
        this.home = home;
        this.totemsLeft = totems < 0 ? -1 : Math.max(0, totems - 1);
        setGameMode(GameType.SURVIVAL);
        snapTo(home.x, home.y, home.z, yaw, 0.0f);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        dress(level, totems != 0, doubleBlast);
    }

    /**
     * A new dummy at {@code home}, in the world and shown to every player there.
     * {@code totems}: how many it has in total, -1 = infinite.
     */
    public static Dummy spawn(ServerLevel level, Vec3 home, float yaw, int totems) {
        return spawn(level, home, yaw, totems, false);
    }

    /**
     * The AI Combat bot (D-55): the whole kit in its real inventory, like a player (armour, hotbar,
     * inventory, off-hand). It uses up what it places and eats, and its totems never come back by
     * themselves: the drill swaps and refills them as a player would.
     */
    public static Dummy fighter(ServerLevel level, Vec3 home, float yaw, Map<Integer, ItemStack> kit) {
        return fighter(level, home, yaw, kit, false);
    }

    /** {@code second}: CCC's Bot B, a different player from the dummy. */
    public static Dummy fighter(ServerLevel level, Vec3 home, float yaw, Map<Integer, ItemStack> kit, boolean second) {
        Dummy d = second ? add(level, new Dummy(level, home, yaw, 0, false, new GameProfile(ID_B, NAME_B))) : spawn(level, home, yaw, 0, false);
        d.manualTotems = true;
        d.totemsLeft = 0;
        KitStacks.apply(d, kit, false);
        for (int s = 0; s < 9; s++) {
            if (d.getInventory().getItem(s).is(net.minecraft.tags.ItemTags.SWORDS)) {
                d.getInventory().setSelectedSlot(s);
                break;
            }
        }
        return d;
    }

    /** The AI Combat bot: totems are its own business (the drill's), nothing comes back by itself. */
    private boolean manualTotems;

    /** {@code doubleBlast}: Blast Protection IV on the leggings and the boots, as the kit has it (D-Tap, D-53). */
    public static Dummy spawn(ServerLevel level, Vec3 home, float yaw, int totems, boolean doubleBlast) {
        return add(level, new Dummy(level, home, yaw, totems, doubleBlast));
    }

    private static Dummy add(ServerLevel level, Dummy d) {
        // The client needs the player info before the entity arrives, or it won't spawn it; unlisted = no tab entry
        var info = new ClientboundPlayerInfoUpdatePacket(EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER), List.of(d));
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            p.connection.send(info);
        }
        level.addNewPlayer(d);
        return d;
    }

    /** Takes it out of the world and out of the clients' player info. */
    public void despawn() {
        ServerLevel level = level();
        if (!isRemoved()) {
            level.removePlayerImmediately(this, Entity.RemovalReason.DISCARDED);
        }
        var remove = new ClientboundPlayerInfoRemovePacket(List.of(getUUID()));
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            p.connection.send(remove);
        }
    }

    /**
     * The predefined Tier Test kit's armour and sword, and a totem in the off-hand when it
     * has any. Always "single blast" (D-49): Blast Protection on the leggings only, so
     * the boots get Protection IV in place of the kit's Blast Protection IV.
     */
    private void dress(ServerLevel level, boolean totem, boolean doubleBlast) {
        Map<Integer, ItemStack> kit = KitStacks.stacks(DefaultKits.get("tt"), level.registryAccess(), false);
        EquipmentSlot[] armour = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
        for (int i = 0; i < armour.length; i++) {
            // Kit slots 36..39 are boots, leggings, chestplate, helmet, like the player inventory
            ItemStack worn = kit.get(36 + i);
            setItemSlot(armour[i], worn == null ? ItemStack.EMPTY : worn.copy());
        }
        var enchantments = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
        var protection = enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
        ItemStack boots = getItemBySlot(EquipmentSlot.FEET);
        if (!boots.isEmpty() && !doubleBlast) {
            net.minecraft.world.item.enchantment.EnchantmentHelper.updateEnchantments(boots, e -> {
                e.removeIf(h -> h.is(net.minecraft.world.item.enchantment.Enchantments.BLAST_PROTECTION));
                e.set(protection, 4);
            });
        }
        ItemStack sword = kit.get(0);
        setItemSlot(EquipmentSlot.MAINHAND, sword == null ? ItemStack.EMPTY : sword.copy());
        setItemSlot(EquipmentSlot.OFFHAND, totem ? new ItemStack(Items.TOTEM_OF_UNDYING) : ItemStack.EMPTY);
    }

    /** An empty off-hand gets the next totem, if it has any left. */
    private void retotem() {
        if (getOffhandItem().isEmpty() && totemsLeft != 0) {
            setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            if (totemsLeft > 0) {
                totemsLeft--;
            }
        }
    }

    public int pops() {
        return pops;
    }

    /** Totems still to come after the one in the off-hand; -1 = infinite. */
    public int totemsLeft() {
        return totemsLeft;
    }

    /** Dev only: how many totems are still to come. */
    public void setTotemsLeft(int n) {
        totemsLeft = n;
    }

    /** Ticks the last re-totem took, -1 = none yet. */
    public int lastRetotemTicks() {
        return lastRetotemTicks;
    }

    /** Damage taken in this life (a pop counts what it had left). */
    public float damageTaken() {
        return damage;
    }

    /** Blasts that reached it so far (D-Tap, Hit-Crystal). */
    public int blastHits() {
        return blastHits;
    }

    /** Hits from a player's hand so far: what sends it up in D-Tap and Hit-Crystal. */
    public int meleeHits() {
        return meleeHits;
    }

    /** Each tick: looks at {@code target} and re-totems. */
    public void follow(@Nullable ServerPlayer target) {
        follow(target == null ? null : target.getEyePosition(), 360.0f);
    }

    /**
     * Each tick: turns its head toward {@code look} by at most {@code maxStep} degrees (the AI
     * Combat bot turns like a person, not in a snap) and re-totems.
     */
    public void follow(@Nullable Vec3 look, float maxStep) {
        if (isDeadOrDying()) {
            return;
        }
        if (look != null) {
            Vec3 d = look.subtract(getEyePosition());
            double flat = Math.sqrt(d.x * d.x + d.z * d.z);
            float wantYaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float wantPitch = (float) -Math.toDegrees(Math.atan2(d.y, flat));
            float yaw = getYHeadRot() + Mth.clamp(Mth.wrapDegrees(wantYaw - getYHeadRot()), -maxStep, maxStep);
            float pitch = getXRot() + Mth.clamp(wantPitch - getXRot(), -maxStep, maxStep);
            setYHeadRot(yaw);
            setXRot(pitch);
            // The body stays put: it only turns when the head would twist past a person's 75 degrees
            float twist = Mth.wrapDegrees(yaw - getYRot());
            if (Math.abs(twist) > 75.0f) {
                setYRot(yaw - Math.signum(twist) * 75.0f);
            }
            setYBodyRot(getYRot());
        }
        if (!manualTotems && (retotemAt < 0 || tickCount >= retotemAt)) {
            if (retotemAt >= 0 && getOffhandItem().isEmpty() && totemsLeft != 0) {
                lastRetotemTicks = tickCount - popTick;
            }
            retotemAt = -1;
            retotem();
        }
        // Still means it never walks: knockback leaves it wherever it lands, like a player
        // standing still, however far; only Restart puts it back on its spot (D-49)
    }

    // ------------------------------------------------------------------ a player that ticks itself

    @Override
    public void tick() {
        // After a hit Minecraft puts a player's server-side motion back and leaves the push
        // to their game; here is where the dummy's "game" applies it
        if (knockbackSet != null) {
            setDeltaMovement(knockbackSet);
            knockbackSet = null;
        }
        if (knockbackAdd != Vec3.ZERO) {
            addDeltaMovement(knockbackAdd);
            knockbackAdd = Vec3.ZERO;
        }
        super.tick();
        // A real player's connection runs this; the dummy has no real connection
        doTick();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) {
            blastHits++;
        } else if (source.getDirectEntity() instanceof net.minecraft.world.entity.player.Player) {
            meleeHits++;
        }
        boolean hadTotem = getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        float before = getHealth() + getAbsorptionAmount();
        boolean hurt = super.hurtServer(level, source, amount);
        boolean popped = hadTotem && !getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !isDeadOrDying();
        if (popped) {
            pops++;
            if (manualTotems) {
                // The AI Combat bot: the drill puts the next one in, a reaction time later (D-55)
            } else if (retotemDelay > 0) {
                // A fighter needs a moment, like a player: a blow before then finds the off-hand empty
                popTick = tickCount;
                retotemAt = tickCount + retotemDelay;
            } else {
                // The next totem goes in at once: a second blow in the same tick (two crystals, a
                // multi-hit blast) would otherwise find the off-hand empty and kill it
                retotem();
            }
        }
        // A pop or a death took everything it had; otherwise what it lost
        float dealt = popped || isDeadOrDying() ? before : Math.max(0.0f, before - getHealth() - getAbsorptionAmount());
        if (dealt > 0.0f) {
            if (firstHit < 0) {
                firstHit = tickCount;
            }
            damage += dealt;
        }
        return hurt;
    }

    /** Damage per second in this life, from its first hit; -1 before any. */
    public float damagePerSecond() {
        if (firstHit < 0) {
            return -1.0f;
        }
        return damage / Math.max(1, tickCount - firstHit) * 20.0f;
    }

    /** Seconds from the first hit to death; -1 if it isn't dead or was never hit. */
    public float killSeconds() {
        return isDeadOrDying() && firstHit >= 0 ? (tickCount - deathTime - firstHit) / 20.0f : -1.0f;
    }

    /** No death message, no drops: the death animation, then the drill takes it away. */
    @Override
    public void die(DamageSource source) {
        if (isRemoved() || dead) {
            return;
        }
        dead = true;
        setPose(Pose.DYING);
        level().broadcastEntityEvent(this, (byte) 3);
    }

    /** Counts only: the drill removes the dummy and brings a new one. */
    @Override
    protected void tickDeath() {
        deathTime++;
    }

    @Override
    public void awardStat(Stat<?> stat, int amount) {}

    @Override
    public void resetStat(Stat<?> stat) {}

    @Override
    public void updateOptions(ClientInformation info) {}

    /** A connection that sends nothing: the dummy has no client. */
    private static final class Silent extends ServerGamePacketListenerImpl {
        Silent(ServerPlayer player) {
            super(player.level().getServer(), new net.minecraft.network.Connection(PacketFlow.CLIENTBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false));
        }

        @Override
        public void send(Packet<?> packet, @Nullable ChannelFutureListener listener) {
            // A player's knockback isn't applied on the server: it's sent to the player's own
            // game, which moves them. The dummy has no game, so it does what one would
            if (packet instanceof net.minecraft.network.protocol.game.ClientboundBundlePacket bundle) {
                for (Packet<?> p : bundle.subPackets()) {
                    send(p, null);
                }
            } else if (packet instanceof net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket motion
                    //? if >=26.1 {
                    /*&& motion.id() == player.getId() && player instanceof Dummy d) {
                d.knockbackSet = motion.movement();
                    *///?} else {
                    && motion.getId() == player.getId() && player instanceof Dummy d) {
                d.knockbackSet = motion.getMovement();
                    //?}
            } else if (packet instanceof net.minecraft.network.protocol.game.ClientboundExplodePacket explosion
                    && player instanceof Dummy d) {
                explosion.playerKnockback().ifPresent(v -> d.knockbackAdd = d.knockbackAdd.add(v));
            }
        }

        /** There is no game to finish loading: without this the dummy can't be hurt for its first 3 seconds. */
        @Override
        public boolean hasClientLoaded() {
            return true;
        }
    }
}
