package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ranastudios.crystal.mp.ServerStore;
import dev.ranastudios.crystal.mp.Servers;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Add or edit a server in CC's list: name, address, tags, folder, colour,
 * resource packs and auto-reconnect.
 */
public final class ServerEditScreen extends Screen {
    private static final int W = 340;
    /** Labels on the left, controls from here: one compact row each, so it fits a small window. */
    private static final int LABEL_W = 100;
    private static final int ROW = 20;
    private static final int H = 18 + 8 * ROW + 40;
    private static final List<String> PACKS = List.of("prompt", "enabled", "disabled");

    private final ServersScreen parent;
    private final ServerStore.@Nullable Entry editing;
    private EditBox name, ip, tags, hex;
    private @Nullable String folder;
    private @Nullable String colour;
    private String packs = "prompt";
    private boolean reconnect = true;
    /** Tags as chips: typed in the box, added with Enter (or a comma), removed with their x. */
    private final List<String> tagList = new ArrayList<>();
    private boolean tagsRead;
    private int left, top;
    private CButton save;

    public ServerEditScreen(ServersScreen parent, ServerStore.@Nullable Entry editing) {
        super(Component.translatable(editing == null ? "crystal.servers.edit.add" : "crystal.servers.edit.title"));
        this.parent = parent;
        this.editing = editing;
        if (editing != null) {
            tagList.addAll(editing.tags);
            folder = editing.folder;
            colour = editing.colour;
            packs = editing.resourcePacks;
            reconnect = editing.reconnects();
        }
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = Math.max(12, (height - H) / 2 + 8);
        String n = name == null ? (editing == null ? Component.translatable("selectServer.defaultName").getString() : editing.name) : name.getValue();
        String a = ip == null ? (editing == null ? "" : editing.ip) : ip.getValue();
        String t = tags == null ? "" : tags.getValue();
        name = field(row(0), n, ServerStore.MAX_NAME);
        ip = field(row(1), a, 128);
        tags = field(row(2), t, ServerStore.MAX_TAG + 1);
        tags.setHint(Component.translatable("crystal.servers.edit.tags_hint").withColor(Style.TEXT_FAINT));
        tags.setResponder(v -> {
            // A comma also ends a tag, for anyone who types lists
            if (v.contains(",")) {
                for (String part : v.split(",")) {
                    addTag(part);
                }
                tags.setValue("");
            }
        });
        ip.setResponder(s -> updateSave());
        setInitialFocus(editing == null ? ip : name);

        // Custom colour: any #rrggbb, next to the presets
        String h = hex == null ? (colour != null && !ServerStore.COLOURS.contains(colour) ? colour : "") : hex.getValue();
        hex = Style.field(new EditBox(font, left + LABEL_W + 5, row(5) + 4, 50, 12, Component.empty()));
        hex.setMaxLength(7);
        hex.setHint(Component.literal("#rrggbb").withColor(Style.TEXT_FAINT));
        hex.setValue(h);
        hex.setResponder(s -> {
            if (ServerStore.validColour(s)) {
                colour = s.toUpperCase(java.util.Locale.ROOT);
            }
        });
        addRenderableWidget(hex);
        int cx = left + LABEL_W, cw = W - LABEL_W;
        addRenderableWidget(new CButton(cx, row(4), cw, 16, folderLabel(), b -> {
            List<String> ids = new ArrayList<>();
            ids.add(null);
            Servers.store().state().folders.forEach(f -> ids.add(f.id));
            folder = ids.get((ids.indexOf(folder) + 1) % ids.size());
            b.setMessage(folderLabel());
        }));
        addRenderableWidget(new CButton(cx, row(6), cw, 16, packsLabel(), b -> {
            packs = PACKS.get((PACKS.indexOf(packs) + 1) % PACKS.size());
            b.setMessage(packsLabel());
        }));
        addRenderableWidget(new CButton(cx, row(7), cw, 16, reconnectLabel(), b -> {
            reconnect = !reconnect;
            b.setMessage(reconnectLabel());
            b.selected(reconnect);
        }).selected(reconnect));
        int by = row(8) + 6;
        save = addRenderableWidget(new CButton(left, by, (W - 4) / 2, 20, Component.translatable("gui.done"), CButton.Kind.PRIMARY, b -> save()));
        addRenderableWidget(new CButton(left + (W - 4) / 2 + 4, by, W - (W - 4) / 2 - 4, 20, Component.translatable("gui.cancel"), b -> onClose()));
        updateSave();
    }

    /** Adds a tag chip (cleaned like every tag: lower case, short, no duplicates, at most six). */
    public void addTag(String raw) {
        List<String> next = new ArrayList<>(tagList);
        next.add(raw);
        tagList.clear();
        tagList.addAll(ServerStore.cleanTags(next));
    }

    /** The chips' rectangles {x, y, w} in order, wrapping is not needed: at most six short tags. */
    private List<int[]> chips() {
        List<int[]> out = new ArrayList<>();
        int x = left + LABEL_W, y = row(3) + 3;
        for (String t : tagList) {
            int w = font.width(t) + 18;
            out.add(new int[]{x, y, w});
            x += w + 4;
        }
        return out;
    }

    /** The chips now (self test). */
    public List<String> tagsForTest() {
        return List.copyOf(tagList);
    }

    /** The top of row i. */
    private int row(int i) {
        return top + 18 + i * ROW;
    }

    /** The left of the colour swatches: after the custom colour field. */
    private int swatchX() {
        return left + LABEL_W + 62;
    }

    private EditBox field(int y, String value, int max) {
        EditBox box = Style.field(new EditBox(font, left + LABEL_W + 5, y + 4, W - LABEL_W - 10, 12, Component.empty()));
        box.setMaxLength(max);
        box.setValue(value);
        addRenderableWidget(box);
        return box;
    }

    private Component folderLabel() {
        String n = folder == null ? null : Servers.store().folder(folder).map(f -> f.name).orElse(null);
        return n == null ? Component.translatable("crystal.servers.top") : Component.literal(n);
    }

    private Component packsLabel() {
        return Component.translatable("crystal.servers.edit.packs." + packs);
    }

    private Component reconnectLabel() {
        return Component.translatable(reconnect ? "options.on" : "options.off");
    }

    private void updateSave() {
        if (save != null) {
            save.active = !ip.getValue().isBlank();
        }
    }

    private void save() {
        if (ip.getValue().isBlank()) {
            return;
        }
        ServerStore s = Servers.store();
        ServerStore.Entry e = editing != null ? editing : s.add(name.getValue(), ip.getValue(), folder);
        e.name = ServerStore.clampName(name.getValue().isBlank() ? Component.translatable("selectServer.defaultName").getString() : name.getValue());
        e.ip = ip.getValue().strip();
        addTag(tags.getValue());
        e.tags = List.copyOf(tagList);
        s.move(e, folder);
        e.colour = colour;
        e.resourcePacks = packs;
        e.autoReconnect = reconnect ? null : Boolean.FALSE;
        s.save();
        parent.select(e.id);
        minecraft.setScreen(parent);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // A tag chip: click removes it
        List<int[]> c = chips();
        for (int i = 0; i < c.size(); i++) {
            int[] r = c.get(i);
            if (event.x() >= r[0] && event.x() < r[0] + r[2] && event.y() >= r[1] && event.y() < r[1] + 14) {
                tagList.remove(i);
                return true;
            }
        }
        // Colour swatches
        int sy = row(5);
        if (event.y() >= sy && event.y() < sy + 16) {
            int i = (int) ((event.x() - swatchX()) / 20);
            if (event.x() >= swatchX() && i >= 0 && i <= ServerStore.COLOURS.size()) {
                colour = i == ServerStore.COLOURS.size() ? null : ServerStore.COLOURS.get(i);
                hex.setValue("");
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            // Enter in the tag box adds the tag; anywhere else it saves
            if (getFocused() == tags && !tags.getValue().isBlank()) {
                addTag(tags.getValue());
                tags.setValue("");
            } else {
                save();
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partialTick) {
        renderPanorama(g, partialTick);
        g.fill(0, 0, width, height, Style.OVERLAY);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        Style.box(g, left - 12, top - 10, W + 24, H, Style.PANEL, Style.BORDER);
        g.drawString(font, title, left, top, Style.TEXT, false);
        String[] labels = {"name", "ip", "tags", null, "folder", "colour", "packs", "reconnect"};
        for (int i = 0; i < labels.length; i++) {
            if (labels[i] != null) {
                label(g, "crystal.servers.edit." + labels[i], row(i) + 4);
            }
        }
        List<int[]> c = chips();
        if (c.isEmpty()) {
            g.drawString(font, Component.translatable("crystal.servers.edit.no_tags"), left + LABEL_W + 2, row(3) + 6, Style.TEXT_FAINT, false);
        }
        for (int i = 0; i < c.size(); i++) {
            int[] r = c.get(i);
            String t = tagList.get(i);
            int col = ServersScreen.rgb(Servers.store().tagColour(t));
            boolean hot = mx >= r[0] && mx < r[0] + r[2] && my >= r[1] && my < r[1] + 14;
            Style.box(g, r[0], r[1], r[2], 14, net.minecraft.util.ARGB.multiplyAlpha(col, hot ? 0.5f : 0.3f), col);
            g.drawString(font, t, r[0] + 5, r[1] + 3, Style.TEXT, false);
            g.drawString(font, "\u00d7", r[0] + r[2] - 10, r[1] + 3, hot ? Style.TEXT : Style.TEXT_DIM, false);
        }
        Style.field(g, name);
        Style.field(g, ip);
        Style.field(g, tags);
        Style.field(g, hex);
        if (colour != null && !ServerStore.COLOURS.contains(colour)) {
            // The custom colour, as a swatch at the field's end
            g.fill(hex.getX() + hex.getWidth() - 3, hex.getY() - 3, hex.getX() + hex.getWidth() + 3, hex.getY() + 11, ServersScreen.rgb(colour));
        }
        int sx = swatchX(), y = row(5);
        for (String preset : ServerStore.COLOURS) {
            g.fill(sx, y, sx + 16, y + 16, ServersScreen.rgb(preset));
            if (preset.equalsIgnoreCase(colour)) {
                g.renderOutline(sx - 1, y - 1, 18, 18, Style.TEXT);
            }
            sx += 20;
        }
        Style.box(g, sx, y, 16, 16, Style.CARD, colour == null ? Style.TEXT : Style.BORDER);
        g.drawString(font, "×", sx + 5, y + 4, Style.TEXT_DIM, false);
        Style.widgets(g, children(), mx, my, partialTick);
    }

    private void label(GuiGraphics g, String key, int y) {
        g.drawString(font, Component.translatable(key), left, y, Style.TEXT_DIM, false);
    }
}
