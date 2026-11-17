package dev.ranastudios.crystal.render;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;

/**
 * Totem pop styles (DESIGN §Procedural models): vanilla (the big totem),
 * short flash (a gold glow from the screen edges) or ring wave (a ring
 * expanding from the crosshair). Length scales flash and ring; the vanilla
 * animation keeps its own timing.
 */
public final class TotemPop {
    private static final Identifier RING = Identifier.fromNamespaceAndPath("crystal", "textures/misc/ring.png");
    private static final Identifier VIGNETTE = Identifier.fromNamespaceAndPath("crystal", "textures/misc/vignette.png");
    private static final int GOLD = 0xFFFFD84A;
    private static final int GREEN = 0xFF7DE07D;
    private static final long FLASH_MS = 420;
    private static final long RING_MS = 520;

    private static long started;
    private static String style = "";

    private TotemPop() {}

    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("crystal", "totem_pop"), TotemPop::render);
    }

    /** Called instead of vanilla's animation; true when CC drew the pop. */
    public static boolean pop() {
        if (!CrystalMode.on()) {
            return false;
        }
        String s = CrystalConfig.s(Settings.TOTEM_POP);
        if ("vanilla".equals(s)) {
            return false;
        }
        style = s;
        started = Util.getMillis();
        return true;
    }

    private static float length() {
        return CrystalConfig.i(Settings.TOTEM_POP_LENGTH) / 100f;
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        if (started == 0) {
            return;
        }
        if (!drawInto(g, 0, 0, g.guiWidth(), g.guiHeight(), started, style)) {
            started = 0;
        }
    }

    /** The Crystal Options preview: the chosen style inside a box; false once it has finished. */
    public static boolean drawInto(GuiGraphics g, int x, int y, int w, int h, long start) {
        if (start == 0) {
            return false;
        }
        String s = CrystalConfig.s(Settings.TOTEM_POP);
        if ("vanilla".equals(s)) {
            // Vanilla's animation is the big totem; the preview only says so
            return false;
        }
        return drawInto(g, x, y, w, h, start, s);
    }

    private static boolean drawInto(GuiGraphics g, int x, int y, int w, int h, long start, String s) {
        long age = Util.getMillis() - start;
        if ("flash".equals(s)) {
            float t = age / (FLASH_MS * length());
            if (t >= 1f) {
                return false;
            }
            // Fast in, slow out
            float a = t < 0.15f ? t / 0.15f : (1f - (t - 0.15f) / 0.85f);
            a = a * a;
            int c = ARGB.color((int) (200 * a), ARGB.srgbLerp(t, GOLD, GREEN));
            g.blit(RenderPipelines.GUI_TEXTURED, VIGNETTE, x, y, 0, 0, w, h, w, h, c);
        } else {
            float t = age / (RING_MS * length());
            if (t >= 1f) {
                return false;
            }
            float ease = 1f - (1f - t) * (1f - t) * (1f - t);
            int size = (int) (Math.min(w, h) * (0.15f + 1.1f * ease));
            int c = ARGB.color((int) (230 * (1f - t)), ARGB.srgbLerp(t, GOLD, GREEN));
            g.enableScissor(x, y, x + w, y + h);
            g.blit(RenderPipelines.GUI_TEXTURED, RING, x + (w - size) / 2, y + (h - size) / 2, 0, 0, size, size, size, size, c);
            int inner = (int) (size * 0.6f);
            int c2 = ARGB.color((int) (150 * (1f - t) * (1f - t)), GOLD);
            g.blit(RenderPipelines.GUI_TEXTURED, RING, x + (w - inner) / 2, y + (h - inner) / 2, 0, 0, inner, inner, inner, inner, c2);
            g.disableScissor();
        }
        return true;
    }
}
