package dev.ranastudios.crystal.ui;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Crystal mode hides all of Essential on the title screen (D-46). Hiding its
 * helper buttons hides most of its UI, but its badges ("NEW", the unread
 * message count) are drawn regardless. Essential draws its title UI on an
 * overlay layer of the "AboveScreenContent" priority, so while the title is
 * in crystal mode CC switches those layers off; its pop-up boxes and toasts
 * are on other layers and keep working. CC only switches back on what it
 * switched off. Done by name, without depending on Essential: without
 * Essential, or if Essential changes these names, this does nothing.
 */
public final class EssentialTitle {
    private static final String MANAGER = "gg.essential.gui.overlay.OverlayManagerImpl";
    private static final String LAYER = "gg.essential.gui.overlay.Layer";
    private static final String PRIORITY = "AboveScreenContent";

    /** null until looked up; empty list field means Essential isn't installed. */
    private static List<?> layers;
    private static boolean looked;
    private static boolean broken;
    private static Method getPriority, getRendered, setRendered;
    private static final Set<Object> HIDDEN = Collections.newSetFromMap(new IdentityHashMap<>());

    private EssentialTitle() {}

    /** Each title frame: hide = the vanilla set is hidden (crystal mode). */
    public static void update(boolean hide) {
        if (broken || !hide && HIDDEN.isEmpty()) {
            return;
        }
        try {
            if (!lookup()) {
                return;
            }
            if (hide) {
                for (Object layer : List.copyOf(layers)) {
                    if (PRIORITY.equals(String.valueOf(getPriority.invoke(layer))) && (Boolean) getRendered.invoke(layer)) {
                        setRendered.invoke(layer, false);
                        HIDDEN.add(layer);
                    }
                }
            } else {
                for (Object layer : HIDDEN) {
                    setRendered.invoke(layer, true);
                }
                HIDDEN.clear();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            broken = true;
        }
    }

    /** For the title self test. */
    public static String describe() {
        if (broken) {
            return "Essential layers: unreachable";
        }
        if (layers == null) {
            return "Essential layers: not found";
        }
        try {
            StringBuilder sb = new StringBuilder("Essential layers:");
            for (Object layer : List.copyOf(layers)) {
                sb.append(' ').append(getPriority.invoke(layer)).append('=').append((Boolean) getRendered.invoke(layer) ? "SHOWN" : "hidden");
            }
            return sb.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "Essential layers: unknown (" + e + ")";
        }
    }

    private static boolean lookup() throws ReflectiveOperationException {
        if (layers != null) {
            return true;
        }
        if (looked) {
            return false;
        }
        Class<?> manager;
        try {
            manager = Class.forName(MANAGER, true, EssentialTitle.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            // Essential loads late; try again at the next title screen
            return false;
        }
        looked = true;
        Field f = manager.getDeclaredField("layers");
        f.setAccessible(true);
        Class<?> api = Class.forName(LAYER, true, manager.getClassLoader());
        getPriority = api.getMethod("getPriority");
        getRendered = api.getMethod("getRendered");
        setRendered = api.getMethod("setRendered", boolean.class);
        layers = (List<?>) f.get(null);
        return true;
    }
}
