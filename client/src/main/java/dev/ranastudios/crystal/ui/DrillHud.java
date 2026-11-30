package dev.ranastudios.crystal.ui;

import dev.ranastudios.crystal.compat.Mc;
import dev.ranastudios.crystal.drills.DrillRun;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.ui.anim.Spring;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;

import java.util.List;
import java.util.Locale;

/**
 * The drill HUD: a 3-2-1 countdown in the middle, then a small pill sliding in
 * at the top centre with up to four live stats (10 Hz, from the server). A
 * stat that reaches a new high for the run flashes purple.
 */
public final class DrillHud {
    private static final int MAX_FIELDS = 4;
    private static final long FLASH_MS = 450;
    private static final long POP_MS = 220;

    private static final Spring slide = new Spring(0.0);
    private static long lastFrame;
    private static final long[] flashUntil = new long[MAX_FIELDS];
    private static int lastCount = -1;
    private static long countChanged;

    private DrillHud() {}

    public static void init() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("crystal", "drill_hud"), DrillHud::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        long nanos = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : (nanos - lastFrame) / 1e9;
        lastFrame = nanos;
        PracticeSession.Hud hud = PracticeSession.hud();
        boolean show = PracticeWorlds.playing() != null && !Mc.guiHidden(mc);
        slide.setTarget(show && hud.phase() == PracticeSession.Phase.RUNNING ? 1.0 : 0.0);
        slide.update(dt);
        if (!show) {
            return;
        }
        if (hud.phase() == PracticeSession.Phase.COUNTDOWN) {
            countdown(g, mc.font, hud.countdownTicks(), now);
        } else {
            lastCount = -1;
        }
        if (slide.position() > 0.001) {
            pill(g, mc.font, hud.fields(), (float) slide.position(), now);
        }
    }

    /** Big centred number; each new number pops from 1.6× to 1×. */
    private static void countdown(GuiGraphics g, Font font, int ticks, long now) {
        int n = Math.max(1, (ticks + 19) / 20);
        if (n != lastCount) {
            lastCount = n;
            countChanged = now;
        }
        float t = Math.min(1f, (now - countChanged) / (float) POP_MS);
        float ease = 1f - (1f - t) * (1f - t) * (1f - t);
        float scale = 4f * (1.6f - 0.6f * ease);
        String text = Integer.toString(n);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(g.guiWidth() / 2f, g.guiHeight() / 2f - 30);
        pose.scale(scale, scale);
        g.drawString(font, text, -font.width(text) / 2, -4, ARGB.color((int) (255 * Math.max(0.35f, ease)), Style.TEXT), true);
        pose.popMatrix();
    }

    private static void pill(GuiGraphics g, Font font, List<DrillRun.Field> fields, float p, long now) {
        int n = Math.min(MAX_FIELDS, fields.size());
        if (n == 0) {
            return;
        }
        int[] widths = new int[n];
        int total = 0;
        for (int i = 0; i < n; i++) {
            DrillRun.Field f = fields.get(i);
            String label = Component.translatable(f.label()).getString().toUpperCase(Locale.ROOT);
            widths[i] = Math.max(font.width(label), font.width(f.value())) + 16;
            total += widths[i];
            if (f.record()) {
                flashUntil[i] = now + FLASH_MS;
            }
        }
        int h = 26;
        // Where Crystal Options (HUD tab) put it: x is the pill's centre, y its top edge, in 1/1000 of the screen
        float scale = dev.ranastudios.crystal.config.CrystalConfig.i(dev.ranastudios.crystal.config.Settings.HUD_SCALE) / 100f;
        float cx = g.guiWidth() * dev.ranastudios.crystal.config.CrystalConfig.i(dev.ranastudios.crystal.config.Settings.HUD_X) / 1000f;
        float top = g.guiHeight() * dev.ranastudios.crystal.config.CrystalConfig.i(dev.ranastudios.crystal.config.Settings.HUD_Y) / 1000f;
        // Always fully on screen, 6 px from every edge
        top = Math.clamp(top, 6f, Math.max(6f, g.guiHeight() - h * scale - 6f));
        float halfW = total * scale / 2f;
        cx = Math.clamp(cx, halfW + 6f, Math.max(halfW + 6f, g.guiWidth() - halfW - 6f));
        boolean fromBelow = top + h * scale / 2f > g.guiHeight() / 2f;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, top);
        pose.scale(scale, scale);
        int x = -total / 2;
        // Slides in from the nearer screen edge
        float hidden = fromBelow ? (g.guiHeight() - top) / scale + 2 : -top / scale - h - 2;
        int y = Math.round(hidden * (1f - p));
        int alpha = (int) (255 * Math.min(1f, p * 1.5f));
        Style.box(g, x, y, total, h, ARGB.multiplyAlpha(Style.PANEL, p), ARGB.multiplyAlpha(Style.BORDER, p));
        int col = x;
        for (int i = 0; i < n; i++) {
            DrillRun.Field f = fields.get(i);
            String label = Component.translatable(f.label()).getString().toUpperCase(Locale.ROOT);
            int mid = col + widths[i] / 2;
            g.drawString(font, label, mid - font.width(label) / 2, y + 4, ARGB.color(alpha, Style.TEXT_FAINT), false);
            float flash = Math.max(0f, (flashUntil[i] - now) / (float) FLASH_MS);
            int valueColour = ARGB.color(alpha, ARGB.srgbLerp(flash, Style.TEXT, Style.ACCENT));
            g.drawString(font, f.value(), mid - font.width(f.value()) / 2, y + 15, valueColour, false);
            if (i > 0) {
                g.fill(col, y + 5, col + 1, y + h - 5, ARGB.multiplyAlpha(Style.BORDER, p));
            }
            col += widths[i];
        }
        pose.popMatrix();
    }
}
