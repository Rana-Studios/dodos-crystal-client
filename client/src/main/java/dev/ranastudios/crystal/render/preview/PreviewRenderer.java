package dev.ranastudios.crystal.render.preview;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.render.AnchorPips;
import dev.ranastudios.crystal.render.grade.Grade;
import dev.ranastudios.crystal.render.model.CrystalModel;
import dev.ranastudios.crystal.render.model.CrystalRenderer;
import dev.ranastudios.crystal.render.model.PearlRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.monster.zombie.ZombieModel;
import net.minecraft.client.model.object.crystal.EndCrystalModel;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.List;

/**
 * The Crystal Options preview: a small 3D scene drawn into the screen with
 * the world's own shaders. What the world greys is drawn with a grey fog
 * buffer, what keeps its colour with a keep buffer and the player with the
 * rim buffer (Grade.previewFogs), so every Aesthetic setting shows here
 * exactly as it will in the world. On 26.1+ the three groups are drawn with
 * keep-colour twins of their render types (render.grade.Keep), which pick
 * the preview's buffers while it draws. Accent blocks use PreviewTextures (the
 * terrain shader's maths on the CPU) and crystals use the world's renderer.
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
    private static final Identifier ZOMBIE = Identifier.withDefaultNamespace("textures/entity/zombie/zombie.png");
    private static final Identifier END_CRYSTAL = Identifier.withDefaultNamespace("textures/entity/end_crystal/end_crystal.png");
    /** The items that always keep their colour when dropped (D-40), and dirt, which greys. */
    /** The preview's items, made when first drawn (26.1 can't make item stacks before the items are bound). */
    private static final class Stacks {
        static {
            dev.ranastudios.crystal.compat.Mc.bindItems();
        }
        static final List<ItemStack> KEPT = List.of(
            new ItemStack(Items.TOTEM_OF_UNDYING), new ItemStack(Items.END_CRYSTAL), new ItemStack(Items.OBSIDIAN),
            new ItemStack(Items.RESPAWN_ANCHOR), new ItemStack(Items.GLOWSTONE), new ItemStack(Items.ENDER_PEARL),
            new ItemStack(Items.GOLDEN_APPLE), new ItemStack(Items.NETHERITE_SWORD), new ItemStack(Items.MACE),
            new ItemStack(Items.ELYTRA), new ItemStack(Items.SPLASH_POTION), new ItemStack(Items.EXPERIENCE_BOTTLE),
            new ItemStack(Items.NETHERITE_CHESTPLATE), new ItemStack(Items.SHIELD), new ItemStack(Items.NETHERITE_AXE),
            new ItemStack(Items.NETHERITE_PICKAXE), new ItemStack(Items.FIREWORK_ROCKET));
        static final ItemStack DIRT = new ItemStack(Items.DIRT);
    }

    private @Nullable ZombieModel<?> zombie;
    private @Nullable PlayerModel playerWide;
    private @Nullable PlayerModel playerSlim;
    private @Nullable EndCrystalModel vanillaCrystal;

    //? if >=26.1 {
    /*/^* Where this frame's scene is submitted, and which fog group it is in. ^/
    private SubmitNodeCollector out;
    private dev.ranastudios.crystal.render.grade.Keep.Mode mode = dev.ranastudios.crystal.render.grade.Keep.Mode.KEEP;
    private GpuBufferSlice[] fogs;

    public PreviewRenderer() {
        super();
    }

    public static void init() {
        net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry.register(ctx -> new PreviewRenderer());
    }

    /^* 26.1 submits and draws the scene in here: the preview's fog buffers are in force for exactly that. ^/
    @Override
    public void prepare(State s, net.minecraft.client.gui.render.state.GuiRenderState gui,
                        net.minecraft.client.renderer.feature.FeatureRenderDispatcher features, int guiScale) {
        fogs = Grade.previewFogs();
        GpuBufferSlice before = RenderSystem.getShaderFog();
        Grade.previewing(fogs);
        RenderSystem.setShaderFog(fogs[1]);
        try {
            super.prepare(s, gui, features, guiScale);
        } finally {
            Grade.previewing(null);
            RenderSystem.setShaderFog(before);
            out = null;
        }
    }
    *///?} else {
    public PreviewRenderer(net.minecraft.client.renderer.MultiBufferSource.BufferSource buffers) {
        super(buffers);
    }

    public static void init() {
        net.fabricmc.fabric.api.client.rendering.v1.SpecialGuiElementRegistry.register(ctx -> new PreviewRenderer(ctx.vertexConsumers()));
    }
    //?}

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
    //? if >=26.1 {
    /*protected void renderToTexture(State s, PoseStack pose, SubmitNodeCollector collector) {
        out = collector;
        GpuBufferSlice[] fog = fogs;
        mode = dev.ranastudios.crystal.render.grade.Keep.Mode.KEEP;
    *///?} else {
    protected void renderToTexture(State s, PoseStack pose) {
        GpuBufferSlice[] fog = Grade.previewFogs();
    //?}
        Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
        PreviewTextures.refresh();
        float age = (System.nanoTime() / 1_000_000L % 1_000_000L) / 50f;
        pose.mulPose(Axis.ZP.rotationDegrees(180f));
        pose.mulPose(Axis.XP.rotationDegrees(s.pitch()));
        pose.mulPose(Axis.YP.rotationDegrees(s.yaw()));
        GpuBufferSlice before = RenderSystem.getShaderFog();
        try {
            use(fog, 1);
            switch (s.scene()) {
                case AESTHETIC -> aesthetic(pose, age, fog);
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
            flush();
        } finally {
            RenderSystem.setShaderFog(before);
        }
    }

    /** Draws everything batched so far with the fog buffer that is set now (26.1: each group carries its own). */
    private void flush() {
        //? if <26.1 {
        bufferSource.endBatch();
        Minecraft.getInstance().gameRenderer.getFeatureRenderDispatcher().renderAllFeatures();
        bufferSource.endBatch();
        //?}
    }

    /** What follows draws with fog buffer i: 0 graded, 1 keeps its colour, 2 keeps it with the rim light. */
    private void use(GpuBufferSlice[] fog, int i) {
        //? if >=26.1 {
        /*mode = i == 0 ? dev.ranastudios.crystal.render.grade.Keep.Mode.GREY
            : i == 1 ? dev.ranastudios.crystal.render.grade.Keep.Mode.KEEP : dev.ranastudios.crystal.render.grade.Keep.Mode.RIM;
        *///?} else {
        RenderSystem.setShaderFog(fog[i]);
        //?}
    }

    /** Draws geometry with a render type, in the current fog group. */
    private void draw(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer r) {
        //? if >=26.1 {
        /*out.submitCustomGeometry(pose, dev.ranastudios.crystal.render.grade.Keep.twin(type, mode), r);
        *///?} else {
        r.render(pose.last(), bufferSource.getBuffer(type));
        //?}
    }

    /** Draws a model (as posed now) with a render type, full bright. */
    private void model(PoseStack pose, net.minecraft.client.model.Model<?> m, RenderType type) {
        //? if >=26.1 {
        /*draw(pose, type, (p, vc) -> {
            PoseStack at = new PoseStack();
            at.last().set(p);
            m.root().render(at, vc, FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        });
        *///?} else {
        m.renderToBuffer(pose, bufferSource.getBuffer(type), FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        //?}
    }

    /** Where items are submitted: the world's feature storage on 1.21.x, the preview's own collector on 26.1. */
    private SubmitNodeCollector items() {
        //? if >=26.1 {
        /*return dev.ranastudios.crystal.render.grade.Keep.collector(out, mode);
        *///?} else {
        return Minecraft.getInstance().gameRenderer.getFeatureRenderDispatcher().getSubmitNodeStorage();
        //?}
    }

    /**
     * One thing for every Aesthetic setting: colourful ground and a zombie
     * (saturation, tint), obsidian with a crystal and an anchor with glowstone
     * (accents), the player (rim light) and every always-colour item next to
     * dirt, which greys. The sky and the inventory strip are drawn by the
     * screen around this.
     */
    private void aesthetic(PoseStack pose, float age, GpuBufferSlice[] fog) {
        pose.translate(0f, -0.2f, 0f);
        pose.scale(0.46f, 0.46f, 0.46f);
        // Back row: the player, the wool, the zombie. Middle: the accent blocks and the crystal. Front: dropped items.

        // Graded like the world: ground, wool, zombie, dirt
        use(fog, 0);
        for (int x = -3; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                PreviewTextures.Face top = (x * 3 + z * 5 & 3) == 0 ? PreviewTextures.Face.STONE : PreviewTextures.Face.GRASS;
                cube(pose, x - 0.5f, -1.5f, z - 0.5f, top, PreviewTextures.Face.STONE, PreviewTextures.Face.STONE);
            }
        }
        cube(pose, -0.5f, -0.5f, -2.5f, PreviewTextures.Face.RED_WOOL, PreviewTextures.Face.RED_WOOL, PreviewTextures.Face.RED_WOOL);
        cube(pose, 0.5f, -0.5f, -2.5f, PreviewTextures.Face.BLUE_WOOL, PreviewTextures.Face.BLUE_WOOL, PreviewTextures.Face.BLUE_WOOL);
        cube(pose, -0.5f, 0.5f, -2.5f, PreviewTextures.Face.BLUE_WOOL, PreviewTextures.Face.BLUE_WOOL, PreviewTextures.Face.BLUE_WOOL);
        humanoid(pose, zombie(), ZOMBIE, 2.4f, -0.5f, -1.9f, -20f);
        item(pose, Stacks.DIRT, 2.75f, -0.5f, 2.15f, age);
        flush();

        // Kept in colour: accent blocks, the crystal, the always-colour items
        use(fog, 1);
        cube(pose, -0.5f, -0.5f, -0.9f, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN, PreviewTextures.Face.OBSIDIAN);
        pose.pushPose();
        pose.translate(0f, 0.5f, -0.4f);
        crystal(pose, age);
        pose.popPose();
        anchor(pose, -1.9f, -0.5f, -0.9f, 3);
        cube(pose, 0.9f, -0.5f, -0.9f, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE, PreviewTextures.Face.GLOWSTONE);
        for (int i = 0; i < Stacks.KEPT.size(); i++) {
            float x = -2.75f + (i % 9) * 0.62f;
            float z = 1.0f + (i / 9) * 0.75f;
            item(pose, Stacks.KEPT.get(i), x, -0.5f, z, age + i * 7);
        }
        flush();

        // The player: in colour with the rim light
        use(fog, 2);
        PlayerSkin skin = skin();
        boolean slim = skin.model() == PlayerModelType.SLIM;
        humanoid(pose, player(slim), skin.body().texturePath(), -2.4f, -0.5f, -1.9f, 20f);
        flush();
        use(fog, 1);
    }

    private void crystal(PoseStack pose, float age) {
        CrystalModel m = CrystalModel.current();
        pose.pushPose();
        if (m == null) {
            vanillaCrystal(pose, age);
        } else {
            pose.translate(0f, -0.15f, 0f);
            CrystalRenderer.draw(m, pose, this::draw, age, FULL_BRIGHT, new Quaternionf());
        }
        pose.popPose();
    }

    /** Minecraft's own end crystal, drawn the way its renderer does. */
    private void vanillaCrystal(PoseStack pose, float age) {
        if (vanillaCrystal == null) {
            vanillaCrystal = new EndCrystalModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.END_CRYSTAL));
        }
        EndCrystalRenderState state = new EndCrystalRenderState();
        state.ageInTicks = age;
        state.showsBottom = false;
        vanillaCrystal.setupAnim(state);
        pose.scale(2f, 2f, 2f);
        pose.translate(0f, -0.5f, 0f);
        model(pose, vanillaCrystal, RenderTypes.entityCutoutNoCull(END_CRYSTAL));
    }

    private ZombieModel<?> zombie() {
        if (zombie == null) {
            zombie = new ZombieModel<>(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.ZOMBIE));
        }
        return zombie;
    }

    private PlayerModel player(boolean slim) {
        if (slim) {
            if (playerSlim == null) {
                playerSlim = new PlayerModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER_SLIM), true);
            }
            return playerSlim;
        }
        if (playerWide == null) {
            playerWide = new PlayerModel(Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER), false);
        }
        return playerWide;
    }

    /** Your own skin: in a world your player's, on the title screen your profile's. */
    private static PlayerSkin skin() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            return mc.player.getSkin();
        }
        return mc.getSkinManager().get(mc.getGameProfile()).getNow(java.util.Optional.empty())
            .orElseGet(() -> DefaultPlayerSkin.get(mc.getGameProfile()));
    }

    /** A humanoid model standing with its feet at (x, y, z), turned by yaw degrees: as an entity renderer draws it. */
    private void humanoid(PoseStack pose, net.minecraft.client.model.Model<?> model, Identifier texture, float x, float y, float z, float yaw) {
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.YP.rotationDegrees(180f - yaw));
        pose.scale(-1f, -1f, 1f);
        pose.translate(0f, -1.501f, 0f);
        model(pose, model, RenderTypes.entityCutoutNoCull(texture));
        pose.popPose();
    }

    /** A dropped item lying at (x, y, z), bobbing and turning like one in the world. */
    private void item(PoseStack pose, ItemStack stack, float x, float y, float z, float age) {
        Minecraft mc = Minecraft.getInstance();
        ItemStackRenderState state = new ItemStackRenderState();
        mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GROUND, null, null, 0);
        pose.pushPose();
        pose.translate(x, y + 0.12f + 0.05f * (float) Math.sin(age * 0.1f), z);
        pose.mulPose(Axis.YP.rotationDegrees(age * 2f));
        // Bigger than in the world, so each one reads in a small preview
        pose.scale(1.6f, 1.6f, 1.6f);
        state.submit(pose, items(), FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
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
        int on = accent;
        float[][] pips = {{-0.17f, -0.17f}, {0.17f, -0.17f}, {0.17f, 0.17f}, {-0.17f, 0.17f}};
        draw(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> {
            for (int i = 0; i < 4; i++) {
                int c = i < charges ? on : dim;
                float cx = x + 0.5f + pips[i][0], cz = z + 0.5f + pips[i][1], h = 0.085f, top = y + 1.003f;
                quadUp(vc, p, cx, top, cz, h, c);
            }
        });
    }

    private void pearl(PoseStack pose, float age) {
        float t = (age % 40f) / 40f;
        boolean cc = PearlRenderer.active();
        int n = 10;
        if (cc && CrystalConfig.on(Settings.PEARL_TRAIL)) {
            draw(pose, RenderTypes.lightning(), (p, trail) -> {
                for (int i = 0; i < n; i++) {
                    float a = Math.max(0f, t - (n - i) * 0.025f), b = Math.max(0f, t - (n - i - 1) * 0.025f);
                    float[] pa = arc(a), pb = arc(b);
                    float fa = (float) i / n, fb = (float) (i + 1) / n;
                    if (b > a) {
                        int ca = ARGB.color((int) (150 * fa * fa), 0xFF2FD3B4), cb = ARGB.color((int) (150 * fb * fb), 0xFF2FD3B4);
                        trail.addVertex(p, pa[0], pa[1] - 0.06f * fa, 0).setColor(ca);
                        trail.addVertex(p, pb[0], pb[1] - 0.06f * fb, 0).setColor(cb);
                        trail.addVertex(p, pb[0], pb[1] + 0.06f * fb, 0).setColor(cb);
                        trail.addVertex(p, pa[0], pa[1] + 0.06f * fa, 0).setColor(ca);
                    }
                }
            });
        }
        float[] at = arc(t);
        if (!cc) {
            // Minecraft's own pearl: the item, facing you, like the thrown-item renderer draws it
            pose.pushPose();
            pose.translate(at[0], at[1] - 0.25f, 0f);
            pose.scale(1.4f, 1.4f, 1.4f);
            item(pose, new ItemStack(Items.ENDER_PEARL), 0f, 0f, 0f, 0f);
            pose.popPose();
            return;
        }
        pose.pushPose();
        pose.translate(at[0], at[1], 0f);
        pose.scale(0.13f, 0.13f, 0.13f);
        CrystalModel.Mesh sphere = CrystalModel.roundedCube(1f, 6);
        float[] d = sphere.data();
        draw(pose, RenderTypes.entitySolid(AnchorPips.WHITE), (p, vc) -> {
            for (int tri = 0; tri < sphere.triangles(); tri++) {
                for (int v = 0; v < 4; v++) {
                    int o = (tri * 3 + Math.min(v, 2)) * 6;
                    int c = ARGB.srgbLerp(0.25f + 0.35f * d[o + 1], 0xFF2FD3B4, 0xFFFFFFFF);
                    vc.addVertex(p, d[o], d[o + 1], d[o + 2]).setColor(c).setUv(0.5f, 0.5f)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(p, d[o + 3], d[o + 4], d[o + 5]);
                }
            }
        });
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
        float x1 = x + 1, y1 = y + 1, z1 = z + 1;
        draw(pose, RenderTypes.entitySolid(top.id()), (p, vc) -> face(vc, p, 0, 1, 0,
            new float[][]{{x, y1, z}, {x, y1, z1}, {x1, y1, z1}, {x1, y1, z}}));
        draw(pose, RenderTypes.entitySolid(bottom.id()), (p, vc) -> face(vc, p, 0, -1, 0,
            new float[][]{{x, y, z1}, {x, y, z}, {x1, y, z}, {x1, y, z1}}));
        draw(pose, RenderTypes.entitySolid(side.id()), (p, s) -> {
            face(s, p, 0, 0, -1, new float[][]{{x1, y1, z}, {x1, y, z}, {x, y, z}, {x, y1, z}});
            face(s, p, 0, 0, 1, new float[][]{{x, y1, z1}, {x, y, z1}, {x1, y, z1}, {x1, y1, z1}});
            face(s, p, -1, 0, 0, new float[][]{{x, y1, z}, {x, y, z}, {x, y, z1}, {x, y1, z1}});
            face(s, p, 1, 0, 0, new float[][]{{x1, y1, z1}, {x1, y, z1}, {x1, y, z}, {x1, y1, z}});
        });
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
