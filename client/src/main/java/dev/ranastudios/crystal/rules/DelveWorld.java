package dev.ranastudios.crystal.rules;

import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.WorldMeta;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;

/**
 * Whether the running integrated server is a Delve practice world. Every Delve
 * rule checks {@link #on(Level)} first; Minecraft CPVP worlds, vanilla worlds and
 * remote servers are never touched.
 */
public final class DelveWorld {
    private static volatile MinecraftServer server;

    private DelveWorld() {}

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            PracticeSession.Snapshot snap = PracticeSession.current();
            if (snap != null && s.isSingleplayer() && WorldMeta.DELVE.equals(snap.ruleset())) {
                server = s;
                DelveAnchors.load(s);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            if (server == s) {
                server = null;
                DelveAnchors.unload();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (server == s) {
                DelveCombat.tick(s);
            }
        });
    }

    /** Server side: this level belongs to the Delve practice server. */
    public static boolean on(Level level) {
        MinecraftServer s = server;
        return s != null && !level.isClientSide() && level.getServer() == s;
    }

    public static boolean active() {
        return server != null;
    }
}
