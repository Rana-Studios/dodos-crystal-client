package dev.ranastudios.crystal.render.compat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

/**
 * Sodium is downloaded by CC on first launch (M9, D-61), so it can be missing (that first process,
 * no internet) or be the player's own copy in a version CC's patches don't fit. CC's Sodium mixins
 * and every class that touches Sodium's code run only when this is true; otherwise terrain stays
 * vanilla and nothing breaks.
 */
public final class SodiumCompat {
    /** The Sodium versions CC's terrain patches are written for. */
    //? if >=26.1 {
    /*public static final String RANGE = ">=0.9.3 <0.10";
    *///?} else {
    public static final String RANGE = ">=0.8.14 <0.9";
    //?}
    private static Boolean usable;

    private SodiumCompat() {}

    public static boolean usable() {
        if (usable == null) {
            usable = FabricLoader.getInstance().getModContainer("sodium").map(c -> {
                try {
                    return VersionPredicate.parse(RANGE).test(c.getMetadata().getVersion());
                } catch (VersionParsingException e) {
                    return false;
                }
            }).orElse(false);
        }
        return usable;
    }
}
