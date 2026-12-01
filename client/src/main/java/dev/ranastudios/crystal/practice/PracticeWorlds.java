package dev.ranastudios.crystal.practice;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.PracticeScreen;
import dev.ranastudios.crystal.ui.ResultsScreen;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.gamerules.GameRuleMap;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorPresets;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.util.List;
import java.util.function.Supplier;

/**
 * Client side of practice worlds: opening one, and bookkeeping while it's
 * played (last played, unpaused playtime, finished runs into crystal.json).
 */
public final class PracticeWorlds {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** A hitch longer than this (alt-tab, breakpoint) isn't counted as playtime. */
    private static final long MAX_TICK_NANOS = 1_000_000_000L;

    private static @Nullable WorldStore store;
    private static WorldStore.@Nullable Entry playing;
    private static long lastTick;
    /** Set when a practice world is left: the next title screen hands over to the Practice list. */
    private static @Nullable String returnTo;
    /** The player is in the practice world being played: leaving it ends the session even if no disconnect event comes. */
    private static boolean joined;
    /** A practice world being created: its game rules are set when its server starts. */
    private static @Nullable String freshWorld;

    private PracticeWorlds() {}

    public static WorldStore store() {
        if (store == null) {
            store = new WorldStore(CrystalMode.dir().resolve("worlds"));
        }
        return store;
    }

    /** After leaving a Custom world: back to the Practice list with it selected, once the title screen shows. */
    public static void returnToList(String worldId) {
        returnTo = worldId;
    }

    /** A Custom world was joined: it was just played. */
    public static void touch(WorldStore.Entry entry) {
        entry.meta().lastPlayed = System.currentTimeMillis();
        store().save(entry);
    }

    public static WorldStore.@Nullable Entry playing() {
        return playing;
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (playing != null) {
                joined = true;
                playing.meta().lastPlayed = System.currentTimeMillis();
                save();
                var server = client.getSingleplayerServer();
                LOGGER.info("Crystal: practice world {} open, sync chunk writes {}", playing.id(),
                    server != null && server.forceSynchronousWrites() ? "ON" : "off");
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(PracticeWorlds::finish));
        ClientTickEvents.END_CLIENT_TICK.register(PracticeWorlds::tick);
        // 26.1 took game rules out of a new world's settings, so they're set here, as the new world's server starts
        // (on 1.21.11 too, where the settings already carry them: one path for every version)
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            if (freshWorld != null && playing != null && freshWorld.equals(playing.id())) {
                server.overworld().getGameRules().setAll(newWorldRules(), server);
            }
            freshWorld = null;
        });
    }

    /**
     * Opens the world: creates the save on first play (void world, no mobs, no
     * day cycle), otherwise loads it. {@code back} is the screen to return to if
     * loading is cancelled.
     */
    public static void play(WorldStore.Entry entry, Supplier<Screen> back) {
        if (dev.ranastudios.crystal.practice.custom.CustomWorlds.isCustom(entry)) {
            // A Custom world is a Paper server, not a singleplayer save (D-59)
            dev.ranastudios.crystal.practice.custom.CustomWorlds.play(entry, back);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        playing = entry;
        lastTick = 0;
        PracticeSession.begin(new PracticeSession.Snapshot(entry.id(), entry.meta().preset, entry.meta().settings, entry.meta().ruleset));
        dev.ranastudios.crystal.kits.KitLoader.publish();
        WorldOpenFlows flows = new WorldOpenFlows(mc, LevelStorageSource.createDefault(store().root()));
        Runnable cancelled = () -> {
            freshWorld = null;
            finish();
            returnTo = null;
            mc.setScreen(back.get());
        };
        if (Files.exists(entry.dir().resolve("level.dat"))) {
            flows.openWorld(entry.id(), cancelled);
        } else {
            freshWorld = entry.id();
            flows.createFreshLevel(entry.id(), levelSettings(entry.meta()), new WorldOptions(0L, false, false),
                FLAT_PRESETS.contains(entry.meta().preset) ? PracticeWorlds::freeplayWorld : PracticeWorlds::voidWorld, back.get());
        }
    }

    /** Drills played on endless flat mushroom fields (D-50, D-52). */
    private static final java.util.Set<String> FLAT_PRESETS = java.util.Set.of("freeplay", "refill", "d_tap", "hit_crystal", "ai_combat", "ccc");

    /** No mobs, no day cycle, no weather. */
    private static GameRuleMap newWorldRules() {
        return new GameRuleMap.Builder()
            .set(GameRules.ADVANCE_TIME, false)
            .set(GameRules.ADVANCE_WEATHER, false)
            .set(GameRules.SPAWN_MOBS, false)
            .set(GameRules.SPAWN_MONSTERS, false)
            .set(GameRules.SPAWN_PHANTOMS, false)
            .set(GameRules.SPAWN_PATROLS, false)
            .set(GameRules.SPAWN_WANDERING_TRADERS, false)
            .set(GameRules.RESPAWN_RADIUS, 0)
            .set(GameRules.SHOW_ADVANCEMENT_MESSAGES, false)
            .build();
    }

    private static LevelSettings levelSettings(WorldMeta meta) {
        // Commands on: it's the player's own practice world
        //? if >=26.1 {
        /*return new LevelSettings(meta.name, GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.NORMAL, false, false),
            true, WorldDataConfiguration.DEFAULT);
        *///?} else {
        return new LevelSettings(meta.name, GameType.SURVIVAL, false, Difficulty.NORMAL, true,
            new GameRules(FeatureFlags.DEFAULT_FLAGS, newWorldRules()), WorldDataConfiguration.DEFAULT);
        //?}
    }

    /** Vanilla's flat world preset (overworld, nether, end); the overworld generator is swapped for the drill's. */
    private static WorldDimensions flatDimensions(HolderLookup.Provider registries) {
        return registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions();
    }

    /** Vanilla's "The Void" flat preset as the overworld; drills build their own arenas. */
    private static WorldDimensions voidWorld(HolderLookup.Provider registries) {
        var preset = registries.lookupOrThrow(Registries.FLAT_LEVEL_GENERATOR_PRESET).getOrThrow(FlatLevelGeneratorPresets.THE_VOID);
        return flatDimensions(registries)
            .replaceOverworldGenerator(registries, new FlatLevelSource(preset.value().settings()));
    }

    /**
     * Freeplay (D-50): endless flat mushroom fields, mycelium on dirt on stone, its
     * surface at y 100 where the drills' origin is. No decoration (no huge mushrooms),
     * no structures, and flat worlds never spawn animals while generating.
     */
    private static WorldDimensions freeplayWorld(HolderLookup.Provider registries) {
        var biome = registries.lookupOrThrow(Registries.BIOME).getOrThrow(net.minecraft.world.level.biome.Biomes.MUSHROOM_FIELDS);
        var settings = new net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings(
            java.util.Optional.of(net.minecraft.core.HolderSet.direct()), biome, List.of());
        var layers = settings.getLayersInfo();
        // From the bottom of the world (y -64) up to the surface at y 100: 165 blocks
        layers.add(new net.minecraft.world.level.levelgen.flat.FlatLayerInfo(1, net.minecraft.world.level.block.Blocks.BEDROCK));
        layers.add(new net.minecraft.world.level.levelgen.flat.FlatLayerInfo(160, net.minecraft.world.level.block.Blocks.STONE));
        layers.add(new net.minecraft.world.level.levelgen.flat.FlatLayerInfo(3, net.minecraft.world.level.block.Blocks.DIRT));
        layers.add(new net.minecraft.world.level.levelgen.flat.FlatLayerInfo(1, net.minecraft.world.level.block.Blocks.MYCELIUM));
        settings.updateLayers();
        return flatDimensions(registries)
            .replaceOverworldGenerator(registries, new FlatLevelSource(settings));
    }

    private static void tick(Minecraft mc) {
        if (joined && mc.level == null) {
            // With some mod sets (Edo's, in prodPracticeTest) leaving a world fires no Fabric disconnect event:
            // without this the session kept running and leaving landed on the title screen, not the Practice list
            finish();
        }
        if (returnTo != null && mc.level == null && (mc.screen instanceof TitleScreen || mc.screen instanceof dev.ranastudios.crystal.ui.ServersScreen
                || mc.screen instanceof net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen)) {
            // Leaving a singleplayer world lands on the title screen, leaving a Custom world's server on the server list
            mc.setScreen(new PracticeScreen(new TitleScreen(), returnTo));
            returnTo = null;
        }
        if (playing == null) {
            return;
        }
        for (PracticeSession.Event e; (e = PracticeSession.poll()) != null; ) {
            if (e instanceof PracticeSession.Event.Finished f) {
                int previousBest = playing.meta().bestScore;
                if (f.won() == null) {
                    playing.meta().recordRun(f.score());
                }
                // A fight (AI Combat) is a win or a loss: no score, no best (D-48)
                save();
                mc.setScreen(new ResultsScreen(f.drill(), f.score(), f.stats(), previousBest, List.copyOf(playing.meta().recentScores), f.won(), f.headline()));
            }
        }
        long now = System.nanoTime();
        if (mc.level != null && !mc.isPaused() && lastTick != 0) {
            long d = now - lastTick;
            if (d < MAX_TICK_NANOS) {
                playing.meta().playtimeMs += d / 1_000_000L;
            }
        }
        lastTick = now;
    }

    /** Left the world (or never got in): save the bookkeeping and end the session. */
    private static void finish() {
        joined = false;
        if (playing != null) {
            LOGGER.info("Crystal: left practice world {}", playing.id());
            save();
            returnTo = playing.id();
            playing = null;
        }
        PracticeSession.end();
    }

    /** The settings changed in the Drill menu: keep them for the next time the world opens. */
    public static void saveSettings(com.google.gson.JsonObject settings) {
        if (playing != null) {
            playing.meta().settings = settings.deepCopy();
            save();
        }
    }

    private static void save() {
        try {
            store().save(playing);
        } catch (RuntimeException e) {
            LOGGER.warn("Crystal: could not save {}", playing.id(), e);
        }
    }
}
