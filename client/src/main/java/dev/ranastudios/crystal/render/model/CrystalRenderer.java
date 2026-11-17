package dev.ranastudios.crystal.render.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.render.AnchorPips;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.joml.Quaternionf;

/**
 * Draws a {@link CrystalModel} (DESIGN §Procedural models): nested shells
 * counter-rotating around a glowing core, with an optional ring. Used by the
 * end crystal renderer in the world and by the Crystal Options preview, so
 * both always show the same thing.
 */
public final class CrystalRenderer {
    /** Where geometry goes: the world's submit collector or the preview's buffers. */
    public interface Sink {
        void geometry(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer r);
    }

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final float HALF = 0.42f;
    private static final float[] SHELL_SCALE = {1f, 0.66f, 0.44f};
    private static final int RING_SEGMENTS = 64;

    private static CrystalModel meshFor;
    private static CrystalModel.Mesh outerMesh;
    private static CrystalModel.Mesh innerMesh;
    private static final CrystalModel.Mesh CORE = CrystalModel.roundedCube(1f, 6);
    private static CrystalModel.Edges edges;

    private CrystalRenderer() {}

    private static void build(CrystalModel m) {
        if (m.equals(meshFor)) {
            return;
        }
        meshFor = m;
        if ("octahedron".equals(m.shape())) {
            outerMesh = CrystalModel.octahedron();
            innerMesh = outerMesh;
            edges = CrystalModel.octahedronEdges();
        } else {
            outerMesh = CrystalModel.roundedCube(m.radius(), m.radius() > 0.01f ? 8 : 1);
            innerMesh = CrystalModel.roundedCube(m.radius(), m.radius() > 0.01f ? 6 : 1);
            edges = CrystalModel.cubeEdges();
        }
    }

    /** ARGB of the model's main colour. */
    public static int colour(String name) {
        if ("accent".equals(name)) {
            int a = Settings.rgb(CrystalConfig.s(Settings.ACCENT_CRYSTAL));
            return a == 0 ? 0xFF9B5CFF : a;
        }
        int c = Settings.rgb(name);
        return c == 0 ? 0xFF9B5CFF : c;
    }

    /**
     * Draws the crystal with its centre at the pose origin's (0, 0, 0) plus the
     * bob; {@code age} is in ticks (partial ticks included).
     */
    public static void draw(CrystalModel m, PoseStack pose, Sink sink, float age, int light, Quaternionf facing) {
        build(m);
        int top = colour(m.colour());
        int bottom = "none".equals(m.colour2()) ? top : colour(m.colour2());
        float h = HALF * m.size();

        // Vanilla's bob curve, scaled by the bob setting
        float s = (float) Math.sin(age * 0.2f) / 2f + 0.5f;
        float bob = (s * s + s) * 0.35f * m.bob();
        float spinDeg = age * 3f * m.spin();
        float pulse = m.pulse() <= 0 ? 1f : 0.82f + 0.18f * (float) Math.sin(age * 0.05f * (1f + 6f * m.pulse()) * Math.PI);

        pose.pushPose();
        pose.translate(0f, 1.05f + m.height() + bob, 0f);

        // Core: always emissive, grows with glow
        float coreSize = h * (0.26f + 0.1f * m.glow()) * (0.94f + 0.06f * pulse);
        int coreColour = ARGB.srgbLerp(0.35f + 0.4f * m.glow(), top, 0xFFFFFFFF);
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-spinDeg * 1.6f));
        pose.scale(coreSize, coreSize, coreSize);
        sink.geometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, CORE, coreColour, coreColour, FULL_BRIGHT, 255));
        pose.popPose();

        // Shells, innermost first so the outer glass blends over them
        int layers = Math.clamp(m.layers(), 1, 3);
        for (int k = layers - 1; k >= 0; k--) {
            float scale = h * SHELL_SCALE[k] * (k == 0 ? 1f : 0.98f);
            boolean outer = k == 0;
            CrystalModel.Mesh mesh = outer ? outerMesh : innerMesh;
            pose.pushPose();
            rotate(pose, m.axis(), (k % 2 == 0 ? 1 : -1) * spinDeg * (1f + 0.35f * k), age);
            pose.scale(scale, scale, scale);
            int shellLight = Math.max(light & 0xFFFF, (int) (m.glow() * 15) << 4) | (light & 0xFFFF0000);
            switch (m.shell()) {
                case "solid" -> {
                    if (outer || layers == 1) {
                        sink.geometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, top, bottom, shellLight, 255));
                    }
                }
                case "edges" -> {
                    int fill = outer ? 40 : 60;
                    sink.geometry(pose, RenderTypes.entityTranslucent(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, top, bottom, shellLight, fill));
                    float thick = 0.045f / Math.max(0.2f, scale / h);
                    sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> edges(vc, p, edges, top, bottom, thick, (int) (200 * pulse)));
                }
                default -> {
                    int alpha = outer ? 105 : 140;
                    sink.geometry(pose, RenderTypes.entityTranslucent(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, top, bottom, shellLight, alpha));
                }
            }
            pose.popPose();
        }

        if (m.ring()) {
            pose.pushPose();
            pose.mulPose(Axis.XP.rotationDegrees(14f));
            pose.mulPose(Axis.YP.rotationDegrees(-spinDeg * 0.5f));
            float r0 = h * 1.45f, r1 = h * 1.62f;
            int c = ARGB.color((int) (190 * pulse), top);
            sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> ring(vc, p, r0, r1, c));
            pose.popPose();
        }

        // Soft glow around the crystal
        if (m.glow() > 0.01f) {
            float g = h * (1.4f + 1.6f * m.glow()) * pulse;
            int c = ARGB.color((int) (90 * m.glow() * pulse), top);
            sink.geometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (p, vc) -> billboard(vc, p, g, c, facing));
        }
        pose.popPose();
    }

    private static void rotate(PoseStack pose, String axis, float deg, float age) {
        switch (axis) {
            case "tilted" -> {
                pose.mulPose(Axis.ZP.rotationDegrees(30f));
                pose.mulPose(Axis.YP.rotationDegrees(deg));
            }
            case "tumble" -> {
                pose.mulPose(Axis.YP.rotationDegrees(deg));
                pose.mulPose(Axis.XP.rotationDegrees(deg * 0.62f));
                pose.mulPose(Axis.ZP.rotationDegrees(deg * 0.31f));
            }
            default -> pose.mulPose(Axis.YP.rotationDegrees(deg));
        }
        // Stand the cube on a corner, like vanilla's crystal
        pose.mulPose(new Quaternionf().rotationXYZ(0.6155f, 0f, 0.7854f));
    }

    private static void mesh(VertexConsumer vc, PoseStack.Pose p, CrystalModel.Mesh mesh, int top, int bottom, int light, int alpha) {
        float[] d = mesh.data();
        for (int t = 0; t < mesh.triangles(); t++) {
            // Triangles are drawn as quads with the last vertex repeated (entity types are quads)
            for (int v = 0; v < 4; v++) {
                int o = (t * 3 + Math.min(v, 2)) * 6;
                int c = ARGB.color(alpha, ARGB.srgbLerp((1f - d[o + 1]) * 0.5f, top, bottom));
                vc.addVertex(p, d[o], d[o + 1], d[o + 2]).setColor(c).setUv(0.5f, 0.5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, d[o + 3], d[o + 4], d[o + 5]);
            }
        }
    }

    /** Each edge as a thin glowing bar: two crossed quads, readable from any side. */
    private static void edges(VertexConsumer vc, PoseStack.Pose p, CrystalModel.Edges e, int top, int bottom, float thick, int alpha) {
        float[] d = e.data();
        for (int s = 0; s < e.segments(); s++) {
            int o = s * 6;
            float ax = d[o], ay = d[o + 1], az = d[o + 2], bx = d[o + 3], by = d[o + 4], bz = d[o + 5];
            float dx = bx - ax, dy = by - ay, dz = bz - az;
            // Two directions perpendicular to the edge
            float[] u = Math.abs(dy) < 0.9f ? cross(dx, dy, dz, 0, 1, 0) : cross(dx, dy, dz, 1, 0, 0);
            float[] w = cross(dx, dy, dz, u[0], u[1], u[2]);
            int ca = ARGB.color(alpha, ARGB.srgbLerp((1f - ay) * 0.5f, top, bottom));
            int cb = ARGB.color(alpha, ARGB.srgbLerp((1f - by) * 0.5f, top, bottom));
            for (float[] n : new float[][]{u, w}) {
                float nx = n[0] * thick, ny = n[1] * thick, nz = n[2] * thick;
                vc.addVertex(p, ax - nx, ay - ny, az - nz).setColor(ca);
                vc.addVertex(p, bx - nx, by - ny, bz - nz).setColor(cb);
                vc.addVertex(p, bx + nx, by + ny, bz + nz).setColor(cb);
                vc.addVertex(p, ax + nx, ay + ny, az + nz).setColor(ca);
            }
        }
    }

    private static float[] cross(float ax, float ay, float az, float bx, float by, float bz) {
        float x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        return new float[]{x / len, y / len, z / len};
    }

    private static void ring(VertexConsumer vc, PoseStack.Pose p, float r0, float r1, int c) {
        int faint = ARGB.color(0, c);
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = i * Math.PI * 2 / RING_SEGMENTS, a1 = (i + 1) * Math.PI * 2 / RING_SEGMENTS;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float mid = (r0 + r1) * 0.5f;
            // Bright centre line fading to both edges: two quads
            vc.addVertex(p, c0 * r0, 0, s0 * r0).setColor(faint);
            vc.addVertex(p, c1 * r0, 0, s1 * r0).setColor(faint);
            vc.addVertex(p, c1 * mid, 0, s1 * mid).setColor(c);
            vc.addVertex(p, c0 * mid, 0, s0 * mid).setColor(c);
            vc.addVertex(p, c0 * mid, 0, s0 * mid).setColor(c);
            vc.addVertex(p, c1 * mid, 0, s1 * mid).setColor(c);
            vc.addVertex(p, c1 * r1, 0, s1 * r1).setColor(faint);
            vc.addVertex(p, c0 * r1, 0, s0 * r1).setColor(faint);
        }
    }

    /** A square facing the camera: the pose's own rotation is replaced by the camera's. */
    private static void billboard(VertexConsumer vc, PoseStack.Pose p, float half, int c, Quaternionf facing) {
        org.joml.Vector3f t = p.pose().getTranslation(new org.joml.Vector3f());
        half *= p.pose().getScale(new org.joml.Vector3f()).x;
        PoseStack flat = new PoseStack();
        flat.last().pose().translation(t).rotate(facing);
        PoseStack.Pose f = flat.last();
        vc.addVertex(f, -half, -half, 0).setColor(c).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, -half, 0).setColor(c).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, half, 0).setColor(c).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, -half, half, 0).setColor(c).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
    }
}
