package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.Drill;
import dev.ranastudios.crystal.drills.Drills;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.Trash;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.practice.custom.CustomWorlds;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The practice world list: one tab per ruleset, cards sorted pinned-first then
 * by last played, pinned cards draggable into any order.
 */
public final class PracticeScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int CARD_H = 40;
    private static final int GAP = 6;
    private static final int GRID_TOP = 34;
    private static final int DRAG_THRESHOLD = 4;

    /** Remembered across openings, like vanilla's world list scroll. */
    private static String tab = WorldMeta.VANILLA;

    private final Screen parent;
    private List<WorldStore.Entry> entries = List.of();
    private @Nullable String selected;
    private double scroll;
    private int left, contentW, cols, cardW, gridBottom;
    private @Nullable String pressedId;
    private double pressX, pressY;
    private boolean dragging;
    private double mouseX, mouseY;
    private @Nullable Component message;
    private boolean messageIsError;
    private long messageUntil;
    private final List<CButton> needsSelection = new ArrayList<>();

    public PracticeScreen(Screen parent) {
        this(parent, null);
    }

    public PracticeScreen(Screen parent, @Nullable String select) {
        super(Component.translatable("crystal.practice.title"));
        dev.ranastudios.crystal.compat.Mc.bindItems();
        this.parent = parent;
        this.selected = select;
    }

    public Screen parent() {
        return parent;
    }

    private void reload() {
        try {
            entries = PracticeWorlds.store().list().stream().filter(e -> e.meta().ruleset.equals(tab)).toList();
        } catch (RuntimeException e) {
            LOGGER.warn("Crystal: could not list practice worlds", e);
            entries = List.of();
            say(Component.translatable("crystal.practice.error.list"), true);
        }
        if (selected != null && entries.stream().noneMatch(e -> e.id().equals(selected))) {
            selected = null;
        }
        updateButtons();
    }

    @Override
    protected void init() {
        contentW = Math.min(width - 32, 520);
        left = (width - contentW) / 2;
        cols = contentW >= 360 ? 2 : 1;
        cardW = (contentW - (cols - 1) * GAP) / cols;
        gridBottom = height - 64;

        int tabW = Math.min(110, (contentW - 90) / 2);
        addRenderableWidget(new CButton(left + contentW - tabW * 2 - 4, 10, tabW, 16,
            Component.translatable("crystal.practice.tab.vanilla"), b -> switchTab(WorldMeta.VANILLA)).selected(tab.equals(WorldMeta.VANILLA)));
        addRenderableWidget(new CButton(left + contentW - tabW, 10, tabW, 16,
            Component.translatable("crystal.practice.tab.delve"), b -> switchTab(WorldMeta.DELVE)).selected(tab.equals(WorldMeta.DELVE)));

        needsSelection.clear();
        int y1 = height - 50;
        int w3 = (contentW - 8) / 3;
        needsSelection.add(addRenderableWidget(new CButton(left, y1, w3, 20,
            Component.translatable("crystal.practice.play"), CButton.Kind.PRIMARY, b -> play())));
        addRenderableWidget(new CButton(left + w3 + 4, y1, w3, 20, Component.translatable("crystal.practice.create"),
            b -> minecraft.setScreen(WorldEditScreen.create(this, tab))));
        addRenderableWidget(new CButton(left + 2 * (w3 + 4), y1, contentW - 2 * (w3 + 4), 20,
            Component.translatable("crystal.practice.import"), b -> importDialog()));

        int y2 = height - 26;
        int w7 = (contentW - 6 * 4) / 7;
        int x = left;
        needsSelection.add(addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.edit"),
            b -> withSelected(e -> minecraft.setScreen(WorldEditScreen.edit(this, e))))));
        x += w7 + 4;
        needsSelection.add(addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.duplicate"),
            b -> withSelected(this::duplicate))));
        x += w7 + 4;
        needsSelection.add(addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.export"),
            b -> withSelected(this::exportDialog))));
        x += w7 + 4;
        needsSelection.add(addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.folder"),
            b -> withSelected(e -> dev.ranastudios.crystal.compat.Mc.openPath(e.dir())))));
        x += w7 + 4;
        // No world needed: the selected kit is used in every world (D-31)
        addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.kits"),
            b -> minecraft.setScreen(new KitsScreen(this, tab))));
        x += w7 + 4;
        needsSelection.add(addRenderableWidget(new CButton(x, y2, w7, 20, Component.translatable("crystal.practice.delete"),
            CButton.Kind.DANGER, b -> withSelected(this::confirmDelete))));
        x += w7 + 4;
        addRenderableWidget(new CButton(x, y2, left + contentW - x, 20, Component.translatable("gui.back"), b -> onClose()));

        reload();
    }

    private void switchTab(String ruleset) {
        if (!tab.equals(ruleset)) {
            tab = ruleset;
            selected = null;
            scroll = 0;
            rebuildWidgets();
        }
    }

    private void updateButtons() {
        WorldStore.Entry e = selectedEntry();
        for (CButton b : needsSelection) {
            b.active = e != null;
        }
        // Play needs a drill that exists
        if (!needsSelection.isEmpty() && e != null) {
            needsSelection.getFirst().active = Drills.get(e.meta().preset).map(Drill::built).orElse(false);
        }
    }

    private WorldStore.@Nullable Entry selectedEntry() {
        return entries.stream().filter(e -> e.id().equals(selected)).findFirst().orElse(null);
    }

    private void withSelected(Consumer<WorldStore.Entry> action) {
        WorldStore.Entry e = selectedEntry();
        if (e != null) {
            action.accept(e);
        }
    }

    private void say(Component text, boolean error) {
        message = text;
        messageIsError = error;
        messageUntil = Util.getMillis() + 5000;
    }

    // ------------------------------------------------------------------ actions

    private void play() {
        withSelected(e -> {
            if (Drills.get(e.meta().preset).map(Drill::built).orElse(false)) {
                PracticeWorlds.play(e, () -> new PracticeScreen(parent, e.id()));
            }
        });
    }

    /** "Stopping the server..." while a Custom world's server closes its files first, else "Working...". */
    private void sayWorking(WorldStore.Entry e) {
        say(Component.translatable(CustomWorlds.runningFor(e) ? "crystal.practice.stopping" : "crystal.practice.working"), false);
    }

    private void duplicate(WorldStore.Entry e) {
        sayWorking(e);
        Util.ioPool().execute(() -> {
            try {
                WorldStore.Entry[] out = new WorldStore.Entry[1];
                CustomWorlds.withStopped(e, () -> out[0] = PracticeWorlds.store().duplicate(e, System.currentTimeMillis()));
                WorldStore.Entry copy = out[0];
                minecraft.execute(() -> {
                    selected = copy.id();
                    reload();
                    say(Component.translatable("crystal.practice.duplicated"), false);
                });
            } catch (Exception ex) {
                LOGGER.warn("Crystal: duplicate failed", ex);
                minecraft.execute(() -> say(Component.translatable("crystal.practice.error.duplicate"), true));
            }
        });
    }

    private void confirmDelete(WorldStore.Entry e) {
        minecraft.setScreen(new ConfirmDialog(this,
            Component.translatable("crystal.practice.delete.title"),
            Component.translatable("crystal.practice.delete.body", e.meta().name),
            Component.translatable("crystal.practice.delete.confirm"),
            () -> {
                minecraft.setScreen(this);
                sayWorking(e);
                Util.ioPool().execute(() -> {
                    try {
                        CustomWorlds.withStopped(e, () -> Trash.move(e.dir()));
                        minecraft.execute(() -> {
                            reload();
                            say(Component.translatable("crystal.practice.deleted", e.meta().name), false);
                        });
                    } catch (Exception ex) {
                        LOGGER.warn("Crystal: moving {} to the Recycle Bin failed", e.dir(), ex);
                        minecraft.execute(() -> say(Component.translatable("crystal.practice.error.delete"), true));
                    }
                });
            }));
    }

    private void exportDialog(WorldStore.Entry e) {
        String suggested = PracticeWorlds.store().root().getParent().resolve(e.id() + ".zip").toString();
        FileDialogs.saveZip(Component.translatable("crystal.practice.export").getString(), suggested, path -> {
            try {
                minecraft.execute(() -> sayWorking(e));
                CustomWorlds.withStopped(e, () -> WorldZip.export(e.dir(), path));
                minecraft.execute(() -> say(Component.translatable("crystal.practice.exported", path.getFileName().toString()), false));
            } catch (Exception ex) {
                LOGGER.warn("Crystal: export failed", ex);
                minecraft.execute(() -> say(Component.translatable("crystal.practice.error.export"), true));
            }
        });
    }

    private void importDialog() {
        FileDialogs.openZip(Component.translatable("crystal.practice.import").getString(), this::importZip);
    }

    /** Any thread: does the work there, reports on the render thread. */
    private void importZip(Path zip) {
        try {
            WorldStore.Entry e = PracticeWorlds.store().importZip(zip, System.currentTimeMillis());
            minecraft.execute(() -> {
                if (!e.meta().ruleset.equals(tab)) {
                    tab = e.meta().ruleset;
                    rebuildWidgets();
                }
                selected = e.id();
                reload();
                say(Component.translatable("crystal.practice.imported", e.meta().name), false);
            });
        } catch (WorldZip.BadZipException ex) {
            minecraft.execute(() -> say(Component.translatable("crystal.practice.error.import", ex.getMessage()), true));
        } catch (Exception ex) {
            LOGGER.warn("Crystal: import failed", ex);
            minecraft.execute(() -> say(Component.translatable("crystal.practice.error.import", ex.getClass().getSimpleName()), true));
        }
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        for (Path p : files) {
            if (p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
                Util.ioPool().execute(() -> importZip(p));
            }
        }
    }

    // ------------------------------------------------------------------ layout

    private int cardX(int i) {
        return left + (i % cols) * (cardW + GAP);
    }

    private int cardY(int i) {
        return GRID_TOP + (i / cols) * (CARD_H + GAP) - (int) scroll;
    }

    private int maxScroll() {
        int rows = (entries.size() + cols - 1) / cols;
        return Math.max(0, rows * (CARD_H + GAP) - GAP - (gridBottom - GRID_TOP));
    }

    private int cardAt(double mx, double my) {
        if (mx < left || mx >= left + contentW || my < GRID_TOP || my >= gridBottom) {
            return -1;
        }
        for (int i = 0; i < entries.size(); i++) {
            int x = cardX(i), y = cardY(i);
            if (mx >= x && mx < x + cardW && my >= y && my < y + CARD_H) {
                return i;
            }
        }
        return -1;
    }

    private boolean onPin(int i, double mx, double my) {
        int x = cardX(i) + cardW - 14, y = cardY(i) + 2;
        return mx >= x && mx < x + 12 && my >= y && my < y + 12;
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        int i = cardAt(event.x(), event.y());
        if (i < 0 || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        WorldStore.Entry e = entries.get(i);
        if (onPin(i, event.x(), event.y())) {
            PracticeWorlds.store().setPinned(e, !e.meta().pinned);
            selected = e.id();
            reload();
            return true;
        }
        selected = e.id();
        updateButtons();
        // A Custom world starts booting as soon as it's selected (Crystal Options: pre-warm)
        CustomWorlds.selected(e);
        if (doubleClick) {
            play();
            return true;
        }
        if (e.meta().pinned) {
            pressedId = e.id();
            pressX = event.x();
            pressY = event.y();
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        mouseX = event.x();
        mouseY = event.y();
        if (pressedId != null && !dragging && Math.hypot(event.x() - pressX, event.y() - pressY) > DRAG_THRESHOLD) {
            dragging = true;
        }
        return dragging || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging && pressedId != null) {
            int i = cardAt(event.x(), event.y());
            if (i >= 0 && entries.get(i).meta().pinned && !entries.get(i).id().equals(pressedId)) {
                // The list mixes in the other tab's pinned worlds too: drop at the target's global position
                List<WorldStore.Entry> pinned = PracticeWorlds.store().list().stream().filter(e -> e.meta().pinned).toList();
                String target = entries.get(i).id();
                int index = 0;
                for (int k = 0; k < pinned.size(); k++) {
                    if (pinned.get(k).id().equals(target)) {
                        index = k;
                    }
                }
                PracticeWorlds.store().movePinned(pressedId, index);
                reload();
            }
        }
        pressedId = null;
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Math.clamp(scroll - dy * 20, 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN && selectedEntry() != null) {
            play();
            return true;
        }
        if (event.key() == InputConstants.KEY_DELETE && selectedEntry() != null) {
            withSelected(this::confirmDelete);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ------------------------------------------------------------------ render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        if (minecraft.level == null) {
            renderPanorama(g, partialTick);
        }
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        Style.widgets(g, children(), mx, my, partialTick);
        mouseX = mx;
        mouseY = my;
        g.drawString(font, title, left, 14, Style.TEXT, false);

        long now = System.currentTimeMillis();
        if (entries.isEmpty()) {
            Component empty = Component.translatable(tab.equals(WorldMeta.DELVE) ? "crystal.practice.empty.delve" : "crystal.practice.empty.vanilla");
            g.drawCenteredString(font, empty, width / 2, (GRID_TOP + gridBottom) / 2 - 4, Style.TEXT_DIM);
        }
        g.enableScissor(left - 1, GRID_TOP - 1, left + contentW + 1, gridBottom + 1);
        int hovered = dragging ? -1 : cardAt(mx, my);
        for (int i = 0; i < entries.size(); i++) {
            WorldStore.Entry e = entries.get(i);
            if (dragging && e.id().equals(pressedId)) {
                continue;
            }
            renderCard(g, e, cardX(i), cardY(i), i == hovered, i == hovered && onPin(i, mx, my), now);
        }
        g.disableScissor();
        if (dragging && pressedId != null) {
            entries.stream().filter(e -> e.id().equals(pressedId)).findFirst().ifPresent(e ->
                renderCard(g, e, (int) mouseX - cardW / 2, (int) mouseY - CARD_H / 2, true, false, now));
        }
        int max = maxScroll();
        if (max > 0) {
            int track = gridBottom - GRID_TOP;
            int thumb = Math.max(16, track * track / (track + max));
            int ty = GRID_TOP + (int) ((track - thumb) * scroll / max);
            g.fill(left + contentW + 3, ty, left + contentW + 5, ty + thumb, Style.BORDER);
        }
        if (message != null && Util.getMillis() < messageUntil) {
            g.drawCenteredString(font, message, width / 2, height - 62, messageIsError ? Style.DANGER : Style.TEXT_DIM);
        }
    }

    private void renderCard(GuiGraphics g, WorldStore.Entry e, int x, int y, boolean hovered, boolean pinHovered, long now) {
        WorldMeta m = e.meta();
        boolean sel = e.id().equals(selected);
        Style.box(g, x, y, cardW, CARD_H, hovered ? Style.CARD_HOVER : Style.CARD, sel ? Style.ACCENT : Style.BORDER);
        Drill drill = Drills.get(m.preset).orElse(null);
        g.renderItem(new ItemStack(drill != null ? drill.icon() : Items.BARRIER), x + 8, y + 12);
        int tx = x + 32;
        int textW = cardW - 32 - 18;
        g.drawString(font, font.plainSubstrByWidth(m.name, textW), tx, y + 6, Style.TEXT, false);
        String presetName = drill != null ? Component.translatable(drill.key()).getString() : m.preset;
        g.drawString(font, font.plainSubstrByWidth(presetName, textW), tx, y + 17, Style.TEXT_DIM, false);
        // Best score first: it's what the card is for; the bar along the bottom shows the same number
        String best = m.bestScore < 0
            ? Component.translatable("crystal.practice.card.norun").getString()
            : Component.translatable("crystal.practice.card.best", m.bestScore).getString();
        String line3 = best + "  ·  " + Style.duration(m.playtimeMs) + "  ·  " + Style.ago(m.lastPlayed, now);
        g.drawString(font, font.plainSubstrByWidth(line3, cardW - 32 - 6), tx, y + 28, Style.TEXT_FAINT, false);
        if (m.bestScore >= 0) {
            g.fill(x + 1, y + CARD_H - 2, x + 1 + (cardW - 2) * m.bestScore / 100, y + CARD_H - 1, Style.ACCENT);
        }
        Style.pin(g, x + cardW - 8, y + 8, m.pinned, pinHovered);
    }

    @Override
    public void removed() {
        super.removed();
        CustomWorlds.stopIdle();
    }
}
