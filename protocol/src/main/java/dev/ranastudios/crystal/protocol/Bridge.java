package dev.ranastudios.crystal.protocol;

public final class Bridge {
    /** Custom payload channel, namespace:path. */
    public static final String CHANNEL = "crystal:bridge";

    /** Bumped when a message changes shape. A mismatch disables features, never crashes. */
    public static final int PROTOCOL = 1;

    /** Vanilla caps client-to-server custom payloads at 32767 bytes. */
    public static final int MAX_PAYLOAD = 32767;

    /** The player may load kits here (CrystalCore and the crystal.kit.load permission). */
    public static final String FEATURE_KIT_LOAD = "kit.load";
    /** The server allows Delve kits: the Kits screen opens on the Delve tab. */
    public static final String FEATURE_KIT_DELVE = "kit.delve";

    private Bridge() {}
}
