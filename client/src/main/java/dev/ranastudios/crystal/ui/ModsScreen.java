package dev.ranastudios.crystal.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.boot.FastRestart;
import dev.ranastudios.crystal.boot.ModClash;
import dev.ranastudios.crystal.boot.ModSync;
import dev.ranastudios.crystal.boot.ModToggles;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The Mods screen (M9 stage 2, D-62), opened from the crystal title screen. Three sections:
 * Performance (the optimization pack, badged Bundled or Your own copy), Your mods, and Libraries
 * (folded shut). Each mod: its icon, name, version, what it does, a gear that opens its settings
 * (through Mod Menu, which is in the pack; Sodium's own screen; CC's options) and a switch.
 * Switches change files in {@code mods/} (ModToggles), so they apply when the game restarts: a
 * banner counts them and offers Restart now. Turning off a mod others need asks and turns those
 * off too; turning on a mod that needs one that's off offers to turn both on; turning off a
 * performance mod says once what it costs.
 */
public final class ModsScreen extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int ROW_H = 28;
    private static final int PITCH = ROW_H + 3;
    private static final int HEAD_H = 18;
    private static final int BTN = 16;
    private static final int SW_W = 28;
    private static final int SW_H = 14;
    private static final int ICON_BG = 0xFF2C1F4A;
    private static final int ICON_FG = 0xFFC9A8FF;
    private static final Map<String, Optional<Identifier>> ICONS = new HashMap<>();
    private static final Map<String, Boolean> HAS_CONFIG = new HashMap<>();
    private static boolean librariesOpen;

    private enum Part { ROW, SWITCH, GEAR, BADGE, HEADER }

    private record Item(ModList.@Nullable Section header, ModList.@Nullable Mod mod, int y, int h) {}

    private record Hit(Item item, Part part) {}

    private final Screen parent;
    private List<ModList.Mod> all = List.of();
    private final List<Item> items = new ArrayList<>();
    private EditBox search;
    private CButton restart;
    private int px, pw, listTop, listBottom, contentH;
    private double scroll;
    private @Nullable Component message;
    private boolean messageIsError;
    private long messageUntil;
    private int ticks;
    /** The pack mods being downloaded after a switch turned them on, or null. */
    private @Nullable String downloading;
    private int downloadsStarted;
    /** Dev self test only: where the mouse "is", so the screenshot shows a hovered row. */
    public static int @Nullable [] testMouse;

    public ModsScreen(Screen parent) {
        super(Component.translatable("crystal.mods.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        pw = Math.min(440, width - 24);
        px = (width - pw) / 2;
        String keep = search == null ? "" : search.getValue();
        search = Style.field(new EditBox(font, px + 5, 32, pw - 10, 12, Component.translatable("crystal.mods.search")));
        search.setHint(Component.translatable("crystal.mods.search").withColor(Style.TEXT_FAINT));
        search.setValue(keep);
        search.setResponder(s -> {
            scroll = 0;
            layout();
        });
        addRenderableWidget(search);
        int half = (pw - 4) / 2;
        addRenderableWidget(new CButton(px, height - 28, half, 20, Component.translatable("crystal.mods.open"),
            b -> dev.ranastudios.crystal.compat.Mc.openPath(ModSync.modsDir())));
        addRenderableWidget(new CButton(px + half + 4, height - 28, pw - half - 4, 20, Component.translatable("gui.done"), CButton.Kind.PRIMARY,
            b -> onClose()));
        Component label = Component.translatable("crystal.mods.restart");
        int rw = font.width(label) + 16;
        restart = addRenderableWidget(new CButton(px + pw - rw - 4, height - 56, rw, 18, label, CButton.Kind.PRIMARY, b -> restartNow()));
        refresh();
    }

    private void refresh() {
        all = ModList.read();
        layout();
    }

    private int changes() {
        return (int) all.stream().filter(ModList.Mod::changes).count();
    }

    private void layout() {
        listTop = 50;
        int n = changes();
        restart.visible = n > 0;
        // Room below the list for a message line, the banner and the buttons
        listBottom = height - (n > 0 ? 76 : 48);
        items.clear();
        String q = search == null ? "" : search.getValue().strip().toLowerCase(Locale.ROOT);
        int y = 0;
        for (ModList.Section s : ModList.Section.values()) {
            List<ModList.Mod> mods = all.stream().filter(m -> m.section == s && matches(m, q)).toList();
            if (mods.isEmpty()) {
                continue;
            }
            items.add(new Item(s, null, y, HEAD_H));
            y += HEAD_H;
            boolean open = s != ModList.Section.LIBRARIES || librariesOpen || !q.isEmpty();
            if (open) {
                for (ModList.Mod m : mods) {
                    items.add(new Item(null, m, y, ROW_H));
                    y += PITCH;
                }
            }
            y += 4;
        }
        contentH = y;
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private static boolean matches(ModList.Mod m, String q) {
        return q.isEmpty() || m.name.toLowerCase(Locale.ROOT).contains(q) || m.id.toLowerCase(Locale.ROOT).contains(q)
            || m.description.toLowerCase(Locale.ROOT).contains(q);
    }

    private double maxScroll() {
        return Math.max(0, contentH - (listBottom - listTop));
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void tick() {
        // Jars put into the mods folder by hand show up without reopening the screen
        if (++ticks % 40 == 0) {
            refresh();
        }
    }

    private void say(Component text, boolean error) {
        message = text;
        messageIsError = error;
        messageUntil = Util.getMillis() + 5000;
    }

    // ------------------------------------------------------------------ geometry

    private int screenY(Item it) {
        return listTop + it.y() - (int) scroll;
    }

    private int switchX() {
        return px + pw - 8 - SW_W;
    }

    private int gearX() {
        return switchX() - 6 - BTN;
    }

    private @Nullable Hit hit(double mx, double my) {
        if (mx < px || mx >= px + pw || my < listTop || my >= listBottom) {
            return null;
        }
        for (Item it : items) {
            int y = screenY(it);
            if (my < y || my >= y + it.h()) {
                continue;
            }
            if (it.header() != null) {
                return new Hit(it, Part.HEADER);
            }
            if (mx >= switchX() - 2 && mx < switchX() + SW_W + 2 && my >= y + 5 && my < y + ROW_H - 5) {
                return new Hit(it, Part.SWITCH);
            }
            if (mx >= gearX() && mx < gearX() + BTN && my >= y + 6 && my < y + 6 + BTN) {
                return new Hit(it, Part.GEAR);
            }
            int[] badge = badgeBox(it.mod(), y);
            if (badge != null && mx >= badge[0] && mx < badge[0] + badge[2] && my >= badge[1] && my < badge[1] + 10) {
                return new Hit(it, Part.BADGE);
            }
            return new Hit(it, Part.ROW);
        }
        return null;
    }

    // ------------------------------------------------------------------ actions

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        Hit h = hit(event.x(), event.y());
        if (h == null) {
            return false;
        }
        switch (h.part()) {
            case HEADER -> {
                if (h.item().header() == ModList.Section.LIBRARIES && search.getValue().isBlank()) {
                    librariesOpen = !librariesOpen;
                    layout();
                }
            }
            case SWITCH -> flip(h.item().mod());
            case GEAR -> openConfig(h.item().mod());
            default -> { }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (my >= listTop && my < listBottom) {
            scroll = Math.clamp(scroll - sy * PITCH, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    private void flip(ModList.Mod m) {
        if (!m.toggleable() || downloading != null) {
            return;
        }
        if (m.on) {
            List<ModList.Mod> also = ModList.dependents(all, m);
            ModSync.State state = ModSync.loadState();
            boolean warn = m.section == ModList.Section.PERFORMANCE && !state.warnedOff;
            if (also.isEmpty() && !warn) {
                apply(List.of(), List.of(m));
                return;
            }
            List<String> body = new ArrayList<>();
            if (warn) {
                body.add(Component.translatable("crystal.mods.off.performance", m.name).getString());
            }
            if (!also.isEmpty()) {
                body.add(Component.translatable("crystal.mods.off.dependents", m.name, names(also)).getString());
            }
            List<ModList.Mod> going = new ArrayList<>(also);
            going.add(0, m);
            minecraft.setScreen(new ConfirmDialog(this, Component.translatable("crystal.mods.off.title", m.name),
                Component.literal(String.join("\n\n", body)), Component.translatable("crystal.mods.off.confirm"), () -> {
                    minecraft.setScreen(this);
                    if (warn) {
                        ModSync.State s = ModSync.loadState();
                        s.warnedOff = true;
                        ModSync.saveState(s);
                    }
                    apply(List.of(), going);
                }));
            return;
        }
        ModList.Needs needs = ModList.needs(all, m);
        if (!needs.missing().isEmpty()) {
            say(Component.translatable("crystal.mods.on.missing", m.name, String.join(", ", needs.missing())), true);
            return;
        }
        // What it (and what it needs) can't run with: Fabric would refuse to start the game (D-63)
        ModList.Clash clash = ModList.clash(all, m, needs.turnOn());
        if (clash.stop() != null) {
            say(Component.literal(why(m, clash.stop())), true);
            return;
        }
        if (needs.turnOn().isEmpty() && clash.turnOff().isEmpty()) {
            apply(List.of(m), List.of());
            return;
        }
        List<String> body = new ArrayList<>();
        if (!clash.against().isEmpty()) {
            body.add(Component.translatable("crystal.mods.on.clash", m.name, names(clash.against())).getString());
            List<ModList.Mod> rest = clash.turnOff().stream().filter(x -> !clash.against().contains(x)).toList();
            if (!rest.isEmpty()) {
                body.add(Component.translatable("crystal.mods.off.dependents", names(clash.against()), names(rest)).getString());
            }
        }
        if (!needs.turnOn().isEmpty()) {
            body.add(Component.translatable("crystal.mods.on.needs", m.name, names(needs.turnOn())).getString());
        }
        List<ModList.Mod> coming = new ArrayList<>(needs.turnOn());
        coming.add(0, m);
        minecraft.setScreen(new ConfirmDialog(this, Component.translatable("crystal.mods.on.title", m.name),
            Component.literal(String.join("\n\n", body)), Component.translatable("crystal.mods.on.confirm"), CButton.Kind.PRIMARY, () -> {
                minecraft.setScreen(this);
                apply(coming, clash.turnOff());
            }));
    }

    /** Why {@code m} can't be on, in a sentence (a message, or a blocked switch's tooltip). */
    private static String why(ModList.Mod m, ModClash.Reason r) {
        String key = switch (r.kind()) {
            case NEWER -> "crystal.mods.on.newer";
            case MISSING -> "crystal.mods.on.missing";
            case REPLACED, CLASH -> "crystal.mods.on.clash_locked";
        };
        return Component.translatable(key, m.name, r.name()).getString();
    }

    private static String names(List<ModList.Mod> mods) {
        return mods.stream().map(m -> m.name).collect(Collectors.joining(", "));
    }

    /**
     * Turns {@code off} off, then {@code on} on. When one going off is running, the ones going on
     * wait for its rename when the game closes: both on at once would stop Fabric (D-63).
     */
    private void apply(List<ModList.Mod> on, List<ModList.Mod> off) {
        try {
            for (ModList.Mod m : off) {
                ModToggles.turnOff(m.file, m.loaded, m.pack ? m.id : null);
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: changing mods failed", e);
            say(Component.translatable("crystal.mods.failed"), true);
            refresh();
            return;
        }
        turnOn(on, off.stream().anyMatch(m -> m.loaded));
    }

    private void turnOn(List<ModList.Mod> mods, boolean later) {
        List<ModList.Mod> fetch = mods.stream().filter(m -> m.pack && m.file == null).toList();
        if (!fetch.isEmpty()) {
            // A pack mod whose file is gone downloads now: Fabric would refuse to start a mod that
            // needs it before CC got the chance to download it at the next start
            downloading = names(fetch);
            downloadsStarted++;
            restart.active = false;
            Util.ioPool().execute(() -> {
                List<String> failed = fetch.stream().filter(m -> !ModSync.downloadNow(m.id, later)).map(m -> m.name).toList();
                minecraft.execute(() -> {
                    downloading = null;
                    restart.active = true;
                    if (failed.isEmpty()) {
                        turnOn(mods.stream().filter(m -> !fetch.contains(m)).toList(), later);
                    } else {
                        say(Component.translatable("crystal.mods.download_failed", String.join(", ", failed)), true);
                        refresh();
                    }
                });
            });
            return;
        }
        try {
            for (ModList.Mod m : mods) {
                ModToggles.turnOn(m.file, m.pack ? m.id : null, later);
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: changing mods failed", e);
            say(Component.translatable("crystal.mods.failed"), true);
        }
        refresh();
    }

    private void restartNow() {
        if (FastRestart.restartAfterExit()) {
            minecraft.stop();
        } else {
            say(Component.translatable("crystal.mods.restart_failed"), true);
        }
    }

    private boolean hasConfig(ModList.Mod m) {
        if (!m.loaded || !m.on) {
            return false;
        }
        if (m.id.equals("crystal") || m.id.equals("sodium")) {
            return true;
        }
        if (!FabricLoader.getInstance().isModLoaded("modmenu")) {
            return false;
        }
        return HAS_CONFIG.computeIfAbsent(m.id, id -> {
            try {
                return (Boolean) Class.forName("com.terraformersmc.modmenu.ModMenu").getMethod("hasConfigScreen", String.class).invoke(null, id);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return false;
            }
        });
    }

    private void openConfig(ModList.Mod m) {
        if (!hasConfig(m)) {
            return;
        }
        Screen s = null;
        try {
            if (m.id.equals("crystal")) {
                s = new CrystalOptionsScreen(this);
            } else if (m.id.equals("sodium")) {
                // Sodium's own settings screen (it doesn't go through Mod Menu)
                s = (Screen) Class.forName("net.caffeinemc.mods.sodium.client.gui.VideoSettingsScreen")
                    .getMethod("createScreen", Screen.class).invoke(null, this);
            } else {
                s = (Screen) Class.forName("com.terraformersmc.modmenu.ModMenu").getMethod("getConfigScreen", String.class, Screen.class)
                    .invoke(null, m.id, this);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOGGER.warn("Crystal: couldn't open the settings of {}", m.id, e);
        }
        if (s != null) {
            minecraft.setScreen(s);
        } else {
            say(Component.translatable("crystal.mods.no_config", m.name), true);
        }
    }

    // ------------------------------------------------------------------ drawing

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
        g.drawCenteredString(font, title, width / 2, 10, Style.TEXT);
        Style.field(g, search);
        Hit h = hit(mx, my);
        String tooltip = null;
        g.enableScissor(px, listTop, px + pw, listBottom);
        for (Item it : items) {
            int y = screenY(it);
            if (y + it.h() < listTop || y > listBottom) {
                continue;
            }
            if (it.header() != null) {
                header(g, it.header(), y, h != null && h.item() == it);
            } else {
                String t = row(g, it.mod(), y, h != null && h.item() == it ? h.part() : null);
                tooltip = t != null ? t : tooltip;
            }
        }
        g.disableScissor();
        if (items.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("crystal.mods.none"), width / 2, listTop + 10, Style.TEXT_FAINT);
        }
        // Scroll bar
        if (maxScroll() > 0) {
            int track = listBottom - listTop;
            int bar = Math.max(16, track * track / contentH);
            int by = listTop + (int) ((track - bar) * scroll / maxScroll());
            g.fill(px + pw + 3, by, px + pw + 5, by + bar, Style.BORDER);
        }

        int n = changes();
        if (n > 0) {
            int by = height - 58;
            Style.box(g, px, by, pw, 22, Style.ACCENT_SOFT, Style.ACCENT);
            g.drawString(font, Component.translatable(n == 1 ? "crystal.mods.banner.one" : "crystal.mods.banner", n), px + 8, by + 7, Style.TEXT, false);
        }
        if (downloading != null) {
            g.drawCenteredString(font, Component.translatable("crystal.mods.downloading", downloading), width / 2, listBottom + 4, Style.TEXT_DIM);
        } else if (message != null && Util.getMillis() < messageUntil) {
            g.drawCenteredString(font, message, width / 2, listBottom + 4, messageIsError ? Style.DANGER : Style.TEXT_DIM);
        }
        Style.widgets(g, children(), mx, my, partialTick);
        if (tooltip != null) {
            g.setTooltipForNextFrame(font.split(Component.literal(tooltip), 220), mx, my);
        }
    }

    private void header(GuiGraphics g, ModList.Section s, int y, boolean hot) {
        long count = all.stream().filter(m -> m.section == s).count();
        String key = "crystal.mods.section." + s.name().toLowerCase(Locale.ROOT);
        int x = px + 2;
        boolean foldable = s == ModList.Section.LIBRARIES && search.getValue().isBlank();
        if (foldable) {
            chevron(g, x + 3, y + 8, librariesOpen, hot ? Style.TEXT : Style.TEXT_DIM);
            x += 12;
        }
        Component label = Component.translatable(key);
        g.drawString(font, label, x, y + 5, hot && foldable ? Style.TEXT : Style.TEXT_DIM, false);
        g.drawString(font, Long.toString(count), x + font.width(label) + 6, y + 5, Style.TEXT_FAINT, false);
    }

    private @Nullable String row(GuiGraphics g, ModList.Mod m, int y, @Nullable Part part) {
        boolean hot = part != null;
        int x = px;
        int w = pw;
        Style.box(g, x, y, w, ROW_H, hot ? Style.CARD_HOVER : Style.CARD, hot ? Style.ACCENT : Style.BORDER);
        icon(g, m, x + 4, y + 4);

        int tx = x + 30;
        int right = gearX() - 6;
        int[] badge = badgeBox(m, y);
        int nameRight = badge != null ? badge[0] - 4 : right;
        int nameColor = m.on ? Style.TEXT : Style.TEXT_DIM;
        String name = fit(m.name, nameRight - tx);
        g.drawString(font, name, tx, y + 5, nameColor, false);
        if (!m.version.isEmpty() && font.width(name) + 4 < nameRight - tx) {
            g.drawString(font, font.plainSubstrByWidth(m.version, nameRight - tx - font.width(name) - 4), tx + font.width(name) + 4, y + 5,
                Style.TEXT_FAINT, false);
        }
        if (badge != null) {
            boolean bundled = m.clash == null && m.badge == ModList.Badge.BUNDLED;
            Style.box(g, badge[0], badge[1], badge[2], 10, bundled ? Style.ACCENT_SOFT : Style.CARD,
                m.clash != null ? Style.DANGER : bundled ? Style.ACCENT : Style.BORDER);
            g.drawString(font, badgeText(m), badge[0] + 3, badge[1] + 1, m.clash != null ? Style.DANGER : bundled ? ICON_FG : Style.TEXT_DIM, false);
        }

        String desc = m.description;
        int descColor = Style.TEXT_FAINT;
        if (m.changes()) {
            desc = Component.translatable(m.on ? "crystal.mods.state.on" : "crystal.mods.state.off").getString();
            descColor = Style.ACCENT_HOVER;
        } else if (m.pack && m.on && m.file == null && !m.loaded) {
            desc = Component.translatable("crystal.mods.state.not_yet").getString();
        }
        String shown = fit(desc, right - tx);
        g.drawString(font, shown, tx, y + 16, descColor, false);

        String tooltip = null;
        // Gear
        if (m.lock != ModList.Lock.FABRIC_API) {
            boolean has = hasConfig(m);
            boolean onGear = part == Part.GEAR;
            int gx = gearX();
            int gy = y + 6;
            if (has) {
                Style.box(g, gx, gy, BTN, BTN, onGear ? Style.ACCENT : Style.CARD_HOVER, onGear ? Style.ACCENT : Style.BORDER);
            }
            gear(g, gx + BTN / 2, gy + BTN / 2, has ? (onGear ? Style.TEXT : Style.TEXT_DIM) : Style.BORDER);
            if (onGear) {
                tooltip = Component.translatable(has ? "crystal.mods.settings" : m.on && !m.loaded ? "crystal.mods.settings.after"
                    : !m.on ? "crystal.mods.settings.off" : "crystal.mods.settings.none").getString();
            }
        }
        // Switch, or a lock
        if (m.toggleable()) {
            toggle(g, switchX(), y + (ROW_H - SW_H) / 2, m.on, part == Part.SWITCH);
            if (part == Part.SWITCH) {
                tooltip = Component.translatable(m.on ? "crystal.mods.turn_off" : "crystal.mods.turn_on").getString();
            }
        } else {
            lock(g, switchX() + SW_W / 2, y + ROW_H / 2, Style.TEXT_FAINT);
            if (part == Part.SWITCH) {
                tooltip = m.lock == ModList.Lock.BLOCKED && m.clash != null ? why(m, m.clash)
                    : Component.translatable("crystal.mods.locked." + m.lock.name().toLowerCase(Locale.ROOT)).getString();
            }
        }
        if (part == Part.BADGE) {
            tooltip = m.clash != null
                ? Component.translatable("crystal.mods.badge." + m.clash.kind().name().toLowerCase(Locale.ROOT) + ".tip", m.name, m.clash.name()).getString()
                : Component.translatable(m.badge == ModList.Badge.BUNDLED ? "crystal.mods.badge.bundled.tip" : "crystal.mods.badge.own.tip").getString();
        }
        if (part == Part.ROW && !shown.equals(desc)) {
            tooltip = desc;
        }
        return tooltip;
    }

    private String badgeText(ModList.Mod m) {
        if (m.clash != null) {
            // "Replaced by VulkanMod", "Doesn't work with OptiFabric", "Needs a newer Iris", "Needs Cloth Config" (D-63)
            return Component.translatable("crystal.mods.badge." + m.clash.kind().name().toLowerCase(Locale.ROOT), m.clash.name()).getString();
        }
        return Component.translatable(m.badge == ModList.Badge.BUNDLED ? "crystal.mods.badge.bundled" : "crystal.mods.badge.own").getString();
    }

    /** x, y, width of the badge pill, or null. */
    private int @Nullable [] badgeBox(ModList.Mod m, int y) {
        if (m.badge == ModList.Badge.NONE && m.clash == null) {
            return null;
        }
        int bw = font.width(badgeText(m)) + 6;
        return new int[] {gearX() - 6 - bw, y + 4, bw};
    }

    private void icon(GuiGraphics g, ModList.Mod m, int x, int y) {
        Optional<Identifier> id = ICONS.computeIfAbsent(m.id + "|" + m.file, k -> loadIcon(m));
        if (id.isPresent()) {
            g.blit(RenderPipelines.GUI_TEXTURED, id.get(), x, y, 0f, 0f, 20, 20, 20, 20, m.on ? 0xFFFFFFFF : 0x80FFFFFF);
            return;
        }
        g.fill(x, y, x + 20, y + 20, ICON_BG);
        String letter = m.name.isEmpty() ? "?" : m.name.substring(0, 1).toUpperCase(Locale.ROOT);
        g.drawString(font, letter, x + 10 - font.width(letter) / 2 + 1, y + 6, m.on ? ICON_FG : Style.TEXT_FAINT, false);
    }

    private static Optional<Identifier> loadIcon(ModList.Mod m) {
        byte[] bytes = ModList.iconBytes(m);
        if (bytes == null) {
            return Optional.empty();
        }
        try {
            NativeImage img = NativeImage.read(bytes);
            String path = "mod_icon/" + (m.id + "_" + Integer.toHexString(String.valueOf(m.file).hashCode())).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_.-]", "_");
            Identifier id = Identifier.fromNamespaceAndPath("crystal", path);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "Crystal mod icon " + m.id, img));
            return Optional.of(id);
        } catch (Exception | LinkageError e) {
            return Optional.empty();
        }
    }

    private void toggle(GuiGraphics g, int x, int y, boolean on, boolean hot) {
        int fill = on ? (hot ? Style.ACCENT_HOVER : Style.ACCENT) : Style.CARD;
        Style.box(g, x, y, SW_W, SW_H, fill, on ? fill : hot ? Style.TEXT_DIM : Style.BORDER);
        int kx = on ? x + 16 : x + 2;
        g.fill(kx, y + 2, kx + 10, y + 12, on ? Style.TEXT : Style.TEXT_DIM);
    }

    /** Cut to {@code w} pixels, ending in "..." when cut. */
    private String fit(String text, int w) {
        if (font.width(text) <= w) {
            return text;
        }
        return font.plainSubstrByWidth(text, Math.max(0, w - font.width("..."))).stripTrailing() + "...";
    }

    /** Pointing down when open, right when folded. */
    private static void chevron(GuiGraphics g, int cx, int cy, boolean down, int c) {
        for (int i = -2; i <= 2; i++) {
            int d = 2 - Math.abs(i);
            if (down) {
                g.fill(cx + i, cy - 1 + d, cx + i + 1, cy + d, c);
            } else {
                g.fill(cx - 1 + d, cy + i, cx + d, cy + i + 1, c);
            }
        }
    }

    private static void gear(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx - 3, cy - 4, cx + 4, cy - 3, c);          // ring
        g.fill(cx - 3, cy + 3, cx + 4, cy + 4, c);
        g.fill(cx - 4, cy - 3, cx - 3, cy + 3, c);
        g.fill(cx + 3, cy - 3, cx + 4, cy + 3, c);
        g.fill(cx - 1, cy - 6, cx + 2, cy - 4, c);          // teeth
        g.fill(cx - 1, cy + 4, cx + 2, cy + 6, c);
        g.fill(cx - 6, cy - 1, cx - 4, cy + 2, c);
        g.fill(cx + 4, cy - 1, cx + 6, cy + 2, c);
        g.fill(cx - 1, cy - 1, cx + 2, cy + 2, c);          // hub
    }

    private static void lock(GuiGraphics g, int cx, int cy, int c) {
        g.fill(cx - 2, cy - 5, cx + 3, cy - 4, c);
        g.fill(cx - 3, cy - 4, cx - 2, cy - 1, c);
        g.fill(cx + 3, cy - 4, cx + 4, cy - 1, c);
        g.fill(cx - 4, cy - 1, cx + 5, cy + 5, c);
    }

    // ------------------------------------------------------------------ dev self test

    /** Dev self test only: the list as the screen has it. */
    public List<ModList.Mod> testMods() {
        return all;
    }

    /** Dev self test only: are the Libraries open, how many changes does the banner count. */
    public boolean testLibrariesOpen() {
        return items.stream().anyMatch(it -> it.mod() != null && it.mod().section == ModList.Section.LIBRARIES);
    }

    /** Dev self test only: the message under the list, or "". */
    public String testMessage() {
        return message != null && Util.getMillis() < messageUntil ? message.getString() : "";
    }

    public boolean testBusy() {
        return downloading != null;
    }

    /** Downloads this screen started (self test: a small one can finish before the next step looks). */
    public int testDownloadsStarted() {
        return downloadsStarted;
    }

    public int testChanges() {
        return restart.visible ? changes() : -1;
    }

    /** Dev self test only: clicks a mod's switch or gear ("switch", "gear"), or a section header, like the mouse would. */
    public boolean testClick(String id, String what) {
        for (Item it : items) {
            boolean match = it.header() != null ? it.header().name().equalsIgnoreCase(id) && what.equals("header")
                : it.mod().id.equals(id) && !what.equals("header");
            if (!match) {
                continue;
            }
            // Scroll it into view first
            if (screenY(it) < listTop || screenY(it) + it.h() > listBottom) {
                scroll = Math.clamp(it.y() - 4.0, 0, maxScroll());
            }
            int y = screenY(it);
            double cx = what.equals("switch") ? switchX() + SW_W / 2.0 : what.equals("gear") ? gearX() + BTN / 2.0 : px + 40;
            double cy = what.equals("gear") ? y + 6 + BTN / 2.0 : y + it.h() / 2.0;
            testMouse = new int[] {(int) cx, (int) cy};
            return mouseClicked(new MouseButtonEvent(cx, cy, new MouseButtonInfo(com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
        }
        return false;
    }

    /** Dev self test only: scrolls a mod's row to the middle of the list. */
    public void testShow(String id) {
        for (Item it : items) {
            if (it.mod() != null && it.mod().id.equals(id)) {
                scroll = Math.clamp(it.y() - (listBottom - listTop) / 2.0, 0, maxScroll());
            }
        }
    }

    /** Dev self test only: Restart now. */
    public void testRestart() {
        restartNow();
    }
}
