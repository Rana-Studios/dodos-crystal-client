package dev.ranastudios.crystal.ui.anim;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.ConfirmDialog;
import dev.ranastudios.crystal.ui.CrystalOptionsScreen;
import dev.ranastudios.crystal.ui.CustomStartScreen;
import dev.ranastudios.crystal.ui.ReconnectScreen;
import dev.ranastudios.crystal.ui.ResultsScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Moving between CC's screens in crystal mode (D-73): a deeper screen comes in from the right while the one
 * it came from leaves to the left, and going back does the reverse. Only the screens' contents move; the
 * panorama and the dark overlay behind them stay put, so the two pages share one background. Pop-ups (a
 * confirm box, a name box) rise into place instead. Screens with an entrance of their own (the results card,
 * Crystal Options' slide-up) and screens outside CC (except the crystal title) are left alone.
 */
public final class ScreenSwipe {
    private static final long SWIPE_MS = 260;
    private static final long RISE_MS = 160;
    private static final int RISE = 12;

    /** The screens that led to the one open now, oldest first: going to one of them is going back. */
    private static final List<Screen> TRAIL = new ArrayList<>();
    private static @Nullable Screen from;
    private static @Nullable Screen to;
    /** 1: the new screen comes in from the right; -1: from the left; 0: a pop-up rising. */
    private static int direction;
    private static long start = -1;

    private ScreenSwipe() {}

    /** Called as Minecraft switches screens, before the new one is set. */
    public static void start(@Nullable Screen old, @Nullable Screen next) {
        to = null;
        from = null;
        if (old == null || next == null || old == next || !CrystalMode.on()) {
            TRAIL.clear();
            return;
        }
        if (popup(next)) {
            to = next;
            direction = 0;
            start = Util.getMillis();
            return;
        }
        if (popup(old)) {
            // Closing a pop-up: back to the screen under it, no movement
            return;
        }
        if (!page(old) || !page(next)) {
            TRAIL.clear();
            return;
        }
        int back = indexOf(next);
        if (back >= 0) {
            direction = -1;
            TRAIL.subList(back, TRAIL.size()).clear();
        } else {
            direction = 1;
            TRAIL.add(old);
        }
        from = old;
        to = next;
        start = Util.getMillis();
    }

    /** Draws {@code screen}'s contents (its background is already drawn), moved while it is coming in. */
    public static void render(Screen screen, GuiGraphics g, int mx, int my, float partialTick, Runnable original) {
        if (screen != to || start < 0) {
            original.run();
            return;
        }
        long t = Util.getMillis() - start;
        long length = direction == 0 ? RISE_MS : SWIPE_MS;
        if (t >= length) {
            to = null;
            from = null;
            original.run();
            return;
        }
        float q = ease(t / (float) length);
        if (direction == 0) {
            g.pose().pushMatrix();
            g.pose().translate(0f, (1f - q) * RISE);
            original.run();
            g.pose().popMatrix();
            return;
        }
        float width = g.guiWidth();
        float newX = direction * (1f - q) * width;
        float oldX = -direction * q * width;
        Screen old = from;
        if (old != null) {
            g.pose().pushMatrix();
            g.pose().translate(oldX, 0f);
            old.render(g, mx - Math.round(oldX), my, partialTick);
            g.pose().popMatrix();
        }
        g.pose().pushMatrix();
        g.pose().translate(newX, 0f);
        original.run();
        g.pose().popMatrix();
    }

    private static float ease(float t) {
        // Ease-out cubic: fast start, soft landing
        float u = 1f - Math.clamp(t, 0f, 1f);
        return 1f - u * u * u;
    }

    private static int indexOf(Screen s) {
        for (int i = 0; i < TRAIL.size(); i++) {
            if (TRAIL.get(i) == s) {
                return i;
            }
        }
        return -1;
    }

    private static boolean popup(Screen s) {
        return s instanceof ConfirmDialog || s.getClass().getName().equals("dev.ranastudios.crystal.ui.KitsScreen$NameDialog");
    }

    /** A full CC screen that swipes: CC's own (not ones with an entrance of their own), or the crystal title. */
    private static boolean page(Screen s) {
        if (s instanceof TitleScreen) {
            return true;
        }
        return s.getClass().getName().startsWith("dev.ranastudios.crystal.ui.")
            && !(s instanceof ResultsScreen || s instanceof CrystalOptionsScreen || s instanceof CustomStartScreen || s instanceof ReconnectScreen);
    }
}
