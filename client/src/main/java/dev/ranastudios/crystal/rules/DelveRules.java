package dev.ranastudios.crystal.rules;

import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The Delve ruleset's numbers, loaded from crystal/delve-rules.json (one copy of
 * the live server's values, checked by DelveRulesMatchTest). Gson-mapped.
 */
public final class DelveRules {
    public static final class Crystal {
        public double damage, full, range, explosionPower;
        public boolean breakBlocks, fire;
        public int placeCooldownTicks;
    }

    public static final class Anchor {
        public double damagePerCharge, full, range, explosionPower, blockRadiusMultiplier, dropChance;
        public int maxCharges, blockExplosions, obsidianRadius, obsidianVerticalRadius, obsidianYOffset, maxStackSize;
        public List<String> obsidianMaterials;
        public boolean detonateInNether;
    }

    public static final class Armour {
        public double cap;
        public Map<String, Double> sets;
        public Map<String, Double> split;
    }

    public static final class Melee {
        public double minCharge, otherItemDamage;
        /** Item path → [damage, cooldown seconds]. */
        public Map<String, double[]> swords;
    }

    public static final class IFrames {
        public int environmentalTicks;
        public List<String> noIframeCauses;
    }

    public static final class Totem {
        public int maxStackSize, popFireResistanceTicks;
        public boolean absorption;
        public double popHealth;
    }

    public static final class Apples {
        public int food;
        public double saturation;
        public boolean removeAbsorption;
        /** [EFFECT, level (1 = I), ticks]. */
        public List<List<Object>> golden, enchanted;
    }

    public static final class AirKnockback {
        public boolean enabled, onlyInAir, playersOnly, onExplosion;
        public double vertical, maxVertical, horizontal, maxHorizontal;
    }

    public Crystal crystal;
    public Anchor anchor;
    public double knockback;
    public Armour armour;
    public Melee melee;
    public IFrames iframes;
    public Totem totem;
    public Apples apples;
    public AirKnockback airKnockback;

    private static DelveRules loaded;

    public static DelveRules get() {
        if (loaded == null) {
            loaded = load();
        }
        return loaded;
    }

    static DelveRules load() {
        try (Reader r = new InputStreamReader(Objects.requireNonNull(
                DelveRules.class.getResourceAsStream("/crystal/delve-rules.json"), "crystal/delve-rules.json missing"),
                StandardCharsets.UTF_8)) {
            return new Gson().fromJson(r, DelveRules.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
