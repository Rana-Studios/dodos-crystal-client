package dev.ranastudios.crystal.combat;

import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Opt;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.render.AnchorPips;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.attribute.EnvironmentAttributes;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The combat optimizers (DESIGN §Crystal Options, D-03, D-35). Each one does
 * on your screen what the server is about to do anyway, so you don't wait a
 * round trip for it; the server stays in control and corrects anything the
 * client got wrong. Behaviour follows the most-used Modrinth mod for each
 * job. Servers can switch any of them off: CrystalCore through its welcome,
 * and the FastCrystal mod's own opt-out channel for fast crystal.
 */
public final class Combat {
    /** FastCrystal's server opt-out channel; CC honours it for fast crystal. */
    private static final Identifier FAST_CRYSTAL_OPT_OUT = Identifier.fromNamespaceAndPath("fastcrystal", "disable_fast_crystal");
    /** A predicted crystal removal the server never confirms is undone after this long. */
    private static final long CRYSTAL_RESTORE_MS = 1500;
    /** A predicted pearl is dropped when the server's pearl appears, or after this long. */
    private static final long PEARL_PREDICTION_MS = 1500;

    private static boolean fastCrystalOptOut;
    private static final Map<Integer, Removed> removedCrystals = new HashMap<>();
    private static final ArrayDeque<Predicted> predictedPearls = new ArrayDeque<>();
    private static final Map<Long, Long> ghostAnchors = new HashMap<>();
    private static int nextPredictedId = -1_000_000;

    private record Removed(EndCrystal entity, long at) {}

    private record Predicted(ThrownEnderpearl pearl, long at) {}

    private Combat() {}

    public static void init() {
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(FAST_CRYSTAL_OPT_OUT)) {
                fastCrystalOptOut = true;
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            fastCrystalOptOut = false;
            removedCrystals.clear();
            predictedPearls.clear();
            ghostAnchors.clear();
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> removedCrystals.remove(entity.getId()));
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // The server's pearl is here: the predicted one has done its job
            if (entity instanceof ThrownEnderpearl p && p.getId() >= 0 && !predictedPearls.isEmpty()
                && p.getOwner() == Minecraft.getInstance().player) {
                predictedPearls.pollFirst().pearl().discard();
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> tick());
    }

    /** Whether an optimizer is in effect: crystal mode, its setting, and the server hasn't switched it off. */
    public static boolean on(Opt.Bool opt) {
        if (!CrystalMode.on() || !CrystalConfig.on(opt)) {
            return false;
        }
        String id = switch (opt.id()) {
            case "crystal_optimizer" -> "crystal";
            case "anchor_optimizer" -> "anchor";
            case "totem_optimizer" -> "totem";
            case "pearl_optimizer" -> "pearl";
            case "food_optimizer" -> "food";
            default -> "fast_crystal";
        };
        if (BridgeClient.features().contains(Bridge.FEATURE_OPTIMIZER_OFF + id)) {
            return false;
        }
        return !(opt == Settings.FAST_CRYSTAL && fastCrystalOptOut);
    }

    private static void tick() {
        long now = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        for (Iterator<Removed> it = removedCrystals.values().iterator(); it.hasNext(); ) {
            Removed r = it.next();
            if (now - r.at() > CRYSTAL_RESTORE_MS) {
                it.remove();
                // The server never removed it (spawn protection, a plugin): bring it back exactly as it was
                if (mc.level != null && mc.level.getEntity(r.entity().getId()) == null) {
                    ((dev.ranastudios.crystal.mixin.combat.EntityAccessor) r.entity()).crystal$unsetRemoved();
                    mc.level.addEntity(r.entity());
                }
            }
        }
        while (!predictedPearls.isEmpty() && now - predictedPearls.peekFirst().at() > PEARL_PREDICTION_MS) {
            predictedPearls.pollFirst().pearl().discard();
        }
        ghostAnchors.values().removeIf(t -> now - t > 2000);
    }

    // ------------------------------------------------------------------ crystal optimizer + fast crystal

    /**
     * After the attack packet is sent: the crystal goes on your screen now
     * (Marlow's Crystal Optimizer), but only when the hit can break it (no
     * weakness without enough damage to cancel it).
     */
    public static void attacked(LocalPlayer player, Entity target) {
        if (!(target instanceof EndCrystal crystal) || !(on(Settings.CRYSTAL_OPT) || on(Settings.FAST_CRYSTAL))) {
            return;
        }
        if (player.getAttributeValue(Attributes.ATTACK_DAMAGE) <= 0.0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || crystal.isRemoved()) {
            return;
        }
        removedCrystals.put(crystal.getId(), new Removed(crystal, System.currentTimeMillis()));
        mc.level.removeEntity(crystal.getId(), Entity.RemovalReason.KILLED);
    }

    /** Fast crystal: no 4-tick wait between crystal uses (FastCrystal); off by default, may be flagged. */
    public static boolean noCrystalDelay(LocalPlayer player) {
        return on(Settings.FAST_CRYSTAL)
            && (player.getMainHandItem().is(net.minecraft.world.item.Items.END_CRYSTAL)
            || player.getOffhandItem().is(net.minecraft.world.item.Items.END_CRYSTAL));
    }

    // ------------------------------------------------------------------ anchor optimizer

    /**
     * A charged anchor was just used with nothing that charges it, in a
     * dimension where anchors explode: the server will blow it up. Show it
     * spent now and let the next block go straight into its place (Hero's
     * Anchor Optimizer). This runs inside the client's own block prediction,
     * so if the server disagrees, vanilla puts the real block back.
     */
    public static void anchorUsed(BlockPos pos, BlockState before) {
        Minecraft mc = Minecraft.getInstance();
        if (!on(Settings.ANCHOR_OPT) || mc.level == null || !before.is(Blocks.RESPAWN_ANCHOR)
            || before.getValue(RespawnAnchorBlock.CHARGE) == 0 || AnchorPips.delveWorldNow()) {
            return;
        }
        if (mc.level.environmentAttributes().getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, pos)) {
            return;
        }
        mc.level.setBlock(pos, before.setValue(RespawnAnchorBlock.CHARGE, 0), 11);
        ghostAnchors.put(pos.asLong(), System.currentTimeMillis());
    }

    /** A spent anchor waiting for the server: a block placed on it replaces it, like grass. */
    public static boolean ghostAnchor(BlockPos pos, BlockState state) {
        return !ghostAnchors.isEmpty() && state.is(Blocks.RESPAWN_ANCHOR) && ghostAnchors.containsKey(pos.asLong());
    }

    // ------------------------------------------------------------------ totem optimizer

    /** Your totem popped: it leaves your hand now, not when the server's slot update arrives. */
    public static void totemPopped(LocalPlayer player) {
        if (!on(Settings.TOTEM_OPT)) {
            return;
        }
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack s = player.getItemInHand(hand);
            if (s.has(DataComponents.DEATH_PROTECTION)) {
                // A new stack: the pop animation keeps showing the old one
                player.setItemInHand(hand, s.getCount() > 1 ? s.copyWithCount(s.getCount() - 1) : ItemStack.EMPTY);
                return;
            }
        }
    }

    /** Swap hands (F) with a totem: swapped on your screen now; the server's slot updates confirm it. */
    public static void swappedHands(LocalPlayer player) {
        if (!on(Settings.TOTEM_OPT)) {
            return;
        }
        ItemStack main = player.getMainHandItem();
        ItemStack off = player.getOffhandItem();
        if (main.has(DataComponents.DEATH_PROTECTION) || off.has(DataComponents.DEATH_PROTECTION)) {
            player.setItemInHand(InteractionHand.OFF_HAND, main);
            player.setItemInHand(InteractionHand.MAIN_HAND, off);
        }
    }

    // ------------------------------------------------------------------ pearl optimizer

    /** You threw a pearl: a pearl flies on your screen now, swapped for the server's as soon as it arrives (Pearl Optimizer). */
    public static void pearlThrown(LocalPlayer player, ItemStack stack) {
        Minecraft mc = Minecraft.getInstance();
        if (!on(Settings.PEARL_OPT) || mc.level == null) {
            return;
        }
        ThrownEnderpearl pearl = new ThrownEnderpearl(mc.level, player, stack.copyWithCount(1));
        pearl.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0F, 1.5F, 0.0F);
        pearl.setId(nextPredictedId--);
        mc.level.addEntity(pearl);
        predictedPearls.addLast(new Predicted(pearl, System.currentTimeMillis()));
    }

    // ------------------------------------------------------------------ food optimizer

    /**
     * Eating finished on your side on the exact tick: stop the animation now
     * instead of chewing until the server says so (Optimal Eat). The server
     * still decides what you ate.
     */
    public static void useTicked(LocalPlayer player, ItemStack stack, int remaining) {
        if (remaining <= 0 && player.isUsingItem() && !stack.useOnRelease() && stack.has(DataComponents.CONSUMABLE)
            && on(Settings.FOOD_OPT)) {
            player.stopUsingItem();
        }
    }
}
