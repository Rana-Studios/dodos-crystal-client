package dev.ranastudios.crystal.render.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.render.AnchorPips;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Shatter (D-73): when a crystal explodes, it breaks into glowing shards in its own colour, in place of the
 * big explosion puff. Only the puff is replaced; block particles, sound and the hit itself are vanilla's.
 * The client never learns from the explosion itself that a crystal caused it, so CC remembers where crystals
 * were drawn in the last second and matches the explosion's centre against them.
 */
public final class CrystalShatter {
    private static final long SEEN_MS = 1000;
    private static final double MATCH = 0.75;
    private static final int MAX_SEEN = 64;
    private static final int MAX_BURSTS = 16;
    private static final int SHARDS = 14;
    private static final float LIFE = 0.9f;

    private record Seen(double x, double y, double z, long at) {}

    private record Burst(Vec3 at, long start, int colour, long seed) {}

    private static final List<Seen> SEEN = new ArrayList<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    /** How many crystals have shattered since the game started (self test). */
    private static int total;

    private CrystalShatter() {}

    public static void init() {
        dev.ranastudios.crystal.render.grade.Grade.addKeepDrawer(CrystalShatter::draw);
    }

    public static boolean on() {
        return CrystalMode.on() && CrystalConfig.on(Settings.SHATTER);
    }

    /** A crystal was drawn at this spot (its feet, where its explosion is centred). */
    public static void seen(double x, double y, double z) {
        if (!on()) {
            return;
        }
        long now = Util.getMillis();
        synchronized (SEEN) {
            SEEN.removeIf(s -> now - s.at() > SEEN_MS || Math.abs(s.x() - x) < 1e-3 && Math.abs(s.y() - y) < 1e-3 && Math.abs(s.z() - z) < 1e-3);
            if (SEEN.size() >= MAX_SEEN) {
                SEEN.removeFirst();
            }
            SEEN.add(new Seen(x, y, z, now));
        }
    }

    /** An explosion at {@code centre}: true when it was a crystal's and the shards replace the puff. */
    public static boolean explosion(Vec3 centre) {
        if (!on()) {
            return false;
        }
        long now = Util.getMillis();
        boolean crystal = false;
        synchronized (SEEN) {
            for (Seen s : SEEN) {
                if (now - s.at() <= SEEN_MS && centre.distanceToSqr(s.x(), s.y(), s.z()) < MATCH * MATCH) {
                    crystal = true;
                    break;
                }
            }
        }
        if (!crystal) {
            return false;
        }
        synchronized (BURSTS) {
            if (BURSTS.size() >= MAX_BURSTS) {
                BURSTS.removeFirst();
            }
            int colour = CrystalRenderer.colour("accent");
            BURSTS.add(new Burst(centre, now, colour, Double.doubleToLongBits(centre.x * 31 + centre.z)));
            total++;
        }
        return true;
    }

    public static int total() {
        return total;
    }

    private static void draw(PoseStack pose, CrystalRenderer.Sink sink) {
        List<Burst> live;
        long now = Util.getMillis();
        synchronized (BURSTS) {
            BURSTS.removeIf(b -> (now - b.start()) / 1000f > LIFE);
            if (BURSTS.isEmpty()) {
                return;
            }
            live = List.copyOf(BURSTS);
        }
        Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        for (Burst b : live) {
            float t = (now - b.start()) / 1000f;
            float fade = 1f - t / LIFE;
            java.util.Random r = new java.util.Random(b.seed());
            pose.pushPose();
            pose.translate(b.at().x - cam.x, b.at().y + 1.0 - cam.y, b.at().z - cam.z);
            for (int i = 0; i < SHARDS; i++) {
                // Each shard flies out and falls under gravity, spinning, shrinking as it fades
                double yaw = r.nextDouble() * Math.PI * 2, up = 0.2 + r.nextDouble() * 0.9;
                float speed = 3.5f + r.nextFloat() * 3f;
                float vx = (float) (Math.cos(yaw) * speed), vz = (float) (Math.sin(yaw) * speed), vy = (float) (up * speed);
                float x = vx * t, z = vz * t, y = vy * t - 9f * t * t;
                float size = (0.05f + r.nextFloat() * 0.07f) * (0.4f + 0.6f * fade);
                float spin = (r.nextFloat() - 0.5f) * 1400f * t;
                int c = ARGB.color((int) (255 * fade), ARGB.srgbLerp(r.nextFloat() * 0.5f, b.colour(), 0xFFFFFFFF));
                pose.pushPose();
                pose.translate(x, y, z);
                pose.mulPose(Axis.YP.rotationDegrees(spin));
                pose.mulPose(Axis.XP.rotationDegrees(spin * 0.7f + i * 40f));
                pose.scale(size, size * 1.8f, size);
                sink.geometry(pose, RenderTypes.entityTranslucentEmissive(AnchorPips.WHITE), (p, vc) -> {
                    float[] d = SHARD.data();
                    for (int tri = 0; tri < SHARD.triangles(); tri++) {
                        for (int v = 0; v < 4; v++) {
                            int o = (tri * 3 + Math.min(v, 2)) * 6;
                            vc.addVertex(p, d[o], d[o + 1], d[o + 2]).setColor(c).setUv(0.5f, 0.5f)
                                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(p, d[o + 3], d[o + 4], d[o + 5]);
                        }
                    }
                });
                pose.popPose();
            }
            pose.popPose();
        }
    }

    private static final CrystalModel.Mesh SHARD = CrystalModel.octahedron();
}
