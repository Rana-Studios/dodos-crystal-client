package dev.ranastudios.crystal.rules;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delve anchors: up to 16 charges, one blow per charge at detonation. The
 * block's own charge property only goes to 4, so charges live in a per-level
 * attachment (saved with the world) and the block stays at 0, as live pins it.
 */
public final class DelveAnchors {
    /** Packed BlockPos (as text, for the codec) → charges. Replaced, never mutated. */
    private static final AttachmentType<Map<String, Integer>> CHARGES = AttachmentRegistry.create(
        Identifier.fromNamespaceAndPath("crystal", "delve_anchor_charges"),
        b -> b.persistent(Codec.unboundedMap(Codec.STRING, Codec.INT)).initializer(Map::of));

    /** What the client draws: overworld anchors → charges. Written on the server thread, read on the render thread. */
    private static final Map<Long, Integer> clientView = new ConcurrentHashMap<>();

    private DelveAnchors() {}

    public static void init() {
        // Forces the attachment type to register before any level loads
        CHARGES.identifier();
    }

    static void load(MinecraftServer server) {
        clientView.clear();
        for (var e : server.overworld().getAttachedOrCreate(CHARGES).entrySet()) {
            clientView.put(Long.parseLong(e.getKey()), e.getValue());
        }
    }

    static void unload() {
        clientView.clear();
    }

    /** Charges of the anchor at {@code pos}, for the renderer. 0 = none or not an anchor. */
    public static int clientCharges(BlockPos pos) {
        return clientView.getOrDefault(pos.asLong(), 0);
    }

    public static int get(ServerLevel level, BlockPos pos) {
        return level.getAttachedOrCreate(CHARGES).getOrDefault(Long.toString(pos.asLong()), 0);
    }

    static void set(ServerLevel level, BlockPos pos, int charges) {
        Map<String, Integer> next = new HashMap<>(level.getAttachedOrCreate(CHARGES));
        String key = Long.toString(pos.asLong());
        if (charges <= 0) {
            next.remove(key);
        } else {
            next.put(key, charges);
        }
        level.setAttached(CHARGES, Map.copyOf(next));
        if (level == level.getServer().overworld()) {
            if (charges <= 0) {
                clientView.remove(pos.asLong());
            } else {
                clientView.put(pos.asLong(), charges);
            }
        }
    }

    public static void clear(ServerLevel level, BlockPos pos) {
        if (get(level, pos) > 0) {
            set(level, pos, 0);
        }
    }

    /**
     * A player used the anchor (live AnchorListener.onAnchorInteract). Null =
     * let vanilla handle it (sneaking with an item, or an uncharged anchor
     * without glowstone).
     */
    public static @Nullable InteractionResult use(ServerLevel level, BlockPos pos, BlockState state, Player player, ItemStack held) {
        if (player.isShiftKeyDown() && !held.isEmpty()) {
            return null;
        }
        DelveRules.Anchor a = DelveRules.get().anchor;
        int charges = get(level, pos);
        pin(level, pos, state);
        if (held.is(Items.GLOWSTONE) && charges < a.maxCharges) {
            set(level, pos, charges + 1);
            dev.ranastudios.crystal.drills.DrillManager.anchorCharged(level, pos);
            if (!player.isCreative()) {
                held.shrink(1);
            }
            level.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, 1.0f, 1.0f);
            return InteractionResult.SUCCESS_SERVER;
        }
        if (charges <= 0) {
            return InteractionResult.PASS;
        }
        // Where vanilla would set a spawn (the Nether), live detonates anyway unless told not to
        if (!a.detonateInNether && RespawnAnchorBlock.canSetSpawn(level, pos)) {
            return null;
        }
        detonate(level, pos, charges, player);
        return InteractionResult.SUCCESS_SERVER;
    }

    /** One blow per charge on every player in range, then up to 6 crater-shaping explosions. */
    public static void detonate(ServerLevel level, BlockPos pos, int charges, @Nullable Player detonator) {
        DelveRules.Anchor a = DelveRules.get().anchor;
        Vec3 origin = Vec3.atCenterOf(pos);
        dev.ranastudios.crystal.drills.DrillManager.anchorDetonated(level, pos);
        clear(level, pos);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        int total = Math.max(1, Math.min(charges, a.maxCharges));
        int breaking = a.blockExplosions < 0 ? total : Math.min(total, a.blockExplosions);
        DelveCombat.blast(level, origin, detonator, a.damagePerCharge, a.full, a.range, total);
        DelveExplosions.anchor(level, pos, breaking);
    }

    /** The block keeps charge 0 so vanilla never sees a charged anchor (and never sets a spawn with it). */
    private static void pin(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getValue(RespawnAnchorBlock.CHARGE) != 0) {
            level.setBlock(pos, state.setValue(RespawnAnchorBlock.CHARGE, 0), Block.UPDATE_CLIENTS);
        }
    }
}
