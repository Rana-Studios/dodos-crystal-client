package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Dark GUIs (Crystal Options, Aesthetic): vanilla's containers and widgets
 * drawn in CC's dark palette. Done while drawing, with a pipeline that remaps
 * vanilla's greys (gui_dark.fsh), so no texture is replaced, resource packs
 * keep working and switching is instant.
 */
public final class DarkGui {
    public static final RenderPipeline DARK = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/gui_dark"))
            .withFragmentShader(dev.ranastudios.crystal.compat.Mc.shader("core/gui_dark"))
            .build());
    public static final RenderPipeline DARK_HOT = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/gui_dark_hot"))
            .withFragmentShader(dev.ranastudios.crystal.compat.Mc.shader("core/gui_dark"))
            .withShaderDefine("HOT")
            .build());

    /** Vanilla's container title grey. */
    private static final int TITLE_GREY = 0xFF404040;

    private DarkGui() {}

    public static void init() {}

    public static boolean on() {
        return CrystalMode.on() && CrystalConfig.on(Settings.DARK_GUIS);
    }

    /** The pipeline for a GUI sprite: widgets and container parts go dark. */
    public static RenderPipeline sprite(RenderPipeline pipeline, Identifier sprite) {
        if (pipeline != RenderPipelines.GUI_TEXTURED || !"minecraft".equals(sprite.getNamespace()) || !on()) {
            return pipeline;
        }
        String p = sprite.getPath();
        if (p.startsWith("widget/") || p.startsWith("container/") || p.startsWith("recipe_book/")) {
            return p.endsWith("_highlighted") ? DARK_HOT : DARK;
        }
        return pipeline;
    }

    /** The pipeline for a whole GUI texture: vanilla's container backgrounds go dark. */
    public static RenderPipeline texture(RenderPipeline pipeline, Identifier texture) {
        if (pipeline != RenderPipelines.GUI_TEXTURED || !"minecraft".equals(texture.getNamespace()) || !on()) {
            return pipeline;
        }
        return texture.getPath().startsWith("textures/gui/container/") ? DARK : pipeline;
    }

    /** Container titles: dark grey on a dark panel would vanish. */
    public static int textColour(int colour) {
        if (colour == TITLE_GREY && on() && Minecraft.getInstance().screen instanceof AbstractContainerScreen<?>) {
            return Style.TEXT_DIM;
        }
        return colour;
    }
}
