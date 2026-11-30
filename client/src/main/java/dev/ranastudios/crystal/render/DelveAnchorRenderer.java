package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveRules;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delve worlds draw every respawn anchor with the live server's charge texture
 * (anchor_00 to anchor_16), on all six faces: a cube a hair larger than the
 * block, as live does with a display entity. Changes the moment the charge
 * does; no chunk rebuild. In other worlds CC's anchor model draws its
 * charge pips instead (AnchorPips), when chosen in Crystal Options.
 */
public final class DelveAnchorRenderer {
    /** Just over 1 so the faces sit outside the block's and never flicker. */
    private static final float SCALE = 1.002f;
    private static final double MAX_DISTANCE = 96.0;
    private static final Identifier[] TEXTURES = new Identifier[17];

    /** Anchors in the client's loaded chunks. */
    private static final Set<Long> anchors = ConcurrentHashMap.newKeySet();

    static {
        for (int i = 0; i < TEXTURES.length; i++) {
            TEXTURES[i] = Identifier.fromNamespaceAndPath("crystal", String.format("textures/delve/anchor_%02d.png", i));
        }
    }

    private DelveAnchorRenderer() {}

    public static void init() {
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> scan(chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            ChunkPos cp = chunk.getPos();
            anchors.removeIf(p -> BlockPos.getX(p) >> 4 == cp.getMinBlockX() >> 4 && BlockPos.getZ(p) >> 4 == cp.getMinBlockZ() >> 4);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> anchors.clear());
        // Drawn in the keep-colour step: the Delve charge texture and CC's pips are never greyed
        dev.ranastudios.crystal.render.grade.Grade.addKeepDrawer(DelveAnchorRenderer::drawAnchors);
    }

    public static void changed(BlockPos pos, boolean isAnchor) {
        if (isAnchor) {
            anchors.add(pos.asLong());
        } else {
            anchors.remove(pos.asLong());
        }
    }

    /** Only sections whose palette can hold an anchor are walked. */
    private static void scan(LevelChunk chunk) {
        LevelChunkSection[] sections = chunk.getSections();
        int baseX = chunk.getPos().getMinBlockX();
        int baseZ = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection s = sections[i];
            if (s.hasOnlyAir() || !s.maybeHas(state -> state.is(Blocks.RESPAWN_ANCHOR))) {
                continue;
            }
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (s.getBlockState(x, y, z).is(Blocks.RESPAWN_ANCHOR)) {
                            anchors.add(BlockPos.asLong(baseX + x, baseY + y, baseZ + z));
                        }
                    }
                }
            }
        }
    }

    static boolean delveWorld() {
        var playing = PracticeWorlds.playing();
        return playing != null && WorldMeta.DELVE.equals(playing.meta().ruleset);
    }

    private static void drawAnchors(PoseStack pose, dev.ranastudios.crystal.render.model.CrystalRenderer.Sink sink) {
        if (anchors.isEmpty()) {
            return;
        }
        if (!delveWorld()) {
            if (AnchorPips.on()) {
                AnchorPips.render(pose, sink, anchors);
            }
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        int max = DelveRules.get().anchor.maxCharges;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (long packed : anchors) {
            pos.set(packed);
            if (Vec3.atCenterOf(pos).distanceToSqr(cam) > MAX_DISTANCE * MAX_DISTANCE) {
                continue;
            }
            int charges = Math.clamp(DelveAnchors.clientCharges(pos), 0, Math.min(max, TEXTURES.length - 1));
            // Anchors are opaque: each face is lit from the block it faces
            Direction[] faces = Direction.values();
            int[] light = new int[faces.length];
            for (int i = 0; i < faces.length; i++) {
                light[i] = dev.ranastudios.crystal.compat.Mc.lightAt(mc.level, pos.relative(faces[i]));
            }
            pose.pushPose();
            pose.translate(pos.getX() + 0.5 - cam.x, pos.getY() + 0.5 - cam.y, pos.getZ() + 0.5 - cam.z);
            pose.scale(SCALE, SCALE, SCALE);
            sink.geometry(pose, RenderTypes.entitySolid(TEXTURES[charges]), (last, vc) -> {
                for (int i = 0; i < faces.length; i++) {
                    face(vc, last, faces[i], light[i]);
                }
            });
            pose.popPose();
        }
    }

    /** One unit face of a cube centred on the origin, UV 0..1, wound counter-clockwise from outside. */
    private static void face(VertexConsumer vc, PoseStack.Pose pose, Direction d, int light) {
        float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
        // Two axes spanning the face, chosen so the winding faces outward
        float[][] c = switch (d) {
            case DOWN -> new float[][]{{-.5f, -.5f, .5f}, {-.5f, -.5f, -.5f}, {.5f, -.5f, -.5f}, {.5f, -.5f, .5f}};
            case UP -> new float[][]{{-.5f, .5f, -.5f}, {-.5f, .5f, .5f}, {.5f, .5f, .5f}, {.5f, .5f, -.5f}};
            case NORTH -> new float[][]{{.5f, .5f, -.5f}, {.5f, -.5f, -.5f}, {-.5f, -.5f, -.5f}, {-.5f, .5f, -.5f}};
            case SOUTH -> new float[][]{{-.5f, .5f, .5f}, {-.5f, -.5f, .5f}, {.5f, -.5f, .5f}, {.5f, .5f, .5f}};
            case WEST -> new float[][]{{-.5f, .5f, -.5f}, {-.5f, -.5f, -.5f}, {-.5f, -.5f, .5f}, {-.5f, .5f, .5f}};
            case EAST -> new float[][]{{.5f, .5f, .5f}, {.5f, -.5f, .5f}, {.5f, -.5f, -.5f}, {.5f, .5f, -.5f}};
        };
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            vc.addVertex(pose, c[i][0], c[i][1], c[i][2])
                .setColor(0xFFFFFFFF)
                .setUv(uv[i][0], uv[i][1])
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(light)
                .setNormal(pose, nx, ny, nz);
        }
    }
}
