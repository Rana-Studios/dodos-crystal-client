package dev.ranastudios.crystal.rules;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DelveMathTest {
    private final DelveRules r = DelveRules.load();

    @Test
    void falloffIsFlatThenLinear() {
        assertEquals(1.0, DelveMath.falloff(0.0, 0.5, 6.0));
        assertEquals(1.0, DelveMath.falloff(0.5, 0.5, 6.0));
        assertEquals(0.5, DelveMath.falloff(3.25, 0.5, 6.0), 1e-9);
        assertEquals(0.0, DelveMath.falloff(6.0, 0.5, 6.0));
        assertEquals(0.0, DelveMath.falloff(40.0, 0.5, 6.0));
    }

    @Test
    void fullNetheriteBlocks68Percent() {
        List<String> set = List.of("netherite_helmet", "netherite_chestplate", "netherite_leggings", "netherite_boots");
        assertEquals(0.68, DelveMath.reduction(r.armour, set), 1e-9);
        // Crystal at point blank through full netherite: 13 x 0.32
        assertEquals(4.16, r.crystal.damage * (1 - DelveMath.reduction(r.armour, set)), 1e-9);
    }

    @Test
    void piecesAddUpAndOddItemsCountZero() {
        assertEquals(0.56 * 0.40, DelveMath.reduction(r.armour, Arrays.asList(null, "diamond_chestplate", null, null)), 1e-9);
        assertEquals(0.0, DelveMath.reduction(r.armour, List.of("turtle_helmet", "elytra", "carved_pumpkin")), 1e-9);
        assertEquals(0.40 * 0.15 + 0.68 * 0.30, DelveMath.reduction(r.armour, List.of("iron_helmet", "netherite_leggings")), 1e-9);
    }

    @Test
    void meleeScalesWithChargeAndCutsOffBelowTheMinimum() {
        assertEquals(2.2, DelveMath.melee(r.melee, "netherite_sword", 1.0), 1e-9);
        assertEquals(1.1, DelveMath.melee(r.melee, "netherite_sword", 0.5), 1e-9);
        assertEquals(0.0, DelveMath.melee(r.melee, "netherite_sword", 0.19));
        assertEquals(0.4, DelveMath.melee(r.melee, "mace", 1.0), 1e-9);
        assertEquals(0.4, DelveMath.melee(r.melee, "netherite_axe", 1.0), 1e-9);
    }

    @Test
    void attackSpeedGivesTheDelveCooldown() {
        // Minecraft cooldown = 1 / (base - 2.4) seconds
        double base = DelveMath.attackSpeedBase(r.melee, "netherite_sword");
        assertEquals(0.50, 1.0 / (base - 2.4), 1e-9);
        assertEquals(4.0, DelveMath.attackSpeedBase(r.melee, "stick"));
    }
}
