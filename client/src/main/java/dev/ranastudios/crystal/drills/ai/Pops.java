package dev.ranastudios.crystal.drills.ai;

import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Totem pops on the integrated server, by entity: what a player sees (the pop animation). The AI
 * Combat engine counts the opponent's pops from here, a reaction time late (D-56, D-57). Only a
 * counter: it changes nothing in the game.
 */
public final class Pops {
    private static final Map<UUID, List<Integer>> POPS = new HashMap<>();

    private Pops() {}

    /** From LivingEntityMixin: a totem just popped. */
    public static synchronized void popped(LivingEntity e) {
        POPS.computeIfAbsent(e.getUUID(), u -> new ArrayList<>()).add(e.level().getServer() == null ? 0 : e.level().getServer().getTickCount());
    }

    /** Pops of {@code id} that happened at or before server tick {@code until}. */
    public static synchronized int seen(UUID id, int until) {
        List<Integer> l = POPS.get(id);
        if (l == null) {
            return 0;
        }
        int n = 0;
        for (int t : l) {
            if (t <= until) {
                n++;
            }
        }
        return n;
    }

    /** A new fight: forget everyone's pops. */
    public static synchronized void reset() {
        POPS.clear();
    }
}
