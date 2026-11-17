package dev.ranastudios.crystal.mp;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.ReconnectScreen;
import dev.ranastudios.crystal.ui.ServersScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Auto-reconnect (DESIGN §Auto-reconnect, D-41): only when the connection
 * was lost or timed out, never when the server sent us away on purpose. The
 * client knows the difference without reading any message: a kick is a
 * disconnect packet from the server; a lost connection has none. Delays
 * grow (5, 10, 20, 40, then 60 s at the defaults) and it gives up after the
 * set number of tries.
 */
public final class Reconnect {
    private static final long MAX_DELAY_S = 60;

    private static @Nullable ServerData server;
    private static @Nullable String entryId;
    private static boolean kicked;
    private static int attempts;
    /** We were in the game on {@link #server}: only then is a disconnect a "lost connection". */
    private static boolean wasJoined;
    /** The connection being started is one of our tries, not the player's own. */
    private static boolean retrying;

    private Reconnect() {}

    /** The server sent a disconnect packet (play, configuration or login): a kick, never reconnected. */
    public static void kicked() {
        kicked = true;
    }

    /**
     * A connection is being started (ConnectScreen). The player's own
     * connections start fresh: a failed first connect to a server that is
     * down is not a lost connection, so it never counts down.
     */
    public static void connecting() {
        kicked = false;
        if (!retrying) {
            server = null;
            entryId = null;
            wasJoined = false;
            attempts = 0;
        }
    }

    static void joined(ServerData d, ServerStore.@Nullable Entry e) {
        server = d;
        entryId = e == null ? null : e.id;
        attempts = 0;
        kicked = false;
        wasJoined = true;
    }

    /** The user cancelled or left on purpose: no more tries. */
    public static void stop() {
        server = null;
        entryId = null;
        attempts = 0;
        wasJoined = false;
    }

    public static int attempts() {
        return attempts;
    }

    public static int maxAttempts() {
        return CrystalConfig.i(Settings.RECONNECT_ATTEMPTS);
    }

    /** Seconds before try number {@code n} (0-based): the set delay, doubling, at most a minute. */
    public static long delaySeconds(int n, int base) {
        long d = base;
        for (int i = 0; i < n && d < MAX_DELAY_S; i++) {
            d *= 2;
        }
        return Math.min(d, MAX_DELAY_S);
    }

    /**
     * Vanilla is about to show "Disconnected": in crystal mode, after a lost
     * connection to a server from CC's list that has auto-reconnect on, the
     * countdown is shown instead. Otherwise vanilla's screen as it was.
     */
    public static @Nullable Screen replace(Component title, Component reason) {
        if (!CrystalMode.on() || server == null || !wasJoined || kicked || attempts >= maxAttempts()) {
            if (attempts >= maxAttempts()) {
                stop();
            }
            return null;
        }
        if (entryId != null) {
            ServerStore.Entry e = Servers.store().entry(entryId).orElse(null);
            if (e == null || !e.reconnects()) {
                return null;
            }
        }
        // Servers not in CC's list (direct connect) reconnect too: there is no card to switch it off on
        long delay = delaySeconds(attempts, CrystalConfig.i(Settings.RECONNECT_DELAY));
        return new ReconnectScreen(new ServersScreen(null), server, reason, delay, attempts + 1, maxAttempts());
    }

    /** The countdown reached zero or Reconnect now was pressed: starts the try. */
    public static void retry(Runnable connect) {
        attempts++;
        kicked = false;
        retrying = true;
        try {
            connect.run();
        } finally {
            retrying = false;
        }
    }
}
