package dev.ranastudios.crystal.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;

import java.util.List;

/** CC's screen palette and drawing helpers. All colours are ARGB. */
public final class Style {
    public static final int OVERLAY = 0xB80B0B0F;
    public static final int PANEL = 0xF0141419;
    public static final int CARD = 0xFF1C1C24;
    public static final int CARD_HOVER = 0xFF252531;
    public static final int BORDER = 0xFF2F2F3B;
    public static final int ACCENT = 0xFF9B5CFF;
    public static final int ACCENT_HOVER = 0xFFAE7BFF;
    public static final int ACCENT_SOFT = 0x339B5CFF;
    public static final int TEXT = 0xFFFFFFFF;
    public static final int TEXT_DIM = 0xFFA3A3B5;
    public static final int TEXT_FAINT = 0xFF5F5F6E;
    public static final int DANGER = 0xFFE5484D;
    public static final int DANGER_HOVER = 0xFFF06368;

    private Style() {}

    /**
     * Draws a CC screen's widgets. CC screens call this instead of Screen.render:
     * some mods (menu reskins) paint a full-screen background at the start of
     * Screen.render, which would cover everything a CC screen drew before its
     * widgets (the server list's rows, dialog panels).
     */
    public static void widgets(GuiGraphics g, List<? extends GuiEventListener> children, int mx, int my, float partialTick) {
        for (GuiEventListener child : children) {
            if (child instanceof Renderable r) {
                r.render(g, mx, my, partialTick);
            }
        }
    }

    /** Filled rect with a 1 px border. */
    /** The settings gear (tools/make_title_art.py): 13 x 13 white pixel art, tinted. */
    public static final net.minecraft.resources.Identifier GEAR = net.minecraft.resources.Identifier.fromNamespaceAndPath("crystal", "icon/gear");
    public static final int GEAR_SIZE = 13;

    /** The gear with its top-left corner at x, y, in colour c. */
    public static void gear(GuiGraphics g, int x, int y, int c) {
        g.blitSprite(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, GEAR, x, y, GEAR_SIZE, GEAR_SIZE, c);
    }

    public static void box(GuiGraphics g, int x, int y, int w, int h, int fill, int border) {
        g.fill(x, y, x + w, y + h, fill);
        g.renderOutline(x, y, w, h, border);
    }

    /**
     * A borderless EditBox placed inside a CC field: call before rendering
     * widgets. The box is drawn 5 px left and 6 px above the text.
     */
    public static void field(GuiGraphics g, net.minecraft.client.gui.components.EditBox box) {
        int x = box.getX() - 5;
        int y = box.getY() - 6;
        box(g, x, y, box.getWidth() + 10, 20, CARD, box.isFocused() ? ACCENT : BORDER);
    }

    /** Makes an EditBox a CC field: no vanilla border, CC text colours. */
    public static net.minecraft.client.gui.components.EditBox field(net.minecraft.client.gui.components.EditBox box) {
        box.setBordered(false);
        box.setTextColor(TEXT);
        return box;
    }

    /** Pin marker: a small diamond, filled when pinned. */
    public static void pin(GuiGraphics g, int cx, int cy, boolean pinned, boolean hovered) {
        int c = pinned ? ACCENT : hovered ? TEXT_DIM : TEXT_FAINT;
        for (int dy = -3; dy <= 3; dy++) {
            int half = 3 - Math.abs(dy);
            if (pinned || Math.abs(dy) == 3) {
                g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, c);
            } else {
                g.fill(cx - half, cy + dy, cx - half + 1, cy + dy + 1, c);
                g.fill(cx + half, cy + dy, cx + half + 1, cy + dy + 1, c);
            }
        }
    }

    /** "1h 12m", "4m", "<1m". */
    public static String duration(long ms) {
        long minutes = ms / 60_000;
        if (minutes < 1) {
            return "<1m";
        }
        return minutes < 60 ? minutes + "m" : minutes / 60 + "h " + minutes % 60 + "m";
    }

    /** "just now", "5 min ago", "3 h ago", "2 days ago", "never". */
    public static String ago(long then, long now) {
        if (then <= 0) {
            return "never";
        }
        long s = Math.max(0, (now - then) / 1000);
        if (s < 60) {
            return "just now";
        }
        if (s < 3600) {
            return s / 60 + " min ago";
        }
        if (s < 86_400) {
            return s / 3600 + " h ago";
        }
        long d = s / 86_400;
        return d == 1 ? "yesterday" : d + " days ago";
    }
}
