package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * CC's respawn anchor (DESIGN §Visuals and models): the charge drawn on the
 * top face in the anchor accent colour with a soft glow; the top face under it
 * is drawn plain by the terrain shader. Delve worlds draw the live Delve
 * texture instead (D-17). D-73 adds the pip style (squares, dots, bars, ring,
 * number), the pip colour, pips on the four sides, a top that glows with the
 * charge and a pulse when full. The Crystal Options preview draws through
 * {@link #drawOne}, so it shows exactly what the world does.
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
    /** 3 x 5 digits 0 to 4, top row first, for the "number" style. */
    private static final String[] DIGITS = {
        "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001"};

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
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        float seconds = (System.nanoTime() % 60_000_000_000L) / 1e9f;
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
            pose.translate(pos.getX() + 0.5 - cam.x, pos.getY() + 1 - cam.y, pos.getZ() + 0.5 - cam.z);
            // The number reads the right way up from where you stand, turned in quarter turns
            double dx = cam.x - (pos.getX() + 0.5), dz = cam.z - (pos.getZ() + 0.5);
            drawOne(pose, sink, charges, light, seconds, (float) Math.toDegrees(Math.atan2(dx, dz)));
            pose.popPose();
        }
    }

    /** The anchor accent, or the pip colour when one is picked. */
    private static int colour() {
        String pick = CrystalConfig.s(Settings.PIP_COLOUR);
        int c = Settings.rgb("accent".equals(pick) ? CrystalConfig.s(Settings.ACCENT_ANCHOR) : pick);
        return c == 0 ? 0xFFFF8A2A : c;
    }

    /**
     * One anchor's pips, with the pose at the middle of its top face; {@code light} lights the unlit pips,
     * {@code seconds} drives the pulses.
     */
    public static void drawOne(PoseStack pose, dev.ranastudios.crystal.render.model.CrystalRenderer.Sink sink, int charges, int light, float seconds,
                               float viewerYaw) {
        int accent = colour();
        int dim = ARGB.color(255, ARGB.red(accent) / 6, ARGB.green(accent) / 6, ARGB.blue(accent) / 6);
        boolean full = charges >= 4;
        boolean fullPulse = full && CrystalConfig.on(Settings.ANCHOR_FULL_PULSE);
        float pulse = fullPulse ? 0.65f + 0.35f * (float) Math.sin(seconds * Math.PI * 2 * 1.5f)
            : 0.85f + 0.15f * (float) Math.sin(seconds / 4f * Math.PI * 2);
        int on = fullPulse ? ARGB.srgbLerp(0.35f * (pulse - 0.3f), accent, 0xFFFFFFFF) : accent;
        List<float[]> lit = new ArrayList<>();
        List<float[]> unlit = new ArrayList<>();
        List<float[]> glows = new ArrayList<>();
        shapes(CrystalConfig.s(Settings.PIP_STYLE), charges, lit, unlit, glows);

        pose.pushPose();
        pose.translate(0f, LIFT, 0f);
        if ("number".equals(CrystalConfig.s(Settings.PIP_STYLE))) {
            pose.mulPose(Axis.YP.rotationDegrees(Math.round(viewerYaw / 90f) * 90f));
        }
        sink.geometry(pose, RenderTypes.entitySolid(WHITE), (last, vc) -> {
            for (float[] q : unlit) {
                quad(vc, last, q, dim, light);
            }
            for (float[] q : lit) {
                quad(vc, last, q, on, FULL_BRIGHT);
            }
        });
        pose.popPose();

        if (CrystalConfig.on(Settings.PIP_SIDES)) {
            // A row of four small squares near the top of each side, lit like the top
            for (int side = 0; side < 4; side++) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(side * 90f));
                pose.translate(0f, -0.16f, -0.5f - LIFT);
                pose.mulPose(Axis.XP.rotationDegrees(-90f));
                sink.geometry(pose, RenderTypes.entitySolid(WHITE), (last, vc) -> {
                    for (int i = 0; i < 4; i++) {
                        // Lit from the left, seen from outside
                        float x = 0.27f - i * 0.18f;
                        quad(vc, last, rect(x - 0.05f, -0.05f, x + 0.05f, 0.05f), i < charges ? on : dim, i < charges ? FULL_BRIGHT : light);
                    }
                });
                pose.popPose();
            }
        }

        if (charges > 0) {
            pose.pushPose();
            pose.translate(0f, LIFT * 2, 0f);
            int c = ARGB.color((int) (110 * pulse), accent);
            boolean topGlow = CrystalConfig.on(Settings.ANCHOR_TOP_GLOW);
            int top = ARGB.color((int) (150 * Math.min(charges, 4) / 4f * pulse), accent);
            sink.geometry(pose, RenderTypes.eyes(GLOW), (last, glow) -> {
                if (topGlow) {
                    glowQuad(glow, last, rect(-0.75f, -0.75f, 0.75f, 0.75f), top);
                }
                for (float[] g : glows) {
                    float r = g[2];
                    glowQuad(glow, last, rect(g[0] - r, g[1] - r, g[0] + r, g[1] + r), c);
                }
            });
            pose.popPose();
        }
    }

    /** The style's flat pieces on the top face, as quads (x0 z0 x1 z1 x2 z2 x3 z3); glows as (x, z, radius). */
    private static void shapes(String style, int charges, List<float[]> lit, List<float[]> unlit, List<float[]> glows) {
        switch (style) {
            case "dots" -> {
                for (int i = 0; i < PIPS.length; i++) {
                    (i < charges ? lit : unlit).addAll(disc(PIPS[i][0], PIPS[i][1], HALF * 1.05f));
                    if (i < charges) {
                        glows.add(new float[]{PIPS[i][0], PIPS[i][1], HALF * 2.6f});
                    }
                }
            }
            case "bars" -> {
                // One bar along each edge, lighting up clockwise
                float in = 0.36f, len = 0.24f, w = 0.045f;
                float[][] bars = {{-len, -in - w, len, -in + w}, {in - w, -len, in + w, len}, {-len, in - w, len, in + w}, {-in - w, -len, -in + w, len}};
                for (int i = 0; i < 4; i++) {
                    float[] b = bars[i];
                    (i < charges ? lit : unlit).add(rect(b[0], b[1], b[2], b[3]));
                    if (i < charges) {
                        glows.add(new float[]{(b[0] + b[2]) / 2, (b[1] + b[3]) / 2, 0.2f});
                    }
                }
            }
            case "ring" -> {
                // Four quarter arcs with gaps, the lit ones from the top
                for (int i = 0; i < 4; i++) {
                    double a0 = Math.toRadians(-90 + i * 90 + 8), a1 = Math.toRadians(-90 + (i + 1) * 90 - 8);
                    (i < charges ? lit : unlit).addAll(arc(0.2f, 0.3f, a0, a1));
                    if (i < charges) {
                        double mid = (a0 + a1) / 2;
                        glows.add(new float[]{(float) Math.cos(mid) * 0.25f, (float) Math.sin(mid) * 0.25f, 0.2f});
                    }
                }
            }
            case "number" -> {
                String d = DIGITS[Math.clamp(charges, 0, 4)];
                float px = 0.09f;
                for (int row = 0; row < 5; row++) {
                    for (int col = 0; col < 3; col++) {
                        if (d.charAt(row * 3 + col) == '1') {
                            float x = (col - 1) * px, z = (row - 2) * px;
                            (charges > 0 ? lit : unlit).add(rect(x - px / 2, z - px / 2, x + px / 2, z + px / 2));
                        }
                    }
                }
                if (charges > 0) {
                    glows.add(new float[]{0f, 0f, 0.34f});
                }
            }
            default -> {
                for (int i = 0; i < PIPS.length; i++) {
                    (i < charges ? lit : unlit).add(rect(PIPS[i][0] - HALF, PIPS[i][1] - HALF, PIPS[i][0] + HALF, PIPS[i][1] + HALF));
                    if (i < charges) {
                        glows.add(new float[]{PIPS[i][0], PIPS[i][1], HALF * 2.6f});
                    }
                }
            }
        }
    }

    private static float[] rect(float x0, float z0, float x1, float z1) {
        return new float[]{x0, z0, x0, z1, x1, z1, x1, z0};
    }

    private static List<float[]> disc(float cx, float cz, float r) {
        List<float[]> out = new ArrayList<>();
        int n = 12;
        for (int i = 0; i < n; i++) {
            double a0 = i * Math.PI * 2 / n, a1 = (i + 1) * Math.PI * 2 / n;
            float x0 = cx + (float) Math.cos(a0) * r, z0 = cz + (float) Math.sin(a0) * r;
            float x1 = cx + (float) Math.cos(a1) * r, z1 = cz + (float) Math.sin(a1) * r;
            out.add(new float[]{cx, cz, x0, z0, x1, z1, x1, z1});
        }
        return out;
    }

    private static List<float[]> arc(float r0, float r1, double a0, double a1) {
        List<float[]> out = new ArrayList<>();
        int n = 8;
        for (int i = 0; i < n; i++) {
            double b0 = a0 + (a1 - a0) * i / n, b1 = a0 + (a1 - a0) * (i + 1) / n;
            float c0 = (float) Math.cos(b0), s0 = (float) Math.sin(b0), c1 = (float) Math.cos(b1), s1 = (float) Math.sin(b1);
            out.add(new float[]{c0 * r0, s0 * r0, c0 * r1, s0 * r1, c1 * r1, s1 * r1, c1 * r0, s1 * r0});
        }
        return out;
    }

    /** A glow square facing up only (glows add up, so it is never drawn twice). */
    private static void glowQuad(VertexConsumer vc, PoseStack.Pose pose, float[] q, int colour) {
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            vc.addVertex(pose, q[i * 2], 0, q[i * 2 + 1]).setColor(colour).setUv(uv[i][0], uv[i][1])
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0, 1, 0);
        }
    }

    /** A flat quad in the pose's xz plane (normal up), drawn from both sides so its corner order never matters. */
    private static void quad(VertexConsumer vc, PoseStack.Pose pose, float[] q, int colour, int light) {
        float[][] uv = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < 4; k++) {
                int i = pass == 0 ? k : 3 - k;
                vc.addVertex(pose, q[i * 2], 0, q[i * 2 + 1]).setColor(colour).setUv(uv[i][0], uv[i][1])
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
            }
        }
    }
}
