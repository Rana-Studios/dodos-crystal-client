package dev.ranastudios.crystal.ui;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.Drill;
import dev.ranastudios.crystal.drills.Drills;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;

/**
 * Create a practice world, or edit one. Left: name, ruleset, the drill's
 * settings (generated from its schema), advanced. Right: the preset grid
 * (create) or the world's preset (edit; a world keeps its drill).
 */
public final class WorldEditScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_NAME = 32;
    private static final int TILE_H = 22;

    private final Screen parent;
    private final WorldStore.@Nullable Entry editing;
    private String name;
    private String ruleset;
    private @Nullable String preset;
    private JsonObject settings;
    private boolean friendsAllowed;

    private EditBox nameBox;
    private @Nullable SettingsForm form;
    private CButton done;
    private int left, colW, rightX, advancedY;
    /** The settings column scrolls when it doesn't fit above the buttons. */
    private int scroll, maxScroll, viewBottom;
    private static final int VIEW_TOP = 108;

    private WorldEditScreen(Screen parent, WorldStore.@Nullable Entry editing, String ruleset) {
        super(Component.translatable(editing == null ? "crystal.edit.title.create" : "crystal.edit.title.edit"));
        this.parent = parent;
        this.editing = editing;
        if (editing != null) {
            WorldMeta m = editing.meta();
            name = m.name;
            this.ruleset = m.ruleset;
            preset = m.preset;
            settings = m.settings.deepCopy();
            friendsAllowed = m.friendsAllowed;
        } else {
            name = "";
            this.ruleset = ruleset;
            preset = Drills.listed().stream().filter(Drill::built).map(Drill::id).findFirst().orElse(null);
            settings = new JsonObject();
        }
    }

    public static WorldEditScreen create(Screen parent, String ruleset) {
        return new WorldEditScreen(parent, null, ruleset);
    }

    public static WorldEditScreen edit(Screen parent, WorldStore.Entry entry) {
        return new WorldEditScreen(parent, entry, entry.meta().ruleset);
    }

    private @Nullable Drill drill() {
        return preset == null ? null : Drills.get(preset).orElse(null);
    }

    @Override
    protected void init() {
        int contentW = Math.min(width - 32, 460);
        left = (width - contentW) / 2;
        colW = (contentW - 16) / 2;
        rightX = left + colW + 16;

        nameBox = new EditBox(font, left + 4, 41, colW - 8, 12, Component.translatable("crystal.edit.name"));
        nameBox.setBordered(false);
        nameBox.setMaxLength(MAX_NAME);
        nameBox.setValue(name);
        nameBox.setTextColor(Style.TEXT);
        nameBox.setResponder(v -> {
            name = v;
            updateDone();
        });
        addRenderableWidget(nameBox);
        if (editing == null && name.isEmpty()) {
            setInitialFocus(nameBox);
        }

        int half = (colW - 4) / 2;
        addRenderableWidget(new CButton(left, 74, half, 18, Component.translatable("crystal.practice.tab.vanilla"),
            b -> setRuleset(WorldMeta.VANILLA)).selected(ruleset.equals(WorldMeta.VANILLA)));
        CButton delve = addRenderableWidget(new CButton(left + half + 4, 74, colW - half - 4, 18, Component.translatable("crystal.practice.tab.delve"),
            b -> setRuleset(WorldMeta.DELVE)).selected(ruleset.equals(WorldMeta.DELVE)));
        if (editing != null && drill() != null && !drill().allows(WorldMeta.DELVE)) {
            // A world keeps its drill, and this one can't be played under Delve's rules (Refill, D-52)
            delve.active = false;
            delve.setTooltip(Tooltip.create(Component.translatable("crystal.edit.vanilla_only")));
        }

        Drill drill = drill();
        viewBottom = height - 36;
        form = drill != null && drill.built() ? new SettingsForm(drill.settings(), settings).onChange(() -> {
            keepEdits();
            rebuildWidgets();
        }) : null;
        int content = (form != null && !form.isEmpty() ? form.height() : 14) + 8 + 32 + 20;
        maxScroll = Math.max(0, 112 + content - viewBottom);
        scroll = Math.clamp(scroll, 0, maxScroll);
        int y = 112 - scroll;
        List<net.minecraft.client.gui.components.AbstractWidget> column = new java.util.ArrayList<>();
        if (form != null && !form.isEmpty()) {
            column.addAll(form.layout(left, y, colW));
            y += form.height();
        } else {
            // "This drill has no settings" takes a line of its own
            y += 14;
        }
        advancedY = y + 8;
        // Friends joining practice worlds is Invite Friends, M8: shown, greyed, not yet switchable
        CButton friends = new CButton(left + colW - 64, advancedY + 12, 64, 16, Component.translatable("options.off"), b -> {});
        friends.active = false;
        friends.setTooltip(Tooltip.create(Component.translatable("crystal.soon.invite")));
        column.add(friends);
        if (editing != null && dev.ranastudios.crystal.practice.custom.CustomWorlds.isCustom(editing)) {
            // A Custom world's plugins: the shared library and what this world loads (D-59)
            WorldStore.Entry e = editing;
            column.add(new CButton(left + colW - 100, advancedY + 32, 100, 16, Component.translatable("crystal.plugins.button"),
                b -> minecraft.setScreen(new PluginsScreen(this, e))));
        }
        for (var w : column) {
            // Only what's fully inside the column's view is shown (and clickable)
            w.visible = w.getY() >= VIEW_TOP && w.getY() + w.getHeight() <= viewBottom;
            addRenderableWidget(w);
        }

        // Preset grid: two columns of tiles; unbuilt drills are visible but greyed
        List<Drill> drills = editing == null ? Drills.listed() : drill != null ? List.of(drill) : List.of();
        int tileW = (colW - 4) / 2;
        for (int i = 0; i < drills.size(); i++) {
            Drill d = drills.get(i);
            int tx = rightX + (i % 2) * (tileW + 4);
            int ty = 40 + (i / 2) * (TILE_H + 4);
            if (editing == null && d.id().equals("custom") && !d.allows(ruleset)) {
                // Delve CPVP has no Custom worlds: the live Delve server instead (D-59)
                CButton delvepvp = addRenderableWidget(new PresetTile(tx, ty, tileW, TILE_H, d, false, false,
                    Component.translatable("crystal.edit.delvepvp"), () -> dev.ranastudios.crystal.practice.custom.CustomWorlds.joinDelve(this)));
                delvepvp.setTooltip(Tooltip.create(Component.translatable("crystal.edit.delvepvp.tip")));
                continue;
            }
            PresetTile tile = addRenderableWidget(new PresetTile(tx, ty, tileW, TILE_H, d, d.id().equals(preset), editing == null));
            if (!d.built()) {
                tile.active = false;
                tile.setTooltip(Tooltip.create(Component.translatable("crystal.soon.drill")));
            } else if (editing == null && !d.allows(ruleset)) {
                tile.active = false;
                tile.setTooltip(Tooltip.create(Component.translatable("crystal.edit.vanilla_only")));
            }
        }

        int by = height - 28;
        done = addRenderableWidget(new CButton(width / 2 - 104, by, 100, 20,
            Component.translatable(editing == null ? "crystal.edit.create" : "crystal.edit.save"), CButton.Kind.PRIMARY, b -> commit()));
        addRenderableWidget(new CButton(width / 2 + 4, by, 100, 20, Component.translatable("gui.cancel"), b -> onClose()));
        updateDone();
    }

    private void setRuleset(String r) {
        keepEdits();
        ruleset = r;
        Drill d = drill();
        if (editing == null && d != null && !d.allows(r)) {
            // Refill under Delve: the first drill this ruleset allows instead
            preset = Drills.listed().stream().filter(Drill::built).filter(x -> x.allows(r)).map(Drill::id).findFirst().orElse(null);
            settings = new JsonObject();
        }
        rebuildWidgets();
    }

    private void setPreset(String id) {
        keepEdits();
        preset = id;
        // Settings belong to a drill: a different drill starts from its defaults
        settings = new JsonObject();
        rebuildWidgets();
    }

    /** Widgets are rebuilt on every change; carry the half-typed values across. */
    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (maxScroll > 0 && mx >= left - 2 && mx <= left + colW + 8 && my >= VIEW_TOP && my <= viewBottom) {
            keepEdits();
            scroll = Math.clamp(scroll - (int) Math.round(sy * 14), 0, maxScroll);
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    private void keepEdits() {
        if (form != null) {
            settings = form.values();
        }
    }

    private void updateDone() {
        Drill d = drill();
        done.active = !name.isBlank() && d != null && d.built() && d.allows(ruleset);
    }

    private void commit() {
        keepEdits();
        Drill d = drill();
        if (name.isBlank() || d == null || !d.built() || !d.allows(ruleset)) {
            return;
        }
        try {
            if (editing == null) {
                WorldMeta meta = new WorldMeta();
                meta.name = name.strip();
                meta.ruleset = ruleset;
                meta.preset = d.id();
                meta.settings = Drills.clean(d, settings);
                meta.friendsAllowed = friendsAllowed;
                WorldStore.Entry e = PracticeWorlds.store().create(meta, System.currentTimeMillis());
                // Like vanilla's Create: straight into the new world
                PracticeWorlds.play(e, () -> new PracticeScreen(parentOf(parent), e.id()));
            } else {
                WorldMeta m = editing.meta();
                m.name = name.strip();
                m.ruleset = ruleset;
                m.settings = Drills.clean(d, settings);
                m.friendsAllowed = friendsAllowed;
                PracticeWorlds.store().save(editing);
                minecraft.setScreen(new PracticeScreen(parentOf(parent), editing.id()));
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Crystal: saving practice world failed", ex);
            minecraft.setScreen(parent);
        }
    }

    /** The screen the Practice list itself returns to. */
    private static Screen parentOf(Screen practice) {
        return practice instanceof PracticeScreen p ? p.parent() : practice;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        if (minecraft.level == null) {
            renderPanorama(g, partialTick);
        }
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        g.drawString(font, title, left, 14, Style.TEXT, false);
        label(g, "crystal.edit.name", left, 28);
        Style.box(g, left, 37, colW, 18, Style.CARD, nameBox.isFocused() ? Style.ACCENT : Style.BORDER);
        if (name.isEmpty() && !nameBox.isFocused()) {
            g.drawString(font, Component.translatable("crystal.edit.name.hint"), left + 4, 42, Style.TEXT_FAINT, false);
        }
        label(g, "crystal.edit.ruleset", left, 62);
        label(g, "crystal.edit.settings", left, 100);
        g.enableScissor(left - 2, VIEW_TOP, left + colW + 8, viewBottom);
        if (form == null || form.isEmpty()) {
            g.drawString(font, Component.translatable("crystal.edit.settings.none"), left, 116 - scroll, Style.TEXT_FAINT, false);
        } else {
            form.render(g);
        }
        label(g, "crystal.edit.advanced", left, advancedY);
        g.drawString(font, Component.translatable("crystal.edit.friends"), left, advancedY + 16, Style.TEXT_FAINT, false);
        g.disableScissor();
        if (maxScroll > 0) {
            // A thin scrollbar: there's more below (or above)
            int track = viewBottom - VIEW_TOP;
            int bar = Math.max(12, track * track / (track + maxScroll));
            int by = VIEW_TOP + (track - bar) * scroll / maxScroll;
            g.fill(left + colW + 4, VIEW_TOP, left + colW + 6, viewBottom, Style.BORDER);
            g.fill(left + colW + 4, by, left + colW + 6, by + bar, Style.TEXT_DIM);
        }
        label(g, editing == null ? "crystal.edit.preset" : "crystal.edit.preset.fixed", rightX, 28);
        Drill d = drill();
        int rows = (editing == null ? Drills.listed().size() + 1 : 2) / 2;
        int descY = 40 + rows * (TILE_H + 4) + 4;
        if (d != null) {
            for (var line : font.split(Component.translatable(d.key() + ".desc"), colW)) {
                g.drawString(font, line, rightX, descY, Style.TEXT_DIM, false);
                descY += 10;
            }
        }
        if (Drills.listed().stream().noneMatch(Drill::built)) {
            g.drawString(font, Component.translatable("crystal.edit.nodrills"), rightX, descY + 4, Style.TEXT_FAINT, false);
        }
        Style.widgets(g, children(), mx, my, partialTick);
    }

    private void label(GuiGraphics g, String key, int x, int y) {
        g.drawString(font, Component.translatable(key), x, y, Style.TEXT_FAINT, false);
    }

    /** One preset in the grid: icon and name; selected = purple border. */
    private final class PresetTile extends CButton {
        private final Drill drill;

        PresetTile(int x, int y, int w, int h, Drill drill, boolean selected, boolean selectable) {
            super(x, y, w, h, Component.translatable(drill.key()), b -> {
                if (selectable) {
                    setPreset(drill.id());
                }
            });
            this.drill = drill;
            selected(selected);
        }

        /** A tile with its own label and click (the Delve CPVP Custom tile). */
        PresetTile(int x, int y, int w, int h, Drill drill, boolean selected, boolean selectable, Component label, Runnable action) {
            super(x, y, w, h, label, b -> action.run());
            this.drill = drill;
            selected(selected);
        }

        @Override
        protected void renderContents(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hot = active && isHoveredOrFocused();
            Style.box(g, getX(), getY(), width, height,
                isSelected() ? Style.ACCENT_SOFT : hot ? Style.CARD_HOVER : Style.CARD,
                isSelected() ? Style.ACCENT : Style.BORDER);
            g.renderItem(new ItemStack(drill.icon()), getX() + 3, getY() + 3);
            String text = font.plainSubstrByWidth(getMessage().getString(), width - 26);
            g.drawString(font, text, getX() + 23, getY() + 7, active ? Style.TEXT : Style.TEXT_FAINT, false);
        }
    }
}
