package dev.ranastudios.crystal.render.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.render.AnchorPips;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * CC's ender pearl (DESIGN §Procedural models): a small glowing sphere and,
 * optionally, a trail of where it has been for the last half second.
 */
public final class PearlRenderer {
    public static final RenderStateDataKey<Integer> ID = RenderStateDataKey.create(() -> "crystal:pearl_id");
    private static final int COLOUR = 0xFF2FD3B4;
    private static final int TRAIL_POINTS = 10;
    private static final float LIFT = 0.12f;
    private static final CrystalModel.Mesh SPHERE = CrystalModel.roundedCube(1f, 6);
    private static final Map<Integer, ArrayDeque<Vec3>> trails = new HashMap<>();

    private PearlRenderer() {}

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level == null || !active()) {
                trails.clear();
                return;
            }
            Set<Integer> seen = new HashSet<>();
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.getType() == EntityType.ENDER_PEARL) {
                    ArrayDeque<Vec3> t = trails.computeIfAbsent(e.getId(), k -> new ArrayDeque<>());
                    t.addLast(e.position());
                    while (t.size() > TRAIL_POINTS) {
                        t.removeFirst();
                    }
                    seen.add(e.getId());
                }
            }
            trails.keySet().removeIf(id -> !seen.contains(id));
        });
    }

    public static boolean active() {
        return CrystalMode.on() && "sphere".equals(CrystalConfig.s(Settings.PEARL_MODEL));
    }

    public static void submit(EntityRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        float r = 0.13f;
        pose.pushPose();
        pose.translate(0f, LIFT, 0f);
        pose.pushPose();
        pose.scale(r, r, r);
        collector.submitCustomGeometry(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> sphere(vc, p));
        pose.popPose();
        collector.submitCustomGeometry(pose, RenderTypes.eyes(AnchorPips.GLOW), (p, vc) -> glow(vc, p, camera, 0.42f));
        pose.popPose();
        Integer id = state.getData(ID);
        if (id != null && CrystalConfig.on(Settings.PEARL_TRAIL)) {
            ArrayDeque<Vec3> t = trails.get(id);
            if (t != null && t.size() > 1) {
                Vec3 here = new Vec3(state.x, state.y, state.z);
                Vec3[] pts = t.toArray(new Vec3[0]);
                collector.submitCustomGeometry(pose, RenderTypes.lightning(), (p, vc) -> trail(vc, p, pts, here, camera.pos));
            }
        }
    }

    private static void sphere(VertexConsumer vc, PoseStack.Pose p) {
        float[] d = SPHERE.data();
        for (int t = 0; t < SPHERE.triangles(); t++) {
            for (int v = 0; v < 4; v++) {
                int o = (t * 3 + Math.min(v, 2)) * 6;
                // Lighter on top, like a lit marble
                int c = ARGB.srgbLerp(0.25f + 0.35f * d[o + 1], COLOUR, 0xFFFFFFFF);
                vc.addVertex(p, d[o], d[o + 1], d[o + 2]).setColor(c).setUv(0.5f, 0.5f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(p, d[o + 3], d[o + 4], d[o + 5]);
            }
        }
    }

    private static void glow(VertexConsumer vc, PoseStack.Pose p, CameraRenderState camera, float half) {
        org.joml.Vector3f t = p.pose().getTranslation(new org.joml.Vector3f());
        PoseStack flat = new PoseStack();
        flat.last().pose().translation(t).rotate(camera.orientation);
        PoseStack.Pose f = flat.last();
        int c = ARGB.color(120, COLOUR);
        vc.addVertex(f, -half, -half, 0).setColor(c).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, -half, 0).setColor(c).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(f, 0, 0, 1);
        vc.addVertex(f, half, half, 0).setColor(c).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(f, 0, 0, 1);
        vc.addVertex(f, -half, half, 0).setColor(c).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(0xF000F0).setNormal(f, 0, 0, 1);
    }

    /** A ribbon facing the camera, from the oldest point (faint, thin) to the pearl (bright, wide). */
    private static void trail(VertexConsumer vc, PoseStack.Pose p, Vec3[] pts, Vec3 here, Vec3 cam) {
        pts[pts.length - 1] = here;
        int n = pts.length;
        for (int i = 0; i < n - 1; i++) {
            Vec3 a = pts[i], b = pts[i + 1];
            float fa = (float) i / (n - 1), fb = (float) (i + 1) / (n - 1);
            Vec3 dir = b.subtract(a);
            Vec3 side = dir.cross(a.subtract(cam));
            if (side.lengthSqr() < 1e-8) {
                continue;
            }
            side = side.normalize();
            Vec3 sa = side.scale(0.09 * fa), sb = side.scale(0.09 * fb);
            int ca = ARGB.color((int) (150 * fa * fa), COLOUR), cb = ARGB.color((int) (150 * fb * fb), COLOUR);
            Vec3 la = a.subtract(here), lb = b.subtract(here);
            vc.addVertex(p, (float) (la.x - sa.x), (float) (la.y - sa.y) + LIFT, (float) (la.z - sa.z)).setColor(ca);
            vc.addVertex(p, (float) (lb.x - sb.x), (float) (lb.y - sb.y) + LIFT, (float) (lb.z - sb.z)).setColor(cb);
            vc.addVertex(p, (float) (lb.x + sb.x), (float) (lb.y + sb.y) + LIFT, (float) (lb.z + sb.z)).setColor(cb);
            vc.addVertex(p, (float) (la.x + sa.x), (float) (la.y + sa.y) + LIFT, (float) (la.z + sa.z)).setColor(ca);
        }
    }
}
