package dev.ranastudios.crystal.ui;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.resources.Identifier;

/**
 * CC sorts the title screen's buttons into the vanilla and crystal sets, and
 * rearranges the crystal Esc menu (D-73), only after every mod has added its own. Mods such as Mod Menu add theirs in
 * Fabric's after-init event; CC listens in a later phase of that event, so it
 * sees their buttons (they join the vanilla set and slide out in crystal mode)
 * and they never see CC's crystal buttons (which used to confuse their layout).
 */
public final class TitleArrange {
    /** Implemented by the title and pause screen mixins. */
    public interface Target {
        void crystal$arrange();
    }

    private static final Identifier LATE = Identifier.fromNamespaceAndPath("crystal", "after_other_mods");

    private TitleArrange() {}

    public static void init() {
        ScreenEvents.AFTER_INIT.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        ScreenEvents.AFTER_INIT.register(LATE, (mc, screen, w, h) -> {
            if (screen instanceof Target t) {
                t.crystal$arrange();
            }
        });
    }
}
