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
 * only). It stands still on its spot, its head follows the drill's player, it
 * wears the predefined Tier Test kit's armour and sword and holds a totem in
 * its off-hand, topped up from its own totem count after each pop. Shown to the
 * client like another player but kept out of the player list (no tab entry, no
 * saving); its skin is CC's (DummySkin). It never sends chat lines or drops
 * anything.
 */
public final class Dummy extends ServerPlayer {
    public static final UUID ID = UUID.nameUUIDFromBytes("crystal-dummy".getBytes(StandardCharsets.UTF_8));
    public static final String NAME = "Dummy";
    /** How far knockback may carry it before it's put back once it lands. */
    private static final double HOME_SLACK = 0.05;

    private final Vec3 home;
    /** Totems left after the one in its off-hand; -1 = infinite. */
    private int totemsLeft;
    private int pops;
    /** Damage taken in this life (a pop counts what it had left), and the tick of the first hit; -1 = untouched. */
    private float damage;
    private int firstHit = -1;

    private Dummy(ServerLevel level, Vec3 home, float yaw, int totems) {
        super(level.getServer(), level, new GameProfile(ID, NAME), ClientInformation.createDefault());
        this.connection = new Silent(this);
        this.home = home;
        this.totemsLeft = totems < 0 ? -1 : Math.max(0, totems - 1);
        setGameMode(GameType.SURVIVAL);
        snapTo(home.x, home.y, home.z, yaw, 0.0f);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
        dress(level, totems != 0);
    }

    /**
     * A new dummy at {@code home}, in the world and shown to every player there.
     * {@code totems}: how many it has in total, -1 = infinite.
     */
    public static Dummy spawn(ServerLevel level, Vec3 home, float yaw, int totems) {
        Dummy d = new Dummy(level, home, yaw, totems);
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

    /** The predefined Tier Test kit's armour and sword, and a totem in the off-hand when it has any. */
    private void dress(ServerLevel level, boolean totem) {
        Map<Integer, ItemStack> kit = KitStacks.stacks(DefaultKits.get("tt"), level.registryAccess(), false);
        EquipmentSlot[] armour = {EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD};
        for (int i = 0; i < armour.length; i++) {
            // Kit slots 36..39 are boots, leggings, chestplate, helmet, like the player inventory
            ItemStack worn = kit.get(36 + i);
            setItemSlot(armour[i], worn == null ? ItemStack.EMPTY : worn.copy());
        }
        ItemStack sword = kit.get(0);
        setItemSlot(EquipmentSlot.MAINHAND, sword == null ? ItemStack.EMPTY : sword.copy());
        setItemSlot(EquipmentSlot.OFFHAND, totem ? new ItemStack(Items.TOTEM_OF_UNDYING) : ItemStack.EMPTY);
    }

    public int pops() {
        return pops;
    }

    /** Each tick: looks at {@code target}, re-totems, goes back to its spot once it has landed. */
    public void follow(@Nullable ServerPlayer target) {
        if (isDeadOrDying()) {
            return;
        }
        if (target != null) {
            Vec3 d = target.getEyePosition().subtract(getEyePosition());
            double flat = Math.sqrt(d.x * d.x + d.z * d.z);
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(d.y, flat));
            setYHeadRot(yaw);
            setXRot(pitch);
            // The body stays put: it only turns when the head would twist past a person's 75 degrees
            float twist = Mth.wrapDegrees(yaw - getYRot());
            if (Math.abs(twist) > 75.0f) {
                setYRot(yaw - Math.signum(twist) * 75.0f);
            }
            setYBodyRot(getYRot());
        }
        if (getOffhandItem().isEmpty() && totemsLeft != 0) {
            setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            if (totemsLeft > 0) {
                totemsLeft--;
            }
        }
        // Still means still: knocked away, it's back on its spot as soon as it lands
        if (onGround() && hurtTime == 0 && position().distanceToSqr(home) > HOME_SLACK * HOME_SLACK) {
            snapTo(home.x, home.y, home.z, getYRot(), getXRot());
            setDeltaMovement(Vec3.ZERO);
        }
    }

    // ------------------------------------------------------------------ a player that ticks itself

    @Override
    public void tick() {
        super.tick();
        // A real player's connection runs this; the dummy has no real connection
        doTick();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        boolean hadTotem = getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        float before = getHealth() + getAbsorptionAmount();
        boolean hurt = super.hurtServer(level, source, amount);
        boolean popped = hadTotem && !getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !isDeadOrDying();
        if (popped) {
            pops++;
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
        public void send(Packet<?> packet, @Nullable ChannelFutureListener listener) {}

        /** There is no game to finish loading: without this the dummy can't be hurt for its first 3 seconds. */
        @Override
        public boolean hasClientLoaded() {
            return true;
        }
    }
}
