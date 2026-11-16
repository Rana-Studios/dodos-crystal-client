package dev.ranastudios.crystal.practice;

import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The practice world being played, shared between the client (render thread)
 * and the integrated server thread. Everything crossing between the two goes
 * through here: an immutable snapshot one way, a queue of events the other.
 */
public final class PracticeSession {
    /** What the server needs to run the world's drill. Settings are a private copy. */
    public record Snapshot(String worldId, String preset, JsonObject settings, String ruleset) {
        public Snapshot {
            settings = settings.deepCopy();
        }
    }

    /** Server to client. */
    public sealed interface Event {
        record Finished(int score) implements Event {}
    }

    private static volatile @Nullable Snapshot current;
    private static final ConcurrentLinkedQueue<Event> events = new ConcurrentLinkedQueue<>();

    private PracticeSession() {}

    public static @Nullable Snapshot current() {
        return current;
    }

    public static void begin(Snapshot snapshot) {
        events.clear();
        current = snapshot;
    }

    public static void end() {
        current = null;
    }

    public static boolean active() {
        return current != null;
    }

    public static void post(Event event) {
        events.add(event);
    }

    public static @Nullable Event poll() {
        return events.poll();
    }
}
