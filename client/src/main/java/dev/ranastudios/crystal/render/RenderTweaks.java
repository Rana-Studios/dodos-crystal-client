package dev.ranastudios.crystal.render;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** The Render tab (DESIGN §Crystal Options): each setting's "neutral" is vanilla, and crystal mode off is always vanilla. */
public final class RenderTweaks {
    /** Explosions centred this close to the camera count as your own for "Own explosion flash". */
    private static final double OWN_RADIUS = 5.0;

    private RenderTweaks() {}

    private static String get(dev.ranastudios.crystal.config.Opt.Choice opt) {
        return CrystalMode.on() ? CrystalConfig.s(opt) : "neutral";
    }

    /** Multiplier for explosion block particles: 1 vanilla, 1/3 reduced, 0 off. */
    public static float explosionParticles() {
        return switch (get(Settings.EXPLOSION_PARTICLES)) {
            case "reduced" -> 1f / 3f;
            case "off" -> 0f;
            default -> 1f;
        };
    }

    /** Whether the big explosion puff at {@code centre} is drawn. */
    public static boolean explosionPuff(Vec3 centre) {
        if (explosionParticles() == 0f) {
            return false;
        }
        if ("off".equals(get(Settings.OWN_EXPLOSION_FLASH))) {
            Minecraft mc = Minecraft.getInstance();
            Vec3 cam = mc.gameRenderer.getMainCamera().position();
            return cam.distanceToSqr(centre) > OWN_RADIUS * OWN_RADIUS;
        }
        return true;
    }

    /** Totem pop particle emitter length in ticks (vanilla 30). */
    public static int totemParticleTicks(int vanilla) {
        return switch (get(Settings.TOTEM_PARTICLES)) {
            case "reduced" -> Math.max(1, vanilla / 3);
            case "off" -> 0;
            default -> vanilla;
        };
    }

    /** Multiplier for the hurt camera tilt. */
    public static double hurtShake() {
        return switch (get(Settings.HURT_SHAKE)) {
            case "reduced" -> 0.35;
            case "off" -> 0.0;
            default -> 1.0;
        };
    }

    /** How far the fire overlay is lowered (screen units); -1 = hidden. */
    public static float fireDrop() {
        return switch (get(Settings.FIRE_HEIGHT)) {
            case "low" -> 0.3f;
            case "off" -> -1f;
            default -> 0f;
        };
    }
}
