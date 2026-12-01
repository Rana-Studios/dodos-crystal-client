package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillClicks;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.ui.PracticeScreen;
import dev.ranastudios.crystal.ui.ResultsScreen;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only (-Dcrystal.obiTest=true): a bot plays Obi Cycle through the real
 * game paths (right-click obsidian, right-click crystal, hit the crystal) while
 * clicks are counted as real clicks would be. A perfect run (one action every
 * tick, above the 10 a second that scores 100, D-75) must be Unreal; a sloppy one (an action every 3 ticks, 2 extra clicks
 * per cycle) must show exactly those misses. Both rulesets; the player must
 * come out untouched. "Crystal obi check" lines in the log.
 */
public final class ObiAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final BlockPos SPOT = DrillManager.ORIGIN.offset(0, 0, 2);

    private static boolean enabled = Boolean.getBoolean("crystal.obiTest");
    private static int step;
    private static long stepStart;
    private static final List<String> results = new ArrayList<>();

    // Bot state, server thread
    private static volatile int botEvery;
    private static volatile int botExtraClicks;
    private static int botTick;
    private static int botAction;
    private static boolean registered;

    private ObiAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal obi check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
    }

    private static WorldStore.Entry world(String name, String ruleset) {
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals(name)) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = name;
        m.ruleset = ruleset;
        m.preset = "obi_cycle";
        m.settings.addProperty("mode", "time");
        m.settings.addProperty("duration", 10);
        return store.create(m, System.currentTimeMillis());
    }

    /** Starts the bot: one drill action every {@code every} ticks, plus extra clicks that do nothing. */
    private static void bot(MinecraftServer server, int every, int extraClicks) {
        botEvery = every;
        botExtraClicks = extraClicks;
        botTick = 0;
        botAction = 0;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(ObiAutopilot::botTick);
        }
    }

    private static void botTick(MinecraftServer server) {
        if (botEvery <= 0 || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING) {
            return;
        }
        if (botTick++ % botEvery != 0) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        var level = p.level();
        switch (botAction % 3) {
            case 0 -> {
                p.getInventory().setSelectedSlot(hotbarSlot(p, Items.OBSIDIAN));
                p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(SPOT).add(0, 0.5, 0), Direction.UP, SPOT, false));
            }
            case 1 -> {
                p.getInventory().setSelectedSlot(hotbarSlot(p, Items.END_CRYSTAL));
                BlockPos obsidian = SPOT.above();
                p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(obsidian).add(0, 0.5, 0), Direction.UP, obsidian, false));
            }
            default -> {
                List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class, new AABB(SPOT.above(2)).inflate(0.5));
                if (!crystals.isEmpty()) {
                    p.attack(crystals.getFirst());
                }
                for (int i = 0; i < botExtraClicks; i++) {
                    DrillClicks.click();
                }
            }
        }
        DrillClicks.click();
        botAction++;
    }

    /** Where the selected kit (or the drill) put this item in the hotbar: kits move things around. */
    private static int hotbarSlot(ServerPlayer p, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return 0;
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        switch (step) {
            case 0 -> {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    next(now);
                    PracticeWorlds.play(world("Autopilot Obi vanilla", WorldMeta.VANILLA), TitleScreen::new);
                }
            }
            // ---- vanilla, perfect run
            case 1 -> {
                if (mc.player != null && mc.screen == null && PracticeSession.hud().phase() == PracticeSession.Phase.COUNTDOWN
                        && PracticeSession.hud().countdownTicks() < 50) {
                    shot("obi_countdown");
                    // Try to jump the gun: obsidian on the spot during the 3-2-1, through the real server path
                    MinecraftServer s = mc.getSingleplayerServer();
                    String placed = s.submit(() -> {
                        ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
                        p.getInventory().setSelectedSlot(hotbarSlot(p, Items.OBSIDIAN));
                        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(SPOT).add(0, 0.5, 0), Direction.UP, SPOT, false));
                        return p.level().getBlockState(SPOT.above()).getBlock().toString();
                    }).join();
                    check("no obsidian can be placed during the countdown (" + placed + ")", placed.contains("air"));
                    next(now);
                }
            }
            case 2 -> {
                if (PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    next(now);
                    MinecraftServer s = mc.getSingleplayerServer();
                    s.execute(() -> bot(s, 1, 0));
                }
            }
            case 3 -> { if (t > 4.0) { shot("obi_hud"); next(now); } }
            case 4 -> { if (resultsReady(mc, t)) { checkPerfect(mc, "vanilla"); shot("obi_results_perfect"); next(now); } }
            // ---- vanilla, sloppy run in rounds mode, started from the settings path
            case 5 -> {
                next(now);
                MinecraftServer s = mc.getSingleplayerServer();
                JsonObject settings = new JsonObject();
                settings.addProperty("mode", "rounds");
                settings.addProperty("rounds", 5);
                PracticeWorlds.saveSettings(settings);
                mc.setScreen(null);
                s.execute(() -> {
                    botEvery = 0;
                    DrillManager.get().restart(settings);
                });
            }
            case 6 -> {
                if (PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    next(now);
                    MinecraftServer s = mc.getSingleplayerServer();
                    s.execute(() -> bot(s, 3, 2));
                }
            }
            case 7 -> {
                if (resultsReady(mc, t)) {
                    ResultsScreen r = (ResultsScreen) mc.screen;
                    check("sloppy run: 5 cycles in rounds mode (" + r.stat("crystal.stat.cycles") + ")", "5".equals(r.stat("crystal.stat.cycles")));
                    check("sloppy run: 2 extra clicks a cycle = 10 misses (" + r.stat("crystal.stat.misses") + ")", "10".equals(r.stat("crystal.stat.misses")));
                    check("sloppy run: accuracy 15 of 25 = 60% (" + r.stat("crystal.stat.accuracy") + ")", "60%".equals(r.stat("crystal.stat.accuracy")));
                    check("sloppy run scores Okay (" + r.score() + ", expected about 47)", r.score() >= 42 && r.score() <= 49);
                    check("previous best kept, no NEW PB (" + r.previousBest() + ")", r.previousBest() >= 95);
                    shot("obi_results_sloppy");
                    next(now);
                }
            }
            case 8 -> {
                next(now);
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            }
            // ---- Delve, perfect run
            case 9 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    next(now);
                    PracticeWorlds.play(world("Autopilot Obi delve", WorldMeta.DELVE), TitleScreen::new);
                }
            }
            case 10 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    next(now);
                    MinecraftServer s = mc.getSingleplayerServer();
                    s.execute(() -> bot(s, 1, 0));
                }
            }
            case 11 -> { if (resultsReady(mc, t)) { checkPerfect(mc, "delve"); shot("obi_results_delve"); next(now); } }
            case 12 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal obi check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    /** The results card is up and its stamp has landed (count-up and punch take about 2 s). */
    private static boolean resultsReady(Minecraft mc, double t) {
        if (t > 60) {
            check("results screen within 60 s", false);
            return true;
        }
        return mc.screen instanceof ResultsScreen r && r.stampLandedMillis() > 900;
    }

    private static void checkPerfect(Minecraft mc, String ruleset) {
        if (!(mc.screen instanceof ResultsScreen r)) {
            return;
        }
        check(ruleset + " perfect run: Unreal (" + r.score() + ", " + r.stat("crystal.stat.aps") + " actions/s, "
            + r.stat("crystal.stat.cycles") + " cycles)", r.score() >= 95);
        check(ruleset + " perfect run: no misses (" + r.stat("crystal.stat.misses") + ")", "0".equals(r.stat("crystal.stat.misses")));
        check(ruleset + ": the player took no damage (health " + mc.player.getHealth() + ")", mc.player.getHealth() >= 20.0f);
        Vec3 pos = mc.player.position();
        check(String.format("%s: the player wasn't pushed (%.2f, %.2f, %.2f)", ruleset, pos.x, pos.y, pos.z),
            Math.abs(pos.x - 0.5) < 0.05 && Math.abs(pos.z - 0.5) < 0.05 && Math.abs(pos.y - 101.0) < 0.05);
    }
}
