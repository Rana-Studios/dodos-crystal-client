package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

/**
 * Crystal mode greys the title panorama; menu reskin mods (Barium Core) draw
 * their own picture over it, which stayed in colour. Any picture another mod
 * draws over (almost) the whole screen while a menu is open is drawn through
 * a grey pipeline instead, fading with the crystal-mode switch like the
 * panorama (D-46). Nothing changes with crystal mode off.
 */
public final class MenuGrey {
    public static final RenderPipeline GREY = RenderPipelines.register(
        RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/gui_grey"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("crystal", "core/gui_grey"))
            .build());

    /** A picture counts as a background when it covers this share of the screen both ways. */
    private static final float COVER = 0.9f;

    private MenuGrey() {}

    public static void init() {}

    /** Whether this blit is another mod's full-screen menu background, in crystal mode. */
    public static boolean applies(GuiGraphics g, RenderPipeline pipeline, Identifier texture, int x, int y, int w, int h) {
        if (pipeline != RenderPipelines.GUI_TEXTURED || CrystalMode.progress() <= 0.0f
            || "crystal".equals(texture.getNamespace()) || Minecraft.getInstance().screen == null) {
            return false;
        }
        Matrix3x2f m = g.pose();
        Vector2f a = m.transformPosition(x, y, new Vector2f());
        Vector2f b = m.transformPosition(x + w, y + h, new Vector2f());
        float cw = Math.abs(b.x - a.x), ch = Math.abs(b.y - a.y);
        return cw >= g.guiWidth() * COVER && ch >= g.guiHeight() * COVER;
    }

    /** The vertex colour that carries the grey amount to gui_grey.fsh (red channel). */
    public static int colour(int vanilla) {
        int amount = Math.round(CrystalMode.progress() * 255);
        return ARGB.color(ARGB.alpha(vanilla), amount, 255, 255);
    }
}
