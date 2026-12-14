package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.drills.CrosshairTargets;
import dev.ranastudios.crystal.render.model.CrystalRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Crosshair Placement's targets (D-77): glowing rings with a dot in the middle,
 * in the Highlight colour, on the wall's face. A thin inner arc runs down as the
 * target's 1.5 s go by. Rings grow in when they appear, burst outward on a hit and
 * collapse on a timeout; a miss leaves a small grey ring where the click landed.
 * Drawn in the keep step, so they keep their colour with desaturation on, and in
 * two batches a frame (every ring, then every glow), however many targets are up.
 * The hit and miss sounds play here too, the moment the client hears of them.
 */
public final class CrosshairRenderer {
    private static final int FULL_BRIGHT = 0xF000F0;
    /** Rings sit this far in front of the wall's face, so they never flicker into it. */
    private static final float LIFT = 0.004f;
    private static final int SEGMENTS = 48;
    private static final float[] COS = new float[SEGMENTS + 1];
    private static final float[] SIN = new float[SEGMENTS + 1];
    private static final float LIFE_MS = CrosshairTargets.LIFE_TICKS * 50f;
    private static final float APPEAR_MS = 120f;
    private static final float HIT_MS = 260f;
    private static final float TIMEOUT_MS = 170f;
    private static final float MISS_MS = 240f;
    private static final int MAX_FX = 32;
    private static final int MISS_GREY = 0xFFB4B4BC;

    static {
        for (int i = 0; i <= SEGMENTS; i++) {
            double a = Math.PI / 2 - i * Math.PI * 2 / SEGMENTS;
            COS[i] = (float) Math.cos(a);
            SIN[i] = (float) Math.sin(a);
        }
    }

    private record Fx(CrosshairTargets.Kind kind, double x, double y, double z, float radius, long start) {}

    private static final List<Fx> FX = new ArrayList<>();

    private CrosshairRenderer() {}

    public static void init() {
        dev.ranastudios.crystal.render.grade.Grade.addKeepDrawer(CrosshairRenderer::draw);
    }

    private static int colour() {
        int c = Settings.rgb(CrystalConfig.s(Settings.REFILL_COLOUR));
        return c == 0 ? 0xFFE5484D : c;
    }

    private static void events(long now) {
        Minecraft mc = Minecraft.getInstance();
        CrosshairTargets.Event e;
        while ((e = CrosshairTargets.poll()) != null) {
            switch (e.kind()) {
                // The note block's highest note (F♯, harp) on a hit; a low bass-drum thud on a miss
                case HIT -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HARP.value(), 2.0f, 0.7f));
                case MISS -> mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASEDRUM.value(), 0.6f, 0.6f));
                default -> {}
            }
            if (Double.isNaN(e.x())) {
                // A click at nothing (the sky): heard, nothing to show on the wall
                continue;
            }
            if (FX.size() >= MAX_FX) {
                FX.removeFirst();
            }
            FX.add(new Fx(e.kind(), e.x(), e.y(), e.z(), e.radius(), now));
        }
        FX.removeIf(f -> (now - f.start()) / 1e6f > life(f.kind()));
    }

    private static float life(CrosshairTargets.Kind k) {
        return switch (k) {
            case HIT -> HIT_MS;
            case TIMEOUT -> TIMEOUT_MS;
            case MISS -> MISS_MS;
        };
    }

    private static void draw(PoseStack pose, CrystalRenderer.Sink sink) {
        CrosshairTargets.Snapshot snap = CrosshairTargets.snapshot();
        long now = System.nanoTime();
        events(now);
        if ((snap == null || snap.targets().isEmpty()) && FX.isEmpty()) {
            return;
        }
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        int accent = colour();
        int light = ARGB.srgbLerp(0.55f, accent, 0xFFFFFFFF);
        List<CrosshairTargets.Target> targets = snap == null ? List.of() : snap.targets();
        // Age from the server's ticks, smoothed between them; it never runs on while the game is paused
        float since = snap == null ? 0f : Math.min(50f, (now - snap.nanos()) / 1e6f);
        List<Fx> fx = List.copyOf(FX);

        sink.geometry(pose, RenderTypes.entityTranslucentEmissive(AnchorPips.WHITE), (last, vc) -> {
            for (CrosshairTargets.Target t : targets) {
                float age = Math.min(LIFE_MS, (snap.tick() - t.born()) * 50f + since);
                float in = ease(Math.min(1f, age / APPEAR_MS));
                float left = 1f - age / LIFE_MS;
                // The last fifth: a touch dimmer, so a target about to go reads as such
                float alpha = in * (left < 0.2f ? 0.7f + 0.3f * left / 0.2f : 1f);
                float r = t.radius() * (0.6f + 0.4f * in);
                Plane p = new Plane(t.x() - cam.x, t.y() - cam.y, t.z() - LIFT - cam.z);
                float band = Math.min(0.45f * r, Math.max(0.2f * r, 0.028f));
                // The hit area, faintly filled
                disc(vc, last, p, r - band * 0.5f, ARGB.color((int) (34 * alpha), accent));
                ring(vc, last, p, r - band, r, 1f, ARGB.color((int) (255 * alpha), accent));
                // Time left: a thin arc inside the ring, running down clockwise from the top
                float inner = r - band * 1.9f;
                if (inner > band) {
                    ring(vc, last, p, inner - band * 0.45f, inner, left, ARGB.color((int) (170 * alpha), light));
                }
                disc(vc, last, p, Math.max(0.12f * r, 0.022f), ARGB.color((int) (255 * alpha), light));
            }
            for (Fx f : fx) {
                float k = Math.min(1f, (now - f.start()) / 1e6f / life(f.kind()));
                Plane p = new Plane(f.x() - cam.x, f.y() - cam.y, f.z() - LIFT * 2 - cam.z);
                switch (f.kind()) {
                    case HIT -> {
                        float r = f.radius() * (1f + 1.1f * ease(k));
                        float band = Math.max(0.025f, f.radius() * 0.22f * (1f - k));
                        int c = ARGB.srgbLerp(k, 0xFFFFFFFF, accent);
                        ring(vc, last, p, r - band, r, 1f, ARGB.color((int) (255 * (1f - k)), c));
                    }
                    case TIMEOUT -> {
                        float r = f.radius() * (1f - 0.7f * ease(k));
                        float band = Math.max(0.2f * r, 0.02f);
                        ring(vc, last, p, r - band, r, 1f, ARGB.color((int) (200 * (1f - k)), accent));
                    }
                    case MISS -> {
                        float r = 0.05f + 0.1f * ease(k);
                        ring(vc, last, p, r - 0.018f, r, 1f, ARGB.color((int) (210 * (1f - k)), MISS_GREY));
                    }
                }
            }
        });

        sink.geometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (last, vc) -> {
            for (CrosshairTargets.Target t : targets) {
                float age = Math.min(LIFE_MS, (snap.tick() - t.born()) * 50f + since);
                float in = ease(Math.min(1f, age / APPEAR_MS));
                Plane p = new Plane(t.x() - cam.x, t.y() - cam.y, t.z() - LIFT - cam.z);
                glow(vc, last, p, t.radius() * 1.45f, dim(accent, 0.38f * in));
            }
            for (Fx f : fx) {
                if (f.kind() == CrosshairTargets.Kind.HIT) {
                    float k = Math.min(1f, (now - f.start()) / 1e6f / HIT_MS);
                    Plane p = new Plane(f.x() - cam.x, f.y() - cam.y, f.z() - LIFT * 2 - cam.z);
                    glow(vc, last, p, f.radius() * (1.6f + 1.2f * k), dim(ARGB.srgbLerp(0.4f, accent, 0xFFFFFFFF), 0.85f * (1f - k)));
                }
            }
        });
    }

    /** Where a ring's centre is, relative to the camera; the wall's face is an x-y plane. */
    private record Plane(double x, double y, double z) {}

    private static float ease(float t) {
        float u = 1f - t;
        return 1f - u * u * u;
    }

    /** Glows add up, so they are dimmed by scaling the colour itself. */
    private static int dim(int c, float k) {
        k = Math.clamp(k, 0f, 1f);
        return ARGB.color(255, (int) (ARGB.red(c) * k), (int) (ARGB.green(c) * k), (int) (ARGB.blue(c) * k));
    }

    /** A band from r0 to r1, the first {@code share} of the way round clockwise from the top. */
    private static void ring(VertexConsumer vc, PoseStack.Pose last, Plane p, float r0, float r1, float share, int colour) {
        if (r1 <= 0f || share <= 0f || ARGB.alpha(colour) == 0) {
            return;
        }
        r0 = Math.max(0f, r0);
        float end = SEGMENTS * Math.min(1f, share);
        for (int i = 0; i < SEGMENTS && i < end; i++) {
            float c0 = COS[i], s0 = SIN[i];
            float c1, s1;
            if (i + 1 > end) {
                // The last piece of a partial arc ends exactly where the time does
                double a = Math.PI / 2 - end * Math.PI * 2 / SEGMENTS;
                c1 = (float) Math.cos(a);
                s1 = (float) Math.sin(a);
            } else {
                c1 = COS[i + 1];
                s1 = SIN[i + 1];
            }
            quad(vc, last, p, c0 * r0, s0 * r0, c0 * r1, s0 * r1, c1 * r1, s1 * r1, c1 * r0, s1 * r0, colour);
        }
    }

    private static void disc(VertexConsumer vc, PoseStack.Pose last, Plane p, float r, int colour) {
        if (r <= 0f || ARGB.alpha(colour) == 0) {
            return;
        }
        for (int i = 0; i < SEGMENTS; i += 2) {
            float c0 = COS[i], s0 = SIN[i], c1 = COS[i + 2], s1 = SIN[i + 2];
            quad(vc, last, p, 0f, 0f, c0 * r, s0 * r, c1 * r, s1 * r, 0f, 0f, colour);
        }
    }

    /**
     * A flat quad on the wall's plane, front side toward the player only (translucent and glow
     * layers would add up if both sides were drawn). The player looks south (+z), where east (+x)
     * is on their left: corners going clockwise in x-y are counter-clockwise on screen, its front.
     */
    private static void quad(VertexConsumer vc, PoseStack.Pose last, Plane p, float x0, float y0, float x1, float y1,
                             float x2, float y2, float x3, float y3, int colour) {
        vertex(vc, last, p, x0, y0, 0.5f, 0.5f, colour);
        vertex(vc, last, p, x1, y1, 0.5f, 0.5f, colour);
        vertex(vc, last, p, x2, y2, 0.5f, 0.5f, colour);
        vertex(vc, last, p, x3, y3, 0.5f, 0.5f, colour);
    }

    private static void glow(VertexConsumer vc, PoseStack.Pose last, Plane p, float half, int colour) {
        vertex(vc, last, p, -half, -half, 0f, 0f, colour);
        vertex(vc, last, p, -half, half, 0f, 1f, colour);
        vertex(vc, last, p, half, half, 1f, 1f, colour);
        vertex(vc, last, p, half, -half, 1f, 0f, colour);
    }

    private static void vertex(VertexConsumer vc, PoseStack.Pose last, Plane p, float x, float y, float u, float v, int colour) {
        vc.addVertex(last, (float) (p.x() + x), (float) (p.y() + y), (float) p.z()).setColor(colour).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(last, 0f, 0f, -1f);
    }
}
