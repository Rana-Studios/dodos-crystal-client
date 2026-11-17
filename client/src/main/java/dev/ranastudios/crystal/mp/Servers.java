package dev.ranastudios.crystal.mp;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.FaviconTexture;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.server.network.EventLoopGroupHolder;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The live side of CC's server list: the store, a {@link ServerData} per
 * server for Minecraft's own pinger and connect screen, the ping history,
 * icons, and playtime. Pings only what the list shows (DESIGN §Ping graph):
 * visible servers every 10 s, spread out, the hovered one every 2 s.
 */
public final class Servers {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final long VISIBLE_EVERY_MS = 10_000;
    public static final long HOVERED_EVERY_MS = 2_000;
    /** A ping with no answer after this long counts as failed. */
    private static final long TIMEOUT_MS = 6_000;

    /** Everything known about one server right now. */
    public static final class Live {
        public final ServerData data;
        public final PingStats stats = new PingStats();
        public @Nullable FaviconTexture icon;
        byte @Nullable [] iconBytes;
        long nextPing;
        long pingStarted;
        volatile boolean inFlight;
        volatile boolean answered;

        /** "Pinging" while the first ping is out, "?" before it. */
        public String inFlightLabel() {
            return inFlight ? "..." : "?";
        }

        Live(ServerStore.Entry e) {
            data = new ServerData(e.name, e.ip, ServerData.Type.OTHER);
            data.setResourcePackStatus(packs(e.resourcePacks));
        }
    }

    private static @Nullable ServerStore store;
    private static final Map<String, Live> live = new HashMap<>();
    private static final ServerStatusPinger pinger = new ServerStatusPinger();
    private static final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Crystal server ping");
        t.setDaemon(true);
        return t;
    });
    /** Spreads the visible servers' pings over the 10 s instead of all at once. */
    private static long stagger;

    // The current session, for playtime and the reconnect
    private static @Nullable String sessionId;
    private static long sessionStart;

    private Servers() {}

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> joined(mc));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> left());
    }

    public static ServerStore store() {
        if (store == null) {
            store = new ServerStore(CrystalMode.dir().resolve("servers.json"));
            store.load();
        }
        return store;
    }

    /**
     * The first time the list opens: vanilla's servers are copied in, once.
     * Vanilla's servers.dat is only read, never written.
     */
    public static void importVanillaOnce() {
        ServerStore s = store();
        if (s.state().imported) {
            return;
        }
        try {
            ServerList vanilla = new ServerList(Minecraft.getInstance());
            vanilla.load();
            for (int i = 0; i < vanilla.size(); i++) {
                ServerData d = vanilla.get(i);
                if (s.byIp(d.ip).isPresent()) {
                    continue;
                }
                ServerStore.Entry e = s.add(d.name, d.ip, null);
                e.resourcePacks = switch (d.getResourcePackStatus()) {
                    case ENABLED -> "enabled";
                    case DISABLED -> "disabled";
                    default -> "prompt";
                };
                byte[] icon = d.getIconBytes();
                if (icon != null) {
                    e.icon = Base64.getEncoder().encodeToString(icon);
                }
            }
            LOGGER.info("Crystal: copied {} servers from the vanilla list", vanilla.size());
        } catch (RuntimeException ex) {
            LOGGER.warn("Crystal: could not read the vanilla server list", ex);
        }
        s.state().imported = true;
        s.save();
    }

    static ServerData.ServerPackStatus packs(String s) {
        return switch (s) {
            case "enabled" -> ServerData.ServerPackStatus.ENABLED;
            case "disabled" -> ServerData.ServerPackStatus.DISABLED;
            default -> ServerData.ServerPackStatus.PROMPT;
        };
    }

    public static Live live(ServerStore.Entry e) {
        Live l = live.computeIfAbsent(e.id, id -> new Live(e));
        // Edits (name, address, packs) reach the ServerData Minecraft uses
        if (!l.data.ip.equals(e.ip)) {
            live.remove(e.id);
            close(l);
            return live(e);
        }
        l.data.name = e.name;
        l.data.setResourcePackStatus(packs(e.resourcePacks));
        if (l.iconBytes == null && e.icon != null) {
            try {
                l.iconBytes = Base64.getDecoder().decode(e.icon);
            } catch (IllegalArgumentException bad) {
                e.icon = null;
            }
        }
        return l;
    }

    private static void close(Live l) {
        if (l.icon != null) {
            l.icon.close();
        }
    }

    /** Last ping in ms, or -1 when unknown or unanswered. */
    public static long ping(ServerStore.Entry e) {
        Live l = live.get(e.id);
        return l == null ? -1 : l.stats.last();
    }

    public static int players(ServerStore.Entry e) {
        Live l = live.get(e.id);
        return l == null || l.data.players == null ? -1 : l.data.players.online();
    }

    // ------------------------------------------------------------------ pinging

    /** Called each frame by the list for every server it shows. */
    public static void schedule(ServerStore.Entry e, boolean hovered, long now) {
        Live l = live(e);
        if (l.inFlight) {
            if (now - l.pingStarted > TIMEOUT_MS) {
                l.inFlight = false;
                l.stats.add(now, -1);
                l.data.setState(ServerData.State.UNREACHABLE);
            }
            return;
        }
        long every = hovered ? HOVERED_EVERY_MS : VISIBLE_EVERY_MS;
        if (l.nextPing == 0) {
            // First sight: spread the first pings out a little
            l.nextPing = now + (stagger = (stagger + 150) % 1500);
        }
        if (now < l.nextPing && !(hovered && now - l.pingStarted >= every)) {
            return;
        }
        l.nextPing = now + every;
        l.pingStarted = now;
        l.inFlight = true;
        l.answered = false;
        if (l.data.state() == ServerData.State.INITIAL) {
            l.data.setState(ServerData.State.PINGING);
        }
        Minecraft mc = Minecraft.getInstance();
        pool.submit(() -> {
            try {
                pinger.pingServer(l.data, () -> {}, () -> mc.execute(() -> answered(e, l)),
                    EventLoopGroupHolder.remote(mc.options.useNativeTransport()));
            } catch (Exception ex) {
                mc.execute(() -> {
                    l.inFlight = false;
                    l.stats.add(System.currentTimeMillis(), -1);
                    l.data.setState(ServerData.State.UNREACHABLE);
                });
            }
        });
    }

    private static void answered(ServerStore.Entry e, Live l) {
        l.inFlight = false;
        l.answered = true;
        l.stats.add(System.currentTimeMillis(), l.data.ping);
        l.data.setState(l.data.protocol == SharedConstants.getCurrentVersion().protocolVersion()
            ? ServerData.State.SUCCESSFUL : ServerData.State.INCOMPATIBLE);
        byte[] icon = l.data.getIconBytes();
        if (icon != null && !java.util.Arrays.equals(icon, l.iconBytes)) {
            l.iconBytes = icon;
            e.icon = Base64.getEncoder().encodeToString(icon);
            if (l.icon != null) {
                l.icon.clear();
                l.icon.close();
                l.icon = null;
            }
        }
    }

    /** The server's icon texture, uploaded on first use; null when it has none. */
    public static net.minecraft.resources.@Nullable Identifier icon(ServerStore.Entry e) {
        Live l = live(e);
        if (l.iconBytes == null) {
            return null;
        }
        if (l.icon == null) {
            l.icon = FaviconTexture.forServer(Minecraft.getInstance().getTextureManager(), e.id);
            try {
                l.icon.upload(NativeImage.read(l.iconBytes));
            } catch (Throwable bad) {
                l.iconBytes = null;
                e.icon = null;
                return null;
            }
        }
        return l.icon.textureLocation();
    }

    /** Every frame the list is open. */
    public static void tick() {
        pinger.tick();
    }

    /** The list closed: stop pinging. */
    public static void closed() {
        pinger.removeAll();
        for (Live l : live.values()) {
            l.inFlight = false;
            l.nextPing = 0;
        }
        store().save();
    }

    // ------------------------------------------------------------------ sessions

    private static void joined(Minecraft mc) {
        ServerData d = mc.getCurrentServer();
        if (mc.isLocalServer() || d == null) {
            return;
        }
        ServerStore.Entry e = store().byIp(d.ip).orElse(null);
        Reconnect.joined(d, e);
        if (e == null) {
            sessionId = null;
            return;
        }
        sessionId = e.id;
        sessionStart = System.currentTimeMillis();
        e.lastJoined = sessionStart;
        e.crystalReady = false;
        store().save();
    }

    private static void left() {
        if (sessionId == null) {
            return;
        }
        String id = sessionId;
        sessionId = null;
        Minecraft mc = Minecraft.getInstance();
        ServerData d = mc.getCurrentServer();
        store().entry(id).ifPresent(e -> {
            e.playtimeMs += Math.max(0, System.currentTimeMillis() - sessionStart);
            if (d != null) {
                e.resourcePacks = switch (d.getResourcePackStatus()) {
                    case ENABLED -> "enabled";
                    case DISABLED -> "disabled";
                    default -> "prompt";
                };
            }
        });
        store().save();
    }

    /** CrystalCore welcomed us on the current server (the Crystal Ready badge). */
    public static void crystalReady() {
        if (sessionId != null) {
            store().entry(sessionId).ifPresent(e -> {
                if (!e.crystalReady) {
                    e.crystalReady = true;
                    store().save();
                }
            });
        }
    }

    /** For the self test: start from an empty list read from disk again. */
    public static void resetForTest() {
        live.values().forEach(Servers::close);
        live.clear();
        store = null;
    }

    /** For the self test: the session's server, or null. */
    public static @Nullable String session() {
        return sessionId;
    }
}
