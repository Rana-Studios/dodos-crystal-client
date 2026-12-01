package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Opt;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.kits.KitLoader;
import dev.ranastudios.crystal.render.TotemPop;
import dev.ranastudios.crystal.render.grade.Grade;
import dev.ranastudios.crystal.render.model.CrystalModel;
import dev.ranastudios.crystal.render.preview.PreviewRenderer;
import dev.ranastudios.crystal.ui.anim.Spring;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Crystal Options (DESIGN §Crystal Options): tabs on the left, a search bar
 * across all tabs, a live preview on the right where useful. Every setting
 * applies the moment it changes (no Save button), has a reset arrow, and a
 * purple dot once it differs from CC's default. The whole config travels as
 * a share code (Export / Import).
 */
public final class CrystalOptionsScreen extends Screen {
    private static final int SIDEBAR_W = 104;
    private static final int ROW = 22;
    /** A row with its label above the control, for narrow columns (the Models tab). */
    private static final int STACKED = 34;
    private static final int HEAD = 16;
    private static final int PAD = 10;
    private static final long TOOLTIP_MS = 400;
    private static final List<String> MODEL_ITEMS = List.of("crystal", "anchor", "blocks", "totem", "pearl");
    private static final List<String> CRYSTAL_PRESETS = List.of("pebble", "orb", "prism", "shard", "halo", "vanilla");

    /** Remembered across openings, like the Practice screen's tab. */
    private static Opt.Tab tab = Opt.Tab.GENERAL;
    private static String modelItem = "crystal";
    /** The crystal's four pages (D-73). */
    private static final List<String> CRYSTAL_PAGES = List.of("crystal", "core", "movement", "extras");
    private static String crystalPage = "crystal";

    private final Screen parent;
    private final Spring open = new Spring(0.0);
    private long lastFrame;
    private EditBox search;

    // Panel layout
    private int px, py, pw, ph;
    private int cx, cy, cw, ch;
    // Rows of the current view
    /** A setting, a heading, or an action (a button that does something once, like restoring kits). */
    private record Row(@Nullable Opt<?> opt, @Nullable String heading, int y, int h, @Nullable String action) {
        Row(@Nullable Opt<?> opt, @Nullable String heading, int y, int h) {
            this(opt, heading, y, h, null);
        }
    }

    private final List<Row> rows = new ArrayList<>();
    /** The crystal preset bar; which one is lit is worked out every frame (none when Custom). */
    private final List<CButton> presetButtons = new ArrayList<>();
    private int contentH;
    private double scroll;
    // Where rows and the preview go inside the content area
    private int rowsX, rowsW, previewX, previewY, previewW, previewH;

    // Interaction
    private Opt.@Nullable Int dragging;
    private int dragX, dragW;
    private Opt.@Nullable Key capturing;
    private @Nullable Opt<?> hovered;
    private @Nullable String hoveredAction;
    private long hoveredSince;
    private float yaw = 30f, pitch = -22f;
    private boolean rotating;
    private boolean draggingHud;
    private long totemPreviewStart;
    private @Nullable Component message;
    private long messageUntil;

    public CrystalOptionsScreen(Screen parent) {
        super(Component.translatable("crystal.options.title"));
        dev.ranastudios.crystal.compat.Mc.bindItems();
        this.parent = parent;
        open.setTarget(1.0);
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        pw = Math.min(width - 24, 640);
        ph = Math.min(height - 24, 380);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        cx = px + SIDEBAR_W + PAD;
        cy = py + 40;
        cw = px + pw - PAD - cx;
        ch = py + ph - PAD - cy;

        presetButtons.clear();
        String keep = search == null ? "" : search.getValue();
        // Header: search, then the code and reset buttons at the right
        Component resetLabel = Component.translatable("crystal.options.reset_tab");
        int resetW = font.width(resetLabel) + 14;
        int hx = px + pw - PAD - resetW;
        search = Style.field(new EditBox(font, cx + 5, py + 14, Math.max(60, Math.min(220, hx - cx - 18)), 12, Component.translatable("crystal.options.search")));
        search.setHint(Component.translatable("crystal.options.search").withColor(Style.TEXT_FAINT));
        search.setValue(keep);
        search.setResponder(s -> layoutRows());
        addRenderableWidget(search);

        int ty = py + 40;
        int tabStep = Math.max(18, Math.min(22, (ph - 40 - PAD - 48) / Opt.Tab.values().length));
        for (Opt.Tab t : Opt.Tab.values()) {
            Opt.Tab target = t;
            addRenderableWidget(new CButton(px + PAD, ty, SIDEBAR_W - PAD, tabStep - 3, Component.translatable("crystal.options.tab." + t.name().toLowerCase(Locale.ROOT)),
                b -> switchTab(target)).selected(t == tab && search.getValue().isBlank()));
            ty += tabStep;
        }
        int by = py + ph - PAD - 18;
        addRenderableWidget(new CButton(px + PAD, by, SIDEBAR_W - PAD, 18, Component.translatable("gui.done"), CButton.Kind.PRIMARY, b -> onClose()));
        addRenderableWidget(new CButton(hx, py + 11, resetW, 18, resetLabel, b -> resetTab()));
        int half = (SIDEBAR_W - PAD - 3) / 2;
        addRenderableWidget(new CButton(px + PAD, by - 21, half, 17, Component.translatable("crystal.options.export"), b -> exportCode()));
        addRenderableWidget(new CButton(px + PAD + half + 3, by - 21, SIDEBAR_W - PAD - half - 3, 17,
            Component.translatable("crystal.options.import"), b -> importCode()));
        if (tab == Opt.Tab.MODELS && search.getValue().isBlank()) {
            int iy = cy;
            for (String item : MODEL_ITEMS) {
                addRenderableWidget(new CButton(cx, iy, 70, 18, Component.translatable("crystal.options.model." + item),
                    b -> {
                        modelItem = item;
                        scroll = 0;
                        rebuildWidgets();
                    }).selected(item.equals(modelItem)));
                iy += 22;
            }
            if ("crystal".equals(modelItem)) {
                int cols = presetColumns();
                int bw = (cw - 74 - 3 * (cols - 1)) / cols;
                for (int i = 0; i < CRYSTAL_PRESETS.size(); i++) {
                    String preset = CRYSTAL_PRESETS.get(i);
                    int bx = cx + 74 + (i % cols) * (bw + 3), byy = cy + (i / cols) * 19;
                    presetButtons.add(addRenderableWidget(new CButton(bx, byy, bw, 16, Component.translatable("crystal.options.crystal_model." + preset),
                        b -> CrystalConfig.set(Settings.CRYSTAL_MODEL, preset))));
                }
                // The crystal's pages, under the presets
                int rowsTop = cy + ((CRYSTAL_PRESETS.size() + cols - 1) / cols) * 19 + 3;
                // Each as wide as its name needs, the room left shared out, so no name is cut
                int[] widths = new int[CRYSTAL_PAGES.size()];
                int need = 0;
                for (int i = 0; i < widths.length; i++) {
                    widths[i] = font.width(Component.translatable("crystal.options.crystal_page." + CRYSTAL_PAGES.get(i))) + 10;
                    need += widths[i];
                }
                int spare = Math.max(0, cw - 74 - 3 * (widths.length - 1) - need) / widths.length;
                int bx = cx + 74;
                for (int i = 0; i < CRYSTAL_PAGES.size(); i++) {
                    String page = CRYSTAL_PAGES.get(i);
                    int w = widths[i] + spare;
                    int x = bx;
                    bx += w + 3;
                    addRenderableWidget(new CButton(x, rowsTop, w, 16, Component.translatable("crystal.options.crystal_page." + page),
                        b -> {
                            crystalPage = page;
                            scroll = 0;
                            rebuildWidgets();
                        }).selected(page.equals(crystalPage)));
                }
            }
        }
        layoutRows();
        if (tab == Opt.Tab.MODELS && search.getValue().isBlank() && "totem".equals(modelItem)) {
            addRenderableWidget(new CButton(previewX, previewY + previewH + 4, previewW, 18, Component.translatable("crystal.options.totem_play"),
                b -> totemPreviewStart = Util.getMillis()));
        }
    }

    /** Preset buttons per row: as many as fit with every name whole. */
    private int presetColumns() {
        int widest = 0;
        for (String p : CRYSTAL_PRESETS) {
            widest = Math.max(widest, font.width(Component.translatable("crystal.options.crystal_model." + p)) + 12);
        }
        return Math.clamp((cw - 74 + 3) / (widest + 3), 1, CRYSTAL_PRESETS.size());
    }

    /** Height of the preset bar on the Models tab's crystal page. */
    private int presetBarHeight() {
        if (!"crystal".equals(modelItem)) {
            return 0;
        }
        int cols = presetColumns();
        // The presets, then the crystal's page buttons (D-73)
        return ((CRYSTAL_PRESETS.size() + cols - 1) / cols) * 19 + 3 + 21;
    }

    private void switchTab(Opt.Tab t) {
        tab = t;
        scroll = 0;
        if (search != null) {
            search.setValue("");
        }
        rebuildWidgets();
    }

    /** Rows for the tab (or the search), and where the preview sits. */
    private void layoutRows() {
        rows.clear();
        String q = search == null ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        boolean searching = !q.isEmpty();
        // Render shows the Aesthetic scene too: the world's colour settings live there (D-73)
        boolean preview = !searching && (tab == Opt.Tab.AESTHETIC || tab == Opt.Tab.MODELS || tab == Opt.Tab.RENDER);
        rowsX = cx;
        rowsW = cw;
        previewW = previewH = 0;
        if (!searching && tab == Opt.Tab.MODELS) {
            int listW = 74;
            previewW = Math.min(150, (cw - listW) * 2 / 5);
            previewX = cx + listW;
            previewY = cy + presetBarHeight();
            previewH = Math.min(previewW, ch - (previewY - cy) - 24);
            rowsX = previewX + previewW + 8;
            rowsW = cx + cw - rowsX;
        } else if (preview) {
            // As big as fits while the settings column keeps room for whole labels
            previewW = Math.clamp(cw - 150, 120, 220);
            previewH = Math.min(previewW + (tab == Opt.Tab.AESTHETIC ? STRIP : 0), ch);
            previewX = cx + cw - previewW;
            previewY = cy;
            rowsW = cw - previewW - 12;
        } else if (!searching && tab == Opt.Tab.HUD) {
            previewW = cw;
            previewH = Math.min(ch - 2 * ROW - 8, cw * 9 / 16);
            previewX = cx;
            previewY = cy;
        }
        int y = searching ? 0 : (tab == Opt.Tab.MODELS ? presetBarHeight() : 0);
        if (!searching && tab == Opt.Tab.HUD) {
            y = previewH + 8;
        }
        String group = null;
        Opt.Tab lastTab = null;
        for (Opt<?> o : Settings.all()) {
            if (searching) {
                String label = Component.translatable(o.label()).getString().toLowerCase(Locale.ROOT);
                String tabName = Component.translatable("crystal.options.tab." + o.tab().name().toLowerCase(Locale.ROOT)).getString().toLowerCase(Locale.ROOT);
                if (!label.contains(q) && !tabName.contains(q) || o == Settings.HUD_X || o == Settings.HUD_Y) {
                    continue;
                }
                if (o.tab() != lastTab) {
                    lastTab = o.tab();
                    rows.add(new Row(null, "crystal.options.tab." + o.tab().name().toLowerCase(Locale.ROOT), y, HEAD));
                    y += HEAD;
                }
            } else {
                if (o.tab() != tab || o == Settings.HUD_X || o == Settings.HUD_Y) {
                    continue;
                }
                if (tab == Opt.Tab.MODELS && !modelGroup(o).equals(modelItem)) {
                    continue;
                }
                if (tab == Opt.Tab.MODELS && o == Settings.CRYSTAL_MODEL) {
                    continue;
                }
                if (tab == Opt.Tab.MODELS && "crystal".equals(modelItem) && !Settings.crystalPage(o).equals(crystalPage)) {
                    continue;
                }
                if (!o.group().isEmpty() && !o.group().equals(group) && tab != Opt.Tab.MODELS) {
                    group = o.group();
                    rows.add(new Row(null, "crystal.options.group." + group, y, HEAD));
                    y += HEAD;
                }
            }
            int h = o instanceof Opt.Multi m ? multiHeight(m, rowsW) : stacked() && !(o instanceof Opt.Bool) ? STACKED : ROW;
            if (o == Settings.FAST_CRYSTAL) {
                h += 11;
            }
            rows.add(new Row(o, null, y, h));
            y += h;
        }
        // General ends with the kit actions: Restore default kits lives here since Crystal Options exists (D-30)
        if (!searching && tab == Opt.Tab.GENERAL) {
            rows.add(new Row(null, "crystal.options.group.kits", y, HEAD));
            y += HEAD;
            rows.add(new Row(null, null, y, ROW, "restore_kits"));
            y += ROW;
        }
        contentH = y;
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentH - ch));
    }

    private static String modelGroup(Opt<?> o) {
        return switch (o.group()) {
            case "crystal", "anchor", "totem", "pearl" -> o.group();
            case "crystal_fx" -> "crystal";
            default -> "blocks";
        };
    }

    // ------------------------------------------------------------------ actions

    private <T> void change(Opt<T> opt, T value) {
        // Moving a crystal slider while a preset is chosen starts a custom crystal from that preset
        if (opt.group().equals("crystal") && opt != Settings.CRYSTAL_MODEL && !"custom".equals(CrystalConfig.s(Settings.CRYSTAL_MODEL))) {
            CrystalModel from = CrystalModel.preset(CrystalConfig.s(Settings.CRYSTAL_MODEL));
            (from != null ? from : CrystalModel.preset("pebble")).toCustom();
        }
        CrystalConfig.set(opt, value);
        if (opt == Settings.CRYSTAL_MODEL) {
            rebuildWidgets();
        }
    }

    private void resetTab() {
        CrystalConfig.resetTab(tab);
        say(Component.translatable("crystal.options.reset_done"));
        rebuildWidgets();
    }

    private void exportCode() {
        minecraft.keyboardHandler.setClipboard(CrystalConfig.exportCode());
        say(Component.translatable("crystal.options.exported"));
    }

    private void importCode() {
        boolean ok = CrystalConfig.importCode(minecraft.keyboardHandler.getClipboard());
        say(Component.translatable(ok ? "crystal.options.imported" : "crystal.options.import_bad"));
        rebuildWidgets();
    }

    private void say(Component c) {
        message = c;
        messageUntil = Util.getMillis() + 3000;
    }

    @Override
    public void onClose() {
        CrystalConfig.save();
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }

    // ------------------------------------------------------------------ input

    private int rowTop(Row r) {
        return cy + r.y() - (int) scroll;
    }

    private @Nullable Row rowAt(double mx, double my) {
        if (mx < rowsX || mx > rowsX + rowsW || my < cy || my > cy + ch) {
            return null;
        }
        for (Row r : rows) {
            int top = rowTop(r);
            if (my >= top && my < top + r.h()) {
                return r;
            }
        }
        return null;
    }

    /** Narrow columns put each label above its control, so no label is ever cut short. */
    private boolean stacked() {
        return rowsW < 230;
    }

    /** The control area of a row: the right part, or the line under the label when stacked. */
    private int controlX() {
        return stacked() ? rowsX + 8 : rowsX + rowsW - controlW() - 16;
    }

    private int controlW() {
        return stacked() ? rowsW - 24 : Math.clamp((int) (rowsW * 0.45), 100, 150);
    }

    /** The top of the control inside a row starting at {@code top}. */
    private int controlTop(Opt<?> o, int top) {
        return stacked() && !(o instanceof Opt.Bool) ? top + 12 : top;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (super.mouseClicked(event, doubleClick)) {
            // A clicked button lets go of the focus: its focus border looked like "selected"
            if (getFocused() instanceof CButton) {
                setFocused(null);
            }
            return true;
        }
        if (capturing != null) {
            capturing = null;
            return true;
        }
        if (previewW > 0 && mx >= previewX && mx < previewX + previewW && my >= previewY && my < previewY + previewH) {
            if (tab == Opt.Tab.HUD && search.getValue().isBlank()) {
                draggingHud = true;
                moveHud(mx, my);
            } else {
                rotating = true;
            }
            return true;
        }
        Row r = rowAt(mx, my);
        if (r != null && "restore_kits".equals(r.action()) && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (mx >= rowsX + rowsW - 16 - 80) {
                int n = KitLoader.store().restoreDefaults(System.currentTimeMillis());
                say(n == 0 ? Component.translatable("crystal.kits.restore.none") : Component.translatable("crystal.kits.restore.ok", n));
            }
            return true;
        }
        if (r == null || r.opt() == null || event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        Opt<?> o = r.opt();
        if (o.later() != null || blocked(o)) {
            return true;
        }
        int top = rowTop(r);
        // Reset arrow
        if (mx >= rowsX + rowsW - 13 && shownPreset(o) == null && !CrystalConfig.isDefault(o) && my < top + (stacked() && !(o instanceof Opt.Bool) ? 12 : ROW)) {
            resetOne(o);
            return true;
        }
        int x = controlX(), w = controlW();
        switch (o) {
            case Opt.Bool b -> change(b, !shown(b));
            case Opt.Int i -> {
                if (mx >= x && mx <= x + w - 40) {
                    dragging = i;
                    dragX = x;
                    dragW = w - 40;
                    slide(mx);
                }
            }
            case Opt.Choice c -> clickChoice(c, mx, x, w);
            case Opt.Key k -> {
                if (stacked() || mx >= x + w - 80) {
                    capturing = k;
                }
            }
            case Opt.Multi m -> clickMulti(m, mx, my, top);
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private <T> void resetOne(Opt<T> o) {
        change(o, o.def());
    }

    private void slide(double mx) {
        Opt.Int i = dragging;
        if (i == null) {
            return;
        }
        double t = Mth.clamp((mx - dragX) / dragW, 0, 1);
        change(i, i.clamp((int) Math.round(i.min() + t * (i.max() - i.min()))));
    }

    private void clickChoice(Opt.Choice c, double mx, int x, int w) {
        List<String> opts = c.options();
        if (segmented(c, w)) {
            int sw = w / opts.size();
            int i = (int) ((mx - x) / sw);
            if (i >= 0 && i < opts.size()) {
                change(c, opts.get(i));
            }
        } else if (mx >= x && mx < x + 16) {
            change(c, c.next(shown(c), -1));
        } else if (mx >= x + w - 16 && mx < x + w) {
            change(c, c.next(shown(c), 1));
        } else if (mx >= x && mx < x + w) {
            change(c, c.next(shown(c), 1));
        }
    }

    private boolean segmented(Opt.Choice c, int w) {
        if (c.options().size() > 4) {
            return false;
        }
        int sw = w / c.options().size();
        for (String o : c.options()) {
            if (font.width(Component.translatable(c.label() + "." + o)) > sw - 6) {
                return false;
            }
        }
        return true;
    }

    private int multiHeight(Opt.Multi m, int w) {
        int x = 0, lines = 1;
        for (String o : m.options()) {
            int cwid = font.width(Component.translatable(m.label() + "." + o)) + 12;
            if (x + cwid > w - 8) {
                lines++;
                x = 0;
            }
            x += cwid + 4;
        }
        return 18 + lines * 18;
    }

    private void clickMulti(Opt.Multi m, double mx, double my, int top) {
        int x = rowsX, y = top + 18;
        Set<String> on = new LinkedHashSet<>(CrystalConfig.get(m));
        for (String o : m.options()) {
            int cwid = font.width(Component.translatable(m.label() + "." + o)) + 12;
            if (x + cwid > rowsX + rowsW - 8) {
                x = rowsX;
                y += 18;
            }
            if (mx >= x && mx < x + cwid && my >= y && my < y + 14) {
                if (!on.remove(o)) {
                    on.add(o);
                }
                change(m, Set.copyOf(on));
                return;
            }
            x += cwid + 4;
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (dragging != null) {
            slide(event.x());
            return true;
        }
        if (draggingHud) {
            moveHud(event.x(), event.y());
            return true;
        }
        if (rotating) {
            yaw += (float) dx * 1.2f;
            pitch = Mth.clamp(pitch + (float) dy * 0.8f, -80f, 80f);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = null;
        rotating = false;
        draggingHud = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx >= rowsX && mx <= rowsX + rowsW && my >= cy && my <= cy + ch) {
            scroll = Mth.clamp(scroll - sy * 20, 0, Math.max(0, contentH - ch));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (capturing != null) {
            int key = event.key();
            if (key == InputConstants.KEY_ESCAPE) {
                capturing = null;
            } else {
                change(capturing, key == InputConstants.KEY_BACKSPACE || key == InputConstants.KEY_DELETE ? Opt.Key.UNBOUND : key);
                capturing = null;
            }
            return true;
        }
        return super.keyPressed(event);
    }

    // ------------------------------------------------------------------ HUD editor

    /** Where the HUD pill goes, dragged in the mock screen; snaps to the centre and the edges. */
    private void moveHud(double mx, double my) {
        int x = (int) Math.round((mx - previewX) / previewW * 1000);
        int y = (int) Math.round((my - previewY) / previewH * 1000);
        if (Math.abs(x - 500) < 25) {
            x = 500;
        }
        y = Math.max(0, y - 30);
        if (y < 25) {
            y = 0;
        }
        if (y > 1000 - 90) {
            y = 1000;
        }
        CrystalConfig.set(Settings.HUD_X, Math.clamp(x, 0, 1000));
        CrystalConfig.set(Settings.HUD_Y, Math.clamp(y, 0, 1000));
    }

    // ------------------------------------------------------------------ render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        if (minecraft.level == null) {
            renderPanorama(g, partialTick);
            g.fill(0, 0, width, height, Style.OVERLAY);
        } else {
            // No blur in a world: the world behind shows the settings live
            g.fill(0, 0, width, height, 0x55000000);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        long now = System.nanoTime();
        open.update(lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1e9));
        lastFrame = now;
        float p = (float) open.position();
        int lift = Math.round((1f - p) * 30f);

        String model = CrystalConfig.s(Settings.CRYSTAL_MODEL);
        for (int i = 0; i < presetButtons.size(); i++) {
            presetButtons.get(i).selected(CRYSTAL_PRESETS.get(i).equals(model));
        }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, lift);
        Style.box(g, px, py, pw, ph, ARGB.multiplyAlpha(Style.PANEL, Math.min(1f, p * 1.4f)), Style.BORDER);
        g.fill(px + SIDEBAR_W, py + 1, px + SIDEBAR_W + 1, py + ph - 1, Style.BORDER);
        g.drawString(font, title, px + PAD, py + 15, Style.ACCENT, false);
        Style.field(g, search);

        int sy = (int) (my - lift);
        if (previewW > 0) {
            renderPreview(g, mx, sy);
        }
        g.enableScissor(rowsX - 2, cy, rowsX + rowsW + 2, cy + ch);
        hovered = null;
        String actionBefore = hoveredAction;
        hoveredAction = null;
        for (Row r : rows) {
            int top = rowTop(r);
            if (top + r.h() < cy || top > cy + ch) {
                continue;
            }
            if (r.heading() != null) {
                g.drawString(font, Component.translatable(r.heading()).getString().toUpperCase(Locale.ROOT), rowsX, top + 5, Style.TEXT_FAINT, false);
            } else if (r.action() != null) {
                actionRow(g, top, mx, sy);
            } else {
                renderRow(g, r, top, mx, sy);
            }
        }
        g.disableScissor();
        if (contentH > ch) {
            int barH = Math.max(20, ch * ch / contentH);
            int barY = cy + (int) ((ch - barH) * scroll / Math.max(1, contentH - ch));
            g.fill(rowsX + rowsW + 3, barY, rowsX + rowsW + 5, barY + barH, Style.BORDER);
        }
        for (var child : children()) {
            if (child instanceof net.minecraft.client.gui.components.Renderable w) {
                w.render(g, mx, sy, partialTick);
            }
        }
        if (message != null && Util.getMillis() < messageUntil) {
            g.drawString(font, message, cx, py + ph - PAD - 4, Style.TEXT_DIM, false);
        }
        pose.popMatrix();
        tooltip(g, mx, my);
    }

    /** The preset whose values the crystal rows show, or null when the crystal is Custom. */
    private static @Nullable CrystalModel shownPreset(Opt<?> o) {
        if (!"crystal".equals(o.group()) || o == Settings.CRYSTAL_MODEL) {
            return null;
        }
        String model = CrystalConfig.s(Settings.CRYSTAL_MODEL);
        if ("custom".equals(model)) {
            return null;
        }
        // Vanilla has no sliders of its own: a slider moved from Vanilla starts from Pebble, so show Pebble's
        CrystalModel p = CrystalModel.preset(model);
        return p != null ? p : CrystalModel.preset("pebble");
    }

    /** The value a row shows: the setting, or the picked preset's value for crystal settings. */
    @SuppressWarnings("unchecked")
    private static <T> T shown(Opt<T> o) {
        CrystalModel p = shownPreset(o);
        return p == null ? CrystalConfig.get(o) : (T) p.valueOf(o);
    }

    /** Colour and items of the refill highlight only matter while it is on. */
    private static boolean blocked(Opt<?> o) {
        return (o == Settings.REFILL_COLOUR || o == Settings.REFILL_ITEMS) && !CrystalConfig.on(Settings.REFILL_ON);
    }

    private void renderRow(GuiGraphics g, Row r, int top, int mx, int my) {
        Opt<?> o = r.opt();
        boolean later = o.later() != null;
        // A picked preset's values are the preset's, not changes of yours: no dot or reset arrow for them
        boolean changed = !later && shownPreset(o) == null && !CrystalConfig.isDefault(o);
        boolean over = mx >= rowsX && mx < rowsX + rowsW && my >= top && my < top + r.h();
        if (over) {
            g.fill(rowsX - 2, top, rowsX + rowsW + 2, top + r.h(), 0x0FFFFFFF);
            if (hovered != o) {
                hoveredSince = Util.getMillis();
            }
            hovered = o;
        }
        int textColour = later ? Style.TEXT_FAINT : Style.TEXT;
        int lx = rowsX + 8;
        if (changed) {
            g.fill(rowsX + 1, top + 9, rowsX + 4, top + 12, Style.ACCENT);
        }
        boolean stack = stacked() && !(o instanceof Opt.Bool) && !(o instanceof Opt.Multi);
        int labelRoom = stack || o instanceof Opt.Multi ? rowsW - (changed ? 22 : 10) : (o instanceof Opt.Bool ? rowsW - 52 : controlX() - lx - 6);
        String label = font.plainSubstrByWidth(Component.translatable(o.label()).getString(), Math.max(20, labelRoom));
        int labelY = stack || o instanceof Opt.Multi ? top + 3 : top + 7;
        g.drawString(font, label, lx, labelY, textColour, false);
        if (later) {
            String badge = Component.translatable("crystal.options.arrives", o.later()).getString();
            int bw = font.width(badge) + 8;
            int bx = rowsX + rowsW - 16 - bw;
            Style.box(g, bx, top + 4, bw, 13, Style.CARD, Style.BORDER);
            g.drawString(font, badge, bx + 4, top + 7, Style.TEXT_FAINT, false);
            return;
        }
        if (changed) {
            boolean hot = mx >= rowsX + rowsW - 13 && mx < rowsX + rowsW && my >= top && my < top + ROW;
            g.drawString(font, "↺", rowsX + rowsW - 10, labelY, hot ? Style.ACCENT_HOVER : Style.TEXT_DIM, false);
        }
        int x = controlX(), w = controlW(), ct = controlTop(o, top);
        switch (o) {
            case Opt.Bool b -> toggle(g, rowsX + rowsW - 16 - 28, top + 4, shown(b));
            case Opt.Int i -> slider(g, i, x, ct, w);
            case Opt.Choice c -> choice(g, c, x, ct, w, mx, my);
            case Opt.Key k -> key(g, k, stacked() ? x : x + w - 80, ct + 3, stacked() ? w : 80);
            case Opt.Multi m -> chips(g, m, top);
        }
        if (o == Settings.FAST_CRYSTAL) {
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("crystal.options.fast_crystal.warning").getString(), rowsW - 16),
                lx, top + ROW - 2, Style.DANGER, false);
        }
        if (blocked(o)) {
            // Dimmed: the panel colour laid over the row
            g.fill(rowsX - 2, top, rowsX + rowsW + 2, top + r.h(), 0xB0141419);
        }
    }

    private void actionRow(GuiGraphics g, int top, int mx, int my) {
        g.drawString(font, font.plainSubstrByWidth(Component.translatable("crystal.options.restore_kits").getString(), rowsW - 110),
            rowsX + 8, top + 7, Style.TEXT, false);
        int bx = rowsX + rowsW - 16 - 80;
        boolean hot = mx >= bx && mx < bx + 80 && my >= top + 3 && my < top + 19;
        Style.box(g, bx, top + 3, 80, 16, hot ? Style.CARD_HOVER : Style.CARD, hot ? Style.ACCENT : Style.BORDER);
        String t = Component.translatable("crystal.kits.restore").getString();
        g.drawString(font, t, bx + (80 - font.width(t)) / 2, top + 7, Style.TEXT, false);
        if (my >= top && my < top + ROW && mx >= rowsX && mx < rowsX + rowsW) {
            if (hoveredAction == null) {
                hoveredSince = Util.getMillis();
            }
            hoveredAction = "restore_kits";
        }
    }

    private void toggle(GuiGraphics g, int x, int y, boolean on) {
        Style.box(g, x, y, 28, 14, on ? Style.ACCENT : Style.CARD, on ? Style.ACCENT : Style.BORDER);
        int kx = on ? x + 16 : x + 2;
        g.fill(kx, y + 2, kx + 10, y + 12, on ? Style.TEXT : Style.TEXT_DIM);
    }

    private void slider(GuiGraphics g, Opt.Int i, int x, int top, int w) {
        int v = shown(i);
        int sw = w - 40;
        float t = (v - i.min()) / (float) Math.max(1, i.max() - i.min());
        int y = top + 10;
        g.fill(x, y, x + sw, y + 2, Style.BORDER);
        g.fill(x, y, x + Math.round(sw * t), y + 2, Style.ACCENT);
        // A faint tick where vanilla is
        float n = (i.neutral() - i.min()) / (float) Math.max(1, i.max() - i.min());
        int nx = x + Math.round(sw * n);
        g.fill(nx, y - 3, nx + 1, y + 5, Style.TEXT_FAINT);
        int kx = x + Math.round(sw * t);
        g.fill(kx - 3, y - 4, kx + 3, y + 6, dragging == i ? Style.ACCENT_HOVER : Style.TEXT);
        String val = i == Settings.CRYSTAL_HEIGHT ? Component.translatable("crystal.options.crystal_height.value", String.format(java.util.Locale.ROOT, "%+.1f", v / 10f)).getString()
            : v + (i.unit().isEmpty() ? "" : " " + i.unit());
        g.drawString(font, val, x + w - font.width(val), top + 7, Style.TEXT_DIM, false);
    }

    private void choice(GuiGraphics g, Opt.Choice c, int x, int top, int w, int mx, int my) {
        String cur = shown(c);
        if (segmented(c, w)) {
            int n = c.options().size();
            int sw = w / n;
            for (int i = 0; i < n; i++) {
                String o = c.options().get(i);
                boolean sel = o.equals(cur);
                int bx = x + i * sw;
                Style.box(g, bx, top + 3, sw - 2, 16, sel ? Style.ACCENT_SOFT : Style.CARD, sel ? Style.ACCENT : Style.BORDER);
                String t = Component.translatable(c.label() + "." + o).getString();
                g.drawString(font, t, bx + (sw - 2 - font.width(t)) / 2, top + 7, sel ? Style.TEXT : Style.TEXT_DIM, false);
                if (c.options() == Settings.COLOURS || c == Settings.REFILL_COLOUR) {
                    swatch(g, bx + 3, top + 7, o);
                }
            }
            return;
        }
        Style.box(g, x, top + 3, w, 16, Style.CARD, Style.BORDER);
        g.drawString(font, "‹", x + 5, top + 7, Style.TEXT_DIM, false);
        g.drawString(font, "›", x + w - 9, top + 7, Style.TEXT_DIM, false);
        String t = Component.translatable(c.label() + "." + cur).getString();
        int rgb = colourOf(c, cur);
        int tx = x + (w - font.width(t)) / 2 + (rgb != 0 ? 5 : 0);
        if (rgb != 0) {
            g.fill(tx - 10, top + 7, tx - 3, top + 14, rgb);
        }
        g.drawString(font, t, tx, top + 7, Style.TEXT, false);
    }

    private static int colourOf(Opt.Choice c, String option) {
        if (c.options().contains("purple") || c.options().contains("red")) {
            if ("accent".equals(option)) {
                return Settings.rgb(CrystalConfig.s(Settings.ACCENT_CRYSTAL));
            }
            return Settings.rgb(option);
        }
        return 0;
    }

    private void swatch(GuiGraphics g, int x, int y, String option) {
        int rgb = Settings.rgb(option);
        if (rgb != 0) {
            g.fill(x, y, x + 5, y + 5, rgb);
        }
    }

    private void key(GuiGraphics g, Opt.Key k, int x, int y, int w) {
        boolean cap = capturing == k;
        Style.box(g, x, y, w, 16, cap ? Style.ACCENT_SOFT : Style.CARD, cap ? Style.ACCENT : Style.BORDER);
        int code = CrystalConfig.get(k);
        String t = cap ? Component.translatable("crystal.options.press_key").getString()
            : code == Opt.Key.UNBOUND ? Component.translatable("crystal.options.unbound").getString()
            : InputConstants.Type.KEYSYM.getOrCreate(code).getDisplayName().getString();
        g.drawString(font, font.plainSubstrByWidth(t, w - 6), x + (w - Math.min(w - 6, font.width(t))) / 2, y + 4, cap ? Style.TEXT : Style.TEXT_DIM, false);
    }

    private void chips(GuiGraphics g, Opt.Multi m, int top) {
        Set<String> on = CrystalConfig.get(m);
        int x = rowsX, y = top + 18;
        for (String o : m.options()) {
            String t = Component.translatable(m.label() + "." + o).getString();
            int cwid = font.width(t) + 12;
            if (x + cwid > rowsX + rowsW - 8) {
                x = rowsX;
                y += 18;
            }
            boolean sel = on.contains(o);
            Style.box(g, x, y, cwid, 14, sel ? Style.ACCENT_SOFT : Style.CARD, sel ? Style.ACCENT : Style.BORDER);
            g.drawString(font, t, x + 6, y + 3, sel ? Style.TEXT : Style.TEXT_DIM, false);
            x += cwid + 4;
        }
    }

    private void renderPreview(GuiGraphics g, int mx, int my) {
        Style.box(g, previewX, previewY, previewW, previewH, 0xFF0E0E13, Style.BORDER);
        if (tab == Opt.Tab.HUD && search.getValue().isBlank()) {
            hudPreview(g);
            return;
        }
        if (tab == Opt.Tab.MODELS && "totem".equals(modelItem)) {
            TotemPop.drawInto(g, previewX + 1, previewY + 1, previewW - 2, previewH - 2, totemPreviewStart);
            String hint = Component.translatable("crystal.options.totem_hint").getString();
            g.drawString(font, hint, previewX + (previewW - font.width(hint)) / 2, previewY + previewH / 2 - 4, Style.TEXT_FAINT, false);
            return;
        }
        boolean aesthetic = tab == Opt.Tab.AESTHETIC;
        boolean sky = aesthetic || tab == Opt.Tab.RENDER;
        // Aesthetic and Render: the 3D scene over a sky; Aesthetic adds an inventory strip under it for Dark GUIs and
        // Refill highlight
        int sceneH = aesthetic ? previewH - STRIP : previewH;
        if (sky) {
            g.fillGradient(previewX + 1, previewY + 1, previewX + previewW - 1, previewY + sceneH,
                Grade.previewColour(0xFF6F9EF5), Grade.previewColour(0xFFC4DAFF));
        }
        if (aesthetic) {
            int slots = Math.min(Strip.ITEMS.size(), (previewW - 6) / 18);
            inventoryStrip(g, previewX + (previewW - slots * 18) / 2, previewY + sceneH + 5, slots);
        }
        PreviewRenderer.Scene scene = switch (tab) {
            case MODELS -> switch (modelItem) {
                case "anchor" -> PreviewRenderer.Scene.ANCHOR;
                case "blocks" -> PreviewRenderer.Scene.BLOCKS;
                case "pearl" -> PreviewRenderer.Scene.PEARL;
                default -> PreviewRenderer.Scene.CRYSTAL;
            };
            default -> PreviewRenderer.Scene.AESTHETIC;
        };
        if (!rotating) {
            yaw += 0.25f;
        }
        float scale = previewW / (scene == PreviewRenderer.Scene.AESTHETIC ? 3.4f : 3.2f);
        //? if >=26.1 {
        /*// The preview is never inside a scissored area here (the scrolling rows end above it)
        ((dev.ranastudios.crystal.mixin.ui.GuiGraphicsAccessor) g).crystal$guiRenderState().addPicturesInPictureState(new PreviewRenderer.State(scene,
            yaw, pitch, previewX + 1, previewY + 1, previewX + previewW - 1, previewY + sceneH - 1, scale, null));
        *///?} else {
        g.guiRenderState.submitPicturesInPictureState(new PreviewRenderer.State(scene, yaw, pitch,
            previewX + 1, previewY + 1, previewX + previewW - 1, previewY + sceneH - 1, scale, g.scissorStack.peek()));
        //?}
        String hint = Component.translatable("crystal.options.preview_drag").getString();
        g.drawString(font, hint, previewX + 4, sky ? previewY + 4 : previewY + sceneH - 11, sky ? 0xAA20242C : Style.TEXT_FAINT, false);
        if (!Grade.wanted() && sky) {
            String off = Component.translatable("crystal.options.desaturation_off").getString();
            g.drawString(font, off, previewX + 4, previewY + 4, Style.TEXT_FAINT, false);
        }
    }

    /** Height of the inventory strip under the Aesthetic scene. */
    private static final int STRIP = 30;
    private static final net.minecraft.resources.Identifier INVENTORY = net.minecraft.resources.Identifier.withDefaultNamespace("textures/gui/container/inventory.png");
    /** Made when first drawn (26.1 can't make item stacks before the items' data is attached). */
    private static final class Strip {
        static final List<net.minecraft.world.item.ItemStack> ITEMS = List.of(
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NETHERITE_SWORD),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ENDER_PEARL, 16),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OBSIDIAN, 64),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.END_CRYSTAL, 64),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GOLDEN_APPLE, 64),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.RESPAWN_ANCHOR, 64),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.GLOWSTONE, 64),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.TOTEM_OF_UNDYING),
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EXPERIENCE_BOTTLE, 64));
    }

    /** A row of vanilla's inventory, drawn exactly as inventory screens are: dark or not, with the refill backgrounds. */
    private void inventoryStrip(GuiGraphics g, int x, int y, int slots) {
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, INVENTORY, x - 1, y - 1, 7f, 141f, slots * 18 + 1, 20, 256, 256);
        // Vanilla's right edge, so a shortened strip still has its border
        g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, INVENTORY, x + slots * 18, y - 1, 169f, 141f, 1, 20, 256, 256);
        for (int i = 0; i < slots; i++) {
            int sx = x + 1 + i * 18;
            RefillHighlight.slot(g, sx, y + 1, Strip.ITEMS.get(i));
            g.renderItem(Strip.ITEMS.get(i), sx, y + 1);
            g.renderItemDecorations(font, Strip.ITEMS.get(i), sx, y + 1);
        }
    }

    private void hudPreview(GuiGraphics g) {
        // A mock screen; the pill is drawn at the same place, scaled down
        g.fill(previewX + 1, previewY + 1, previewX + previewW - 1, previewY + previewH - 1, 0xFF2A2F36);
        g.fill(previewX + previewW / 2, previewY + 1, previewX + previewW / 2 + 1, previewY + previewH - 1, 0x22FFFFFF);
        float k = previewW / (float) Math.max(1, width);
        float scale = CrystalConfig.i(Settings.HUD_SCALE) / 100f * Math.max(0.35f, k);
        String[] labels = {"TIME", "CYCLES", "CPS", "MISSES"};
        String[] values = {"54.2s", "31", "4.3", "2"};
        int total = 0;
        int[] ws = new int[4];
        for (int i = 0; i < 4; i++) {
            ws[i] = Math.max(font.width(labels[i]), font.width(values[i])) + 16;
            total += ws[i];
        }
        float ccx = previewX + previewW * CrystalConfig.i(Settings.HUD_X) / 1000f;
        float top = previewY + previewH * CrystalConfig.i(Settings.HUD_Y) / 1000f;
        top = Math.clamp(top, previewY + 3f, previewY + previewH - 26 * scale - 3f);
        float half = total * scale / 2f;
        ccx = Math.clamp(ccx, previewX + half + 3f, previewX + previewW - half - 3f);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(ccx, top);
        pose.scale(scale, scale);
        Style.box(g, -total / 2, 0, total, 26, draggingHud ? Style.ACCENT_SOFT : Style.PANEL, draggingHud ? Style.ACCENT : Style.BORDER);
        int col = -total / 2;
        for (int i = 0; i < 4; i++) {
            int mid = col + ws[i] / 2;
            g.drawString(font, labels[i], mid - font.width(labels[i]) / 2, 4, Style.TEXT_FAINT, false);
            g.drawString(font, values[i], mid - font.width(values[i]) / 2, 15, Style.TEXT, false);
            col += ws[i];
        }
        pose.popMatrix();
        String hint = Component.translatable("crystal.options.hud_drag").getString();
        g.drawString(font, hint, previewX + 4, previewY + previewH - 11, Style.TEXT_FAINT, false);
    }

    private void tooltip(GuiGraphics g, int mx, int my) {
        if (hovered == null && hoveredAction == null || Util.getMillis() - hoveredSince < TOOLTIP_MS || dragging != null) {
            return;
        }
        String key = hovered != null ? hovered.tooltip() : "crystal.kits.restore.tip";
        if (Language.getInstance().has(key)) {
            g.setTooltipForNextFrame(font.split(Component.translatable(key), 220), mx, my);
        }
    }

    // ------------------------------------------------------------------ for the self test

    /** The 3D scene's rectangle {x, y, w, h} in GUI units (self test). */
    public int[] previewRect() {
        int sceneH = tab == Opt.Tab.AESTHETIC ? previewH - STRIP : previewH;
        return new int[]{previewX + 1, previewY + 1, previewW - 2, sceneH - 2};
    }

    /** A real left click at (x, y) in GUI units (self test). */
    public void clickForTest(double x, double y) {
        mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
        mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)));
    }

    /** The centre of a crystal preset button (self test). */
    public int[] presetButtonCentre(String preset) {
        CButton b = presetButtons.get(CRYSTAL_PRESETS.indexOf(preset));
        return new int[]{b.getX() + b.getWidth() / 2, b.getY() + b.getHeight() / 2};
    }

    /** Runs a crystal preset button's action without a click (self test). */
    public void pressPresetForTest(String preset) {
        presetButtons.get(CRYSTAL_PRESETS.indexOf(preset)).onPress(null);
    }

    /** Changes a setting the way a control on this screen does (self test). */
    public <T> void changeForTest(Opt<T> opt, T value) {
        change(opt, value);
    }

    /** What a crystal row shows (self test). */
    public static Object shownValue(Opt<?> o) {
        return shown(o);
    }

    /** How many crystal preset buttons are lit (self test). */
    public int litPresets() {
        return (int) presetButtons.stream().filter(CButton::isSelected).count();
    }

    public static void showTab(Opt.Tab t, String item) {
        tab = t;
        modelItem = item;
    }

    /** The tab, model item and crystal page the next Crystal Options opens on (self test). */
    public static void showTab(Opt.Tab t, String item, String page) {
        showTab(t, item);
        crystalPage = page;
    }

}
