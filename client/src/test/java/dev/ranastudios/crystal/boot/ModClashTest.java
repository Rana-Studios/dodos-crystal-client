package dev.ranastudios.crystal.boot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The clash check (M9 stage 3, D-63) on the real pinned pack, with Fabric's own version parser. */
class ModClashTest {
    private static final List<ModSync.PackMod> PACK = ModSync.pack();

    // The game this version's jar ships with, and the pack's own numbers for it (modpack-<version>.json)
    //? if >=26.1 {
    /*private static final String MC = "26.3", JAVA = "25", LOADER = "0.20.1", MIXINEXTRAS = "0.5.5", FABRIC_API = "0.166.2+26.3";
    private static final String SODIUM = "0.9.3+mc26.3", OLD_IRIS = "1.12.0", NEW_IRIS = "1.12.1", OLD_FABRIC_API = "0.145.0+26.3";
    private static final String CLOTH = "Cloth Config v26.3", CLOTH_VERSION = "26.3.161";
    *///?} else {
    private static final String MC = "1.21.11", JAVA = "21", LOADER = "0.18.4", MIXINEXTRAS = "0.5.0", FABRIC_API = "0.141.6+1.21.11";
    private static final String SODIUM = "0.8.14+mc1.21.11", OLD_IRIS = "1.10.0", NEW_IRIS = "1.10.8", OLD_FABRIC_API = "0.139.0+1.21.11";
    private static final String CLOTH = "Cloth Config v20", CLOTH_VERSION = "21.11.153";
    //?}

    private static ModClash.Mod mod(String id, String name, String version) {
        return new ModClash.Mod(id, name, version, Set.of(id), List.of(), List.of());
    }

    private static ModClash.Mod breaking(String id, String name, String version, String other, String range) {
        return new ModClash.Mod(id, name, version, Set.of(id), List.of(), List.of(ModClash.rule(other, List.of(range))));
    }

    /** A game as CC ships it: Minecraft, Java, Fabric Loader with the MixinExtras inside it, Fabric API, and whatever else. */
    private static List<ModClash.Mod> game(ModClash.Mod... more) {
        List<ModClash.Mod> out = new ArrayList<>(List.of(
            mod("minecraft", "Minecraft", MC),
            mod("java", "Java", JAVA),
            mod("fabricloader", "Fabric Loader", LOADER),
            mod("mixinextras", "MixinExtras", MIXINEXTRAS),
            mod("fabric-api", "Fabric API", FABRIC_API),
            mod("crystal", "Dodo's Crystal Client", "0.9.0")));
        out.addAll(List.of(more));
        return out;
    }

    private static Map<String, ModClash.Reason> refused(List<ModClash.Mod> present) {
        return ModClash.refused(PACK, PACK, present);
    }

    @Test
    void packIsReadWithItsRules() {
        assertEquals(10, PACK.size());
        ModSync.PackMod sodium = PACK.stream().filter(m -> m.id().equals("sodium")).findFirst().orElseThrow();
        assertEquals(SODIUM, sodium.modVersion());
        assertTrue(sodium.sameJob().contains("vulkanmod"));
        assertTrue(sodium.breaks().containsKey("iris"));
        assertTrue(sodium.nested().contains("fabric-rendering-fluids-v1"));
    }

    @Test
    void wholePackFitsAFreshGame() {
        assertEquals(Map.of(), refused(game()));
    }

    @Test
    void vulkanModReplacesSodiumOnly() {
        Map<String, ModClash.Reason> r = refused(game(mod("vulkanmod", "VulkanMod", "0.5.5")));
        assertEquals(Map.of("sodium", new ModClash.Reason(ModClash.Kind.REPLACED, "vulkanmod", "VulkanMod")), r);
    }

    @Test
    void optiFabricReplacesSodiumAndClashesWithLithium() {
        // Stage 1 downloaded Lithium next to OptiFabric, and Lithium refuses it: Fabric wouldn't start
        Map<String, ModClash.Reason> r = refused(game(mod("optifabric", "OptiFabric", "1.14.3")));
        assertEquals(ModClash.Kind.REPLACED, r.get("sodium").kind());
        assertEquals(new ModClash.Reason(ModClash.Kind.CLASH, "optifabric", "OptiFabric"), r.get("lithium"));
        assertEquals(2, r.size());
    }

    @Test
    void oldIrisNeedsANewerOne() {
        Map<String, ModClash.Reason> r = refused(game(mod("iris", "Iris", OLD_IRIS)));
        assertEquals(Map.of("sodium", new ModClash.Reason(ModClash.Kind.NEWER, "iris", "Iris")), r);
        assertEquals(Map.of(), refused(game(mod("iris", "Iris", NEW_IRIS))));
    }

    @Test
    void oldFabricApiNeedsANewerOne() {
        // Sodium refuses Fabric API before 0.140.0 (1.21.11) or 0.145.1 (26.3); CC itself accepts any
        List<ModClash.Mod> g = game();
        g.removeIf(m -> m.id().equals("fabric-api"));
        g.add(mod("fabric-api", "Fabric API", OLD_FABRIC_API));
        assertEquals(new ModClash.Reason(ModClash.Kind.NEWER, "fabric-api", "Fabric API"), refused(g).get("sodium"));
    }

    @Test
    void aModThatRefusesAPackModBlocksIt() {
        Map<String, ModClash.Reason> r = refused(game(breaking("grumpy", "Grumpy", "1.0.0", "krypton", "*")));
        assertEquals(Map.of("krypton", new ModClash.Reason(ModClash.Kind.CLASH, "grumpy", "Grumpy")), r);
        // Only the versions its range covers
        assertEquals(Map.of(), refused(game(breaking("grumpy", "Grumpy", "1.0.0", "krypton", "<0.2.0"))));
    }

    @Test
    void aBlockedModBlocksTheOnesThatNeedIt() {
        // Cloth Config refused, so More Culling (which needs it) is too, named by the pack's name
        Map<String, ModClash.Reason> r = refused(game(breaking("grumpy", "Grumpy", "1.0.0", "cloth-config", "*")));
        assertEquals(ModClash.Kind.CLASH, r.get("cloth-config").kind());
        assertEquals(new ModClash.Reason(ModClash.Kind.MISSING, "cloth-config", CLOTH), r.get("moreculling"));
        assertEquals(2, r.size());
    }

    @Test
    void anAlreadyInstalledDependencyCounts() {
        List<ModSync.PackMod> onlyMoreCulling = PACK.stream().filter(m -> m.id().equals("moreculling")).toList();
        assertEquals(ModClash.Kind.MISSING, ModClash.refused(onlyMoreCulling, PACK, game()).get("moreculling").kind());
        assertEquals(Map.of(), ModClash.refused(onlyMoreCulling, PACK, game(mod("cloth-config", CLOTH, CLOTH_VERSION))));
        // Too old for its ">=16.0.0"
        assertEquals(ModClash.Kind.NEWER,
            ModClash.refused(onlyMoreCulling, PACK, game(mod("cloth-config", CLOTH, "15.0.140"))).get("moreculling").kind());
    }

    @Test
    void wrongMinecraftIsNeedsNewer() {
        List<ModClash.Mod> g = game();
        g.removeIf(m -> m.id().equals("minecraft"));
        g.add(mod("minecraft", "Minecraft", "1.21.4"));
        assertEquals(ModClash.Kind.NEWER, refused(g).get("lithium").kind());
    }

    @Test
    void rules() {
        assertTrue(ModClash.rule("x", List.of("*")).covers().test("9.9.9"));
        assertTrue(ModClash.rule("x", List.of()).covers().test("1.0.0"));
        ModClash.Rule upTo = ModClash.rule("x", List.of("<=1.10.7"));
        assertTrue(upTo.upperBound());
        assertTrue(upTo.covers().test("1.10.7"));
        assertFalse(upTo.covers().test("1.10.8"));
        ModClash.Rule between = ModClash.rule("x", List.of(">=1.0.0 <2.0.0"));
        assertFalse(between.upperBound());
        assertTrue(between.covers().test("1.5.0"));
        assertFalse(between.covers().test("2.0.0"));
        // Any of the list
        ModClash.Rule either = ModClash.rule("x", List.of("1.0.0", "3.0.0"));
        assertTrue(either.covers().test("3.0.0"));
        assertFalse(either.covers().test("2.0.0"));
    }

    @Test
    void aLibraryOfUnknownVersionNeverTriggersARefusal() {
        // A library inside another jar: Fabric may run a newer copy, so only "needs" accept it
        ModClash.Mod lib = new ModClash.Mod("iris", "Some Pack", null, Set.of("iris"), List.of(), List.of());
        assertEquals(Map.of(), refused(game(lib)));
    }
}
