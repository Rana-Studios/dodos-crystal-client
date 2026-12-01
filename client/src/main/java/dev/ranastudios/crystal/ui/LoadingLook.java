package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;

/**
 * Crystal mode's loading screens (D-73): CC's dark background, the Dodo's Crystal Client logo and a purple
 * progress bar, in place of Mojang's red screen at start-up and on resource reloads, and in place of the
 * panorama behind "Connecting", "Saving world", "Loading terrain" and CC's own Custom-world start. Crystal
 * mode off: vanilla's, untouched.
 */
public final class LoadingLook {
    public static final int BACKGROUND = 0xFF141419;
    /** The logo read straight from CC's jar: the start-up screen shows while resource packs are still loading. */
    private static final Identifier LOGO = Identifier.fromNamespaceAndPath("crystal", "loading_logo");
    private static final int LOGO_W = 256;
    private static final int LOGO_H = 37;
    private static boolean loaded;
    private static boolean broken;

    private LoadingLook() {}

    public static boolean on() {
        return CrystalMode.on();
    }

    /** Screens that only say something is loading. */
    public static boolean loadingScreen(@Nullable Screen screen) {
        return screen instanceof GenericMessageScreen || screen instanceof ProgressScreen || screen instanceof ConnectScreen
            || screen instanceof LevelLoadingScreen || screen instanceof CustomStartScreen;
    }

    /** A loading screen's background: dark, with the logo in the top part (the screens' text sits from the middle down). */
    public static void screenBackground(GuiGraphics g, int width, int height) {
        g.fill(0, 0, width, height, BACKGROUND);
        // Its bottom 12 above "Connecting..." (height / 2 - 50), the highest of the screens' first lines
        float bottom = height / 2f - 62f;
        float s = scale(Math.min(width * 0.6f / LOGO_W, (bottom - 8f) / LOGO_H));
        logo(g, width / 2f, Math.max(4f, bottom - LOGO_H * s), s, 1f);
    }

    /** The logo centred on x, its top at y, {@code scale} GUI pixels per logo pixel. */
    public static void logo(GuiGraphics g, float x, float y, float scale, float alpha) {
        if (!load()) {
            return;
        }
        g.pose().pushMatrix();
        g.pose().translate(x - LOGO_W * scale / 2f, y);
        g.pose().scale(scale, scale);
        g.blit(RenderPipelines.GUI_TEXTURED, LOGO, 0, 0, 0f, 0f, LOGO_W, LOGO_H, LOGO_W, LOGO_H, LOGO_W, LOGO_H, ARGB.white(alpha));
        g.pose().popMatrix();
    }

    /** The start-up / reload screen's logo, centred where Mojang's stood, about as wide as Mojang's. */
    public static void overlayLogo(GuiGraphics g, int width, int height, float mojangWidth, float alpha) {
        float s = scale(Math.min(width * 0.8f, mojangWidth * 1.3f) / LOGO_W);
        logo(g, width / 2f, height / 2f - LOGO_H * s / 2f, s, alpha);
    }

    /** CC's progress bar: a dark track, the done part purple. */
    public static void bar(GuiGraphics g, int x0, int y0, int x1, int y1, float progress, float alpha) {
        int a = Math.round(alpha * 255f);
        g.fill(x0, y0, x1, y1, ARGB.color(a, Style.BORDER));
        int done = x0 + 1 + Math.round((x1 - x0 - 2) * Math.clamp(progress, 0f, 1f));
        g.fill(x0 + 1, y0 + 1, done, y1 - 1, ARGB.color(a, Style.ACCENT));
    }

    /** Whole screen pixels per logo pixel, so the pixel art stays sharp; never under one screen pixel. */
    private static float scale(float fit) {
        float gui = (float) Minecraft.getInstance().getWindow().getGuiScale();
        return Math.max(1f, (float) Math.floor(fit * gui)) / gui;
    }

    private static boolean load() {
        if (loaded || broken) {
            return loaded;
        }
        try (InputStream in = LoadingLook.class.getResourceAsStream("/assets/crystal/textures/gui/title/logo.png")) {
            if (in == null) {
                broken = true;
                return false;
            }
            NativeImage img = NativeImage.read(in);
            Minecraft.getInstance().getTextureManager().register(LOGO, new DynamicTexture(() -> "Crystal loading logo", img));
            loaded = true;
        } catch (Exception e) {
            broken = true;
        }
        return loaded;
    }
}
