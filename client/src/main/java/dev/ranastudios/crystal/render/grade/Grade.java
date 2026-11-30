package dev.ranastudios.crystal.render.grade;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.render.model.CrystalRenderer;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mixin.grade.LevelRendererAccessor;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Desaturation (DESIGN §Visuals and models, D-05, D-34). Each pixel is greyed
 * exactly once, where it is drawn:
 *
 * <ul>
 *   <li>Terrain: in Sodium's terrain shader ({@code TerrainGrade}), with
 *       accent blocks recoloured there.</li>
 *   <li>Everything else in the world: in vanilla's own shaders, through one
 *       extra field in the fog uniform block ({@link ShaderPatch}). The
 *       world's fog buffer carries the grade.</li>
 *   <li>Players, crystals, highlighted items and the hand keep their colour:
 *       they are drawn with CC's "keep" fog buffers, which carry no grade (and
 *       the rim light for players). On 1.21.x that is a second step after the
 *       world's entities; 26.1 binds fog once per render pass, so there they get
 *       twin render types that swap the fog buffer around their own draws
 *       ({@link Keep}).</li>
 * </ul>
 *
 * There is no full-screen pass and no extra render target.
 */
public final class Grade {
    /** Byte offset of CrystalGrade in the fog block: after vec4 + 6 floats (40 bytes), aligned to 16. */
    public static final int OFFSET = 48;
    public static final int FOG_SIZE = OFFSET + 16;
    /** Uniform buffer bindings must start on this boundary on every GPU we care about. */
    private static final int SLOT = 256;

    public static final RenderStateDataKey<Boolean> KEEP = RenderStateDataKey.create(() -> "crystal:keep_colour");

    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

    private static MappableRingBuffer keepRing;
    private static GpuBufferSlice keepSlice;
    private static GpuBufferSlice rimSlice;
    private static boolean writingWorld;
    private static final float[] fog = new float[10];

    /** Keep-colour entities taken out of the normal entity step this frame. */
    private record Deferred(EntityRenderState state, double x, double y, double z) {}

    private static final List<Deferred> deferred = new ArrayList<>();
    private static final List<Deferred> deferredPlayers = new ArrayList<>();
    private static final List<KeepDrawer> keepDrawers = new ArrayList<>();

    /** Draws something that keeps its colour (anchor pips, Delve anchor textures), every frame. */
    public interface KeepDrawer {
        void draw(PoseStack pose, CrystalRenderer.Sink sink);
    }

    private Grade() {}

    public static void init() {
        //? if >=26.1 {
        /*net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(Grade::collectKeep);
        *///?} else {
        net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.BEFORE_TRANSLUCENT.register(Grade::keepStage);
        //?}
    }

    /** Something else drawn in the keep step (anchor pips, Delve anchor textures). */
    public static void addKeepDrawer(KeepDrawer r) {
        keepDrawers.add(r);
    }

    // ------------------------------------------------------------------ state

    /** Desaturation is on and in effect: crystal mode, a world, the setting, no Iris shaderpack. */
    public static boolean active() {
        return CrystalMode.on() && CrystalConfig.on(Settings.DESATURATION) && !irisPack()
            && Minecraft.getInstance().level != null;
    }

    /** Desaturation is wanted (crystal mode and the setting), world or not: what previews show. */
    public static boolean wanted() {
        return CrystalMode.on() && CrystalConfig.on(Settings.DESATURATION) && !irisPack();
    }

    /** With an Iris shaderpack active, the pack owns the look and CC's grading switches off. */
    public static boolean irisPack() {
        if (!IRIS) {
            return false;
        }
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object inst = api.getMethod("getInstance").invoke(null);
            return (Boolean) api.getMethod("isShaderPackInUse").invoke(inst);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** 0 = full colour, 1 = grey. */
    public static float amount() {
        return 1f - CrystalConfig.i(Settings.SATURATION) / 100f;
    }

    public static float tint() {
        return switch (CrystalConfig.s(Settings.TINT)) {
            case "cool" -> -1f;
            case "warm" -> 1f;
            default -> 0f;
        };
    }

    public static float rim() {
        if (!CrystalMode.on()) {
            return 0f;
        }
        return rimValue();
    }

    private static float rimValue() {
        return switch (CrystalConfig.s(Settings.RIM_LIGHT)) {
            case "subtle" -> 0.10f;
            case "strong" -> 0.26f;
            default -> 0f;
        };
    }

    /** The same grade as the shaders, on the CPU (fog and clear colour). */
    public static void grade(Vector4f c) {
        if (!active()) {
            return;
        }
        float a = amount();
        float t = tint();
        float l = 0.2126f * c.x + 0.7152f * c.y + 0.0722f * c.z;
        c.x += (l * (1f + 0.06f * t) - c.x) * a;
        c.y += (l - c.y) * a;
        c.z += (l * (1f - 0.08f * t) - c.z) * a;
    }

    // ------------------------------------------------------------------ fog buffers

    /** FogRenderer.updateBuffer, after vanilla's fields: the CrystalGrade vec4. */
    public static void writeGrade(ByteBuffer b, int base, Vector4f colour, float f0, float f1, float f2, float f3, float f4, float f5) {
        b.position(base + OFFSET);
        if (writingWorld && active()) {
            Std140Builder.intoBuffer(b).putVec4(amount(), tint(), 0f, 0f);
        } else {
            Std140Builder.intoBuffer(b).putVec4(0f, 0f, 0f, 0f);
        }
        if (writingWorld) {
            fog[0] = colour.x;
            fog[1] = colour.y;
            fog[2] = colour.z;
            fog[3] = colour.w;
            fog[4] = f0;
            fog[5] = f1;
            fog[6] = f2;
            fog[7] = f3;
            fog[8] = f4;
            fog[9] = f5;
        }
    }

    public static void beginWorldFog() {
        writingWorld = true;
    }

    /** After the world fog is written: the keep and rim buffers get the same fog with no grade. */
    public static void endWorldFog() {
        writingWorld = false;
        if (keepRing == null) {
            keepRing = new MappableRingBuffer(() -> "Crystal keep fog", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, SLOT * 2);
        }
        write(keepRing.currentBuffer(), b -> {
            putFog(b, 0, 0f);
            putFog(b, SLOT, rim());
        });
        keepSlice = keepRing.currentBuffer().slice(0L, FOG_SIZE);
        rimSlice = keepRing.currentBuffer().slice(SLOT, FOG_SIZE);
    }

    /** Writes into a uniform buffer through a CPU mapping. */
    private static void write(GpuBuffer buffer, java.util.function.Consumer<ByteBuffer> w) {
        //? if >=26.1 {
        /*try (com.mojang.blaze3d.buffers.GpuBufferSlice.MappedView view = buffer.map(false, true)) {
            w.accept(view.data());
        }
        *///?} else {
        try (GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(buffer, false, true)) {
            w.accept(view.data());
        }
        //?}
    }

    private static void putFog(ByteBuffer b, int base, float rim) {
        b.position(base);
        Std140Builder.intoBuffer(b).putVec4(fog[0], fog[1], fog[2], fog[3])
            .putFloat(fog[4]).putFloat(fog[5]).putFloat(fog[6]).putFloat(fog[7]).putFloat(fog[8]).putFloat(fog[9]);
        b.position(base + OFFSET);
        Std140Builder.intoBuffer(b).putVec4(0f, 0f, rim, 0f);
    }

    private static MappableRingBuffer previewRing;

    /**
     * Fog buffers for the Crystal Options preview: [grey, keep, rim]. No fog
     * distance, so nothing fades; the grade is what the world would get. The
     * preview is drawn with the world's own shaders through these, so it can't
     * drift from what the world shows.
     */
    public static GpuBufferSlice[] previewFogs() {
        if (previewRing == null) {
            previewRing = new MappableRingBuffer(() -> "Crystal preview fog", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, SLOT * 3);
        }
        previewRing.rotate();
        boolean on = wanted();
        float[][] grades = {{on ? amount() : 0f, on ? tint() : 0f, 0f}, {0f, 0f, 0f}, {0f, 0f, CrystalMode.on() ? rimValue() : 0f}};
        write(previewRing.currentBuffer(), b -> {
            for (int i = 0; i < 3; i++) {
                b.position(i * SLOT);
                float far = Float.MAX_VALUE;
                Std140Builder.intoBuffer(b).putVec4(0f, 0f, 0f, 0f).putFloat(far).putFloat(far).putFloat(far).putFloat(far).putFloat(far).putFloat(far);
                b.position(i * SLOT + OFFSET);
                Std140Builder.intoBuffer(b).putVec4(grades[i][0], grades[i][1], grades[i][2], 0f);
            }
        });
        return new GpuBufferSlice[]{previewRing.currentBuffer().slice(0L, FOG_SIZE),
            previewRing.currentBuffer().slice(SLOT, FOG_SIZE), previewRing.currentBuffer().slice(SLOT * 2L, FOG_SIZE)};
    }

    /** A colour as the world would grade it (for 2D parts of the preview, like the sky). */
    public static int previewColour(int argb) {
        if (!wanted()) {
            return argb;
        }
        Vector4f c = new Vector4f(((argb >> 16) & 255) / 255f, ((argb >> 8) & 255) / 255f, (argb & 255) / 255f, 1f);
        float a = amount(), t = tint();
        float l = 0.2126f * c.x + 0.7152f * c.y + 0.0722f * c.z;
        c.x += (l * (1f + 0.06f * t) - c.x) * a;
        c.y += (l - c.y) * a;
        c.z += (l * (1f - 0.08f * t) - c.z) * a;
        return (argb & 0xFF000000) | Math.clamp(Math.round(c.x * 255), 0, 255) << 16 | Math.clamp(Math.round(c.y * 255), 0, 255) << 8
            | Math.clamp(Math.round(c.z * 255), 0, 255);
    }

    public static void endFrame() {
        if (keepRing != null) {
            keepRing.rotate();
        }
        //? if >=26.1 {
        /*Keep.endFrame();
        if (dev.ranastudios.crystal.render.compat.SodiumCompat.usable()) {
            dev.ranastudios.crystal.render.compat.sodium.TerrainUniforms.endFrame();
        }
        *///?}
    }

    /** The fog buffer for things that keep their colour (the hand); null before the first world frame. */
    public static GpuBufferSlice keepFog() {
        return keepSlice;
    }

    /** The keep fog with the rim light (players); null before the first world frame. */
    public static GpuBufferSlice rimFog() {
        return rimSlice;
    }

    //? if >=26.1 {
    /*/^* The preview's fog buffers [grey, keep, rim] while it draws, else null (the world's). ^/
    private static GpuBufferSlice[] previewing;

    /^* Draws the Crystal Options preview with its own fog buffers (see previewFogs). ^/
    public static void previewing(GpuBufferSlice[] fogs) {
        previewing = fogs;
    }

    /^* The fog buffer a keep twin draws with (Keep), or null to leave the pass's own. ^/
    public static GpuBufferSlice fogFor(Keep.Mode mode) {
        if (previewing != null) {
            return previewing[mode == Keep.Mode.GREY ? 0 : mode == Keep.Mode.KEEP ? 1 : 2];
        }
        return switch (mode) {
            case KEEP -> keepSlice;
            case RIM -> rimSlice;
            case GREY -> null;
        };
    }
    *///?}

    // ------------------------------------------------------------------ keep step

    /** Players, crystals, pearls and highlighted dropped items keep their colour. */
    public static boolean keeps(EntityRenderState s) {
        EntityType<?> t = s.entityType;
        if (t == EntityType.PLAYER || t == EntityType.END_CRYSTAL) {
            return true;
        }
        if (t == EntityType.ENDER_PEARL) {
            return true;
        }
        return Boolean.TRUE.equals(s.getData(KEEP));
    }

    /** True when the entity is taken out of the normal step and drawn later in full colour. */
    public static boolean defer(EntityRenderState s, double x, double y, double z) {
        if (!active() || !keeps(s)) {
            return false;
        }
        (s.entityType == EntityType.PLAYER ? deferredPlayers : deferred).add(new Deferred(s, x, y, z));
        return true;
    }

    //? if >=26.1 {
    /*/^* 26.1: anchors are submitted with keep-colour twins of their render types; kept entities go through Keep. ^/
    private static void collectKeep(net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext ctx) {
        if (!CrystalMode.on() || keepDrawers.isEmpty()) {
            return;
        }
        net.minecraft.client.renderer.SubmitNodeCollector collector = ctx.submitNodeCollector();
        boolean grading = active();
        for (KeepDrawer r : keepDrawers) {
            r.draw(ctx.poseStack(), (pose, type, g) -> collector.submitCustomGeometry(pose, grading ? Keep.twin(type, Keep.Mode.KEEP) : type, g));
        }
    }
    *///?} else {
    private static void keepStage(net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext ctx) {
        // Crystal mode off: nothing of CC's runs here, and vanilla's batching is left exactly as it was
        if (!CrystalMode.on()) {
            deferred.clear();
            deferredPlayers.clear();
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LevelRendererAccessor lr = (LevelRendererAccessor) mc.levelRenderer;
        GpuBufferSlice world = RenderSystem.getShaderFog();
        boolean any = !deferred.isEmpty() || !deferredPlayers.isEmpty() || !keepDrawers.isEmpty();
        if (!any || keepSlice == null || world == null) {
            deferred.clear();
            deferredPlayers.clear();
            return;
        }
        net.minecraft.client.renderer.state.CameraRenderState camera = lr.crystal$levelRenderState().cameraRenderState;
        PoseStack pose = new PoseStack();
        net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers = lr.crystal$renderBuffers().bufferSource();
        // Whatever is still batched belongs to the graded step
        buffers.endBatch();
        RenderSystem.setShaderFog(keepSlice);
        try {
            for (Deferred d : deferred) {
                lr.crystal$entityRenderDispatcher().submit(d.state(), camera, d.x(), d.y(), d.z(), pose, lr.crystal$submitNodeStorage());
            }
            lr.crystal$featureRenderDispatcher().renderAllFeatures();
            for (KeepDrawer r : keepDrawers) {
                r.draw(ctx.matrices(), (p, type, g) -> g.render(p.last(), ctx.consumers().getBuffer(type)));
            }
            buffers.endBatch();
            if (!deferredPlayers.isEmpty()) {
                RenderSystem.setShaderFog(rimSlice);
                for (Deferred d : deferredPlayers) {
                    lr.crystal$entityRenderDispatcher().submit(d.state(), camera, d.x(), d.y(), d.z(), pose, lr.crystal$submitNodeStorage());
                }
                lr.crystal$featureRenderDispatcher().renderAllFeatures();
                buffers.endBatch();
            }
            lr.crystal$renderBuffers().outlineBufferSource().endOutlineBatch();
        } finally {
            RenderSystem.setShaderFog(world);
            deferred.clear();
            deferredPlayers.clear();
        }
    }
    //?}

    // ------------------------------------------------------------------ highlighted items

    /**
     * Items that always keep their colour when dropped in the world (D-40):
     * the crystal PvP kit. Not a setting: these are never greyed.
     */
    public static boolean highlighted(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item == Items.TOTEM_OF_UNDYING || item == Items.END_CRYSTAL || item == Items.OBSIDIAN
            || item == Items.RESPAWN_ANCHOR || item == Items.GLOWSTONE || item == Items.ENDER_PEARL
            || item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE
            || item == Items.MACE || item == Items.ELYTRA || item == Items.SHIELD || item == Items.FIREWORK_ROCKET
            || item == Items.POTION || item == Items.SPLASH_POTION || item == Items.LINGERING_POTION
            || item == Items.EXPERIENCE_BOTTLE
            || armour(item)
            || tagged(stack, ItemTags.SWORDS, "_sword") || tagged(stack, ItemTags.AXES, "_axe")
            || tagged(stack, ItemTags.PICKAXES, "_pickaxe");
    }

    /** Every armour piece of any material (not mob heads or pumpkins, which can also be worn). */
    private static boolean armour(Item item) {
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        return path.endsWith("_helmet") || path.endsWith("_chestplate") || path.endsWith("_leggings") || path.endsWith("_boots");
    }

    private static boolean tagged(ItemStack stack, net.minecraft.tags.TagKey<Item> tag, String suffix) {
        try {
            return stack.is(tag);
        } catch (IllegalStateException unbound) {
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith(suffix);
        }
    }
}
