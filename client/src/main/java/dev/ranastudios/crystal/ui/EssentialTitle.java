package dev.ranastudios.crystal.ui;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Crystal mode hides all of Essential's menu UI, on the title screen (D-46) and,
 * since D-73, on every screen (the Esc menu, and no one-frame flash when a
 * screen closes). Hiding its helper buttons hides most of its UI, but its badges
 * ("NEW", the unread message count) are drawn regardless. Essential draws its UI
 * on overlay layers, so while crystal mode is on CC switches off every layer
 * below its pop-ups (BelowScreen up to AboveScreen), checked every frame;
 * pop-up boxes (Modal), toasts (Notifications) and anything above keep working. CC only switches back on what it
 * switched off. Done by name, without depending on Essential: without
 * Essential, or if Essential changes these names, this does nothing.
 */
public final class EssentialTitle {
    private static final String MANAGER = "gg.essential.gui.overlay.OverlayManagerImpl";
    private static final String LAYER = "gg.essential.gui.overlay.Layer";
    /** The layers Essential's menu UI can be on; Modal, Notifications and Highest stay. */
    private static final Set<String> MENU_LAYERS = Set.of("BelowScreen", "BelowScreenContent", "AboveScreenContent", "AboveScreen");
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("Crystal");

    /** null until looked up; empty list field means Essential isn't installed. */
    private static List<?> layers;
    private static boolean looked;
    private static boolean broken;
    private static Method getPriority, getRendered, setRendered;
    private static final Set<Object> HIDDEN = Collections.newSetFromMap(new IdentityHashMap<>());

    private EssentialTitle() {}

    /** Every frame: hide = crystal mode is on (or switching). */
    public static void update(boolean hide) {
        if (broken || !hide && HIDDEN.isEmpty()) {
            return;
        }
        try {
            if (!lookup()) {
                return;
            }
            if (hide) {
                boolean hidOne = false;
                for (Object layer : List.copyOf(layers)) {
                    if (MENU_LAYERS.contains(priority(layer)) && (Boolean) getRendered.invoke(layer)) {
                        setRendered.invoke(layer, false);
                        HIDDEN.add(layer);
                        hidOne = true;
                    }
                }
                if (hidOne) {
                    // Where Essential's badges are, for when one still shows (D-46)
                    LOGGER.info("Crystal: crystal mode, {}", describe());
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
                sb.append(' ').append(priority(layer)).append('=').append((Boolean) getRendered.invoke(layer) ? "SHOWN" : "hidden");
                int flags = flags(api(layer).getMethod("getWindow").invoke(layer), 0);
                if (flags > 0) {
                    sb.append("(").append(flags).append(" badges)");
                }
            }
            return sb.toString();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "Essential layers: unknown (" + e + ")";
        }
    }

    /** Badges (Essential's *Flag components) under an Elementa component, a few levels deep. */
    private static int flags(Object component, int depth) throws ReflectiveOperationException {
        if (component == null || depth > 12) {
            return 0;
        }
        int n = component.getClass().getSimpleName().endsWith("Flag") ? 1 : 0;
        for (Object child : List.copyOf((List<?>) component.getClass().getMethod("getChildren").invoke(component))) {
            n += flags(child, depth + 1);
        }
        return n;
    }

    /**
     * A layer's priority by name: an enum constant up to Essential 1.3
     * (AboveScreenContent), its own small class from 1.5 (LayerPriority$AboveScreenContent).
     */
    private static String priority(Object layer) throws ReflectiveOperationException {
        Object p = getPriority.invoke(layer);
        if (p instanceof Enum<?> e) {
            return e.name();
        }
        return p == null ? "" : p.getClass().getSimpleName();
    }

    private static Class<?> api(Object layer) {
        return getPriority.getDeclaringClass();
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
