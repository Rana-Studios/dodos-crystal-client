package dev.ranastudios.crystal.render.grade;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mixin.grade.LevelRendererAccessor;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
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
import java.util.Set;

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
 *       they are drawn in a second step with CC's "keep" fog buffers, which
 *       carry no grade (and the rim light for players).</li>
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
    private static final List<java.util.function.Consumer<WorldRenderContext>> keepDrawers = new ArrayList<>();

    private Grade() {}

    public static void init() {
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(Grade::keepStage);
    }

    /** Something else drawn in the keep step (anchor pips, Delve anchor textures). Called every frame. */
    public static void addKeepDrawer(java.util.function.Consumer<WorldRenderContext> r) {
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
        try (GpuBuffer.MappedView view = RenderSystem.getDevice().createCommandEncoder().mapBuffer(keepRing.currentBuffer(), false, true)) {
            ByteBuffer b = view.data();
            putFog(b, 0, 0f);
            putFog(b, SLOT, rim());
        }
        keepSlice = keepRing.currentBuffer().slice(0L, FOG_SIZE);
        rimSlice = keepRing.currentBuffer().slice(SLOT, FOG_SIZE);
    }

    private static void putFog(ByteBuffer b, int base, float rim) {
        b.position(base);
        Std140Builder.intoBuffer(b).putVec4(fog[0], fog[1], fog[2], fog[3])
            .putFloat(fog[4]).putFloat(fog[5]).putFloat(fog[6]).putFloat(fog[7]).putFloat(fog[8]).putFloat(fog[9]);
        b.position(base + OFFSET);
        Std140Builder.intoBuffer(b).putVec4(0f, 0f, rim, 0f);
    }

    public static void endFrame() {
        if (keepRing != null) {
            keepRing.rotate();
        }
    }

    /** The fog buffer for things that keep their colour (the hand); null before the first world frame. */
    public static GpuBufferSlice keepFog() {
        return keepSlice;
    }

    // ------------------------------------------------------------------ keep step

    /** Players, crystals, pearls and highlighted dropped items keep their colour. */
    public static boolean keeps(EntityRenderState s) {
        EntityType<?> t = s.entityType;
        if (t == EntityType.PLAYER || t == EntityType.END_CRYSTAL) {
            return true;
        }
        if (t == EntityType.ENDER_PEARL) {
            return CrystalConfig.get(Settings.HIGHLIGHTED).contains("pearl");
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

    private static void keepStage(WorldRenderContext ctx) {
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
        CameraRenderState camera = lr.crystal$levelRenderState().cameraRenderState;
        PoseStack pose = new PoseStack();
        MultiBufferSource.BufferSource buffers = lr.crystal$renderBuffers().bufferSource();
        // Whatever is still batched belongs to the graded step
        buffers.endBatch();
        RenderSystem.setShaderFog(keepSlice);
        try {
            for (Deferred d : deferred) {
                lr.crystal$entityRenderDispatcher().submit(d.state(), camera, d.x(), d.y(), d.z(), pose, lr.crystal$submitNodeStorage());
            }
            lr.crystal$featureRenderDispatcher().renderAllFeatures();
            for (var r : keepDrawers) {
                r.accept(ctx);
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

    // ------------------------------------------------------------------ highlighted items

    public static boolean highlighted(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Set<String> on = CrystalConfig.get(Settings.HIGHLIGHTED);
        Item item = stack.getItem();
        return (on.contains("totem") && item == Items.TOTEM_OF_UNDYING)
            || (on.contains("crystal") && item == Items.END_CRYSTAL)
            || (on.contains("obsidian") && item == Items.OBSIDIAN)
            || (on.contains("anchor") && item == Items.RESPAWN_ANCHOR)
            || (on.contains("glowstone") && item == Items.GLOWSTONE)
            || (on.contains("pearl") && item == Items.ENDER_PEARL)
            || (on.contains("gapple") && (item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE))
            || (on.contains("sword") && swordLike(stack))
            || (on.contains("mace") && item == Items.MACE)
            || (on.contains("elytra") && item == Items.ELYTRA)
            || (on.contains("potion") && (item == Items.POTION || item == Items.SPLASH_POTION || item == Items.LINGERING_POTION))
            || (on.contains("xp") && item == Items.EXPERIENCE_BOTTLE);
    }

    private static boolean swordLike(ItemStack stack) {
        try {
            return stack.is(ItemTags.SWORDS);
        } catch (IllegalStateException unbound) {
            return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_sword");
        }
    }
}
