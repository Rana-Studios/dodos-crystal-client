package dev.ranastudios.crystal.ui;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.drills.Drill;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.drills.Drills;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldStore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Esc menu → Drill: restart the run, or change the drill's settings and restart
 * with them. Settings changed here are saved to the world.
 */
public final class DrillScreen extends Screen {
    /** Settings changed here but not saved yet, kept while the form is laid out again. */
    private com.google.gson.@org.jspecify.annotations.Nullable JsonObject pending;

    private static final int W = 240;

    private final Screen parent;
    private @Nullable SettingsForm form;
    private int top, panelH;

    public DrillScreen(Screen parent) {
        super(Component.translatable("crystal.drillmenu.title"));
        dev.ranastudios.crystal.compat.Mc.bindItems();
        this.parent = parent;
    }

    private static @Nullable Drill drill() {
        WorldStore.Entry e = PracticeWorlds.playing();
        return e == null ? null : Drills.get(e.meta().preset).filter(Drill::built).orElse(null);
    }

    @Override
    protected void init() {
        Drill drill = drill();
        WorldStore.Entry e = PracticeWorlds.playing();
        form = drill != null && e != null ? new SettingsForm(drill.settings(), pending != null ? pending : e.meta().settings) : null;
        if (form != null) {
            SettingsForm f = form;
            form.onChange(() -> {
                pending = f.values();
                rebuildWidgets();
            });
        }
        int formH = form == null || form.isEmpty() ? 14 : form.height();
        panelH = 34 + formH + 8 + 24 + 24 + 10;
        top = (height - panelH) / 2;
        int left = (width - W) / 2;
        if (form != null) {
            form.layout(left + 12, top + 32, W - 24).forEach(this::addRenderableWidget);
        }
        int by = top + 34 + formH + 8;
        CButton restart = addRenderableWidget(new CButton(left + 12, by, W - 24, 20,
            Component.translatable("crystal.drillmenu.restart"), CButton.Kind.PRIMARY, b -> restart()));
        restart.active = drill != null;
        addRenderableWidget(new CButton(left + 12, by + 24, W - 24, 20, Component.translatable("gui.back"), b -> onClose()));
    }

    /** Saves changed settings to the world, restarts on the server thread, back to the game. */
    private void restart() {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return;
        }
        JsonObject values = form == null ? new JsonObject() : form.values();
        WorldStore.Entry e = PracticeWorlds.playing();
        boolean changed = form != null && e != null && !values.equals(e.meta().settings);
        if (changed) {
            PracticeWorlds.saveSettings(values);
        }
        JsonObject send = changed ? values : null;
        server.execute(() -> {
            DrillManager m = DrillManager.get();
            if (m != null) {
                m.restart(send);
            }
        });
        minecraft.setScreen(null);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        int left = (width - W) / 2;
        Style.box(g, left, top, W, panelH, Style.PANEL, Style.BORDER);
        Drill drill = drill();
        Component name = drill != null ? Component.translatable(drill.key()) : Component.translatable("crystal.drillmenu.none");
        g.drawString(font, title, left + 12, top + 10, Style.TEXT_FAINT, false);
        g.drawString(font, name, left + 12, top + 20, Style.TEXT, false);
        if (form == null || form.isEmpty()) {
            g.drawString(font, Component.translatable("crystal.edit.settings.none"), left + 12, top + 36, Style.TEXT_FAINT, false);
        } else {
            form.render(g);
        }
        Style.widgets(g, children(), mx, my, partialTick);
    }
}
