package dev.ranastudios.crystal.config;

import com.mojang.blaze3d.platform.InputConstants;
import dev.ranastudios.crystal.config.Opt.Tab;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Every Crystal Options setting, in screen order (DESIGN §Crystal Options).
 * Ids are what config.json and config share codes store: never rename one.
 */
public final class Settings {
    private static final List<Opt<?>> ALL = new ArrayList<>();

    /** Accent and highlight colours. "vanilla" leaves the block's own colour. */
    public static final List<String> COLOURS = List.of("purple", "orange", "red", "pink", "blue", "cyan", "green", "yellow", "white", "vanilla");
    public static final List<String> NRO = List.of("neutral", "reduced", "off");

    // ------------------------------------------------------------------ General
    public static final Opt.Key TOGGLE_KEY = add(new Opt.Key("toggle_key", Tab.GENERAL, "keys", InputConstants.KEY_RSHIFT, null));
    public static final Opt.Key LOAD_KIT_KEY = add(new Opt.Key("load_kit_key", Tab.GENERAL, "keys", Opt.Key.UNBOUND, null));
    public static final Opt.Choice START_MODE = add(new Opt.Choice("start_mode", Tab.GENERAL, "startup", "remember", "off",
        List.of("remember", "on", "off"), null));
    public static final Opt.Int SIM_PING = add(new Opt.Int("sim_ping", Tab.GENERAL, "practice", 0, 0, 0, 150, 5, "ms", null));
    public static final Opt.Int SERVER_RAM = add(new Opt.Int("server_ram", Tab.GENERAL, "practice", 1536, 1536, 512, 8192, 256, "MB", null));
    public static final Opt.Bool PREWARM = add(new Opt.Bool("prewarm", Tab.GENERAL, "practice", true, null));
    public static final Opt.Int RECONNECT_DELAY = add(new Opt.Int("reconnect_delay", Tab.GENERAL, "multiplayer", 5, 5, 1, 30, 1, "s", null));
    public static final Opt.Int RECONNECT_ATTEMPTS = add(new Opt.Int("reconnect_attempts", Tab.GENERAL, "multiplayer", 5, 0, 0, 20, 1, "", null));

    // ------------------------------------------------------------------ Aesthetic
    public static final Opt.Choice ACCENT_CRYSTAL = add(new Opt.Choice("accent_crystal", Tab.AESTHETIC, "accents", "purple", "vanilla", COLOURS, null));
    public static final Opt.Choice ACCENT_ANCHOR = add(new Opt.Choice("accent_anchor", Tab.AESTHETIC, "accents", "orange", "vanilla", COLOURS, null));
    public static final Opt.Choice RIM_LIGHT = add(new Opt.Choice("rim_light", Tab.AESTHETIC, "players", "subtle", "off",
        List.of("off", "subtle", "strong"), null));
    public static final Opt.Bool DARK_GUIS = add(new Opt.Bool("dark_guis", Tab.AESTHETIC, "screens", true, null));
    // Refill highlight (D-40): a soft coloured background behind watched items in inventory screens
    public static final Opt.Bool REFILL_ON = add(new Opt.Bool("refill_highlight", Tab.AESTHETIC, "refill", true, null));
    public static final Opt.Choice REFILL_COLOUR = add(new Opt.Choice("refill_colour", Tab.AESTHETIC, "refill", "red", "red",
        List.of("red", "orange", "purple", "white"), null));
    public static final Opt.Multi REFILL_ITEMS = add(new Opt.Multi("refill_items", Tab.AESTHETIC, "refill", Set.of("totem"),
        List.of("totem", "pearl", "crystal", "obsidian", "anchor", "glowstone", "gapple", "xp"), null));

    // ------------------------------------------------------------------ Models
    public static final Opt.Choice CRYSTAL_MODEL = add(new Opt.Choice("crystal_model", Tab.MODELS, "crystal", "pebble", "vanilla",
        List.of("pebble", "orb", "prism", "shard", "halo", "vanilla", "custom"), null));
    // Custom crystal: only used when the model is "custom"; picking a preset and then moving a slider copies the preset here
    public static final Opt.Int CRYSTAL_RADIUS = add(new Opt.Int("crystal_radius", Tab.MODELS, "crystal", 35, 35, 0, 100, 5, "%", null));
    public static final Opt.Int CRYSTAL_SIZE = add(new Opt.Int("crystal_size", Tab.MODELS, "crystal", 100, 100, 50, 150, 5, "%", null));
    public static final Opt.Int CRYSTAL_LAYERS = add(new Opt.Int("crystal_layers", Tab.MODELS, "crystal", 2, 2, 1, 3, 1, "", null));
    public static final Opt.Choice CRYSTAL_SHELL = add(new Opt.Choice("crystal_shell", Tab.MODELS, "crystal", "solid", "solid",
        List.of("solid", "frosted", "edges"), null));
    public static final Opt.Choice CRYSTAL_SHAPE = add(new Opt.Choice("crystal_shape", Tab.MODELS, "crystal", "cube", "cube",
        List.of("cube", "octahedron"), null));
    public static final Opt.Choice CRYSTAL_COLOUR = add(new Opt.Choice("crystal_colour", Tab.MODELS, "crystal", "accent", "accent",
        concat(List.of("accent"), COLOURS.subList(0, COLOURS.size() - 1)), null));
    public static final Opt.Choice CRYSTAL_COLOUR2 = add(new Opt.Choice("crystal_colour2", Tab.MODELS, "crystal", "none", "none",
        concat(List.of("none"), COLOURS.subList(0, COLOURS.size() - 1)), null));
    public static final Opt.Int CRYSTAL_GLOW = add(new Opt.Int("crystal_glow", Tab.MODELS, "crystal", 60, 60, 0, 100, 5, "%", null));
    public static final Opt.Int CRYSTAL_PULSE = add(new Opt.Int("crystal_pulse", Tab.MODELS, "crystal", 30, 30, 0, 100, 5, "%", null));
    public static final Opt.Int CRYSTAL_SPIN = add(new Opt.Int("crystal_spin", Tab.MODELS, "crystal", 100, 100, 0, 300, 10, "%", null));
    public static final Opt.Choice CRYSTAL_AXIS = add(new Opt.Choice("crystal_axis", Tab.MODELS, "crystal", "upright", "upright",
        List.of("upright", "tilted", "tumble"), null));
    public static final Opt.Int CRYSTAL_BOB = add(new Opt.Int("crystal_bob", Tab.MODELS, "crystal", 100, 100, 0, 200, 10, "%", null));
    /** How high the crystal floats, in tenths of a block (0 = where it floats by default); the hitbox never moves. */
    public static final Opt.Int CRYSTAL_HEIGHT = add(new Opt.Int("crystal_height", Tab.MODELS, "crystal", 0, 0, -5, 10, 1, "", null));
    public static final Opt.Bool CRYSTAL_RING = add(new Opt.Bool("crystal_ring", Tab.MODELS, "crystal", false, null));
    // D-73 (Custom crystal, like the ones above): the shell's see-through, and the core inside it
    public static final Opt.Int CRYSTAL_OPACITY = add(new Opt.Int("crystal_opacity", Tab.MODELS, "crystal", 40, 40, 10, 100, 5, "%", null));
    public static final Opt.Choice CORE_SHAPE = add(new Opt.Choice("core_shape", Tab.MODELS, "crystal", "sphere", "sphere",
        List.of("sphere", "cube", "octahedron", "none"), null));
    public static final Opt.Int CORE_SIZE = add(new Opt.Int("core_size", Tab.MODELS, "crystal", 100, 100, 50, 200, 10, "%", null));
    public static final Opt.Choice CORE_COLOUR = add(new Opt.Choice("core_colour", Tab.MODELS, "crystal", "crystal", "crystal",
        concat(List.of("crystal"), COLOURS.subList(0, COLOURS.size() - 1)), null));
    public static final Opt.Int CORE_BRIGHTNESS = add(new Opt.Int("core_brightness", Tab.MODELS, "crystal", 60, 60, 0, 100, 5, "%", null));
    public static final Opt.Int CORE_PULSE = add(new Opt.Int("core_pulse", Tab.MODELS, "crystal", 30, 30, 0, 100, 5, "%", null));
    public static final Opt.Int CORE_SPIN = add(new Opt.Int("core_spin", Tab.MODELS, "crystal", 160, 160, 0, 300, 10, "%", null));

    // Crystal extras (D-73): on top of any CC crystal, preset or Custom; all off by default
    public static final Opt.Int RING_COUNT = add(new Opt.Int("ring_count", Tab.MODELS, "crystal_fx", 1, 1, 1, 3, 1, "", null));
    public static final Opt.Int RING_SIZE = add(new Opt.Int("ring_size", Tab.MODELS, "crystal_fx", 100, 100, 50, 200, 10, "%", null));
    public static final Opt.Int RING_THICKNESS = add(new Opt.Int("ring_thickness", Tab.MODELS, "crystal_fx", 100, 100, 25, 300, 25, "%", null));
    public static final Opt.Int RING_TILT = add(new Opt.Int("ring_tilt", Tab.MODELS, "crystal_fx", 15, 15, 0, 90, 5, "°", null));
    public static final Opt.Int RING_SPIN = add(new Opt.Int("ring_spin", Tab.MODELS, "crystal_fx", 50, 50, 0, 300, 10, "%", null));
    public static final Opt.Choice RING_COLOUR = add(new Opt.Choice("ring_colour", Tab.MODELS, "crystal_fx", "crystal", "crystal",
        concat(List.of("crystal"), COLOURS.subList(0, COLOURS.size() - 1)), null));
    public static final Opt.Bool SPARKLES = add(new Opt.Bool("sparkles", Tab.MODELS, "crystal_fx", false, null));
    public static final Opt.Int SPARKLE_COUNT = add(new Opt.Int("sparkle_count", Tab.MODELS, "crystal_fx", 6, 6, 2, 12, 1, "", null));
    public static final Opt.Bool HALO = add(new Opt.Bool("halo", Tab.MODELS, "crystal_fx", false, null));
    public static final Opt.Bool BASE_GLOW = add(new Opt.Bool("base_glow", Tab.MODELS, "crystal_fx", false, null));
    public static final Opt.Int ORBS = add(new Opt.Int("orbs", Tab.MODELS, "crystal_fx", 0, 0, 0, 3, 1, "", null));
    public static final Opt.Bool BEAM = add(new Opt.Bool("beam", Tab.MODELS, "crystal_fx", false, null));
    public static final Opt.Int BEAM_HEIGHT = add(new Opt.Int("beam_height", Tab.MODELS, "crystal_fx", 6, 6, 2, 16, 1, "", null));
    public static final Opt.Bool SHATTER = add(new Opt.Bool("shatter", Tab.MODELS, "crystal_fx", false, null));

    public static final Opt.Choice ANCHOR_MODEL = add(new Opt.Choice("anchor_model", Tab.MODELS, "anchor", "pips", "vanilla",
        List.of("pips", "vanilla"), null));
    // Anchor options (D-73); only for the pips model
    public static final Opt.Choice PIP_STYLE = add(new Opt.Choice("pip_style", Tab.MODELS, "anchor", "squares", "squares",
        List.of("squares", "dots", "bars", "ring", "number"), null));
    public static final Opt.Choice PIP_COLOUR = add(new Opt.Choice("pip_colour", Tab.MODELS, "anchor", "accent", "accent",
        concat(List.of("accent"), COLOURS.subList(0, COLOURS.size() - 1)), null));
    public static final Opt.Bool PIP_SIDES = add(new Opt.Bool("pip_sides", Tab.MODELS, "anchor", false, null));
    public static final Opt.Bool ANCHOR_TOP_GLOW = add(new Opt.Bool("anchor_top_glow", Tab.MODELS, "anchor", false, null));
    public static final Opt.Bool ANCHOR_FULL_PULSE = add(new Opt.Bool("anchor_full_pulse", Tab.MODELS, "anchor", false, null));
    public static final Opt.Bool ANCHOR_FACE = add(new Opt.Bool("anchor_face", Tab.MODELS, "anchor", false, null));
    public static final Opt.Choice BLOCK_FACE = add(new Opt.Choice("block_face", Tab.MODELS, "blocks", "bevel", "vanilla",
        List.of("flat", "bevel", "grid", "vanilla"), null));
    public static final Opt.Choice TOTEM_POP = add(new Opt.Choice("totem_pop", Tab.MODELS, "totem", "flash", "vanilla",
        List.of("vanilla", "flash", "ring"), null));
    public static final Opt.Int TOTEM_POP_LENGTH = add(new Opt.Int("totem_pop_length", Tab.MODELS, "totem", 100, 100, 25, 200, 25, "%", null));
    public static final Opt.Choice PEARL_MODEL = add(new Opt.Choice("pearl_model", Tab.MODELS, "pearl", "sphere", "vanilla",
        List.of("sphere", "vanilla"), null));
    public static final Opt.Bool PEARL_TRAIL = add(new Opt.Bool("pearl_trail", Tab.MODELS, "pearl", true, null));

    // ------------------------------------------------------------------ Render
    // The world's colour: moved here from Aesthetic (D-73)
    public static final Opt.Bool DESATURATION = add(new Opt.Bool("desaturation", Tab.RENDER, "world", true, null));
    public static final Opt.Int SATURATION = add(new Opt.Int("saturation", Tab.RENDER, "world", 25, 100, 0, 100, 5, "%", null));
    public static final Opt.Choice TINT = add(new Opt.Choice("tint", Tab.RENDER, "world", "neutral", "neutral",
        List.of("cool", "neutral", "warm"), null));
    public static final Opt.Choice EXPLOSION_PARTICLES = add(new Opt.Choice("explosion_particles", Tab.RENDER, "effects", "neutral", "neutral", NRO, null));
    public static final Opt.Choice OWN_EXPLOSION_FLASH = add(new Opt.Choice("own_explosion_flash", Tab.RENDER, "effects", "off", "neutral",
        List.of("neutral", "off"), null));
    public static final Opt.Choice TOTEM_PARTICLES = add(new Opt.Choice("totem_particles", Tab.RENDER, "effects", "neutral", "neutral", NRO, null));
    public static final Opt.Choice HURT_SHAKE = add(new Opt.Choice("hurt_shake", Tab.RENDER, "effects", "neutral", "neutral", NRO, null));
    public static final Opt.Choice FIRE_HEIGHT = add(new Opt.Choice("fire_height", Tab.RENDER, "effects", "neutral", "neutral",
        List.of("neutral", "low", "off"), null));

    // ------------------------------------------------------------------ Combat (D-03, D-35)
    public static final Opt.Bool CRYSTAL_OPT = add(new Opt.Bool("crystal_optimizer", Tab.COMBAT, "", true, null));
    public static final Opt.Bool ANCHOR_OPT = add(new Opt.Bool("anchor_optimizer", Tab.COMBAT, "", true, null));
    public static final Opt.Bool TOTEM_OPT = add(new Opt.Bool("totem_optimizer", Tab.COMBAT, "", true, null));
    public static final Opt.Bool PEARL_OPT = add(new Opt.Bool("pearl_optimizer", Tab.COMBAT, "", true, null));
    public static final Opt.Bool FOOD_OPT = add(new Opt.Bool("food_optimizer", Tab.COMBAT, "", true, null));
    public static final Opt.Bool FAST_CRYSTAL = add(new Opt.Bool("fast_crystal", Tab.COMBAT, "", false, null));

    // ------------------------------------------------------------------ HUD (positions in 1/1000 of the screen)
    public static final Opt.Int HUD_X = add(new Opt.Int("hud_x", Tab.HUD, "", 500, 500, 0, 1000, 1, "", null));
    public static final Opt.Int HUD_Y = add(new Opt.Int("hud_y", Tab.HUD, "", 0, 0, 0, 1000, 1, "", null));
    public static final Opt.Int HUD_SCALE = add(new Opt.Int("hud_scale", Tab.HUD, "", 100, 100, 50, 200, 10, "%", null));

    private Settings() {}

    private static <T extends Opt<?>> T add(T opt) {
        for (Opt<?> o : ALL) {
            if (o.id().equals(opt.id())) {
                throw new IllegalStateException("duplicate setting " + opt.id());
            }
        }
        ALL.add(opt);
        return opt;
    }

    /** The Models tab's crystal page is split in four (D-73): crystal, core, movement, extras. */
    public static String crystalPage(Opt<?> o) {
        return switch (o.id()) {
            case "core_shape", "core_size", "core_colour", "core_brightness", "crystal_pulse", "core_pulse", "core_spin" -> "core";
            case "crystal_spin", "crystal_axis", "crystal_bob", "crystal_height" -> "movement";
            case "crystal_ring" -> "extras";
            default -> "crystal_fx".equals(o.group()) ? "extras" : "crystal";
        };
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    public static List<Opt<?>> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static List<Opt<?>> tab(Tab tab) {
        return ALL.stream().filter(o -> o.tab() == tab).toList();
    }

    /** ARGB of a named colour; 0 for "vanilla" / unknown. */
    public static int rgb(String name) {
        return switch (name) {
            case "purple" -> 0xFF9B5CFF;
            case "orange" -> 0xFFFF8A2A;
            case "red" -> 0xFFE5484D;
            case "pink" -> 0xFFFF6BC1;
            case "blue" -> 0xFF4C7DFF;
            case "cyan" -> 0xFF3FD8E0;
            case "green" -> 0xFF4ADE80;
            case "yellow" -> 0xFFFFD84A;
            case "white" -> 0xFFF2F2F7;
            default -> 0;
        };
    }
}
