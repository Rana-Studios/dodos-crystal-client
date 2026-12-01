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
 * counter-rotating around a glowing core, with an optional ring, plus the
 * extras chosen in Crystal Options (D-73: sparkles, halo, base glow, orbs,
 * beam). Used by the end crystal renderer in the world and by the Crystal
 * Options preview, so both always show the same thing.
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
    /** Extras are capped per crystal, whatever the settings say. */
    private static final int MAX_SPARKLES = 12;
    private static final int MAX_ORBS = 3;
    private static final int MAX_RINGS = 3;

    private static CrystalModel meshFor;
    private static CrystalModel.Mesh outerMesh;
    private static CrystalModel.Mesh innerMesh;
    private static final CrystalModel.Mesh SPHERE = CrystalModel.roundedCube(1f, 6);
    private static final CrystalModel.Mesh CUBE = CrystalModel.roundedCube(0f, 1);
    private static final CrystalModel.Mesh OCTAHEDRON = CrystalModel.octahedron();
    private static CrystalModel.Edges edges;
    private static float torusFor = -1f;
    private static CrystalModel.Mesh torus;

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
        draw(m, pose, sink, age, light, facing, 0f);
    }

    /** {@code lowered}: how far the caller moved the crystal below its block's top (the preview, to fit it in). */
    public static void draw(CrystalModel m, PoseStack pose, Sink sink, float age, int light, Quaternionf facing, float lowered) {
        build(m);
        int top = colour(m.colour());
        int bottom = "none".equals(m.colour2()) ? top : colour(m.colour2());
        float h = HALF * m.size();

        // Vanilla's bob curve, scaled by the bob setting
        float s = (float) Math.sin(age * 0.2f) / 2f + 0.5f;
        float bob = (s * s + s) * 0.35f * m.bob();
        float spinDeg = age * 3f * m.spin();
        float amount = 0.6f * m.pulseAmount();
        float pulse = m.pulse() <= 0 || amount <= 0 ? 1f
            : 1f - amount + amount * (float) Math.sin(age * 0.05f * (1f + 6f * m.pulse()) * Math.PI);

        // On the block, under the bob: the base glow (D-73)
        if (CrystalConfig.on(Settings.BASE_GLOW)) {
            pose.pushPose();
            pose.translate(0f, 0.02f + lowered, 0f);
            int c = ARGB.color((int) (170 * pulse), top);
            sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> ring(vc, p, 0.28f, 0.5f, c));
            pose.popPose();
        }

        pose.pushPose();
        pose.translate(0f, 1.05f + m.height() + bob, 0f);

        // Core: always emissive; brightness whitens it and makes it a little bigger
        CrystalModel.Mesh coreMesh = switch (m.coreShape()) {
            case "cube" -> CUBE;
            case "octahedron" -> OCTAHEDRON;
            case "none" -> null;
            default -> SPHERE;
        };
        if (coreMesh != null) {
            float coreSize = h * (0.26f + 0.1f * m.coreBrightness()) * m.coreSize() * (1f - amount / 3f + amount / 3f * pulse);
            int base = "crystal".equals(m.coreColour()) ? top : colour(m.coreColour());
            float b = m.coreBrightness();
            // From 30% up it whitens (the presets' range, unchanged); below, it dims towards black
            int bright = ARGB.srgbLerp(0.35f + 0.4f * b, base, 0xFFFFFFFF);
            int coreColour = b >= 0.3f ? bright : ARGB.srgbLerp((0.3f - b) / 0.3f * 0.7f, bright, 0xFF000000);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-age * 3f * m.coreSpin()));
            if (coreMesh != SPHERE) {
                pose.mulPose(new Quaternionf().rotationXYZ(0.6155f, 0f, 0.7854f));
            }
            pose.scale(coreSize, coreSize, coreSize);
            sink.geometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, coreMesh, coreColour, coreColour, FULL_BRIGHT, 255));
            pose.popPose();
        }

        // Shells, innermost first so the outer glass blends over them
        int layers = Math.clamp(m.layers(), 1, 3);
        float opacity = Math.clamp(m.opacity(), 0.1f, 1f);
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
                    int fill = alpha(opacity * (outer ? 1f : 1.5f));
                    sink.geometry(pose, RenderTypes.entityTranslucent(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, top, bottom, shellLight, fill));
                    float thick = 0.045f / Math.max(0.2f, scale / h);
                    sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> edges(vc, p, edges, top, bottom, thick, (int) (200 * pulse)));
                }
                default -> {
                    int alpha = alpha(opacity * (outer ? 1f : 1.33f));
                    sink.geometry(pose, RenderTypes.entityTranslucent(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, top, bottom, shellLight, alpha));
                }
            }
            pose.popPose();
        }

        if (m.ring()) {
            rings(pose, sink, h, top, age);
        }
        extras(pose, sink, h, top, age, pulse, facing);

        // Soft glow around the crystal
        if (m.glow() > 0.01f) {
            float g = h * (1.4f + 1.6f * m.glow()) * pulse;
            int c = ARGB.color((int) (90 * m.glow() * pulse), top);
            sink.geometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (p, vc) -> billboard(vc, p, g, c, facing));
        }
        pose.popPose();
    }

    private static int alpha(float a) {
        return Math.clamp(Math.round(a * 255f), 0, 255);
    }

    /** The ring (D-73): a solid 3D tube, up to three at different angles, each spinning in its own plane. */
    private static void rings(PoseStack pose, Sink sink, float h, int top, float age) {
        int count = Math.clamp(CrystalConfig.i(Settings.RING_COUNT), 1, MAX_RINGS);
        float radius = h * 1.55f * CrystalConfig.i(Settings.RING_SIZE) / 100f;
        float tube = 0.045f * CrystalConfig.i(Settings.RING_THICKNESS) / 100f / radius;
        if (tube != torusFor) {
            torusFor = tube;
            torus = CrystalModel.torus(tube, 48, 10);
        }
        CrystalModel.Mesh mesh = torus;
        String name = CrystalConfig.s(Settings.RING_COLOUR);
        int c = "crystal".equals(name) ? top : colour(name);
        int lit = ARGB.srgbLerp(0.15f, c, 0xFFFFFFFF);
        int shade = ARGB.srgbLerp(0.35f, c, 0xFF000000);
        float tilt = CrystalConfig.i(Settings.RING_TILT);
        float spin = age * 1.5f * CrystalConfig.i(Settings.RING_SPIN) / 100f;
        for (int i = 0; i < count; i++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(i * 180f / count));
            pose.mulPose(Axis.XP.rotationDegrees(tilt + (count > 1 ? i * 25f : 0f)));
            pose.mulPose(Axis.YP.rotationDegrees((i % 2 == 0 ? -1 : 1) * spin));
            pose.scale(radius, radius, radius);
            sink.geometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, mesh, lit, shade, FULL_BRIGHT, 255));
            pose.popPose();
        }
    }

    /** Sparkles, halo, orbs and beam (D-73), around the crystal's centre (the pose origin). */
    private static void extras(PoseStack pose, Sink sink, float h, int top, float age, float pulse, Quaternionf facing) {
        if (CrystalConfig.on(Settings.HALO)) {
            int c = ARGB.color((int) (150 * pulse), top);
            float r0 = h * 2.0f, r1 = h * 2.35f;
            sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> billboardRing(vc, p, r0, r1, c, facing));
        }
        int orbs = Math.clamp(CrystalConfig.i(Settings.ORBS), 0, MAX_ORBS);
        for (int i = 0; i < orbs; i++) {
            double a = age * 0.09 + i * Math.PI * 2 / orbs;
            float r = h * 1.9f;
            float x = (float) Math.cos(a) * r, z = (float) Math.sin(a) * r, y = (float) Math.sin(a * 2 + i) * h * 0.35f;
            int c = ARGB.srgbLerp(0.45f, top, 0xFFFFFFFF);
            pose.pushPose();
            pose.translate(x, y, z);
            pose.pushPose();
            pose.scale(h * 0.13f, h * 0.13f, h * 0.13f);
            sink.geometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> mesh(vc, p, SPHERE, c, c, FULL_BRIGHT, 255));
            pose.popPose();
            int g = ARGB.color(110, top);
            sink.geometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (p, vc) -> billboard(vc, p, h * 0.45f, g, facing));
            pose.popPose();
        }
        if (CrystalConfig.on(Settings.SPARKLES)) {
            int n = Math.clamp(CrystalConfig.i(Settings.SPARKLE_COUNT), 0, MAX_SPARKLES);
            for (int i = 0; i < n; i++) {
                // Each sparkle has a fixed direction and its own twinkle; it drifts up a little while lit
                double phi = i * 2.399963, cosT = 1 - 2 * ((i + 0.5) / n);
                double sinT = Math.sqrt(1 - cosT * cosT);
                float cycle = (age * 0.03f + i * 0.37f) % 1f;
                float lit = (float) Math.sin(cycle * Math.PI);
                float r = h * (1.35f + 0.6f * ((i * 7) % 5) / 4f);
                float x = (float) (Math.cos(phi + age * 0.01) * sinT) * r, z = (float) (Math.sin(phi + age * 0.01) * sinT) * r;
                float y = (float) cosT * r + cycle * h * 0.4f;
                int c = ARGB.color((int) (230 * lit), ARGB.srgbLerp(0.6f, top, 0xFFFFFFFF));
                pose.pushPose();
                pose.translate(x, y, z);
                float size = h * 0.12f * (0.5f + 0.5f * lit);
                sink.geometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (p, vc) -> billboard(vc, p, size, c, facing));
                pose.popPose();
            }
        }
        if (CrystalConfig.on(Settings.BEAM)) {
            float height = Math.clamp(CrystalConfig.i(Settings.BEAM_HEIGHT), 2, 16);
            float w = h * 0.12f;
            int c0 = ARGB.color((int) (140 * pulse), top);
            int c1 = ARGB.color(0, top);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(age * 2f));
            sink.geometry(pose, RenderTypes.lightning(), (p, vc) -> {
                for (int k = 0; k < 2; k++) {
                    float dx = k == 0 ? w : 0, dz = k == 0 ? 0 : w;
                    vc.addVertex(p, -dx, 0, -dz).setColor(c0);
                    vc.addVertex(p, dx, 0, dz).setColor(c0);
                    vc.addVertex(p, dx, height, dz).setColor(c1);
                    vc.addVertex(p, -dx, height, -dz).setColor(c1);
                }
            });
            pose.popPose();
        }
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
                int c = ARGB.color(alpha, ARGB.srgbLerp(Math.clamp((1f - d[o + 1]) * 0.5f, 0f, 1f), top, bottom));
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

    /** A flat ring in the xz plane, bright along its middle and fading to both edges. */
    private static void ring(VertexConsumer vc, PoseStack.Pose p, float r0, float r1, int c) {
        int faint = ARGB.color(0, c);
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = i * Math.PI * 2 / RING_SEGMENTS, a1 = (i + 1) * Math.PI * 2 / RING_SEGMENTS;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            float mid = (r0 + r1) * 0.5f;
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

    /** The same ring, facing the camera. */
    private static void billboardRing(VertexConsumer vc, PoseStack.Pose p, float r0, float r1, int c, Quaternionf facing) {
        PoseStack.Pose f = facingPose(p, facing);
        float k = p.pose().getScale(new org.joml.Vector3f()).x;
        PoseStack flat = new PoseStack();
        flat.last().pose().set(f.pose()).rotate(Axis.XP.rotationDegrees(90f)).scale(k);
        ring(vc, flat.last(), r0, r1, c);
    }

    /** A square facing the camera: the pose's own rotation is replaced by the camera's. */
    private static void billboard(VertexConsumer vc, PoseStack.Pose p, float half, int c, Quaternionf facing) {
        half *= p.pose().getScale(new org.joml.Vector3f()).x;
        PoseStack.Pose f = facingPose(p, facing);
        vc.addVertex(f, -half, -half, 0).setColor(c).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, -half, 0).setColor(c).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, half, 0).setColor(c).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
        vc.addVertex(f, -half, half, 0).setColor(c).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(f, 0, 0, 1);
    }

    private static PoseStack.Pose facingPose(PoseStack.Pose p, Quaternionf facing) {
        org.joml.Vector3f t = p.pose().getTranslation(new org.joml.Vector3f());
        PoseStack flat = new PoseStack();
        flat.last().pose().translation(t).rotate(facing);
        return flat.last();
    }
}
