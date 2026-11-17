package dev.ranastudios.crystal.render.preview;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.render.AnchorPips;
import dev.ranastudios.crystal.render.model.CrystalModel;
import dev.ranastudios.crystal.render.model.CrystalRenderer;
import net.fabricmc.fabric.api.client.rendering.v1.SpecialGuiElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;
import org.joml.Quaternionf;

/**
 * The Crystal Options preview: a small 3D scene drawn into the screen, lit
 * like the world, showing the current settings. Blocks use PreviewTextures
 * (the terrain shader's maths on the CPU) and the crystal uses the very
 * renderer the world uses.
 */
public final class PreviewRenderer extends PictureInPictureRenderer<PreviewRenderer.State> {
    public enum Scene { AESTHETIC, CRYSTAL, ANCHOR, BLOCKS, PEARL }

    public record State(Scene scene, float yaw, float pitch, int x0, int y0, int x1, int y1, float scale,
                        @Nullable ScreenRectangle scissorArea, @Nullable ScreenRectangle bounds) implements PictureInPictureRenderState {
        public State(Scene scene, float yaw, float pitch, int x0, int y0, int x1, int y1, float scale, @Nullable ScreenRectangle scissor) {
            this(scene, yaw, pitch, x0, y0, x1, y1, scale, scissor, PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissor));
        }
    }

    private static final int FULL_BRIGHT = 0xF000F0;

    public PreviewRenderer(MultiBufferSource.BufferSource buffers) {
        super(buffers);
    }

    public static void init() {
        SpecialGuiElementRegistry.register(ctx -> new PreviewRenderer(ctx.vertexConsumers()));
    }

    @Override
    public Class<State> getRenderStateClass() {
        return State.class;
    }

    @Override
    protected String getTextureLabel() {
        return "crystal preview";
    }

    @Override
    protected float getTranslateY(int height, int guiScale) {
        return height / 2f;
    }

    @Override
    protected void renderToTexture(State s, PoseStack pose) {
        Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
        PreviewTextures.refresh();
        float age = (System.nanoTime() / 1_000_000L % 1_000_000L) / 50f;
        pose.mulPose(Axis.ZP.rotationDegrees(180f));
        pose.mulPose(Axis.XP.rotationDegrees(s.pitch()));
        pose.mulPose(Axis.YP.rotationDegrees(s.yaw()));
        switch (s.scene()) {
            case AESTHETIC -> aesthetic(pose, age);
            case CRYSTAL -> {
                pose.translate(0f, -0.9f, 0f);
                cube(pose, -0.5f, -1f, -0.5f, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN);
                crystal(pose, age);
            }
            case ANCHOR -> {
                pose.translate(0f, -0.1f, 0f);
                pose.scale(1.4f, 1.4f, 1.4f);
                anchor(pose, -0.5f, -0.5f, -0.5f, (int) (age / 20f) % 5);
            }
            case BLOCKS -> {
                pose.scale(1.1f, 1.1f, 1.1f);
                cube(pose, -1.1f, -0.5f, -0.5f, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN);
                cube(pose, 0.1f, -0.5f, -0.5f, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE);
            }
            case PEARL -> pearl(pose, age);
        }
        bufferSource.endBatch();
    }

    private void aesthetic(PoseStack pose, float age) {
        pose.translate(0f, -0.2f, 0f);
        pose.scale(0.62f, 0.62f, 0.62f);
        // A 5x3 floor of stone and grass, the accent blocks on it and a crystal on the obsidian
        for (int x = -2; x <= 2; x++) {
            for (int z = -1; z <= 1; z++) {
                PreviewTextures.Face top = (x + z) % 2 == 0 ? PreviewTextures.Face.GRASS : PreviewTextures.Face.STONE;
                cube(pose, x - 0.5f, -1.5f, z - 0.5f, top, PreviewTextures.Face.STONE, PreviewTextures.Face.STONE);
            }
        }
        cube(pose, -1.5f, -0.5f, -0.5f, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN);
        anchor(pose, 0.5f, -0.5f, -0.5f, 3);
        cube(pose, 1.5f, -0.5f, 0.5f, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE);
        pose.pushPose();
        pose.translate(-1f, -0.5f, 0f);
        crystal(pose, age);
        pose.popPose();
    }

    private void crystal(PoseStack pose, float age) {
        CrystalModel m = CrystalModel.current();
        if (m == null) {
            m = CrystalModel.preset("pebble");
        }
        pose.pushPose();
        pose.translate(0f, -0.15f, 0f);
        CrystalRenderer.draw(m, pose, (p, type, r) -> r.render(p.last(), bufferSource.getBuffer(type)), age, FULL_BRIGHT, new Quaternionf());
        pose.popPose();
    }

    private void anchor(PoseStack pose, float x, float y, float z, int charges) {
        cube(pose, x, y, z, PreviewTextures.Face.ANCHOR_TOP, PreviewTextures.Face.ANCHOR_SIDE, PreviewTextures.Face.ANCHOR_BOTTOM);
        if (!"pips".equals(CrystalConfig.s(Settings.ANCHOR_MODEL))) {
            return;
        }
        int accent = Settings.rgb(CrystalConfig.s(Settings.ACCENT_ANCHOR));
        if (accent == 0) {
            accent = 0xFFFF8A2A;
        }
        int dim = ARGB.color(255, ARGB.red(accent) / 6, ARGB.green(accent) / 6, ARGB.blue(accent) / 6);
        float[][] pips = {{-0.17f, -0.17f}, {0.17f, -0.17f}, {0.17f, 0.17f}, {-0.17f, 0.17f}};
        VertexConsumer vc = bufferSource.getBuffer(RenderTypes.entitySolid(AnchorPips.WHITE));
        PoseStack.Pose p = pose.last();
        for (int i = 0; i < 4; i++) {
            int c = i < charges ? accent : dim;
            float cx = x + 0.5f + pips[i][0], cz = z + 0.5f + pips[i][1], h = 0.085f, top = y + 1.003f;
            quadUp(vc, p, cx, top, cz, h, c);
        }
    }

    private void pearl(PoseStack pose, float age) {
        float t = (age % 40f) / 40f;
        // An arc from left to right, the trail behind it
        int n = 10;
        VertexConsumer trail = bufferSource.getBuffer(RenderTypes.lightning());
        PoseStack.Pose p = pose.last();
        for (int i = 0; i < n; i++) {
            float a = Math.max(0f, t - (n - i) * 0.025f), b = Math.max(0f, t - (n - i - 1) * 0.025f);
            float[] pa = arc(a), pb = arc(b);
            float fa = (float) i / n, fb = (float) (i + 1) / n;
            if (CrystalConfig.on(Settings.PEARL_TRAIL) && b > a) {
                int ca = ARGB.color((int) (150 * fa * fa), 0xFF2FD3B4), cb = ARGB.color((int) (150 * fb * fb), 0xFF2FD3B4);
                trail.addVertex(p, pa[0], pa[1] - 0.06f * fa, 0).setColor(ca);
                trail.addVertex(p, pb[0], pb[1] - 0.06f * fb, 0).setColor(cb);
                trail.addVertex(p, pb[0], pb[1] + 0.06f * fb, 0).setColor(cb);
                trail.addVertex(p, pa[0], pa[1] + 0.06f * fa, 0).setColor(ca);
            }
        }
        float[] at = arc(t);
        pose.pushPose();
        pose.translate(at[0], at[1], 0f);
        pose.scale(0.13f, 0.13f, 0.13f);
        VertexConsumer vc = bufferSource.getBuffer(RenderTypes.entitySolid(AnchorPips.WHITE));
        CrystalModel.Mesh sphere = CrystalModel.roundedCube(1f, 6);
        float[] d = sphere.data();
        for (int tri = 0; tri < sphere.triangles(); tri++) {
            for (int v = 0; v < 4; v++) {
                int o = (tri * 3 + Math.min(v, 2)) * 6;
                int c = ARGB.srgbLerp(0.25f + 0.35f * d[o + 1], 0xFF2FD3B4, 0xFFFFFFFF);
                vc.addVertex(pose.last(), d[o], d[o + 1], d[o + 2]).setColor(c).setUv(0.5f, 0.5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose.last(), d[o + 3], d[o + 4], d[o + 5]);
            }
        }
        pose.popPose();
    }

    private static float[] arc(float t) {
        float x = -1.4f + 2.8f * t;
        float y = -0.6f + 1.6f * t * (1 - t) * 2f;
        return new float[]{x, y};
    }

    // ------------------------------------------------------------------ cubes

    /** A unit cube with its minimum corner at (x, y, z). */
    private void cube(PoseStack pose, float x, float y, float z, PreviewTextures.Face top, PreviewTextures.Face side, PreviewTextures.Face bottom) {
        PoseStack.Pose p = pose.last();
        float x1 = x + 1, y1 = y + 1, z1 = z + 1;
        face(bufferSource.getBuffer(RenderTypes.entitySolid(top.id())), p, 0, 1, 0,
            new float[][]{{x, y1, z}, {x, y1, z1}, {x1, y1, z1}, {x1, y1, z}});
        face(bufferSource.getBuffer(RenderTypes.entitySolid(bottom.id())), p, 0, -1, 0,
            new float[][]{{x, y, z1}, {x, y, z}, {x1, y, z}, {x1, y, z1}});
        VertexConsumer s = bufferSource.getBuffer(RenderTypes.entitySolid(side.id()));
        face(s, p, 0, 0, -1, new float[][]{{x1, y1, z}, {x1, y, z}, {x, y, z}, {x, y1, z}});
        face(s, p, 0, 0, 1, new float[][]{{x, y1, z1}, {x, y, z1}, {x1, y, z1}, {x1, y1, z1}});
        face(s, p, -1, 0, 0, new float[][]{{x, y1, z}, {x, y, z}, {x, y, z1}, {x, y1, z1}});
        face(s, p, 1, 0, 0, new float[][]{{x1, y1, z1}, {x1, y, z1}, {x1, y, z}, {x1, y1, z}});
    }

    private static void face(VertexConsumer vc, PoseStack.Pose p, float nx, float ny, float nz, float[][] c) {
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            vc.addVertex(p, c[i][0], c[i][1], c[i][2]).setColor(0xFFFFFFFF).setUv(uv[i][0], uv[i][1])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, nx, ny, nz);
        }
    }

    private static void quadUp(VertexConsumer vc, PoseStack.Pose p, float cx, float y, float cz, float h, int c) {
        vc.addVertex(p, cx - h, y, cz - h).setColor(c).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0);
        vc.addVertex(p, cx - h, y, cz + h).setColor(c).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0);
        vc.addVertex(p, cx + h, y, cz + h).setColor(c).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0);
        vc.addVertex(p, cx + h, y, cz - h).setColor(c).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, 0, 1, 0);
    }
}
