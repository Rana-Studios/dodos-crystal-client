package dev.ranastudios.crystal.ui;

import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.custom.CustomServer;
import dev.ranastudios.crystal.practice.custom.CustomWorlds;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/**
 * While a Custom world's server boots (D-59): one line saying what's happening (finding Paper,
 * downloading it, starting the server), then it joins by itself. Cancel stops the server.
 */
public final class CustomStartScreen extends Screen {
    private final WorldStore.Entry entry;
    private final Supplier<Screen> back;
    private long opened;
    private boolean joining;

    public CustomStartScreen(WorldStore.Entry entry, Supplier<Screen> back) {
        super(Component.translatable("crystal.custom.starting.title"));
        this.entry = entry;
        this.back = back;
    }

    @Override
    protected void init() {
        opened = opened == 0 ? System.currentTimeMillis() : opened;
        addRenderableWidget(new CButton(width / 2 - 50, height / 2 + 30, 100, 20, Component.translatable("gui.cancel"), b -> {
            CustomWorlds.stopAsync();
            minecraft.setScreen(back.get());
        }));
    }

    @Override
    public void tick() {
        CustomServer s = CustomWorlds.server();
        if (!joining && s != null && s.state() == CustomServer.State.READY) {
            joining = true;
            CustomWorlds.join(entry, back.get());
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        g.drawCenteredString(font, Component.literal(entry.meta().name), width / 2, height / 2 - 34, Style.TEXT);
        String failure = CustomWorlds.failure();
        if (failure != null) {
            g.drawCenteredString(font, Component.translatable("crystal.custom.status.failed"), width / 2, height / 2 - 14, 0xFFE5484D);
            int y = height / 2;
            for (var line : font.split(Component.literal(failure), Math.min(400, width - 40))) {
                g.drawCenteredString(font, line, width / 2, y, Style.TEXT_DIM);
                y += 10;
            }
            return;
        }
        long secs = (System.currentTimeMillis() - opened) / 1000;
        g.drawCenteredString(font, Component.translatable(CustomWorlds.status()), width / 2, height / 2 - 14, Style.TEXT);
        g.drawCenteredString(font, Component.translatable("crystal.custom.starting.hint", secs), width / 2, height / 2, Style.TEXT_DIM);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }
}
