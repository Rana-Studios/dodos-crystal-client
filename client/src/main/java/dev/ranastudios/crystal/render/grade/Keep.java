package dev.ranastudios.crystal.render.grade;

//? if >=26.1 {
/*import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.mixin.grade.RenderTypeAccessor;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/^*
 * Keep colour on 26.1+ (D-34, M10). 26.1 binds the fog buffer once per render pass, so the 1.21.x way (a second
 * step drawn with CC's keep fog) doesn't fit. Instead, whatever keeps its colour is submitted with a twin of each
 * render type: the same setup under another name, so it is batched and drawn on its own, and the draw swaps the
 * fog buffer to the keep (or rim) one around itself ({@code PreparedRenderTypeMixin}). Same shaders, same result.
 ^/
public final class Keep {
    public enum Mode {
        /^* No grade. ^/
        KEEP("#crystal_keep"),
        /^* No grade, and the rim light (players). ^/
        RIM("#crystal_rim"),
        /^* Graded like the world (the Crystal Options preview, which isn't drawn in the world's render pass). ^/
        GREY("#crystal_grey");

        final String suffix;
        private final Map<RenderType, RenderType> twins = new IdentityHashMap<>();
        private final Map<BakedQuad.MaterialInfo, BakedQuad.MaterialInfo> materials = new IdentityHashMap<>();
        private final Map<ItemQuads, ItemQuads> items = new IdentityHashMap<>();

        Mode(String suffix) {
            this.suffix = suffix;
        }
    }

    private Keep() {}

    /^* The twin of a render type that draws with this mode's fog buffer. ^/
    public static RenderType twin(RenderType type, Mode mode) {
        if (type == null || mode(type) != null) {
            return type;
        }
        return mode.twins.computeIfAbsent(type, t -> RenderTypeAccessor.crystal$create(
            ((RenderTypeAccessor) t).crystal$name() + mode.suffix, ((RenderTypeAccessor) t).crystal$state()));
    }

    /^* Which keep mode a render type (by name) draws with, or null for the world's graded fog. ^/
    public static Mode mode(String name) {
        if (!name.endsWith("_keep") && !name.endsWith("_rim") && !name.endsWith("_grey")) {
            return null;
        }
        for (Mode m : Mode.values()) {
            if (name.endsWith(m.suffix)) {
                return m;
            }
        }
        return null;
    }

    /^* How a kept entity draws (players get the rim light), or null when it is graded like the rest of the world. ^/
    public static Mode mode(net.minecraft.client.renderer.entity.state.EntityRenderState s) {
        if (!Grade.active() || !Grade.keeps(s)) {
            return null;
        }
        return s.entityType == EntityType.PLAYER ? Mode.RIM : Mode.KEEP;
    }

    private static Mode mode(RenderType type) {
        return mode(((RenderTypeAccessor) type).crystal$name());
    }

    /^* An item's quads with the twins' render types (items carry theirs per quad). ^/
    static ItemQuads twin(ItemQuads quads, Mode mode) {
        return mode.items.computeIfAbsent(quads, q -> new ItemQuads(twin(q.all(), mode), twin(q.solid(), mode), twin(q.translucent(), mode)));
    }

    private static List<BakedQuad> twin(List<BakedQuad> quads, Mode mode) {
        List<BakedQuad> out = new ArrayList<>(quads.size());
        for (BakedQuad q : quads) {
            BakedQuad.MaterialInfo m = mode.materials.computeIfAbsent(q.materialInfo(), i -> new BakedQuad.MaterialInfo(i.sprite(), i.layer(),
                twin(i.itemRenderType(), mode), twin(i.itemGlintRenderType(), mode), twin(i.itemGlintSpecialRenderType(), mode),
                i.tintIndex(), i.shadeDirectionOverride(), i.lightEmission()));
            out.add(new BakedQuad(q.position0(), q.position1(), q.position2(), q.position3(),
                q.packedUV0(), q.packedUV1(), q.packedUV2(), q.packedUV3(), q.direction(), m));
        }
        return out;
    }

    private static int swapped, skipped, lastSwapped, lastSkipped;

    /^* A twin draw: whether it got the keep fog (self tests read {@link #lastFrame()}). ^/
    public static void counted(boolean swap) {
        if (swap) {
            swapped++;
        } else {
            skipped++;
        }
    }

    /^* Last frame's twin draws: "n with the keep fog, m without". ^/
    public static String lastFrame() {
        return lastSwapped + " with the keep fog, " + lastSkipped + " without";
    }

    /^* Once a frame: item quads can be rebuilt every frame (dynamic models), so their twins don't outlive it. ^/
    public static void endFrame() {
        lastSwapped = swapped;
        lastSkipped = skipped;
        swapped = 0;
        skipped = 0;
        for (Mode m : Mode.values()) {
            m.items.clear();
            // Model reloads make new materials; the cache never grows past what a frame or two uses
            if (m.materials.size() > 8192) {
                m.materials.clear();
            }
        }
    }

    /^* Wraps the collector a kept entity submits to: everything it draws uses the twins. ^/
    public static SubmitNodeCollector collector(SubmitNodeCollector c, Mode mode) {
        return new Collector(c, mode);
    }

    private static class Ordered implements OrderedSubmitNodeCollector {
        final OrderedSubmitNodeCollector c;
        final Mode mode;

        Ordered(OrderedSubmitNodeCollector c, Mode mode) {
            this.c = c;
            this.mode = mode;
        }

        private RenderType t(RenderType type) {
            return twin(type, mode);
        }

        @Override
        public void submitShadow(PoseStack pose, float radius, List<net.minecraft.client.renderer.entity.state.EntityRenderState.ShadowPiece> pieces) {
            c.submitShadow(pose, radius, pieces);
        }

        @Override
        public void submitNameTag(PoseStack pose, net.minecraft.world.phys.Vec3 at, int y, net.minecraft.network.chat.Component name, boolean seeThrough,
                                  int light, net.minecraft.client.renderer.state.CameraRenderState camera) {
            c.submitNameTag(pose, at, y, name, seeThrough, light, camera);
        }

        @Override
        public void submitText(PoseStack pose, float x, float y, net.minecraft.util.FormattedCharSequence text, boolean shadow,
                               net.minecraft.client.gui.Font.DisplayMode mode, int light, int colour, int background, int outline) {
            c.submitText(pose, x, y, text, shadow, mode, light, colour, background, outline);
        }

        @Override
        public void submitTextBackground(PoseStack pose, float x0, float y0, float x1, float y1, int colour,
                                         net.minecraft.client.gui.Font.DisplayMode mode, int light) {
            c.submitTextBackground(pose, x0, y0, x1, y1, colour, mode, light);
        }

        @Override
        public void submitFlame(PoseStack pose, net.minecraft.client.renderer.entity.state.EntityRenderState state, org.joml.Quaternionf rotation) {
            c.submitFlame(pose, state, rotation);
        }

        @Override
        public void submitLeash(PoseStack pose, net.minecraft.client.renderer.entity.state.EntityRenderState.LeashState leash) {
            c.submitLeash(pose, leash);
        }

        @Override
        public <S> void submitModel(net.minecraft.client.model.Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
                                    int overlay, int colour, net.minecraft.client.renderer.texture.UvMapping uv, int outline) {
            c.submitModel(model, state, pose, t(type), light, overlay, colour, uv, outline);
        }

        @Override
        public <S> void submitCrumblingOverlay(net.minecraft.client.model.Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
                                               int overlay, int colour, net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling) {
            c.submitCrumblingOverlay(model, state, pose, t(type), light, overlay, colour, crumbling);
        }

        @Override
        public void submitMovingBlock(PoseStack pose, net.minecraft.client.renderer.block.MovingBlockRenderState state, int light) {
            c.submitMovingBlock(pose, state, light);
        }

        @Override
        public void submitBlockModel(PoseStack pose, RenderType type, List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts,
                                     int[] tints, int light, int overlay, int outline) {
            c.submitBlockModel(pose, t(type), parts, tints, light, overlay, outline);
        }

        @Override
        public void submitBreakingBlockModel(PoseStack pose, List<net.minecraft.client.renderer.block.dispatch.BlockStateModelPart> parts, int progress,
                                             boolean seeThrough) {
            c.submitBreakingBlockModel(pose, parts, progress, seeThrough);
        }

        @Override
        public void submitShapeOutline(PoseStack pose, net.minecraft.world.phys.shapes.VoxelShape shape, RenderType type, int colour, float width,
                                       boolean seeThrough) {
            c.submitShapeOutline(pose, shape, t(type), colour, width, seeThrough);
        }

        @Override
        public void submitItem(PoseStack pose, net.minecraft.world.item.ItemDisplayContext context, int light, int overlay, int outline, int[] tints,
                               ItemQuads quads, net.minecraft.client.renderer.item.ItemStackRenderState.FoilType foil) {
            c.submitItem(pose, context, light, overlay, outline, tints, twin(quads, mode), foil);
        }

        @Override
        public void submitCustomGeometry(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer r) {
            c.submitCustomGeometry(pose, t(type), r);
        }

        @Override
        public void submitQuadParticleGroup(net.minecraft.client.renderer.state.level.QuadParticleRenderState state) {
            c.submitQuadParticleGroup(state);
        }

        @Override
        public void submitGizmoPrimitives(net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives.Group group,
                                          net.minecraft.client.renderer.state.CameraRenderState camera, boolean seeThrough) {
            c.submitGizmoPrimitives(group, camera, seeThrough);
        }

        @Override
        public <T extends net.minecraft.client.renderer.feature.submit.SubmitNode> void submitCustom(
            net.fabricmc.fabric.api.client.rendering.v1.SubmitRenderPhase<T> phase, T node) {
            c.submitCustom(phase, node);
        }
    }

    private static final class Collector extends Ordered implements SubmitNodeCollector {
        Collector(SubmitNodeCollector c, Mode mode) {
            super(c, mode);
        }

        @Override
        public OrderedSubmitNodeCollector order(int order) {
            return new Ordered(((SubmitNodeCollector) c).order(order), mode);
        }
    }
}
*///?}
