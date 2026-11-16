package dev.ranastudios.crystal.rules;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CC's delve-rules.json against the live server (D-10): the live config files,
 * the plugins' default configs for keys the live files leave out, and the
 * numbers that only exist in the plugin's code. A failure here means the live
 * server changed; tools/sync_delve_rules.py fetched the new files.
 */
class DelveRulesMatchTest {
    private static DelveRules cc;
    private static String delveCombat;
    private static String combatPlugin;
    private static Map<String, Object> combatLive, combatDefaults, optLive, optDefaults;

    private static String text(String name) throws IOException {
        try (InputStream in = DelveRulesMatchTest.class.getResourceAsStream("/delve-live/" + name)) {
            assertNotNull(in, "missing delve-live/" + name + ": run tools/sync_delve_rules.py");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yaml(String name) throws IOException {
        Map<String, Object> m = new Yaml().load(text(name));
        return m == null ? Map.of() : m;
    }

    @BeforeAll
    static void load() throws IOException {
        cc = DelveRules.load();
        delveCombat = text("DelveCombat.java.txt");
        combatPlugin = text("CrystalCombatPlugin.java.txt");
        combatLive = yaml("crystal-combat.live.yml");
        combatDefaults = yaml("crystal-combat.defaults.yml");
        optLive = yaml("crystal-optimizer.live.yml");
        optDefaults = yaml("crystal-optimizer.defaults.yml");
    }

    @SuppressWarnings("unchecked")
    private static Object at(Map<String, Object> root, String path) {
        Object node = root;
        for (String key : path.split("\\.")) {
            if (!(node instanceof Map<?, ?> m) || !m.containsKey(key)) {
                return null;
            }
            node = ((Map<String, Object>) m).get(key);
        }
        return node;
    }

    /** What the plugin reads: live file, then the jar's config.yml, then the default in getX("key", default). */
    private static Object combat(String path) {
        Object v = at(combatLive, path);
        if (v == null) {
            v = at(combatDefaults, path);
        }
        if (v == null) {
            Matcher m = Pattern.compile("get\\w+\\(\"" + Pattern.quote(path) + "\",\\s*([^)]+)\\)").matcher(combatPlugin);
            assertTrue(m.find(), "no live value, default or code default for " + path);
            v = m.group(1).trim();
        }
        return v;
    }

    private static Object optimizer(String path) {
        Object v = at(optLive, path);
        return v != null ? v : at(optDefaults, path);
    }

    private static double num(Object v) {
        return v instanceof Number n ? n.doubleValue() : Double.parseDouble(v.toString().replaceAll("[FfDd]$", ""));
    }

    private static boolean bool(Object v) {
        return v instanceof Boolean b ? b : Boolean.parseBoolean(v.toString());
    }

    private static double constant(String name) {
        Matcher m = Pattern.compile("static final double " + name + " = ([0-9.]+);").matcher(delveCombat);
        assertTrue(m.find(), name + " not found in DelveCombat");
        return Double.parseDouble(m.group(1));
    }

    private static void contains(String code, String what) {
        assertTrue(delveCombat.contains(code), what + ": expected `" + code + "` in DelveCombat");
    }

    @Test
    void crystal() {
        assertEquals(constant("CRYSTAL_DAMAGE"), cc.crystal.damage);
        assertEquals(constant("CRYSTAL_FULL"), cc.crystal.full);
        assertEquals(constant("CRYSTAL_RANGE"), cc.crystal.range);
        contains("createExplosion(origin, " + (float) cc.crystal.explosionPower + "F, " + cc.crystal.fire, "crystal explosion power and fire");
        assertEquals(num(combat("crystal.place-cooldown-ticks")), cc.crystal.placeCooldownTicks);
        assertEquals(bool(combat("crystal.break-blocks")), cc.crystal.breakBlocks);
        assertFalse(bool(optimizer("crystal.instant-detonate")), "live turned on instant detonation, which CC doesn't copy yet");
    }

    @Test
    void anchor() {
        assertEquals(constant("ANCHOR_DAMAGE"), cc.anchor.damagePerCharge);
        assertEquals(constant("ANCHOR_FULL"), cc.anchor.full);
        assertEquals(constant("ANCHOR_RANGE"), cc.anchor.range);
        assertTrue(bool(combat("anchor.charges.enabled")));
        assertEquals(num(combat("anchor.charges.max")), cc.anchor.maxCharges);
        assertEquals(num(combat("anchor.charges.explosion-power")), cc.anchor.explosionPower);
        assertEquals(num(combat("anchor.charges.block-explosions")), cc.anchor.blockExplosions);
        assertEquals(0.0, num(combat("anchor.charges.delay-ticks")), "CC fires every charge in the same tick");
        assertEquals(0.0, num(combat("anchor.charges.spread")), "CC fires every charge at the same point");
        assertEquals(bool(combat("anchor.charges.detonate-in-nether")), cc.anchor.detonateInNether);
        assertEquals(num(combat("anchor.block-radius-multiplier")), cc.anchor.blockRadiusMultiplier);
        assertFalse(bool(combat("anchor.suppress-vanilla-block-damage")));
        assertTrue(bool(combat("anchor.obsidian-break.enabled")));
        assertEquals(num(combat("anchor.obsidian-break.radius")), cc.anchor.obsidianRadius);
        assertEquals(num(combat("anchor.obsidian-break.vertical-radius")), cc.anchor.obsidianVerticalRadius);
        assertEquals(num(combat("anchor.obsidian-break.y-offset")), cc.anchor.obsidianYOffset);
        assertEquals(combat("anchor.obsidian-break.materials"), cc.anchor.obsidianMaterials);
        assertEquals(num(combat("anchor.obsidian-break.drop-chance")), cc.anchor.dropChance);
        assertEquals(num(combat("anchor.max-stack-size")), cc.anchor.maxStackSize);
        assertFalse(bool(optimizer("anchor.break-blocks")), "live optimizer must leave anchors to crystal-combat");
    }

    @Test
    void armourAndMelee() {
        assertEquals(constant("KNOCKBACK"), cc.knockback);
        contains("Math.min(" + cc.armour.cap + ", total)", "armour cap");
        cc.armour.sets.forEach((set, v) ->
            contains("n.startsWith(\"" + set.toUpperCase() + "_\")) {\n         set = " + String.format("%.2f", v) + ";", "armour set " + set));
        cc.armour.split.forEach((slot, v) ->
            assertTrue(Pattern.compile("_" + slot.toUpperCase() + "\"\\)(\\s*\\|\\|[^)]*\\))?\\) \\{\\s*return set \\* " + String.format("%.2f", v))
                .matcher(delveCombat).find(), "armour split " + slot));
        contains("if (c < " + cc.melee.minCharge + "F)", "minimum charge");
        contains("(s == null ? " + cc.melee.otherItemDamage + " : s[0]) * c", "non-sword damage");
        cc.melee.swords.forEach((id, v) ->
            contains("case " + id.toUpperCase() + " -> new double[]{" + v[0] + ", " + String.format("%.2f", v[1]) + "};", "sword " + id));
        assertEquals(6, cc.melee.swords.size());
        assertEquals(6, Pattern.compile("case \\w+_SWORD ->").matcher(delveCombat).results().count(), "a sword was added or removed live");
    }

    @Test
    @SuppressWarnings("unchecked")
    void iframes() {
        assertTrue(bool(combat("iframes.enabled")));
        assertEquals(num(combat("iframes.environmental-ticks")), cc.iframes.environmentalTicks);
        assertTrue(bool(combat("iframes.shared-timer")));
        assertEquals(combat("iframes.no-iframe-causes"), cc.iframes.noIframeCauses);
        assertFalse(bool(combat("iframes.require-full-charge")));
        assertTrue(bool(combat("iframes.apply-to-players")));
        assertTrue(bool(combat("iframes.apply-to-mobs")));
    }

    @Test
    void totemAndApples() {
        assertTrue(bool(combat("totems.normalize")));
        assertEquals(num(combat("totems.max-stack-size")), cc.totem.maxStackSize);
        assertEquals(cc.totem.absorption, num(combat("totems.absorption-amplifier")) >= 0);
        contains("p.setHealth(Math.min(" + cc.totem.popHealth + ",", "pop health");
        contains("FIRE_RESISTANCE, " + cc.totem.popFireResistanceTicks + ",", "pop fire resistance");
        assertTrue(bool(combat("apples.enabled")));
        assertEquals(num(combat("apples.food-level")), cc.apples.food);
        assertEquals(num(combat("apples.saturation")), cc.apples.saturation);
        assertEquals(bool(combat("apples.remove-absorption")), cc.apples.removeAbsorption);
        assertEquals(combat("apples.golden-apple-effects"), effects(cc.apples.golden));
        assertEquals(combat("apples.enchanted-golden-apple-effects"), effects(cc.apples.enchanted));
    }

    private static List<String> effects(List<List<Object>> list) {
        return list.stream().map(e -> e.get(0) + ":" + ((Number) e.get(1)).intValue() + ":" + ((Number) e.get(2)).intValue()).toList();
    }

    @Test
    void airKnockback() {
        assertEquals(bool(optimizer("air-knockback.enabled")), cc.airKnockback.enabled);
        assertEquals(num(optimizer("air-knockback.vertical")), cc.airKnockback.vertical);
        assertEquals(num(optimizer("air-knockback.max-vertical")), cc.airKnockback.maxVertical);
        assertEquals(num(optimizer("air-knockback.horizontal")), cc.airKnockback.horizontal);
        assertEquals(num(optimizer("air-knockback.max-horizontal")), cc.airKnockback.maxHorizontal);
        assertEquals(bool(optimizer("air-knockback.only-in-air")), cc.airKnockback.onlyInAir);
        assertEquals(bool(optimizer("air-knockback.players-only")), cc.airKnockback.playersOnly);
        assertEquals(bool(optimizer("air-knockback.also-on-explosion")), cc.airKnockback.onExplosion);
    }
}
