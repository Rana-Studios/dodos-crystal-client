package dev.ranastudios.crystal.ui;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.kits.ClientFacts;
import dev.ranastudios.crystal.kits.KitLoader;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.kits.KitStore;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitRules;
import dev.ranastudios.crystal.protocol.kit.ShareCode;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The Kits screen: one tab per ruleset, a card per kit with a mini inventory.
 * Two modes: LOAD (from the Esc menu: left click loads the kit) and PICK (from
 * a practice world's card: left click makes it the world kit). Right click
 * opens the kit's menu in both.
 */
public final class KitsScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int GRID_TOP = 36;
    private static final int GAP = 6;
    private static final int CELL = 18;
    private static final int CARD_W = 9 * CELL + 14;
    private static final int CARD_H = 66;
    private static final int MENU_W = 96;
    private static final int MENU_ROW = 14;

    /** Remembered across openings. */
    private static String tab = Kit.VANILLA;

    private final Screen parent;
    private final WorldStore.@Nullable Entry pickFor;
    private List<KitStore.Entry> entries = List.of();
    private final Map<String, ItemStack[]> previews = new HashMap<>();
    private double scroll;
    private int left, contentW, cols, gridBottom;
    private @Nullable Menu menu;
    private @Nullable Component message;
    private boolean messageIsError;
    private long messageUntil;
    private long lastStatusSeen;

    private record Option(Component label, boolean danger, Runnable action) {}

    private record Menu(KitStore.Entry entry, int x, int y, List<Option> options) {}

    /** LOAD mode. */
    public KitsScreen(Screen parent) {
        this(parent, null);
    }

    /** PICK mode when {@code pickFor} isn't null: choosing a kit sets it as that world's kit. */
    public KitsScreen(Screen parent, WorldStore.@Nullable Entry pickFor) {
        super(Component.translatable(pickFor == null ? "crystal.kits.title" : "crystal.kits.title.world"));
        this.parent = parent;
        this.pickFor = pickFor;
        if (pickFor != null) {
            tab = pickFor.meta().ruleset;
        } else if (minecraftPlayerPresent()) {
            tab = KitLoader.delveHere() ? Kit.DELVE : Kit.VANILLA;
        }
        KitLoader.Status s = KitLoader.status();
        lastStatusSeen = s == null ? 0 : s.at();
    }

    private static boolean minecraftPlayerPresent() {
        return net.minecraft.client.Minecraft.getInstance().player != null;
    }

    private KitStore store() {
        return KitLoader.store();
    }

    private void reload() {
        try {
            entries = store().list(tab);
        } catch (RuntimeException e) {
            LOGGER.warn("Crystal: could not list kits", e);
            entries = List.of();
        }
        previews.clear();
        HolderLookup.Provider registries = KitStacks.registries();
        for (KitStore.Entry e : entries) {
            ItemStack[] stacks = new ItemStack[Kit.SLOTS];
            java.util.Arrays.fill(stacks, ItemStack.EMPTY);
            KitStacks.stacks(e.kit(), registries, false).forEach((slot, s) -> stacks[slot] = s);
            previews.put(e.id(), stacks);
        }
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    @Override
    protected void init() {
        contentW = Math.min(width - 32, 3 * CARD_W + 2 * GAP);
        cols = Math.max(1, (contentW + GAP) / (CARD_W + GAP));
        contentW = cols * CARD_W + (cols - 1) * GAP;
        left = (width - contentW) / 2;
        gridBottom = height - 40;
        menu = null;

        if (pickFor == null) {
            int tabW = Math.min(100, (contentW - 80) / 2);
            addRenderableWidget(new CButton(left + contentW - tabW * 2 - 4, 10, tabW, 16,
                Component.translatable("crystal.practice.tab.vanilla"), b -> switchTab(Kit.VANILLA)).selected(tab.equals(Kit.VANILLA)));
            addRenderableWidget(new CButton(left + contentW - tabW, 10, tabW, 16,
                Component.translatable("crystal.practice.tab.delve"), b -> switchTab(Kit.DELVE)).selected(tab.equals(Kit.DELVE)));
        }

        int y = height - 30;
        List<CButton> row = new ArrayList<>();
        if (pickFor == null) {
            boolean refill = store().state().refill;
            row.add(new CButton(0, y, 0, 20, Component.translatable("crystal.kits.replace"), b -> setRefill(false)).selected(!refill));
            row.add(new CButton(0, y, 0, 20, Component.translatable("crystal.kits.refill"), b -> setRefill(true)).selected(refill));
        } else {
            row.add(new CButton(0, y, 0, 20, Component.translatable("crystal.kits.none"), b -> pick(null))
                .selected(pickFor.meta().kit == null));
        }
        row.add(new CButton(0, y, 0, 20, Component.translatable("crystal.kits.paste"), b -> paste()));
        CButton restore = new CButton(0, y, 0, 20, Component.translatable("crystal.kits.restore"), b -> restoreDefaults());
        restore.setTooltip(Tooltip.create(Component.translatable("crystal.kits.restore.tip")));
        row.add(restore);
        row.add(new CButton(0, y, 0, 20, Component.translatable("gui.done"), CButton.Kind.PRIMARY, b -> onClose()));
        int w = (contentW - (row.size() - 1) * 4) / row.size();
        for (int i = 0; i < row.size(); i++) {
            CButton b = row.get(i);
            b.setX(left + i * (w + 4));
            b.setWidth(i == row.size() - 1 ? contentW - i * (w + 4) : w);
            addRenderableWidget(b);
        }
        row.get(0).setTooltip(Tooltip.create(Component.translatable(pickFor == null ? "crystal.kits.replace.tip" : "crystal.kits.none.tip")));
        if (pickFor == null) {
            row.get(1).setTooltip(Tooltip.create(Component.translatable("crystal.kits.refill.tip")));
        }
        reload();
    }

    private void switchTab(String t) {
        if (!tab.equals(t)) {
            tab = t;
            scroll = 0;
            rebuildWidgets();
        }
    }

    private void setRefill(boolean refill) {
        store().state().refill = refill;
        store().saveState();
        rebuildWidgets();
    }

    private void say(Component text, boolean error) {
        message = text;
        messageIsError = error;
        messageUntil = Util.getMillis() + 4000;
    }

    // ------------------------------------------------------------------ actions

    private void use(KitStore.Entry e) {
        if (pickFor != null) {
            pick(e);
            return;
        }
        Component why = KitLoader.whyNot(e.kit());
        if (why != null) {
            say(why, true);
            return;
        }
        KitLoader.load(e, store().state().refill);
        // Loaded on this computer: straight back to the game. On a server, wait for CrystalCore's answer here.
        if (minecraft.hasSingleplayerServer()) {
            minecraft.setScreen(null);
        }
    }

    private void pick(KitStore.@Nullable Entry e) {
        pickFor.meta().kit = e == null ? null : e.id();
        PracticeWorlds.store().save(pickFor);
        minecraft.setScreen(parent);
    }

    private void paste() {
        String text = minecraft.keyboardHandler.getClipboard();
        Kit kit;
        try {
            kit = ShareCode.decode(text == null ? "" : text);
        } catch (IllegalArgumentException ex) {
            say(Component.translatable("crystal.kits.paste.bad", ex.getMessage()), true);
            return;
        }
        if (kit.delve()) {
            String why = KitRules.delve(kit, new ClientFacts(KitStacks.registries()));
            if (why != null) {
                say(Component.translatable("crystal.kits.paste.delve", why), true);
                return;
            }
        }
        KitStore.Entry e = store().create(kit, System.currentTimeMillis());
        tab = kit.ruleset;
        rebuildWidgets();
        say(Component.translatable("crystal.kits.paste.ok", e.kit().name), false);
    }

    private void restoreDefaults() {
        int n = store().restoreDefaults(System.currentTimeMillis());
        reload();
        say(n == 0 ? Component.translatable("crystal.kits.restore.none") : Component.translatable("crystal.kits.restore.ok", n), false);
    }

    private void openMenu(KitStore.Entry e, int mx, int my) {
        List<Option> o = new ArrayList<>();
        o.add(new Option(Component.translatable("crystal.kits.edit"), false,
            () -> minecraft.setScreen(new KitEditScreen(this, e, e.kit()))));
        o.add(new Option(Component.translatable("crystal.kits.rename"), false,
            () -> minecraft.setScreen(new NameDialog(this, Component.translatable("crystal.kits.rename"), e.kit().name, name -> {
                e.kit().name = name;
                store().save(e);
            }))));
        o.add(new Option(Component.translatable("crystal.practice.duplicate"), false, () -> {
            store().duplicate(e, System.currentTimeMillis());
            reload();
        }));
        o.add(new Option(Component.translatable("crystal.kits.export"), false, () -> {
            minecraft.keyboardHandler.setClipboard(ShareCode.encode(e.kit()));
            say(Component.translatable("crystal.kits.export.ok", e.kit().name), false);
        }));
        if (e.isDefault()) {
            o.add(new Option(Component.translatable("crystal.kits.reset"), false, () -> minecraft.setScreen(new ConfirmDialog(this,
                Component.translatable("crystal.kits.reset.title", e.kit().name), Component.translatable("crystal.kits.reset.body"),
                Component.translatable("crystal.kits.reset"), () -> {
                    store().reset(e);
                    minecraft.setScreen(this);
                }))));
        }
        o.add(new Option(Component.translatable("crystal.practice.delete"), true, () -> confirmDelete(e)));
        int x = Math.min(mx, width - MENU_W - 4);
        int y = Math.min(my, height - o.size() * MENU_ROW - 8);
        menu = new Menu(e, x, y, o);
    }

    private void confirmDelete(KitStore.Entry e) {
        minecraft.setScreen(new ConfirmDialog(this, Component.translatable("crystal.kits.delete.title", e.kit().name),
            Component.translatable("crystal.kits.delete.body"), Component.translatable("crystal.practice.delete"), () -> {
                minecraft.setScreen(this);
                say(Component.translatable("crystal.kits.delete.busy"), false);
                Util.ioPool().execute(() -> {
                    try {
                        store().delete(e);
                        minecraft.execute(() -> {
                            reload();
                            say(Component.translatable("crystal.kits.delete.ok", e.kit().name), false);
                        });
                    } catch (Exception ex) {
                        LOGGER.warn("Crystal: could not delete kit {}", e.id(), ex);
                        minecraft.execute(() -> say(Component.translatable("crystal.kits.delete.failed"), true));
                    }
                });
            }));
    }

    private void newKit() {
        Kit k = new Kit(Component.translatable("crystal.kits.new.name").getString(), tab);
        minecraft.setScreen(new KitEditScreen(this, null, k));
    }

    // ------------------------------------------------------------------ layout

    /** Card i; index entries.size() is the + card. */
    private int cardX(int i) {
        return left + (i % cols) * (CARD_W + GAP);
    }

    private int cardY(int i) {
        return GRID_TOP + (i / cols) * (CARD_H + GAP) - (int) scroll;
    }

    private int cardAt(double mx, double my) {
        if (my < GRID_TOP || my >= gridBottom) {
            return -1;
        }
        for (int i = 0; i <= entries.size(); i++) {
            int x = cardX(i);
            int y = cardY(i);
            if (mx >= x && mx < x + CARD_W && my >= y && my < y + CARD_H) {
                return i;
            }
        }
        return -1;
    }

    private int maxScroll() {
        int rows = (entries.size() + 1 + cols - 1) / Math.max(1, cols);
        return Math.max(0, rows * (CARD_H + GAP) - GAP - (gridBottom - GRID_TOP));
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (menu != null) {
            Menu m = menu;
            menu = null;
            int row = (int) ((event.y() - m.y() - 4) / MENU_ROW);
            if (event.x() >= m.x() && event.x() < m.x() + MENU_W && row >= 0 && row < m.options().size() && event.y() >= m.y() + 4) {
                m.options().get(row).action().run();
            }
            return true;
        }
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        int i = cardAt(event.x(), event.y());
        if (i < 0) {
            return false;
        }
        if (i == entries.size()) {
            if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                newKit();
            }
            return true;
        }
        KitStore.Entry e = entries.get(i);
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            use(e);
        } else if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            openMenu(e, (int) event.x(), (int) event.y());
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        menu = null;
        scroll = Math.clamp(scroll - dy * 20, 0, maxScroll());
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (menu != null && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            menu = null;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    // ------------------------------------------------------------------ render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        if (minecraft.level == null) {
            renderPanorama(g, partialTick);
        } else {
            renderBlurredBackground(g);
        }
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        super.render(g, mx, my, partialTick);
        Component heading = pickFor == null ? title : Component.translatable("crystal.kits.title.world", pickFor.meta().name);
        g.drawString(font, heading, left, 14, Style.TEXT, false);

        KitLoader.Status st = KitLoader.status();
        if (st != null && st.at() > lastStatusSeen) {
            lastStatusSeen = st.at();
            say(st.text(), !st.ok());
        }

        @Nullable String marked = pickFor != null ? pickFor.meta().kit : store().state().last;
        int hovered = menu == null ? cardAt(mx, my) : -1;
        g.enableScissor(left - 1, GRID_TOP - 1, left + contentW + 1, gridBottom + 1);
        for (int i = 0; i < entries.size(); i++) {
            KitStore.Entry e = entries.get(i);
            renderCard(g, e, cardX(i), cardY(i), i == hovered, e.id().equals(marked), mx, my);
        }
        renderPlus(g, cardX(entries.size()), cardY(entries.size()), hovered == entries.size());
        g.disableScissor();

        int max = maxScroll();
        if (max > 0) {
            int track = gridBottom - GRID_TOP;
            int thumb = Math.max(16, track * track / (track + max));
            int ty = GRID_TOP + (int) ((track - thumb) * scroll / max);
            g.fill(left + contentW + 3, ty, left + contentW + 5, ty + thumb, Style.BORDER);
        }
        if (hovered >= 0 && hovered < entries.size() && pickFor == null) {
            Component why = KitLoader.whyNot(entries.get(hovered).kit());
            if (why != null) {
                g.setTooltipForNextFrame(font, why.copy().withStyle(ChatFormatting.GRAY), mx, my);
            }
        }
        if (message != null && Util.getMillis() < messageUntil) {
            g.drawCenteredString(font, message, width / 2, height - 40, messageIsError ? Style.DANGER : Style.TEXT_DIM);
        }
        if (menu != null) {
            renderMenu(g, menu, mx, my);
        }
    }

    private void renderCard(GuiGraphics g, KitStore.Entry e, int x, int y, boolean hovered, boolean marked, int mx, int my) {
        Kit k = e.kit();
        Style.box(g, x, y, CARD_W, CARD_H, hovered ? Style.CARD_HOVER : Style.CARD, marked ? Style.ACCENT : Style.BORDER);
        String tag = e.isDefault() ? Component.translatable("crystal.kits.tag.default").getString() : "";
        int tagW = tag.isEmpty() ? 0 : font.width(tag) + 6;
        g.drawString(font, font.plainSubstrByWidth(k.name, CARD_W - 14 - tagW), x + 7, y + 6, Style.TEXT, false);
        if (!tag.isEmpty()) {
            g.drawString(font, tag, x + CARD_W - 7 - font.width(tag), y + 6, Style.TEXT_FAINT, false);
        }
        ItemStack[] stacks = previews.get(e.id());
        int armorY = y + 19;
        int barY = y + 19 + CELL + 4;
        // Armour helmet → boots, then the offhand after a gap; totem count on the right
        for (int i = 0; i < 4; i++) {
            slot(g, stacks, Kit.HELMET - i, x + 7 + i * CELL, armorY, mx, my);
        }
        slot(g, stacks, Kit.OFFHAND, x + 7 + 4 * CELL + 6, armorY, mx, my);
        int totems = k.total("minecraft:totem_of_undying");
        String info = k.items.isEmpty() ? Component.translatable("crystal.kits.card.empty").getString()
            : Component.translatable("crystal.kits.card.totems", totems).getString();
        g.drawString(font, info, x + CARD_W - 7 - font.width(info), armorY + 5, Style.TEXT_FAINT, false);
        for (int i = 0; i < 9; i++) {
            slot(g, stacks, i, x + 7 + i * CELL, barY, mx, my);
        }
        if (marked) {
            g.fill(x + 1, y + CARD_H - 2, x + CARD_W - 1, y + CARD_H - 1, Style.ACCENT);
        }
    }

    private void slot(GuiGraphics g, ItemStack @Nullable [] stacks, int slot, int x, int y, int mx, int my) {
        g.fill(x, y, x + CELL - 1, y + CELL - 1, 0xFF15151B);
        ItemStack s = stacks == null ? ItemStack.EMPTY : stacks[slot];
        if (!s.isEmpty()) {
            g.renderItem(s, x, y);
            g.renderItemDecorations(font, s, x, y);
            if (menu == null && mx >= x && mx < x + CELL - 1 && my >= y && my < y + CELL - 1 && my >= GRID_TOP && my < gridBottom) {
                g.setComponentTooltipForNextFrame(font, KitStacks.tooltip(s), mx, my);
            }
        }
    }

    private void renderPlus(GuiGraphics g, int x, int y, boolean hovered) {
        Style.box(g, x, y, CARD_W, CARD_H, hovered ? Style.CARD_HOVER : 0x00000000, hovered ? Style.ACCENT : Style.BORDER);
        int cx = x + CARD_W / 2;
        int cy = y + CARD_H / 2 - 5;
        int c = hovered ? Style.ACCENT : Style.TEXT_FAINT;
        g.fill(cx - 6, cy - 1, cx + 7, cy + 1, c);
        g.fill(cx - 1, cy - 6, cx + 1, cy + 7, c);
        g.drawCenteredString(font, Component.translatable("crystal.kits.new"), cx, cy + 12, hovered ? Style.TEXT : Style.TEXT_FAINT);
    }

    private void renderMenu(GuiGraphics g, Menu m, int mx, int my) {
        int h = m.options().size() * MENU_ROW + 8;
        Style.box(g, m.x(), m.y(), MENU_W, h, Style.PANEL, Style.BORDER);
        for (int i = 0; i < m.options().size(); i++) {
            Option o = m.options().get(i);
            int ry = m.y() + 4 + i * MENU_ROW;
            boolean hot = mx >= m.x() && mx < m.x() + MENU_W && my >= ry && my < ry + MENU_ROW;
            if (hot) {
                g.fill(m.x() + 1, ry, m.x() + MENU_W - 1, ry + MENU_ROW, o.danger() ? 0x33E5484D : Style.ACCENT_SOFT);
            }
            g.drawString(font, o.label(), m.x() + 8, ry + 3, o.danger() ? Style.DANGER : Style.TEXT, false);
        }
    }

    /** Small CC dialog with one text field; Enter or Save confirms. */
    static final class NameDialog extends Screen {
        private static final int W = 240;
        private final Screen parent;
        private final String initial;
        private final Consumer<String> onSave;
        private net.minecraft.client.gui.components.EditBox box;

        NameDialog(Screen parent, Component title, String initial, Consumer<String> onSave) {
            super(title);
            this.parent = parent;
            this.initial = initial;
            this.onSave = onSave;
        }

        @Override
        protected void init() {
            int l = (width - W) / 2;
            int t = height / 2 - 40;
            box = Style.field(new net.minecraft.client.gui.components.EditBox(font, l + 17, t + 34, W - 34, 12, title));
            box.setMaxLength(Kit.MAX_NAME);
            box.setValue(initial);
            addRenderableWidget(box);
            setInitialFocus(box);
            addRenderableWidget(new CButton(l + 12, t + 54, (W - 28) / 2, 20, Component.translatable("crystal.kits.save"), CButton.Kind.PRIMARY, b -> save()));
            addRenderableWidget(new CButton(l + 16 + (W - 28) / 2, t + 54, (W - 28) / 2, 20, Component.translatable("gui.cancel"), b -> onClose()));
        }

        private void save() {
            String name = Kit.clampName(box.getValue());
            if (!name.isEmpty()) {
                onSave.accept(name);
            }
            onClose();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
                save();
                return true;
            }
            return super.keyPressed(event);
        }

        @Override
        public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
            parent.renderBackground(g, mx, my, partialTick);
            g.fill(0, 0, width, height, 0x80000000);
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float partialTick) {
            int l = (width - W) / 2;
            int t = height / 2 - 40;
            Style.box(g, l, t, W, 84, Style.PANEL, Style.BORDER);
            g.drawString(font, title, l + 12, t + 12, Style.TEXT, false);
            Style.field(g, box);
            super.render(g, mx, my, partialTick);
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }
    }
}
