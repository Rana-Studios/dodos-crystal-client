package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.drills.DrillRun;
import dev.ranastudios.crystal.drills.Rank;
import dev.ranastudios.crystal.ui.anim.Spring;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.Util;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The results card (DESIGN §Results screen): the world blurs and the card
 * slides up on the toggle's spring, the score counts up with ticks rising in
 * pitch, the rank stamp punches in (1.4× to 1×) with a sound per tier, then
 * the stats fade in. Input is locked until the stamp lands; a click skips the
 * count-up. Space = try again, but only on a press that starts after the
 * screen opened, so a held jump never triggers it.
 */
public final class ResultsScreen extends Screen {
    private static final int W = 300;
    /** The card's height with up to four stat rows; more rows make it taller (D-73). */
    private static final int MIN_H = 222;
    private static final int STATS_Y = 96;
    private static final int STAT_ROW = 12;
    private static final long COUNT_START = 380;
    private static final long COUNT_MS = 1100;
    private static final long PUNCH_MS = 170;
    private static final long STATS_FADE = 320;
    private static final int ORANGE = 0xFFFF8A3D;

    private record Particle(float x, float y, float vx, float vy, int colour) {}

    private final String drillKey;
    private final int score;
    private final Rank rank;
    private final List<DrillRun.Stat> stats;
    private final @org.jspecify.annotations.Nullable String headline;
    /** Best before this run; -1 = first finished run. */
    private final int previousBest;
    /** Last runs, oldest first, this one included. */
    private final List<Integer> recent;
    /** AI Combat: a win or a loss in place of the score (D-48); null for drills with a score. */
    private final @org.jspecify.annotations.Nullable Boolean won;

    private final Spring card = new Spring(0.0);
    private final long opened = Util.getMillis();
    private long lastFrame;
    private long stampAt = -1;
    private int shown;
    private boolean spaceUpSinceOpen;
    private final List<Particle> particles = new ArrayList<>();
    private final RandomSource random = RandomSource.create();
    private final List<CButton> locked = new ArrayList<>();

    public ResultsScreen(String drill, int score, List<DrillRun.Stat> stats, int previousBest, List<Integer> recent) {
        this(drill, score, stats, previousBest, recent, null);
    }

    public ResultsScreen(String drill, int score, List<DrillRun.Stat> stats, int previousBest, List<Integer> recent,
                         @org.jspecify.annotations.Nullable Boolean won) {
        this(drill, score, stats, previousBest, recent, won, null);
    }

    /** {@code headline}: a translation key shown big in place of WIN/LOSS (CCC's winner). */
    public ResultsScreen(String drill, int score, List<DrillRun.Stat> stats, int previousBest, List<Integer> recent,
                         @org.jspecify.annotations.Nullable Boolean won, @org.jspecify.annotations.Nullable String headline) {
        super(Component.translatable("crystal.results.title"));
        this.headline = headline;
        this.drillKey = "crystal.drill." + drill;
        this.score = score;
        this.rank = Rank.of(score);
        this.stats = List.copyOf(stats);
        this.previousBest = previousBest;
        this.recent = List.copyOf(recent);
        this.won = won;
        card.setTarget(1.0);
    }

    // Read by the dev self test
    public int score() {
        return score;
    }

    /** AI Combat: true = win, false = loss, null = a scored drill. */
    public @org.jspecify.annotations.Nullable Boolean won() {
        return won;
    }

    public int previousBest() {
        return previousBest;
    }

    public String stat(String label) {
        return stats.stream().filter(s -> s.label().equals(label)).map(DrillRun.Stat::value).findFirst().orElse("");
    }

    /** Milliseconds since the rank stamp landed; -1 before. */
    public long stampLandedMillis() {
        return stamped() ? Util.getMillis() - stampAt : -1;
    }

    private boolean newBest() {
        return score > previousBest;
    }

    private boolean stamped() {
        return stampAt >= 0;
    }

    @Override
    protected void init() {
        locked.clear();
        int left = (width - W) / 2;
        int top = (height - cardH()) / 2;
        // Try again is wider: its label carries the Space hint
        int bw = (W - 32 - 120) / 2;
        int by = top + cardH() - 30;
        locked.add(addRenderableWidget(new CButton(left + 12, by, 120, 20, Component.translatable("crystal.results.again"),
            CButton.Kind.PRIMARY, b -> again())));
        locked.add(addRenderableWidget(new CButton(left + 136, by, bw, 20, Component.translatable("crystal.results.settings"),
            b -> minecraft.setScreen(new DrillScreen(this)))));
        locked.add(addRenderableWidget(new CButton(left + 140 + bw, by, W - 152 - bw, 20, Component.translatable("crystal.results.leave"),
            b -> minecraft.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE))));
        for (CButton b : locked) {
            b.active = stamped();
        }
    }

    private void again() {
        var server = minecraft.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                DrillManager m = DrillManager.get();
                if (m != null) {
                    m.restart(null);
                }
            });
        }
        minecraft.setScreen(null);
    }

    private void stamp(long now) {
        if (stamped()) {
            return;
        }
        stampAt = now;
        shown = score;
        for (CButton b : locked) {
            b.active = true;
        }
        if (won != null) {
            minecraft.getSoundManager().play(won
                ? SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 0.8f)
                : SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.6f));
            return;
        }
        var sound = switch (rank) {
            case BAD -> SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_BASS, 0.8f);
            case OKAY -> SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HAT, 1.0f);
            case GOOD -> SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.0f);
            case GREAT -> SimpleSoundInstance.forUI(SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 1.0f);
            case INSANE -> SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.2f, 0.6f);
            case UNREAL -> SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 0.8f);
        };
        minecraft.getSoundManager().play(sound);
        if (rank == Rank.UNREAL) {
            for (int i = 0; i < 48; i++) {
                float a = random.nextFloat() * Mth.TWO_PI;
                float v = 1.5f + random.nextFloat() * 3.5f;
                particles.add(new Particle(0, 0, Mth.cos(a) * v, Mth.sin(a) * v - 2.0f, i % 2 == 0 ? ORANGE : Style.ACCENT));
            }
        }
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!stamped()) {
            // A click skips the count-up; nothing else until the stamp lands
            stamp(Util.getMillis());
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) {
            if (stamped() && spaceUpSinceOpen) {
                again();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == InputConstants.KEY_SPACE) {
            spaceUpSinceOpen = true;
        }
        return super.keyReleased(event);
    }

    @Override
    public void added() {
        super.added();
        // Space not held when the screen opens: the next press is already a fresh one
        //? if >=26.1 {
        /*spaceUpSinceOpen = !InputConstants.isKeyDown(InputConstants.KEY_SPACE);
        *///?} else {
        spaceUpSinceOpen = !InputConstants.isKeyDown(minecraft.getWindow(), InputConstants.KEY_SPACE);
        //?}
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        renderBlurredBackground(g);
        g.fill(0, 0, width, height, 0x88000000);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        long now = Util.getMillis();
        long nanos = System.nanoTime();
        card.update(lastFrame == 0 ? 0 : (nanos - lastFrame) / 1e9);
        lastFrame = nanos;
        long t = now - opened;

        // A fight has no count-up: the outcome lands when the card is up
        if (won != null && !stamped() && t >= COUNT_START) {
            stamp(now);
        }
        // Count-up, ease-out; ticks rise in pitch every 5 points
        if (!stamped()) {
            float c = Math.clamp((t - COUNT_START) / (float) COUNT_MS, 0f, 1f);
            int value = Math.round(score * (1f - (1f - c) * (1f - c) * (1f - c)));
            if (value / 5 > shown / 5 || (value > shown && value == score)) {
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING.value(), 0.5f + 1.5f * value / 100f, 0.35f));
            }
            shown = value;
            if (c >= 1f) {
                stamp(now);
            }
        }

        float slide = (float) card.position();
        int left = (width - W) / 2;
        int H = cardH();
        int top = (height - H) / 2 + Math.round((1f - slide) * 60);
        // Unreal: a light shake right after the stamp
        if (rank == Rank.UNREAL && stamped() && now - stampAt < 450) {
            float k = 1f - (now - stampAt) / 450f;
            left += Math.round((random.nextFloat() - 0.5f) * 5 * k);
            top += Math.round((random.nextFloat() - 0.5f) * 5 * k);
        }
        int a = (int) (255 * Math.clamp(slide * 1.4f, 0f, 1f));
        Style.box(g, left, top, W, H, ARGB.multiplyAlpha(Style.PANEL, a / 255f), ARGB.multiplyAlpha(Style.BORDER, a / 255f));

        g.drawString(font, Component.translatable("crystal.results.title"), left + 14, top + 12, ARGB.color(a, Style.TEXT_FAINT), false);
        g.drawString(font, Component.translatable(drillKey), left + 14, top + 22, ARGB.color(a, Style.TEXT), false);

        // Score, big
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(left + 14, top + 42);
        pose.scale(4f, 4f);
        if (headline != null) {
            String text = Component.translatable(headline).getString().toUpperCase(Locale.ROOT);
            // Scaled down until it fits the card
            float fit = Math.min(1.0f, (W - 28) / (4.0f * font.width(text)));
            pose.scale(fit, fit);
            g.drawString(font, text, 0, 0, ARGB.color(a, Style.ACCENT), false);
        } else if (won != null) {
            String outcome = Component.translatable(won ? "crystal.results.win" : "crystal.results.loss").getString().toUpperCase(Locale.ROOT);
            g.drawString(font, outcome, 0, 0, ARGB.color(a, won ? Style.ACCENT : 0xFFE5484D), false);
        } else {
            g.drawString(font, Integer.toString(shown), 0, 0, ARGB.color(a, Style.TEXT), false);
        }
        pose.popMatrix();
        if (scored()) {
            g.drawString(font, Component.translatable("crystal.results.score"), left + 14, top + 78, ARGB.color(a, Style.TEXT_FAINT), false);
        }

        if (stamped() && scored()) {
            renderStamp(g, left + W - 82, top + 56, now);
            renderParticles(g, left + W - 82, top + 56, now);
        }

        // Stats and personal best fade in after the stamp
        float fade = stamped() ? Math.clamp((now - stampAt - 150) / (float) STATS_FADE, 0f, 1f) : 0f;
        int sa = (int) (255 * fade);
        if (sa > 4) {
            int sy = top + STATS_Y;
            int cols = columns();
            int colW = (W - 28) / cols;
            for (int i = 0; i < stats.size(); i++) {
                DrillRun.Stat s = stats.get(i);
                int sx = left + 14 + (i % cols) * colW;
                int yy = sy + (i / cols) * STAT_ROW;
                // The value always shows whole; a label too long for what's left is cut short
                int valueW = font.width(s.value());
                String label = Component.translatable(s.label()).getString();
                int room = colW - 10 - valueW - 6;
                if (font.width(label) > room) {
                    label = font.plainSubstrByWidth(label, Math.max(0, room - font.width("..."))) + "...";
                }
                g.drawString(font, label, sx, yy, ARGB.color(sa, Style.TEXT_DIM), false);
                g.drawString(font, s.value(), sx + colW - 10 - valueW, yy, ARGB.color(sa, Style.TEXT), false);
            }
            // Under the stat rows: best on the left, last runs on the right
            if (scored()) {
                int below = sy + rows() * STAT_ROW;
                renderBest(g, left + 14, below + 18, sa);
                renderSparkline(g, left + W - 14 - 90, below + 8, 90, 22, sa);
            }
        }
        Style.widgets(g, children(), mx, my, partialTick);
    }

    /** A drill with a score: not AI Combat's WIN / LOSS, not CCC's winner headline (those have no stamp, best or last runs). */
    private boolean scored() {
        return won == null && headline == null;
    }

    /** Two columns, unless a label and its value don't fit half the card: then one per row. */
    private int columns() {
        int half = (W - 28) / 2;
        for (DrillRun.Stat s : stats) {
            if (font.width(Component.translatable(s.label())) + font.width(s.value()) + 18 > half) {
                return 1;
            }
        }
        return 2;
    }

    private int rows() {
        int cols = columns();
        return (stats.size() + cols - 1) / cols;
    }

    /** Tall enough for every stat row, then best and last runs (scored drills), then the buttons. */
    private int cardH() {
        return Math.max(MIN_H, STATS_Y + rows() * STAT_ROW + (scored() ? 30 : 0) + 48);
    }

    private int rankColour(long now) {
        return switch (rank) {
            case BAD -> 0xFF7A7A86;
            case OKAY -> 0xFFB8B8C4;
            case GOOD -> Style.TEXT;
            case GREAT, INSANE -> Style.ACCENT;
            // Orange-purple shimmer
            case UNREAL -> ARGB.srgbLerp(0.5f + 0.5f * Mth.sin(now / 160f), ORANGE, Style.ACCENT);
        };
    }

    private void renderStamp(GuiGraphics g, int cx, int cy, long now) {
        float p = Math.clamp((now - stampAt) / (float) PUNCH_MS, 0f, 1f);
        float scale = 2.6f * (1.4f - 0.4f * (1f - (1f - p) * (1f - p)));
        String text = Component.translatable(rank.key()).getString().toUpperCase(Locale.ROOT);
        int colour = rankColour(now);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate(-0.14f);
        pose.scale(scale, scale);
        int w = font.width(text);
        if (rank == Rank.INSANE || rank == Rank.UNREAL) {
            // Glow: the text again, faint, a pixel around
            int glow = ARGB.multiplyAlpha(colour, 0.35f + 0.25f * Mth.sin(now / 200f));
            for (int[] o : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                g.drawString(font, text, -w / 2 + o[0], -4 + o[1], glow, false);
            }
        }
        g.renderOutline(-w / 2 - 4, -8, w + 8, 16, ARGB.multiplyAlpha(colour, 0.8f));
        g.drawString(font, text, -w / 2, -4, colour, false);
        pose.popMatrix();
    }

    private void renderParticles(GuiGraphics g, int cx, int cy, long now) {
        float t = (now - stampAt) / 1000f;
        if (particles.isEmpty() || t > 1.4f) {
            return;
        }
        float frames = t * 60f;
        for (Particle pt : particles) {
            float x = cx + pt.x() + pt.vx() * frames;
            float y = cy + pt.y() + pt.vy() * frames + 0.08f * frames * frames;
            int alpha = (int) (255 * Math.max(0f, 1f - t / 1.4f));
            g.fill((int) x, (int) y, (int) x + 2, (int) y + 2, ARGB.color(alpha, pt.colour()));
        }
    }

    private void renderBest(GuiGraphics g, int x, int y, int alpha) {
        if (newBest()) {
            Component text = Component.translatable("crystal.results.newpb");
            int w = font.width(text) + 10;
            g.fill(x, y - 2, x + w, y + 10, ARGB.color(alpha, Style.ACCENT));
            g.drawString(font, text, x + 5, y, ARGB.color(alpha, Style.TEXT), false);
        } else {
            int diff = score - previousBest;
            String text = Component.translatable("crystal.results.pb", previousBest).getString()
                + "  (" + (diff >= 0 ? "+" : "") + diff + ")";
            g.drawString(font, text, x, y, ARGB.color(alpha, Style.TEXT_DIM), false);
        }
    }

    /** Last runs as a line, oldest left; this run's dot is purple. */
    private void renderSparkline(GuiGraphics g, int x, int y, int w, int h, int alpha) {
        Component label = Component.translatable("crystal.results.recent");
        g.drawString(font, label, x - font.width(label) - 8, y + h / 2 - 4, ARGB.color(alpha, Style.TEXT_FAINT), false);
        int n = recent.size();
        if (n == 0) {
            return;
        }
        int line = ARGB.color(alpha, Style.TEXT_DIM);
        int prevX = 0, prevY = 0;
        for (int i = 0; i < n; i++) {
            int px = n == 1 ? x + w / 2 : x + i * (w - 3) / (n - 1);
            int py = y + h - 3 - recent.get(i) * (h - 3) / 100;
            if (i > 0) {
                segment(g, prevX + 1, prevY + 1, px + 1, py + 1, line);
            }
            prevX = px;
            prevY = py;
        }
        for (int i = 0; i < n; i++) {
            int px = n == 1 ? x + w / 2 : x + i * (w - 3) / (n - 1);
            int py = y + h - 3 - recent.get(i) * (h - 3) / 100;
            g.fill(px, py, px + 3, py + 3, ARGB.color(alpha, i == n - 1 ? Style.ACCENT : Style.TEXT));
        }
    }

    private static void segment(GuiGraphics g, int x0, int y0, int x1, int y1, int colour) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int s = 0; s <= steps; s++) {
            int x = x0 + (steps == 0 ? 0 : (x1 - x0) * s / steps);
            int y = y0 + (steps == 0 ? 0 : (y1 - y0) * s / steps);
            g.fill(x, y, x + 1, y + 1, colour);
        }
    }
}
