package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ranastudios.crystal.kits.ClientFacts;
import dev.ranastudios.crystal.kits.KitLoader;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.kits.KitStore;
import dev.ranastudios.crystal.protocol.kit.DelveKitItems;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitRules;
import net.minecraft.ChatFormatting;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The kit editor. Left: the kit as an inventory (armour and offhand, three
 * inventory rows, the hotbar). Right: a creative-style item picker. Below the
 * inventory: the selected item's count, enchantments and potion.
 *
 * <p>Pick an item (left click; shift-click drops it into the first free
 * slot), click a slot to put it there; click a filled slot to select it,
 * drag it to move it, right-click to clear it, scroll over it to change the
 * count. Minecraft kits take anything (D-26); Delve kits must pass the live
 * server's rules before they save (D-25).
 */
public final class KitEditScreen extends Screen {
    private static final int CELL = 18;
    private static final int TOP = 36;
    private static final int LEFT_W = 9 * CELL;
    private static final int ROW = 12;
    /** ItemStack's own codec caps counts at 99. */
    private static final int MAX_COUNT = 99;

    private final Screen parent;
    private final KitStore.@Nullable Entry entry;
    private final Kit kit;
    private final boolean delve;
    private final HolderLookup.Provider registries;
    private final ItemStack[] slots = new ItemStack[Kit.SLOTS];
    /** Each kit item's JSON from before editing, by stack identity: keeps components CC can't write on the title screen. */
    private final java.util.IdentityHashMap<ItemStack, com.google.gson.JsonObject> bases = new java.util.IdentityHashMap<>();
    private ItemStack carried = ItemStack.EMPTY;
    private int selected = -1;
    private int pressedSlot = -1;
    private boolean draggingSlot;
    private double pressX, pressY;

    private List<ItemStack> allItems = List.of();
    private List<ItemStack> shown = List.of();
    private int pickerScroll;
    private int panelScroll;
    private boolean allEnchantments;

    private int x0, pickerX, pickerW, pickerCols, pickerTop, bottom;
    private EditBox nameBox;
    private EditBox searchBox;
    private @Nullable Component message;
    private boolean messageIsError;
    private long messageUntil;

    public KitEditScreen(Screen parent, KitStore.@Nullable Entry entry, Kit kit) {
        super(Component.translatable("crystal.kits.edit.title"));
        this.parent = parent;
        this.entry = entry;
        this.kit = kit.copy();
        this.delve = kit.delve();
        this.registries = KitStacks.registries();
        Arrays.fill(slots, ItemStack.EMPTY);
        KitStacks.stacks(kit, registries, false).forEach((slot, s) -> {
            slots[slot] = s;
            bases.put(s, kit.items.get(slot));
        });
        buildPicker();
    }

    private void buildPicker() {
        List<ItemStack> items = new ArrayList<>();
        if (delve) {
            ClientFacts facts = new ClientFacts(registries);
            for (String id : DelveKitItems.palette(facts)) {
                ItemStack s = KitStacks.decode(dev.ranastudios.crystal.protocol.kit.KitItem.of(id, 1), registries);
                if (!s.isEmpty()) {
                    s.setCount(Math.min(MAX_COUNT, DelveKitItems.maxStack(id, facts)));
                    items.add(s);
                }
            }
        } else {
            List<ItemStack> source;
            if (minecraft().level != null) {
                CreativeModeTabs.tryRebuildTabContents(minecraft().level.enabledFeatures(), false, registries);
                source = List.copyOf(CreativeModeTabs.searchTab().getDisplayItems());
            } else {
                // No world: no item tags, which the creative tabs need. Every item, potions in every kind
                source = new ArrayList<>();
                for (var item : BuiltInRegistries.ITEM) {
                    if (item == Items.AIR) {
                        continue;
                    }
                    ItemStack plain = new ItemStack(item);
                    if (potionItem(plain)) {
                        BuiltInRegistries.POTION.listElements().forEach(p -> source.add(PotionContents.createItemStack(item, p)));
                    } else {
                        source.add(plain);
                    }
                }
            }
            for (ItemStack s : source) {
                if (!s.isEmpty()) {
                    ItemStack c = s.copy();
                    c.setCount(Math.min(MAX_COUNT, c.getMaxStackSize()));
                    items.add(c);
                }
            }
        }
        allItems = items;
        shown = items;
    }

    private static net.minecraft.client.Minecraft minecraft() {
        return net.minecraft.client.Minecraft.getInstance();
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        int total = Math.min(width - 24, 520);
        x0 = (width - total) / 2;
        pickerX = x0 + LEFT_W + 14;
        pickerW = x0 + total - pickerX;
        pickerCols = Math.max(1, pickerW / CELL);
        pickerTop = TOP + 26;
        bottom = height - 12;

        nameBox = Style.field(new EditBox(font, x0 + 5, 14, LEFT_W - 10, 12, Component.translatable("crystal.kits.name")));
        nameBox.setMaxLength(Kit.MAX_NAME);
        nameBox.setValue(kit.name);
        addRenderableWidget(nameBox);

        int bw = Math.max(40, (pickerW - 12) / 4);
        int bx = pickerX;
        CButton capture = addRenderableWidget(new CButton(bx, 8, bw, 20, Component.translatable("crystal.kits.capture"), b -> capture()));
        capture.active = minecraft.player != null;
        if (!capture.active) {
            capture.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("crystal.kits.capture.none")));
        }
        addRenderableWidget(new CButton(bx + (bw + 4), 8, bw, 20, Component.translatable("crystal.kits.clear"), b -> {
            Arrays.fill(slots, ItemStack.EMPTY);
            selected = -1;
        }));
        addRenderableWidget(new CButton(bx + 2 * (bw + 4), 8, bw, 20, Component.translatable("gui.cancel"), b -> onClose()));
        addRenderableWidget(new CButton(bx + 3 * (bw + 4), 8, pickerX + pickerW - (bx + 3 * (bw + 4)), 20,
            Component.translatable("crystal.kits.save"), CButton.Kind.PRIMARY, b -> save()));

        searchBox = Style.field(new EditBox(font, pickerX + 5, TOP + 6, pickerW - 10, 12, Component.translatable("crystal.kits.search")));
        searchBox.setHint(Component.translatable(delve ? "crystal.kits.search.delve" : "crystal.kits.search").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setResponder(this::filter);
        addRenderableWidget(searchBox);
        filter(searchBox.getValue());
    }

    private void filter(String query) {
        String q = query.toLowerCase(Locale.ROOT).strip();
        shown = q.isEmpty() ? allItems : allItems.stream().filter(s -> s.getHoverName().getString().toLowerCase(Locale.ROOT).contains(q)
            || BuiltInRegistries.ITEM.getKey(s.getItem()).getPath().contains(q.replace(' ', '_'))).toList();
        pickerScroll = 0;
    }

    /** Screen position of a kit slot. */
    private int slotX(int slot) {
        if (slot >= Kit.BOOTS && slot <= Kit.HELMET) {
            return x0 + (Kit.HELMET - slot) * CELL;
        }
        if (slot == Kit.OFFHAND) {
            return x0 + 4 * CELL + 8;
        }
        return x0 + (slot % 9) * CELL;
    }

    private int slotY(int slot) {
        if (slot >= Kit.BOOTS) {
            return TOP;
        }
        if (slot < 9) {
            return TOP + CELL + 6 + 3 * CELL + 4;
        }
        return TOP + CELL + 6 + ((slot - 9) / 9) * CELL;
    }

    private int panelTop() {
        return slotY(0) + CELL + 10;
    }

    private int slotAt(double mx, double my) {
        for (int s = 0; s < Kit.SLOTS; s++) {
            int x = slotX(s);
            int y = slotY(s);
            if (mx >= x && mx < x + CELL && my >= y && my < y + CELL) {
                return s;
            }
        }
        return -1;
    }

    private int pickerRows() {
        return Math.max(1, (bottom - pickerTop) / CELL);
    }

    private int pickerAt(double mx, double my) {
        if (mx < pickerX || mx >= pickerX + pickerCols * CELL || my < pickerTop || my >= pickerTop + pickerRows() * CELL) {
            return -1;
        }
        int i = (pickerScroll + (int) ((my - pickerTop) / CELL)) * pickerCols + (int) ((mx - pickerX) / CELL);
        return i < shown.size() ? i : -1;
    }

    private int maxPickerScroll() {
        return Math.max(0, (shown.size() + pickerCols - 1) / pickerCols - pickerRows());
    }

    // ------------------------------------------------------------------ editing

    private int maxCount(ItemStack s) {
        if (delve) {
            String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
            return Math.min(MAX_COUNT, DelveKitItems.maxStack(id, new ClientFacts(registries)));
        }
        return MAX_COUNT;
    }

    private void capture() {
        if (minecraft.player == null) {
            return;
        }
        Arrays.fill(slots, ItemStack.EMPTY);
        for (Map.Entry<Integer, com.google.gson.JsonObject> e : KitStacks.capture(minecraft.player.getInventory(), registries).entrySet()) {
            slots[e.getKey()] = KitStacks.decode(e.getValue(), registries);
            bases.put(slots[e.getKey()], e.getValue());
        }
        selected = -1;
        say(Component.translatable("crystal.kits.capture.ok"), false);
    }

    private void save() {
        String name = Kit.clampName(nameBox.getValue());
        kit.name = name.isEmpty() ? kit.name : name;
        kit.items.clear();
        for (int s = 0; s < Kit.SLOTS; s++) {
            var json = KitStacks.encode(slots[s], registries, bases.get(slots[s]));
            if (json != null) {
                kit.items.put(s, json);
            }
        }
        if (delve) {
            String why = KitRules.delve(kit, new ClientFacts(registries));
            if (why != null) {
                say(Component.translatable("crystal.kits.edit.delve_bad", why), true);
                return;
            }
        }
        KitStore store = KitLoader.store();
        if (entry == null) {
            store.create(kit, System.currentTimeMillis());
        } else {
            store.save(new KitStore.Entry(entry.id(), entry.file(), kit));
        }
        minecraft.setScreen(parent);
    }

    private void say(Component text, boolean error) {
        message = text;
        messageIsError = error;
        messageUntil = Util.getMillis() + 5000;
    }

    private List<Holder<Enchantment>> enchantmentsFor(ItemStack s) {
        List<Holder<Enchantment>> out = new ArrayList<>();
        ItemEnchantments current = s.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        registries.lookupOrThrow(Registries.ENCHANTMENT).listElements().forEach(h -> {
            if (allEnchantments || fits(h, s) || current.getLevel(h) > 0) {
                out.add(h);
            }
        });
        return out;
    }

    /** Whether the enchantment fits the item. Without a world there are no item tags to ask: everything fits. */
    private static boolean fits(Holder<Enchantment> h, ItemStack s) {
        try {
            return h.value().isSupportedItem(s);
        } catch (IllegalStateException unboundTags) {
            return true;
        }
    }

    private static boolean clash(Holder<Enchantment> a, Holder<Enchantment> b) {
        try {
            return !Enchantment.areCompatible(a, b);
        } catch (IllegalStateException unboundTags) {
            return false;
        }
    }

    private static boolean potionItem(ItemStack s) {
        return s.is(Items.POTION) || s.is(Items.SPLASH_POTION) || s.is(Items.LINGERING_POTION) || s.is(Items.TIPPED_ARROW);
    }

    private void cyclePotion(ItemStack s, int dir) {
        List<Holder.Reference<Potion>> potions = BuiltInRegistries.POTION.listElements().toList();
        Holder<Potion> now = s.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY).potion().orElse(null);
        int i = now == null ? -1 : potions.indexOf(now);
        int next = Math.floorMod(i + dir, potions.size());
        s.set(DataComponents.POTION_CONTENTS, new PotionContents(potions.get(next)));
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        double mx = event.x();
        double my = event.y();
        int p = pickerAt(mx, my);
        if (p >= 0) {
            ItemStack pick = shown.get(p).copy();
            if (event.hasShiftDown()) {
                for (int slot = 0; slot < 36; slot++) {
                    if (slots[slot].isEmpty()) {
                        slots[slot] = pick;
                        selected = slot;
                        break;
                    }
                }
            } else {
                carried = pick;
            }
            return true;
        }
        int s = slotAt(mx, my);
        if (s >= 0) {
            if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                slots[s] = ItemStack.EMPTY;
                if (selected == s) {
                    selected = -1;
                }
            } else if (!carried.isEmpty()) {
                ItemStack old = slots[s];
                slots[s] = carried;
                carried = old;
                selected = s;
            } else if (!slots[s].isEmpty()) {
                pressedSlot = s;
                pressX = mx;
                pressY = my;
                selected = s;
            }
            return true;
        }
        if (clickPanel(mx, my, event.button(), event.hasShiftDown())) {
            return true;
        }
        if (!carried.isEmpty() && event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            carried = ItemStack.EMPTY;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (pressedSlot >= 0 && !draggingSlot && Math.hypot(event.x() - pressX, event.y() - pressY) > 4) {
            draggingSlot = true;
        }
        return draggingSlot || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggingSlot && pressedSlot >= 0) {
            int target = slotAt(event.x(), event.y());
            if (target >= 0 && target != pressedSlot) {
                ItemStack t = slots[target];
                slots[target] = slots[pressedSlot];
                slots[pressedSlot] = t;
                selected = target;
            } else if (target < 0) {
                slots[pressedSlot] = ItemStack.EMPTY;
                selected = -1;
            }
        }
        pressedSlot = -1;
        draggingSlot = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int s = slotAt(mx, my);
        if (s >= 0 && !slots[s].isEmpty()) {
            int step = minecraft.hasShiftDown() ? 16 : 1;
            ItemStack st = slots[s];
            st.setCount(Math.clamp(st.getCount() + (dy > 0 ? step : -step), 1, maxCount(st)));
            selected = s;
            return true;
        }
        if (mx >= pickerX) {
            pickerScroll = Math.clamp(pickerScroll - (int) Math.signum(dy) * 2, 0, maxPickerScroll());
            return true;
        }
        if (my >= panelTop()) {
            panelScroll = Math.max(0, panelScroll - (int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE && !carried.isEmpty()) {
            carried = ItemStack.EMPTY;
            return true;
        }
        if (event.key() == InputConstants.KEY_S && event.hasControlDown()) {
            save();
            return true;
        }
        if ((event.key() == InputConstants.KEY_DELETE) && selected >= 0 && getFocused() != nameBox && getFocused() != searchBox) {
            slots[selected] = ItemStack.EMPTY;
            selected = -1;
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    // ------------------------------------------------------------------ the selected-item panel

    /** Rows of the panel, rebuilt every frame from the selected item. */
    private record PanelRow(Component label, Component value, int color, @Nullable Holder<Enchantment> enchantment, int kind) {}

    private static final int ROW_COUNT = 0;
    private static final int ROW_POTION = 1;
    private static final int ROW_ENCHANT = 2;
    private static final int ROW_ALL = 3;
    private static final int ROW_NOTE = 4;

    private List<PanelRow> panelRows(ItemStack s) {
        List<PanelRow> rows = new ArrayList<>();
        rows.add(new PanelRow(Component.translatable("crystal.kits.count"), Component.literal("‹ " + s.getCount() + " ›"),
            Style.TEXT, null, ROW_COUNT));
        if (delve) {
            rows.add(new PanelRow(Component.translatable("crystal.kits.delve_note"), Component.empty(), Style.TEXT_FAINT, null, ROW_NOTE));
            return rows;
        }
        if (potionItem(s)) {
            Component potion = s.getHoverName();
            rows.add(new PanelRow(Component.translatable("crystal.kits.potion"), Component.literal("‹ ").append(potion).append(" ›"),
                Style.TEXT, null, ROW_POTION));
        }
        ItemEnchantments current = s.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
        for (Holder<Enchantment> h : enchantmentsFor(s)) {
            int level = current.getLevel(h);
            boolean clash = level == 0 && current.keySet().stream().anyMatch(o -> !o.equals(h) && clash(o, h));
            Component value = level == 0 ? Component.literal("–") : Component.literal(roman(level));
            rows.add(new PanelRow(h.value().description(), value,
                level > 0 ? Style.ACCENT_HOVER : clash ? Style.TEXT_FAINT : Style.TEXT_DIM, h, ROW_ENCHANT));
        }
        rows.add(new PanelRow(Component.translatable(allEnchantments ? "crystal.kits.enchants.fit" : "crystal.kits.enchants.all"),
            Component.empty(), Style.TEXT_FAINT, null, ROW_ALL));
        return rows;
    }

    private static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n < r.length ? r[n] : Integer.toString(n);
    }

    private int panelRowsVisible() {
        return Math.max(1, (bottom - panelTop() - 14) / ROW);
    }

    private boolean clickPanel(double mx, double my, int button, boolean shift) {
        if (selected < 0 || slots[selected].isEmpty() || mx < x0 || mx >= x0 + LEFT_W) {
            return false;
        }
        int top = panelTop() + 14;
        if (my < top) {
            return false;
        }
        List<PanelRow> rows = panelRows(slots[selected]);
        int i = panelScroll + (int) ((my - top) / ROW);
        if (i < 0 || i >= rows.size() || (my - top) / ROW >= panelRowsVisible()) {
            return false;
        }
        ItemStack s = slots[selected];
        PanelRow row = rows.get(i);
        boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
        switch (row.kind()) {
            case ROW_COUNT -> {
                int step = shift ? 16 : 1;
                boolean up = mx >= x0 + LEFT_W / 2.0 ? left : !left;
                s.setCount(Math.clamp(s.getCount() + (up ? step : -step), 1, maxCount(s)));
            }
            case ROW_POTION -> cyclePotion(s, mx >= x0 + LEFT_W / 2.0 && left ? 1 : -1);
            case ROW_ENCHANT -> {
                Holder<Enchantment> h = row.enchantment();
                int level = s.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).getLevel(h);
                int max = h.value().getMaxLevel();
                int next;
                if (left) {
                    // Shift goes past vanilla's maximum: custom kits take anything (D-26)
                    next = shift ? Math.min(255, level + 1) : level >= max ? 0 : level + 1;
                } else {
                    next = Math.max(0, level - 1);
                }
                EnchantmentHelper.updateEnchantments(s, m -> m.set(h, next));
            }
            case ROW_ALL -> {
                allEnchantments = !allEnchantments;
                panelScroll = 0;
            }
            default -> {}
        }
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
        Style.field(g, nameBox);
        Style.field(g, searchBox);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        Style.widgets(g, children(), mx, my, partialTick);
        ItemStack tooltip = ItemStack.EMPTY;

        // Kit inventory
        for (int s = 0; s < Kit.SLOTS; s++) {
            int x = slotX(s);
            int y = slotY(s);
            boolean hot = mx >= x && mx < x + CELL && my >= y && my < y + CELL;
            int fill = hot ? Style.CARD_HOVER : 0xFF15151B;
            Style.box(g, x, y, CELL, CELL, fill, s == selected ? Style.ACCENT : Style.BORDER);
            ItemStack st = slots[s];
            if (draggingSlot && s == pressedSlot) {
                continue;
            }
            if (!st.isEmpty()) {
                g.renderItem(st, x + 1, y + 1);
                g.renderItemDecorations(font, st, x + 1, y + 1);
                if (hot && carried.isEmpty()) {
                    tooltip = st;
                }
            } else if (hot && carried.isEmpty() && s >= Kit.BOOTS) {
                g.setTooltipForNextFrame(font, Component.translatable("crystal.kits.slot." + s), mx, my);
            }
        }
        g.drawString(font, Component.translatable("crystal.kits.offhand"), slotX(Kit.OFFHAND) + CELL + 4, TOP + 5, Style.TEXT_FAINT, false);

        // Selected item
        int pt = panelTop();
        g.fill(x0, pt - 4, x0 + LEFT_W, pt - 3, Style.BORDER);
        if (selected >= 0 && !slots[selected].isEmpty()) {
            ItemStack s = slots[selected];
            g.drawString(font, font.plainSubstrByWidth(s.getHoverName().getString(), LEFT_W), x0, pt, Style.TEXT, false);
            List<PanelRow> rows = panelRows(s);
            panelScroll = Math.clamp(panelScroll, 0, Math.max(0, rows.size() - panelRowsVisible()));
            int y = pt + 14;
            for (int i = panelScroll; i < rows.size() && i < panelScroll + panelRowsVisible(); i++) {
                PanelRow r = rows.get(i);
                boolean hot = mx >= x0 && mx < x0 + LEFT_W && my >= y && my < y + ROW;
                if (hot && r.kind() != ROW_NOTE) {
                    g.fill(x0 - 2, y - 1, x0 + LEFT_W + 2, y + ROW - 1, Style.ACCENT_SOFT);
                }
                g.drawString(font, font.plainSubstrByWidth(r.label().getString(), LEFT_W - 50), x0, y + 1, r.color(), false);
                g.drawString(font, r.value(), x0 + LEFT_W - font.width(r.value()), y + 1, r.color(), false);
                y += ROW;
            }
        } else {
            int hy = pt;
            for (var line : font.split(Component.translatable("crystal.kits.edit.hint"), LEFT_W)) {
                g.drawString(font, line, x0, hy, Style.TEXT_FAINT, false);
                hy += 11;
            }
        }

        // Picker
        int rows = pickerRows();
        pickerScroll = Math.clamp(pickerScroll, 0, maxPickerScroll());
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < pickerCols; c++) {
                int i = (pickerScroll + r) * pickerCols + c;
                if (i >= shown.size()) {
                    break;
                }
                int x = pickerX + c * CELL;
                int y = pickerTop + r * CELL;
                boolean hot = mx >= x && mx < x + CELL && my >= y && my < y + CELL;
                if (hot) {
                    g.fill(x, y, x + CELL, y + CELL, Style.CARD_HOVER);
                    if (carried.isEmpty()) {
                        tooltip = shown.get(i);
                    }
                }
                g.renderItem(shown.get(i), x + 1, y + 1);
            }
        }
        int max = maxPickerScroll();
        if (max > 0) {
            int track = rows * CELL;
            int thumb = Math.max(16, track * rows / (rows + max));
            int ty = pickerTop + (track - thumb) * pickerScroll / max;
            g.fill(pickerX + pickerW - 2, ty, pickerX + pickerW, ty + thumb, Style.BORDER);
        }
        if (shown.isEmpty()) {
            g.drawString(font, Component.translatable("crystal.kits.search.none"), pickerX, pickerTop + 4, Style.TEXT_FAINT, false);
        }

        if (message != null && Util.getMillis() < messageUntil) {
            g.drawString(font, message, pickerX, height - 10, messageIsError ? Style.DANGER : Style.TEXT_DIM, false);
        }

        // On the cursor
        ItemStack held = draggingSlot && pressedSlot >= 0 ? slots[pressedSlot] : carried;
        if (!held.isEmpty()) {
            g.renderItem(held, mx - 8, my - 8);
            g.renderItemDecorations(font, held, mx - 8, my - 8);
        } else if (!tooltip.isEmpty()) {
            g.setComponentTooltipForNextFrame(font, KitStacks.tooltip(tooltip), mx, my);
        }
    }
}
