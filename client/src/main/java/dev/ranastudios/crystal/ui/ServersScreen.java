package dev.ranastudios.crystal.ui;

import dev.ranastudios.crystal.mp.PingStats;
import dev.ranastudios.crystal.mp.ServerStore;
import dev.ranastudios.crystal.mp.Servers;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CC's server list (DESIGN §Multiplayer): folders one level deep, tags that
 * filter, pins, sorting, a colour stripe per server, the ping in green,
 * orange or red, the Crystal Ready badge; right click opens the server card,
 * hovering the ping shows the last two minutes. Servers drag into folders and
 * folders into folders.
 */
public final class ServersScreen extends Screen {
    private static final int ROW_SERVER = 38;
    private static final int ROW_FOLDER = 18;
    private static final int INDENT = 12;
    private static final int TOP = 52;
    private static final int DRAG_THRESHOLD = 4;
    private static final Identifier DEFAULT_ICON = Identifier.withDefaultNamespace("textures/misc/unknown_server.png");

    /** Remembered across openings. */
    private static @Nullable String tagFilter;

    private final @Nullable Screen parent;
    private int left, contentW, listBottom;
    private double scroll;
    private int contentH;
    private @Nullable String selected;
    private @Nullable Card card;
    private @Nullable Component message;
    private long messageUntil;

    // Dragging
    private @Nullable Object pressed;
    private double pressX, pressY, mouseX, mouseY;
    private boolean dragging;
    private long lastClickAt;
    private @Nullable String lastClickId;

    /** One visible row: a folder header or a server. */
    private record Row(ServerStore.@Nullable Folder folder, ServerStore.@Nullable Entry server, int depth, int y, int h) {}

    private final List<Row> rows = new ArrayList<>();
    private final List<CButton> needsSelection = new ArrayList<>();

    public ServersScreen(@Nullable Screen parent) {
        super(Component.translatable("crystal.servers.title"));
        this.parent = parent;
    }

    private ServerStore store() {
        return Servers.store();
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void init() {
        Servers.importVanillaOnce();
        contentW = Math.min(width - 32, 560);
        left = (width - contentW) / 2;
        listBottom = height - 36;
        card = null;
        needsSelection.clear();

        Component sortLabel = Component.translatable("crystal.servers.sort", Component.translatable("crystal.servers.sort." + store().sort().name().toLowerCase(Locale.ROOT)));
        int sw = font.width(sortLabel) + 16;
        addRenderableWidget(new CButton(left + contentW - sw, 8, sw, 16, sortLabel, b -> cycleSort()));
        Component folderLabel = Component.translatable("crystal.servers.new_folder");
        int fw = font.width(folderLabel) + 16;
        addRenderableWidget(new CButton(left + contentW - sw - 4 - fw, 8, fw, 16, folderLabel, b -> newFolder()));

        int y = height - 28;
        int w5 = (contentW - 4 * 4) / 5;
        needsSelection.add(addRenderableWidget(new CButton(left, y, w5, 20, Component.translatable("selectServer.select"), CButton.Kind.PRIMARY,
            b -> withSelected(this::join))));
        addRenderableWidget(new CButton(left + (w5 + 4), y, w5, 20, Component.translatable("selectServer.add"), b -> addServer()));
        addRenderableWidget(new CButton(left + 2 * (w5 + 4), y, w5, 20, Component.translatable("crystal.servers.direct"), b -> directConnect()));
        addRenderableWidget(new CButton(left + 3 * (w5 + 4), y, w5, 20, Component.translatable("selectServer.refresh"), b -> refresh()));
        addRenderableWidget(new CButton(left + 4 * (w5 + 4), y, contentW - 4 * (w5 + 4), 20, Component.translatable("gui.back"), b -> onClose()));
        layoutRows();
    }

    private void layoutRows() {
        rows.clear();
        int y = 0;
        ServerStore s = store();
        if (tagFilter != null && !s.allTags().contains(tagFilter)) {
            tagFilter = null;
        }
        for (ServerStore.Folder f : s.children(null)) {
            y = folder(f, 0, y);
        }
        for (ServerStore.Entry e : s.servers(null, tagFilter, Servers::ping, Servers::players)) {
            rows.add(new Row(null, e, 0, y, ROW_SERVER));
            y += ROW_SERVER + 2;
        }
        contentH = y;
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentH - (listBottom - TOP)));
        for (CButton b : needsSelection) {
            b.active = selectedEntry() != null;
        }
    }

    private int folder(ServerStore.Folder f, int depth, int y) {
        rows.add(new Row(f, null, depth, y, ROW_FOLDER));
        y += ROW_FOLDER + 2;
        if (f.collapsed) {
            return y;
        }
        for (ServerStore.Folder child : store().children(f.id)) {
            y = folder(child, depth + 1, y);
        }
        for (ServerStore.Entry e : store().servers(f.id, tagFilter, Servers::ping, Servers::players)) {
            rows.add(new Row(null, e, depth + 1, y, ROW_SERVER));
            y += ROW_SERVER + 2;
        }
        return y;
    }

    // ------------------------------------------------------------------ actions

    private ServerStore.@Nullable Entry selectedEntry() {
        return selected == null ? null : store().entry(selected).orElse(null);
    }

    private void withSelected(java.util.function.Consumer<ServerStore.Entry> action) {
        ServerStore.Entry e = selectedEntry();
        if (e != null) {
            action.accept(e);
        }
    }

    public void join(ServerStore.Entry e) {
        ServerData data = Servers.live(e).data;
        ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(e.ip), data, false, null);
    }

    private void addServer() {
        minecraft.setScreen(new ServerEditScreen(this, null));
    }

    private void directConnect() {
        ServerData data = new ServerData(Component.translatable("selectServer.defaultName").getString(), "", ServerData.Type.OTHER);
        minecraft.setScreen(new DirectJoinServerScreen(this, ok -> {
            if (ok) {
                ConnectScreen.startConnecting(this, minecraft, ServerAddress.parseString(data.ip), data, false, null);
            } else {
                minecraft.setScreen(this);
            }
        }, data));
    }

    private void refresh() {
        Servers.closed();
        say(Component.translatable("crystal.servers.refreshed"));
    }

    private void cycleSort() {
        ServerStore.Sort[] all = ServerStore.Sort.values();
        store().state().sort = all[(store().sort().ordinal() + 1) % all.length].name();
        store().save();
        rebuildWidgets();
    }

    private void newFolder() {
        minecraft.setScreen(new KitsScreen.NameDialog(this, Component.translatable("crystal.servers.new_folder"), "",
            name -> {
                store().addFolder(name, null);
                store().save();
            }));
    }

    void say(Component c) {
        message = c;
        messageUntil = Util.getMillis() + 3000;
    }

    @Override
    public void onClose() {
        Servers.closed();
        minecraft.setScreen(parent != null ? parent : new TitleScreen());
    }

    @Override
    public void removed() {
        Servers.closed();
    }

    @Override
    public void tick() {
        Servers.tick();
    }

    // ------------------------------------------------------------------ input

    private int rowTop(Row r) {
        return TOP + r.y() - (int) scroll;
    }

    private @Nullable Row rowAt(double mx, double my) {
        if (mx < left || mx > left + contentW || my < TOP || my > listBottom) {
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

    /** The tag chip under the mouse in the filter bar ("" = All), or null. */
    private @Nullable String chipAt(double mx, double my) {
        if (my < 30 || my > 44) {
            return null;
        }
        int x = left;
        List<String> chips = new ArrayList<>();
        chips.add("");
        chips.addAll(store().allTags());
        for (String t : chips) {
            int w = font.width(t.isEmpty() ? Component.translatable("crystal.servers.all").getString() : t) + 12;
            if (mx >= x && mx < x + w) {
                return t;
            }
            x += w + 4;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        if (card != null) {
            if (card.click(mx, my)) {
                return true;
            }
            card = null;
            return true;
        }
        if (super.mouseClicked(event, doubleClick)) {
            if (getFocused() instanceof CButton) {
                setFocused(null);
            }
            return true;
        }
        String chip = chipAt(mx, my);
        if (chip != null) {
            tagFilter = chip.isEmpty() || chip.equals(tagFilter) ? null : chip;
            layoutRows();
            return true;
        }
        Row r = rowAt(mx, my);
        if (r == null) {
            return false;
        }
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && r.server() != null) {
            selected = r.server().id;
            card = new Card(r.server(), (int) mx, (int) my);
            layoutRows();
            return true;
        }
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false;
        }
        pressed = r.folder() != null ? r.folder() : r.server();
        pressX = mx;
        pressY = my;
        dragging = false;
        if (r.server() != null) {
            long now = Util.getMillis();
            boolean twice = r.server().id.equals(lastClickId) && now - lastClickAt < 300;
            lastClickAt = now;
            lastClickId = r.server().id;
            selected = r.server().id;
            layoutRows();
            if (twice) {
                join(r.server());
            }
        }
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        mouseX = event.x();
        mouseY = event.y();
        if (pressed != null && !dragging && Math.hypot(mouseX - pressX, mouseY - pressY) > DRAG_THRESHOLD) {
            dragging = true;
        }
        return dragging || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        Object p = pressed;
        boolean wasDragging = dragging;
        pressed = null;
        dragging = false;
        if (p == null) {
            return super.mouseReleased(event);
        }
        Row target = rowAt(event.x(), event.y());
        if (!wasDragging) {
            // A click on a folder header opens or closes it
            if (p instanceof ServerStore.Folder f && target != null && target.folder() == f) {
                f.collapsed = !f.collapsed;
                store().save();
                layoutRows();
            }
            return true;
        }
        String into = target == null ? null
            : target.folder() != null ? target.folder().id
            : target.server() != null ? target.server().folder : null;
        boolean changed = switch (p) {
            case ServerStore.Entry e -> store().move(e, into);
            case ServerStore.Folder f -> store().moveFolder(f, target != null && target.folder() != null ? target.folder().id : null);
            default -> false;
        };
        if (changed) {
            store().save();
            layoutRows();
        } else if (p instanceof ServerStore.Folder && target != null && target.folder() != null && target.folder() != p) {
            say(Component.translatable("crystal.servers.one_level"));
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        scroll = Mth.clamp(scroll - sy * 24, 0, Math.max(0, contentH - (listBottom - TOP)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (card != null && event.key() == GLFW.GLFW_KEY_ESCAPE) {
            card = null;
            return true;
        }
        if ((event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) && selectedEntry() != null && card == null) {
            join(selectedEntry());
            return true;
        }
        return super.keyPressed(event);
    }

    // ------------------------------------------------------------------ render

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        renderPanorama(g, partialTick);
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        mouseX = mx;
        mouseY = my;
        long now = System.currentTimeMillis();
        g.drawString(font, title, left, 12, Style.TEXT, false);
        filterBar(g, mx, my);
        Style.box(g, left - 4, TOP - 4, contentW + 8, listBottom - TOP + 8, 0x40000000, Style.BORDER);
        g.enableScissor(left - 2, TOP - 2, left + contentW + 2, listBottom + 2);
        Row hoveredRow = card == null ? rowAt(mx, my) : null;
        for (Row r : rows) {
            int top = rowTop(r);
            if (top + r.h() < TOP - 2 || top > listBottom + 2) {
                continue;
            }
            if (r.folder() != null) {
                folderRow(g, r, top, hoveredRow == r);
            } else {
                Servers.schedule(r.server(), hoveredRow == r, now);
                serverRow(g, r, top, hoveredRow == r, mx, my);
            }
        }
        g.disableScissor();
        if (rows.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("crystal.servers.empty"), width / 2, TOP + 30, Style.TEXT_FAINT);
        }
        if (contentH > listBottom - TOP) {
            int viewH = listBottom - TOP;
            int barH = Math.max(20, viewH * viewH / contentH);
            int barY = TOP + (int) ((viewH - barH) * scroll / Math.max(1, contentH - viewH));
            g.fill(left + contentW + 6, barY, left + contentW + 8, barY + barH, Style.BORDER);
        }
        if (dragging && pressed != null) {
            String name = pressed instanceof ServerStore.Folder f ? f.name : ((ServerStore.Entry) pressed).name;
            int w = font.width(name) + 12;
            Style.box(g, mx + 6, my - 6, w, 14, Style.ACCENT_SOFT, Style.ACCENT);
            g.drawString(font, name, mx + 12, my - 3, Style.TEXT, false);
        }
        if (message != null && Util.getMillis() < messageUntil) {
            g.drawCenteredString(font, message, width / 2, listBottom + 2 - 0, Style.TEXT_DIM);
        }
        super.render(g, mx, my, partialTick);
        if (card != null) {
            card.render(g, mx, my);
        } else if (hoveredRow != null && hoveredRow.server() != null && overPing(hoveredRow, mx, my)) {
            pingGraph(g, hoveredRow.server(), mx, my);
        }
    }

    private void filterBar(GuiGraphics g, int mx, int my) {
        int x = left;
        List<String> chips = new ArrayList<>();
        chips.add("");
        chips.addAll(store().allTags());
        for (String t : chips) {
            String label = t.isEmpty() ? Component.translatable("crystal.servers.all").getString() : t;
            int w = font.width(label) + 12;
            if (x + w > left + contentW) {
                break;
            }
            boolean on = t.isEmpty() ? tagFilter == null : t.equals(tagFilter);
            int c = t.isEmpty() ? Style.ACCENT : rgb(store().tagColour(t));
            boolean hot = mx >= x && mx < x + w && my >= 30 && my < 44;
            Style.box(g, x, 30, w, 14, on ? ARGB.multiplyAlpha(c, 0.35f) : hot ? Style.CARD_HOVER : Style.CARD, on ? c : Style.BORDER);
            g.drawString(font, label, x + 6, 33, on ? Style.TEXT : Style.TEXT_DIM, false);
            x += w + 4;
        }
    }

    private void folderRow(GuiGraphics g, Row r, int top, boolean hot) {
        ServerStore.Folder f = r.folder();
        int x = left + r.depth() * INDENT;
        boolean dropHere = dragging && hot && pressed != f;
        Style.box(g, x, top, contentW - r.depth() * INDENT, ROW_FOLDER, dropHere ? Style.ACCENT_SOFT : hot ? Style.CARD_HOVER : 0x00000000,
            dropHere ? Style.ACCENT : 0x00000000);
        g.drawString(font, f.collapsed ? "▸" : "▾", x + 4, top + 5, Style.TEXT_DIM, false);
        g.drawString(font, f.name.toUpperCase(Locale.ROOT), x + 14, top + 5, Style.TEXT_DIM, false);
        String n = Integer.toString(store().count(f.id));
        g.drawString(font, n, x + 22 + font.width(f.name.toUpperCase(Locale.ROOT)), top + 5, Style.TEXT_FAINT, false);
    }

    private void serverRow(GuiGraphics g, Row r, int top, boolean hot, int mx, int my) {
        ServerStore.Entry e = r.server();
        Servers.Live live = Servers.live(e);
        int x = left + r.depth() * INDENT;
        int w = contentW - r.depth() * INDENT;
        boolean sel = e.id.equals(selected);
        boolean dropHere = dragging && hot && pressed != e;
        Style.box(g, x, top, w, ROW_SERVER, sel ? Style.ACCENT_SOFT : hot ? Style.CARD_HOVER : Style.CARD,
            sel || dropHere ? Style.ACCENT : Style.BORDER);
        // Colour stripe
        if (e.colour != null) {
            g.fill(x, top, x + 3, top + ROW_SERVER, rgb(e.colour));
        }
        Identifier icon = Servers.icon(e);
        g.blit(RenderPipelines.GUI_TEXTURED, icon != null ? icon : DEFAULT_ICON, x + 6, top + 3, 0f, 0f, 32, 32, 32, 32);
        int tx = x + 44;
        String name = e.name;
        int nameRoom = w - 44 - 90;
        g.drawString(font, font.plainSubstrByWidth(name, nameRoom), tx, top + 4, Style.TEXT, false);
        int after = tx + Math.min(nameRoom, font.width(name)) + 5;
        if (e.pinned) {
            Style.pin(g, after + 3, top + 7, true, false);
            after += 10;
        }
        if (e.crystalReady) {
            String badge = Component.translatable("crystal.servers.ready").getString();
            int bw = font.width(badge) + 8;
            Style.box(g, after, top + 2, bw, 11, Style.ACCENT_SOFT, Style.ACCENT);
            g.drawString(font, badge, after + 4, top + 4, Style.TEXT, false);
            after += bw + 4;
        }
        // Tags, then the MOTD
        int chipX = tx;
        for (String t : e.tags) {
            int cw = font.width(t) + 8;
            if (chipX + cw > x + w - 90) {
                break;
            }
            int c = rgb(store().tagColour(t));
            Style.box(g, chipX, top + 15, cw, 10, ARGB.multiplyAlpha(c, 0.30f), c);
            g.drawString(font, t, chipX + 4, top + 16, Style.TEXT, false);
            chipX += cw + 3;
        }
        Component motd = live.data.motd == null ? Component.empty() : live.data.motd;
        List<FormattedCharSequence> lines = font.split(motd, w - 44 - 90);
        if (!lines.isEmpty()) {
            g.drawString(font, lines.getFirst(), e.tags.isEmpty() ? tx : chipX + 2, e.tags.isEmpty() ? top + 16 : top + 16, Style.TEXT_FAINT, false);
        }
        if (lines.size() > 1 || !e.tags.isEmpty() && lines.size() > 0) {
            g.drawString(font, lines.size() > 1 ? lines.get(1) : FormattedCharSequence.EMPTY, tx, top + 27, Style.TEXT_FAINT, false);
        }
        // Ping and players at the right
        int px = x + w - 8;
        String ping;
        int pc;
        if (live.stats.size() == 0) {
            ping = live.inFlightLabel();
            pc = Style.TEXT_FAINT;
        } else if (live.stats.last() < 0) {
            ping = Component.translatable("crystal.servers.no_answer").getString();
            pc = Style.DANGER;
        } else {
            ping = live.stats.last() + " ms";
            pc = switch (live.stats.quality()) {
                case GOOD -> 0xFF4ADE80;
                case JITTERY -> 0xFFFF8A2A;
                default -> Style.DANGER;
            };
        }
        g.drawString(font, ping, px - font.width(ping), top + 4, pc, false);
        if (live.data.players != null && live.stats.last() >= 0) {
            String pl = live.data.players.online() + "/" + live.data.players.max();
            g.drawString(font, pl, px - font.width(pl), top + 16, Style.TEXT_DIM, false);
        }
    }

    private boolean overPing(Row r, int mx, int my) {
        int top = rowTop(r);
        int right = left + contentW - 8;
        return mx >= right - 70 && mx <= right && my >= top + 2 && my <= top + 14;
    }

    /** The last two minutes of pings, with average, lowest, highest and jitter. */
    private void pingGraph(GuiGraphics g, ServerStore.Entry e, int mx, int my) {
        PingStats s = Servers.live(e).stats;
        int w = 150, h = 62;
        int x = Math.min(mx + 10, width - w - 4), y = Math.min(my + 10, height - h - 4);
        Style.box(g, x, y, w, h, Style.PANEL, Style.BORDER);
        long[] series = s.series();
        long top = Math.max(50, s.max() + 10);
        int gx = x + 6, gy = y + 6, gw = w - 12, gh = 30;
        g.fill(gx, gy + gh, gx + gw, gy + gh + 1, Style.BORDER);
        int n = series.length;
        for (int i = 0; i < n; i++) {
            int bx = gx + (n <= 1 ? gw - 3 : (int) ((long) i * (gw - 3) / (n - 1)));
            if (series[i] < 0) {
                g.fill(bx, gy, bx + 2, gy + gh, ARGB.multiplyAlpha(Style.DANGER, 0.5f));
                continue;
            }
            int bh = Math.max(1, (int) (series[i] * gh / top));
            int c = series[i] >= PingStats.BAD_MS ? Style.DANGER : Style.ACCENT;
            g.fill(bx, gy + gh - bh, bx + 2, gy + gh, c);
        }
        String line = s.size() == 0 ? Component.translatable("crystal.servers.graph_wait").getString()
            : Component.translatable("crystal.servers.graph", s.average(), s.min(), s.max(), s.jitter()).getString();
        g.drawString(font, font.plainSubstrByWidth(line, w - 10), x + 5, y + 42, Style.TEXT_DIM, false);
        String loss = Component.translatable("crystal.servers.loss", Math.round(s.loss() * 100)).getString();
        g.drawString(font, loss, x + 5, y + 52, Style.TEXT_FAINT, false);
    }

    static int rgb(@Nullable String hex) {
        if (hex == null || !ServerStore.validColour(hex)) {
            return Style.ACCENT;
        }
        return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
    }

    // ------------------------------------------------------------------ the server card

    /**
     * Right click on a server: its details in a header of its own colour,
     * your stats, and every action. Colour and Move to folder open a row of
     * choices inside the card.
     */
    private final class Card {
        private static final int W = 220;
        private final ServerStore.Entry e;
        private final int x, y;
        private String open = "";
        private final List<Action> actions = new ArrayList<>();

        private record Action(String key, Runnable run) {}

        Card(ServerStore.Entry e, int mx, int my) {
            this.e = e;
            actions.add(new Action("crystal.servers.card.edit", () -> minecraft.setScreen(new ServerEditScreen(ServersScreen.this, e))));
            actions.add(new Action("crystal.servers.card.colour", () -> open = open.equals("colour") ? "" : "colour"));
            actions.add(new Action("crystal.servers.card.tags", () -> minecraft.setScreen(new ServerEditScreen(ServersScreen.this, e))));
            actions.add(new Action(e.pinned ? "crystal.servers.card.unpin" : "crystal.servers.card.pin", () -> {
                e.pinned = !e.pinned;
                saveAndClose();
            }));
            actions.add(new Action("crystal.servers.card.move", () -> open = open.equals("move") ? "" : "move"));
            actions.add(new Action("crystal.servers.card.copy", () -> {
                minecraft.keyboardHandler.setClipboard(e.ip);
                say(Component.translatable("crystal.servers.copied"));
                card = null;
            }));
            actions.add(new Action(e.reconnects() ? "crystal.servers.card.reconnect_on" : "crystal.servers.card.reconnect_off", () -> {
                e.autoReconnect = !e.reconnects();
                saveAndClose();
            }));
            actions.add(new Action("crystal.servers.card.delete", () -> minecraft.setScreen(new ConfirmDialog(ServersScreen.this,
                Component.translatable("crystal.servers.delete.title"), Component.translatable("crystal.servers.delete.body", e.name),
                Component.translatable("crystal.servers.delete.confirm"), () -> {
                    store().remove(e);
                    store().save();
                    selected = null;
                    minecraft.setScreen(ServersScreen.this);
                }))));
            this.x = Math.clamp(mx, 4, width - W - 4);
            this.y = Math.clamp(my, 4, Math.max(4, height - height() - 4));
        }

        private void saveAndClose() {
            store().save();
            card = null;
            layoutRows();
        }

        private int height() {
            int extra = switch (open) {
                case "colour" -> 22;
                case "move" -> 14 * (1 + store().state().folders.size()) + 4;
                default -> 0;
            };
            return 70 + actions.size() * 15 + extra + 6;
        }

        void render(GuiGraphics g, int mx, int my) {
            int h = height();
            Style.box(g, x, y, W, h, Style.PANEL, Style.BORDER);
            int c = e.colour != null ? rgb(e.colour) : Style.ACCENT;
            g.fill(x + 1, y + 1, x + W - 1, y + 34, ARGB.multiplyAlpha(c, 0.45f));
            Servers.Live live = Servers.live(e);
            g.drawString(font, font.plainSubstrByWidth(e.name, W - 10), x + 6, y + 5, Style.TEXT, false);
            g.drawString(font, font.plainSubstrByWidth(e.ip + "  " + live.data.version.getString(), W - 10), x + 6, y + 15, Style.TEXT_DIM, false);
            List<FormattedCharSequence> motd = font.split(live.data.motd == null ? Component.empty() : live.data.motd, W - 10);
            if (!motd.isEmpty()) {
                g.drawString(font, motd.getFirst(), x + 6, y + 25, Style.TEXT_DIM, false);
            }
            String stats = Component.translatable("crystal.servers.card.stats", Style.duration(e.playtimeMs),
                Style.ago(e.lastJoined, System.currentTimeMillis()),
                live.data.players == null ? "?" : live.data.players.online() + "/" + live.data.players.max()).getString();
            g.drawString(font, font.plainSubstrByWidth(stats, W - 10), x + 6, y + 40, Style.TEXT_FAINT, false);
            int ay = y + 56;
            for (Action a : actions) {
                boolean hot = mx >= x && mx < x + W && my >= ay && my < ay + 15;
                if (hot) {
                    g.fill(x + 1, ay, x + W - 1, ay + 15, Style.CARD_HOVER);
                }
                int tc = a.key().endsWith("delete") ? Style.DANGER : Style.TEXT;
                g.drawString(font, Component.translatable(a.key()), x + 8, ay + 4, tc, false);
                ay += 15;
                if (a.key().endsWith("colour") && open.equals("colour")) {
                    int sx = x + 8;
                    for (String col : ServerStore.COLOURS) {
                        boolean on = col.equalsIgnoreCase(e.colour);
                        g.fill(sx, ay + 3, sx + 16, ay + 19, rgb(col));
                        if (on) {
                            g.renderOutline(sx - 1, ay + 2, 18, 18, Style.TEXT);
                        }
                        sx += 20;
                    }
                    g.drawString(font, "×", sx + 4, ay + 7, Style.TEXT_DIM, false);
                    ay += 22;
                }
                if (a.key().endsWith("move") && open.equals("move")) {
                    ay += 2;
                    List<ServerStore.Folder> folders = new ArrayList<>();
                    folders.add(null);
                    folders.addAll(store().state().folders);
                    for (ServerStore.Folder f : folders) {
                        String label = f == null ? Component.translatable("crystal.servers.top").getString()
                            : (f.parent != null ? "   " : "") + f.name;
                        boolean here = f == null ? e.folder == null : f.id.equals(e.folder);
                        g.drawString(font, (here ? "• " : "  ") + label, x + 14, ay + 3, here ? Style.ACCENT : Style.TEXT_DIM, false);
                        ay += 14;
                    }
                    ay += 2;
                }
            }
        }

        boolean click(double mx, double my) {
            if (mx < x || mx >= x + W || my < y || my >= y + height()) {
                return false;
            }
            int ay = y + 56;
            for (Action a : actions) {
                if (my >= ay && my < ay + 15) {
                    a.run().run();
                    return true;
                }
                ay += 15;
                if (a.key().endsWith("colour") && open.equals("colour")) {
                    if (my >= ay && my < ay + 22) {
                        int i = (int) ((mx - x - 8) / 20);
                        if (i >= 0 && i < ServerStore.COLOURS.size()) {
                            e.colour = ServerStore.COLOURS.get(i);
                        } else if (i == ServerStore.COLOURS.size()) {
                            e.colour = null;
                        }
                        store().save();
                        return true;
                    }
                    ay += 22;
                }
                if (a.key().endsWith("move") && open.equals("move")) {
                    ay += 2;
                    List<ServerStore.Folder> folders = new ArrayList<>();
                    folders.add(null);
                    folders.addAll(store().state().folders);
                    for (ServerStore.Folder f : folders) {
                        if (my >= ay && my < ay + 14) {
                            store().move(e, f == null ? null : f.id);
                            saveAndClose();
                            return true;
                        }
                        ay += 14;
                    }
                    ay += 2;
                }
            }
            return true;
        }
    }

    // ------------------------------------------------------------------ self test

    public void openCardForTest(String id) {
        store().entry(id).ifPresent(e -> {
            selected = id;
            card = new Card(e, width / 2 - 110, TOP + 10);
        });
    }

    public int rowCount() {
        return rows.size();
    }

    public void select(String id) {
        selected = id;
        layoutRows();
    }
}
