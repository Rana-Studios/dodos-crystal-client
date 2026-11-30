package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * CC's respawn anchor (DESIGN §Visuals and models): the charge as 4 pips on
 * the top face, lit in the anchor accent colour with a soft glow. The top
 * face under them is drawn plain by the terrain shader. Delve worlds draw
 * the live Delve texture instead (D-17).
 */
public final class AnchorPips {
    public static final Identifier WHITE = Identifier.fromNamespaceAndPath("crystal", "textures/misc/white.png");
    public static final Identifier GLOW = Identifier.fromNamespaceAndPath("crystal", "textures/misc/glow.png");
    private static final double MAX_DISTANCE = 64.0;
    private static final int FULL_BRIGHT = 0xF000F0;
    /** Pip centres on the top face, in the order they light up. */
    private static final float[][] PIPS = {{-0.17f, -0.17f}, {0.17f, -0.17f}, {0.17f, 0.17f}, {-0.17f, 0.17f}};
    private static final float HALF = 0.085f;
    private static final float LIFT = 0.0025f;

    private AnchorPips() {}

    public static boolean on() {
        return CrystalMode.on() && "pips".equals(CrystalConfig.s(Settings.ANCHOR_MODEL)) && !DelveAnchorRenderer.delveWorld();
    }

    /** A Delve practice world is open (anchors follow Delve's rules, not vanilla's). */
    public static boolean delveWorldNow() {
        return DelveAnchorRenderer.delveWorld();
    }

    static void render(PoseStack pose, dev.ranastudios.crystal.render.model.CrystalRenderer.Sink sink, Set<Long> anchors) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        int accent = Settings.rgb(CrystalConfig.s(Settings.ACCENT_ANCHOR));
        if (accent == 0) {
            accent = 0xFFFF8A2A;
        }
        int dim = ARGB.color(255, ARGB.red(accent) / 6, ARGB.green(accent) / 6, ARGB.blue(accent) / 6);
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        RenderType glowType = RenderTypes.eyes(GLOW);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float t = (System.nanoTime() % 4_000_000_000L) / 4e9f;
        float pulse = 0.85f + 0.15f * (float) Math.sin(t * Math.PI * 2);
        for (long packed : anchors) {
            pos.set(packed);
            if (Vec3.atCenterOf(pos).distanceToSqr(cam) > MAX_DISTANCE * MAX_DISTANCE || pos.getY() + 1 < cam.y - 48) {
                continue;
            }
            BlockState state = mc.level.getBlockState(pos);
            if (!state.hasProperty(RespawnAnchorBlock.CHARGE)) {
                continue;
            }
            int charges = state.getValue(RespawnAnchorBlock.CHARGE);
            int light = dev.ranastudios.crystal.compat.Mc.lightAt(mc.level, pos.above());
            pose.pushPose();
            pose.translate(pos.getX() + 0.5 - cam.x, pos.getY() + 1 + LIFT - cam.y, pos.getZ() + 0.5 - cam.z);
            int on = accent;
            int off = dim;
            sink.geometry(pose, RenderTypes.entitySolid(WHITE), (last, solid) -> {
                for (int i = 0; i < PIPS.length; i++) {
                    boolean lit = i < charges;
                    quad(solid, last, PIPS[i][0], PIPS[i][1], HALF, lit ? on : off, lit ? FULL_BRIGHT : light);
                }
            });
            pose.popPose();
            if (charges > 0) {
                pose.pushPose();
                pose.translate(pos.getX() + 0.5 - cam.x, pos.getY() + 1 + LIFT * 2 - cam.y, pos.getZ() + 0.5 - cam.z);
                int c = ARGB.color((int) (110 * pulse), accent);
                sink.geometry(pose, glowType, (last, glow) -> {
                    for (int i = 0; i < charges && i < PIPS.length; i++) {
                        quad(glow, last, PIPS[i][0], PIPS[i][1], HALF * 2.6f, c, FULL_BRIGHT);
                    }
                });
                pose.popPose();
            }
        }
    }

    /** A flat square on the top face (normal up), centred at (x, z). */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose, float x, float z, float half, int colour, int light) {
        vc.addVertex(pose, x - half, 0, z - half).setColor(colour).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose, x - half, 0, z + half).setColor(colour).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose, x + half, 0, z + half).setColor(colour).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
        vc.addVertex(pose, x + half, 0, z - half).setColor(colour).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
    }
}
