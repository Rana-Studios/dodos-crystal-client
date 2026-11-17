package dev.ranastudios.crystal.ui;

import dev.ranastudios.crystal.mp.Reconnect;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Util;

import java.util.List;

/**
 * The auto-reconnect countdown (DESIGN §Auto-reconnect): why the connection
 * dropped, the seconds left, which try this is, and Reconnect now / Cancel.
 */
public final class ReconnectScreen extends Screen {
    private static final int W = 300;

    private final Screen parent;
    private final ServerData server;
    private final Component reason;
    private final long delayMs;
    private final int attempt;
    private final int max;
    private final long shownAt = Util.getMillis();
    private boolean done;

    public ReconnectScreen(Screen parent, ServerData server, Component reason, long delaySeconds, int attempt, int max) {
        super(Component.translatable("crystal.reconnect.title"));
        this.parent = parent;
        this.server = server;
        this.reason = reason;
        this.delayMs = delaySeconds * 1000;
        this.attempt = attempt;
        this.max = max;
    }

    @Override
    protected void init() {
        int left = (width - W) / 2;
        int y = height / 2 + 48;
        addRenderableWidget(new CButton(left, y, (W - 4) / 2, 20, Component.translatable("crystal.reconnect.now"), CButton.Kind.PRIMARY,
            b -> reconnect()));
        addRenderableWidget(new CButton(left + (W - 4) / 2 + 4, y, W - (W - 4) / 2 - 4, 20, Component.translatable("gui.cancel"),
            b -> onClose()));
    }

    private void reconnect() {
        if (done) {
            return;
        }
        done = true;
        Reconnect.retry(() -> ConnectScreen.startConnecting(parent, minecraft, ServerAddress.parseString(server.ip), server, false, null));
    }

    public long secondsLeft() {
        return Math.max(0, (delayMs - (Util.getMillis() - shownAt) + 999) / 1000);
    }

    @Override
    public void tick() {
        if (!done && Util.getMillis() - shownAt >= delayMs) {
            reconnect();
        }
    }

    @Override
    public void onClose() {
        Reconnect.stop();
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        renderPanorama(g, partialTick);
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        int left = (width - W) / 2;
        int top = height / 2 - 70;
        Style.box(g, left - 12, top - 12, W + 24, 154, Style.PANEL, Style.BORDER);
        g.drawCenteredString(font, title, width / 2, top, Style.TEXT);
        g.drawCenteredString(font, Component.literal(server.name).withColor(Style.TEXT_DIM), width / 2, top + 14, Style.TEXT_DIM);
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(reason, W);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawCenteredString(font, lines.get(i), width / 2, top + 32 + i * 10, Style.TEXT_FAINT);
        }
        // The countdown: a big number and a bar that empties
        long left0 = secondsLeft();
        String n = Long.toString(left0);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(width / 2f, top + 76);
        pose.scale(2.5f, 2.5f);
        g.drawString(font, n, -font.width(n) / 2, -4, Style.ACCENT, false);
        pose.popMatrix();
        float p = Math.clamp((Util.getMillis() - shownAt) / (float) Math.max(1, delayMs), 0f, 1f);
        g.fill(left, top + 94, left + W, top + 96, Style.BORDER);
        g.fill(left, top + 94, left + Math.round(W * (1f - p)), top + 96, ARGB.multiplyAlpha(Style.ACCENT, 1f));
        g.drawCenteredString(font, Component.translatable("crystal.reconnect.attempt", attempt, max), width / 2, top + 102, Style.TEXT_DIM);
        Style.widgets(g, children(), mx, my, partialTick);
    }
}
