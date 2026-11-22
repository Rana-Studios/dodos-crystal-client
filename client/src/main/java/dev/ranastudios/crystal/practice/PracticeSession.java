package dev.ranastudios.crystal.practice;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.drills.DrillRun;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The practice world being played, shared between the client (render thread)
 * and the integrated server thread. Everything crossing between the two goes
 * through here: immutable snapshots one way, a queue of events the other.
 */
public final class PracticeSession {
    /**
     * What the server needs to run the world's drill. Settings are a private
     * copy. The kit lives apart ({@link #kitJson()}): it can change while the
     * world is open.
     */
    public record Snapshot(String worldId, String preset, JsonObject settings, String ruleset) {
        public Snapshot {
            settings = settings.deepCopy();
        }
    }

    public enum Phase { WAITING, COUNTDOWN, RUNNING, RESULTS }

    /** What the drill HUD draws, published by the server every tick. */
    public record Hud(Phase phase, int countdownTicks, List<DrillRun.Field> fields) {
        public static final Hud NONE = new Hud(Phase.WAITING, 0, List.of());

        public Hud {
            fields = List.copyOf(fields);
        }
    }

    /** Server to client. */
    public sealed interface Event {
        /** {@code won}: AI Combat's win (true) or loss (false); null for drills with a score. */
        record Finished(String drill, int score, List<DrillRun.Stat> stats, @Nullable Boolean won, @Nullable String headline) implements Event {
            public Finished {
                stats = List.copyOf(stats);
            }
        }
    }

    private static volatile @Nullable Snapshot current;
    private static volatile Hud hud = Hud.NONE;
    private static volatile @Nullable String kitJson;
    private static final ConcurrentLinkedQueue<Event> events = new ConcurrentLinkedQueue<>();

    private PracticeSession() {}

    public static @Nullable Snapshot current() {
        return current;
    }

    public static void begin(Snapshot snapshot) {
        events.clear();
        hud = Hud.NONE;
        current = snapshot;
    }

    public static void end() {
        current = null;
        hud = Hud.NONE;
    }

    /** The selected kit for this world's ruleset, as JSON: loads on every drill reset (D-31). */
    public static @Nullable String kitJson() {
        return kitJson;
    }

    public static void setKit(@Nullable String json) {
        kitJson = json;
    }

    public static boolean active() {
        return current != null;
    }

    public static Hud hud() {
        return hud;
    }

    public static void publish(Hud next) {
        hud = next;
    }

    public static void post(Event event) {
        events.add(event);
    }

    public static @Nullable Event poll() {
        return events.poll();
    }
}
