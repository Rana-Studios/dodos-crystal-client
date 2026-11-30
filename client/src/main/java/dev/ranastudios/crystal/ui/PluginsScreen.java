package dev.ranastudios.crystal.ui;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.practice.Trash;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.custom.CustomWorlds;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A Custom world's plugins, like the resource pack screen (D-59): "Your library" on the left is the
 * shared {@code .crystal/plugins/} folder (drop jars onto this screen or into that folder), "In this
 * world" on the right is what the world loads. Each plugin is a card with its name, version and
 * description from its plugin.yml; hovering shows an arrow that moves it to the other side, and in
 * the library a bin that moves the jar to the Recycle Bin. CrystalCore is always in and locked;
 * SimpleWarps is switched in Edit, Advanced. Changes apply on the world's next start.
 */
public final class PluginsScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ROW_H = 28;
    private static final int PITCH = ROW_H + 3;
    private static final int HEAD = 20;
    private static final int DROP_H = 24;
    private static final int BTN = 16;
    private static final int ICON_BG = 0xFF2C1F4A;
    private static final int ICON_FG = 0xFFC9A8FF;

    private enum Part { ROW, ARROW, TRASH }

    private record Hit(boolean world, int index, Part part) {}

    private final Screen parent;
    private final WorldStore.Entry entry;
    private List<String> available = List.of();
    private List<String> inWorld = List.of();
    private int colW, leftX, rightX, panelY, panelH;
    private double scrollLib, scrollWorld;
    private @Nullable Component message;
    private boolean messageIsError;
    private long messageUntil;
    private int ticks;
    /** Dev self test only: where the mouse "is", so the screenshot shows a hovered card. */
    public static int @Nullable [] testMouse;

    public PluginsScreen(Screen parent, WorldStore.Entry entry) {
        super(Component.translatable("crystal.plugins.title"));
        this.parent = parent;
        this.entry = entry;
    }

    private Path worldDir() {
        return entry.dir().resolve("plugins");
    }

    private void refresh() {
        inWorld = CustomWorlds.worldPlugins(entry);
        List<String> lib = new ArrayList<>(CustomWorlds.jars(CustomWorlds.library()));
        lib.removeAll(inWorld);
        available = lib;
        scrollLib = Math.min(scrollLib, maxScroll(false));
        scrollWorld = Math.min(scrollWorld, maxScroll(true));
    }

    private static boolean locked(String jar) {
        return jar.equals(CustomWorlds.CORE_JAR) || jar.equals(CustomWorlds.WARPS_JAR);
    }

    private void say(Component text, boolean error) {
        message = text;
        messageIsError = error;
        messageUntil = Util.getMillis() + 4000;
    }

    @Override
    protected void init() {
        colW = Math.min(220, (width - 48) / 2);
        leftX = width / 2 - colW - 6;
        rightX = width / 2 + 6;
        panelY = 42;
        panelH = height - panelY - 58;
        refresh();
        addRenderableWidget(new CButton(width / 2 - 154, height - 28, 150, 20, Component.translatable("crystal.plugins.open"),
            b -> dev.ranastudios.crystal.compat.Mc.openPath(CustomWorlds.library())));
        addRenderableWidget(new CButton(width / 2 + 4, height - 28, 150, 20, Component.translatable("gui.done"), CButton.Kind.PRIMARY,
            b -> onClose()));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void tick() {
        // Jars put into the library folder by hand show up without reopening the screen
        if (++ticks % 20 == 0) {
            refresh();
        }
    }

    // ------------------------------------------------------------------ geometry

    private int listTop() {
        return panelY + HEAD;
    }

    private int listBottom(boolean world) {
        return panelY + panelH - (world ? 4 : DROP_H + 8);
    }

    private double maxScroll(boolean world) {
        int n = world ? inWorld.size() : available.size();
        return Math.max(0, n * PITCH - 3 - (listBottom(world) - listTop()));
    }

    private int rowY(boolean world, int i) {
        return listTop() + i * PITCH - (int) (world ? scrollWorld : scrollLib);
    }

    private @Nullable Hit hit(double mx, double my) {
        for (boolean world : new boolean[] {false, true}) {
            int x = world ? rightX : leftX;
            if (mx < x + 4 || mx >= x + colW - 4 || my < listTop() || my >= listBottom(world)) {
                continue;
            }
            List<String> items = world ? inWorld : available;
            for (int i = 0; i < items.size(); i++) {
                int y = rowY(world, i);
                if (my >= y && my < y + ROW_H) {
                    int bx = x + colW - 8 - BTN;
                    int by = y + (ROW_H - BTN) / 2;
                    boolean lockedRow = world && locked(items.get(i));
                    if (!lockedRow && mx >= bx && mx < bx + BTN && my >= by && my < by + BTN) {
                        return new Hit(world, i, Part.ARROW);
                    }
                    if (!world && mx >= bx - BTN - 4 && mx < bx - 4 && my >= by && my < by + BTN) {
                        return new Hit(false, i, Part.TRASH);
                    }
                    return new Hit(world, i, Part.ROW);
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ actions

    private void move(String jar, boolean add) {
        try {
            Files.createDirectories(worldDir());
            if (add) {
                Files.copy(CustomWorlds.library().resolve(jar), worldDir().resolve(jar), StandardCopyOption.REPLACE_EXISTING);
            } else {
                if (locked(jar)) {
                    return;
                }
                // Kept in the library: only this world stops loading it
                if (!Files.exists(CustomWorlds.library().resolve(jar))) {
                    Files.copy(worldDir().resolve(jar), CustomWorlds.library().resolve(jar));
                }
                Files.delete(worldDir().resolve(jar));
            }
            say(Component.translatable(add ? "crystal.plugins.added" : "crystal.plugins.removed", name(jar)), false);
        } catch (IOException ex) {
            LOGGER.warn("Crystal: moving plugin {} failed", jar, ex);
            say(Component.translatable("crystal.plugins.failed"), true);
        }
        refresh();
    }

    private void confirmTrash(String jar) {
        String name = name(jar);
        minecraft.setScreen(new ConfirmDialog(this,
            Component.translatable("crystal.plugins.trash.title"),
            Component.translatable("crystal.plugins.trash.body", name),
            Component.translatable("crystal.plugins.trash.confirm"),
            () -> {
                minecraft.setScreen(this);
                Util.ioPool().execute(() -> {
                    try {
                        Trash.move(CustomWorlds.library().resolve(jar));
                        minecraft.execute(() -> {
                            refresh();
                            say(Component.translatable("crystal.plugins.trashed", name), false);
                        });
                    } catch (Exception ex) {
                        LOGGER.warn("Crystal: moving plugin {} to the Recycle Bin failed", jar, ex);
                        minecraft.execute(() -> say(Component.translatable("crystal.plugins.failed"), true));
                    }
                });
            }));
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        int n = 0;
        for (Path f : files) {
            if (f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                try {
                    Files.copy(f, CustomWorlds.library().resolve(f.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
                    n++;
                } catch (IOException ignored) {
                    // Skipped
                }
            }
        }
        say(Component.translatable(n > 0 ? "crystal.plugins.dropped" : "crystal.plugins.jars_only"), n == 0);
        refresh();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        Hit h = hit(event.x(), event.y());
        if (h == null) {
            return false;
        }
        String jar = (h.world() ? inWorld : available).get(h.index());
        switch (h.part()) {
            case ARROW -> move(jar, !h.world());
            case TRASH -> confirmTrash(jar);
            case ROW -> {
                if (doubleClick && !(h.world() && locked(jar))) {
                    move(jar, !h.world());
                }
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (my >= panelY && my < panelY + panelH) {
            if (mx >= leftX && mx < leftX + colW) {
                scrollLib = Math.clamp(scrollLib - sy * PITCH, 0, maxScroll(false));
                return true;
            }
            if (mx >= rightX && mx < rightX + colW) {
                scrollWorld = Math.clamp(scrollWorld - sy * PITCH, 0, maxScroll(true));
                return true;
            }
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    // ------------------------------------------------------------------ drawing

    private static String name(String jar) {
        return CustomWorlds.pluginInfo(CustomWorlds.library().resolve(jar)).name();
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
        int[] fake = testMouse;
        if (fake != null) {
            mx = fake[0];
            my = fake[1];
        }
        Style.widgets(g, children(), mx, my, partialTick);
        g.drawCenteredString(font, title, width / 2, 12, Style.TEXT);
        g.drawCenteredString(font, Component.literal(entry.meta().name), width / 2, 24, Style.TEXT_DIM);
        Hit h = hit(mx, my);
        panel(g, false, h, mx, my);
        panel(g, true, h, mx, my);
        boolean showMessage = message != null && Util.getMillis() < messageUntil;
        Component note = showMessage ? message : Component.translatable("crystal.plugins.next_start");
        g.drawCenteredString(font, note, width / 2, height - 44, showMessage ? (messageIsError ? Style.DANGER : Style.TEXT_DIM) : Style.TEXT_FAINT);
    }

    private void panel(GuiGraphics g, boolean world, @Nullable Hit h, int mx, int my) {
        int x = world ? rightX : leftX;
        List<String> items = world ? inWorld : available;
        Style.box(g, x, panelY, colW, panelH, Style.PANEL, Style.BORDER);
        g.drawString(font, Component.translatable(world ? "crystal.plugins.in_world" : "crystal.plugins.library"), x + 8, panelY + 7, Style.TEXT_DIM, false);
        String count = Integer.toString(items.size());
        g.drawString(font, count, x + colW - 8 - font.width(count), panelY + 7, Style.TEXT_FAINT, false);

        int top = listTop();
        int bottom = listBottom(world);
        if (items.isEmpty()) {
            int y = top + 6;
            for (var line : font.split(Component.translatable("crystal.plugins.empty_library"), colW - 24)) {
                g.drawCenteredString(font, line, x + colW / 2, y, Style.TEXT_FAINT);
                y += 10;
            }
        }
        g.enableScissor(x + 1, top, x + colW - 1, bottom);
        String tooltip = null;
        for (int i = 0; i < items.size(); i++) {
            int y = rowY(world, i);
            if (y + ROW_H < top || y > bottom) {
                continue;
            }
            String jar = items.get(i);
            boolean hot = h != null && h.world() == world && h.index() == i;
            boolean lockedRow = world && locked(jar);
            tooltip = row(g, x + 4, y, colW - 8, jar, world, lockedRow, hot, h, mx, my, tooltip);
        }
        g.disableScissor();

        if (!world) {
            dropZone(g, x + 4, panelY + panelH - DROP_H - 4, colW - 8);
        }
        if (tooltip != null) {
            g.setTooltipForNextFrame(font.split(Component.literal(tooltip), 200), mx, my);
        }
    }

    private @Nullable String row(GuiGraphics g, int x, int y, int w, String jar, boolean world, boolean lockedRow, boolean hot,
                                 @Nullable Hit h, int mx, int my, @Nullable String tooltip) {
        Path file = (world ? worldDir() : CustomWorlds.library()).resolve(jar);
        CustomWorlds.PluginInfo info = CustomWorlds.pluginInfo(file);
        Style.box(g, x, y, w, ROW_H, hot && !lockedRow ? Style.CARD_HOVER : Style.CARD, hot && !lockedRow ? Style.ACCENT : Style.BORDER);

        // Icon: the first letter on a purple tile
        int ix = x + 4;
        int iy = y + 4;
        g.fill(ix, iy, ix + 20, iy + 20, ICON_BG);
        String letter = info.name().isEmpty() ? "?" : info.name().substring(0, 1).toUpperCase(Locale.ROOT);
        g.drawString(font, letter, ix + 10 - font.width(letter) / 2 + 1, iy + 6, ICON_FG, false);

        // Room for the buttons (library: bin and arrow; world: arrow or lock)
        int tx = ix + 26;
        int textW = x + w - tx - (world ? BTN + 6 : 2 * BTN + 12);
        String name = fit(info.name(), textW);
        g.drawString(font, name, tx, y + 5, lockedRow ? Style.TEXT_DIM : Style.TEXT, false);
        if (!info.version().isEmpty() && font.width(name) + 4 < textW) {
            g.drawString(font, font.plainSubstrByWidth(info.version(), textW - font.width(name) - 4), tx + font.width(name) + 4, y + 5,
                Style.TEXT_FAINT, false);
        }
        String desc = lockedRow
            ? Component.translatable(jar.equals(CustomWorlds.CORE_JAR) ? "crystal.plugins.locked_core" : "crystal.plugins.locked_warps").getString()
            : info.description();
        String shown = fit(desc, textW);
        g.drawString(font, shown, tx, y + 16, Style.TEXT_FAINT, false);

        int bx = x + w - 4 - BTN;
        int by = y + (ROW_H - BTN) / 2;
        if (lockedRow) {
            lock(g, bx + BTN / 2, by + BTN / 2, Style.TEXT_FAINT);
        } else if (hot) {
            boolean onArrow = h != null && h.part() == Part.ARROW;
            g.fill(bx, by, bx + BTN, by + BTN, onArrow ? Style.ACCENT_HOVER : Style.ACCENT);
            chevron(g, bx + BTN / 2, by + BTN / 2, !world, Style.TEXT);
            if (onArrow) {
                tooltip = Component.translatable(world ? "crystal.plugins.remove" : "crystal.plugins.add").getString();
            }
            if (!world) {
                int tx2 = bx - BTN - 4;
                boolean onTrash = h != null && h.part() == Part.TRASH;
                Style.box(g, tx2, by, BTN, BTN, onTrash ? Style.DANGER : Style.CARD_HOVER, onTrash ? Style.DANGER : Style.BORDER);
                bin(g, tx2 + BTN / 2, by + BTN / 2, onTrash ? Style.TEXT : Style.TEXT_DIM);
                if (onTrash) {
                    tooltip = Component.translatable("crystal.plugins.trash").getString();
                }
            }
        }
        // The whole description when the card cuts it off
        if (hot && h != null && h.part() == Part.ROW && !shown.equals(desc)) {
            tooltip = desc;
        }
        return tooltip;
    }

    /** Cut to {@code w} pixels, ending in "..." when cut. */
    private String fit(String text, int w) {
        if (font.width(text) <= w) {
            return text;
        }
        return font.plainSubstrByWidth(text, w - font.width("...")).stripTrailing() + "...";
    }

    private void dropZone(GuiGraphics g, int x, int y, int w) {
        // Dashed outline
        for (int i = x; i < x + w; i += 6) {
            int e = Math.min(i + 3, x + w);
            g.fill(i, y, e, y + 1, Style.BORDER);
            g.fill(i, y + DROP_H - 1, e, y + DROP_H, Style.BORDER);
        }
        for (int j = y; j < y + DROP_H; j += 6) {
            int e = Math.min(j + 3, y + DROP_H);
            g.fill(x, j, x + 1, e, Style.BORDER);
            g.fill(x + w - 1, j, x + w, e, Style.BORDER);
        }
        Component text = Component.translatable("crystal.plugins.drop");
        int tw = font.width(text) + 12;
        int sx = x + (w - tw) / 2;
        int cy = y + DROP_H / 2;
        // Up arrow
        g.fill(sx + 3, cy - 3, sx + 4, cy + 4, Style.TEXT_FAINT);
        g.fill(sx + 2, cy - 2, sx + 5, cy - 1, Style.TEXT_FAINT);
        g.fill(sx + 1, cy - 1, sx + 2, cy, Style.TEXT_FAINT);
        g.fill(sx + 5, cy - 1, sx + 6, cy, Style.TEXT_FAINT);
        g.drawString(font, text, sx + 12, cy - 4, Style.TEXT_FAINT, false);
    }

    /** A 2-pixel chevron: pointing right ({@code right}) or left. */
    private static void chevron(GuiGraphics g, int cx, int cy, boolean right, int c) {
        for (int i = -3; i <= 3; i++) {
            int dx = 3 - Math.abs(i);
            int px = right ? cx - 2 + dx : cx + 1 - dx;
            g.fill(px, cy + i, px + 2, cy + i + 1, c);
        }
    }

    private static void bin(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx - 1, cy - 5, cx + 2, cy - 4, c);          // handle
        g.fill(cx - 4, cy - 4, cx + 5, cy - 3, c);          // lid
        g.fill(cx - 3, cy - 2, cx - 2, cy + 5, c);          // sides
        g.fill(cx + 3, cy - 2, cx + 4, cy + 5, c);
        g.fill(cx - 3, cy + 4, cx + 4, cy + 5, c);          // bottom
        g.fill(cx, cy - 1, cx + 1, cy + 3, c);              // middle line
    }

    private static void lock(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx - 2, cy - 5, cx + 3, cy - 4, c);          // shackle
        g.fill(cx - 3, cy - 4, cx - 2, cy - 1, c);
        g.fill(cx + 3, cy - 4, cx + 4, cy - 1, c);
        g.fill(cx - 4, cy - 1, cx + 5, cy + 5, c);          // body
    }
}
