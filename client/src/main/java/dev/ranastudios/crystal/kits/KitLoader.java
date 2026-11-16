package dev.ranastudios.crystal.kits;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Message;
import dev.ranastudios.crystal.protocol.kit.Kit;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Loading kits. In a world on this computer (practice or any singleplayer
 * world) CC gives the items itself on the integrated server. On a server, the
 * kit goes over the Bridge and CrystalCore decides; without CrystalCore there
 * is no way to load one.
 */
public final class KitLoader {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** CrystalCore allows one load every 3 s; asking sooner only earns a refusal. */
    private static final long SERVER_COOLDOWN_MS = 3000;

    private static @Nullable KitStore store;
    private static @Nullable KeyMapping loadLastKey;
    private static long lastServerLoad;
    private static @Nullable String pendingName;

    /** The last thing that happened, for the Kits screen's status line. */
    public record Status(Component text, boolean ok, long at) {}

    private static @Nullable Status status;

    private KitLoader() {}

    public static KitStore store() {
        if (store == null) {
            store = new KitStore(CrystalMode.dir().resolve("kits"));
            store.seed(System.currentTimeMillis());
        }
        return store;
    }

    public static void init() {
        KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("crystal", "crystal"));
        loadLastKey = KeyBindingHelper.registerKeyBinding(
            new KeyMapping("key.crystal.load_last_kit", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), category));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (loadLastKey.consumeClick()) {
                if (CrystalMode.on() && mc.player != null && mc.screen == null) {
                    loadLast();
                }
            }
        });
    }

    public static @Nullable Status status() {
        return status;
    }

    private static void report(Component text, boolean ok) {
        status = new Status(text, ok, System.currentTimeMillis());
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && mc.player != null) {
            mc.gui.setOverlayMessage(text, false);
        }
    }

    // ------------------------------------------------------------------ where we are

    /** This is a Delve practice world: Delve kits load here, Minecraft ones don't. */
    public static boolean delveHere() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hasSingleplayerServer()) {
            PracticeSession.Snapshot s = PracticeSession.current();
            return s != null && WorldMeta.DELVE.equals(s.ruleset());
        }
        return BridgeClient.features().contains(Bridge.FEATURE_KIT_DELVE);
    }

    /** Null when this kit can be loaded right now; otherwise why not, for a tooltip. */
    public static @Nullable Component whyNot(Kit kit) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return Component.translatable("crystal.kits.why.no_world");
        }
        if (mc.hasSingleplayerServer()) {
            boolean delve = delveHere();
            if (kit.delve() != delve) {
                return Component.translatable(kit.delve() ? "crystal.kits.why.delve_only" : "crystal.kits.why.minecraft_only");
            }
            return null;
        }
        List<String> features = BridgeClient.features();
        if (!features.contains(Bridge.FEATURE_KIT_LOAD)) {
            return Component.translatable("crystal.kits.why.no_core");
        }
        if (kit.delve() && !features.contains(Bridge.FEATURE_KIT_DELVE)) {
            return Component.translatable("crystal.kits.why.no_delve");
        }
        return null;
    }

    // ------------------------------------------------------------------ loading

    public static void loadLast() {
        KitStore s = store();
        s.get(s.state().last).ifPresentOrElse(e -> load(e, s.state().refill),
            () -> report(Component.translatable("crystal.kits.status.no_last"), false));
    }

    public static void load(KitStore.Entry entry, boolean refill) {
        Kit kit = entry.kit();
        Component why = whyNot(kit);
        if (why != null) {
            report(why, false);
            return;
        }
        KitStore s = store();
        s.state().last = entry.id();
        s.saveState();
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        if (server != null) {
            UUID who = mc.player.getUUID();
            boolean delve = kit.delve();
            Kit copy = kit.copy();
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(who);
                if (p != null) {
                    var stacks = KitStacks.stacks(copy, server.registryAccess(), delve);
                    KitStacks.apply(p, stacks, refill);
                    dev.ranastudios.crystal.drills.DrillManager.kitLoaded(p, stacks);
                }
            });
            report(Component.translatable(refill ? "crystal.kits.status.refilled" : "crystal.kits.status.loaded", kit.name), true);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastServerLoad < SERVER_COOLDOWN_MS) {
            report(Component.translatable("crystal.kits.status.wait",
                String.format("%.1f", (SERVER_COOLDOWN_MS - (now - lastServerLoad)) / 1000.0)), false);
            return;
        }
        List<String> items = new ArrayList<>();
        for (int slot = 0; slot < Kit.SLOTS; slot++) {
            var item = kit.items.get(slot);
            items.add(item == null ? null : item.toString());
        }
        if (BridgeClient.send(new Message.KitLoad(items, refill))) {
            lastServerLoad = now;
            pendingName = kit.name;
            report(Component.translatable("crystal.kits.status.sent", kit.name), true);
        } else {
            report(Component.translatable("crystal.kits.status.too_big"), false);
        }
    }

    /** CrystalCore's answer. */
    public static void result(Message.KitResult r) {
        String name = pendingName == null ? "Kit" : pendingName;
        if (r.ok()) {
            report(Component.translatable("crystal.kits.status.loaded", name), true);
        } else {
            LOGGER.info("Crystal: server refused kit {}: {}", name, r.reason());
            report(Component.translatable("crystal.kits.status.refused", r.reason()), false);
        }
    }
}
