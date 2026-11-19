package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.drills.DrillProbe;
import dev.ranastudios.crystal.drills.Dummy;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Dev-only (-Dcrystal.aiTest=true): AI Combat v1 (M7 stage 4). A player who
 * never fights back must lose to the bot in both rulesets, with no death
 * screen; at speed 1 the bot crystals about once a second; weakened and hit,
 * the bot re-totems 0.25 s after its pop and then dies: a win. "Crystal ai
 * check" lines in the log.
 */
public final class AiAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Scenario(String name, String ruleset, int speed, String plan) {}

    private static boolean enabled = Boolean.getBoolean("crystal.aiTest");
    private static int step;
    private static long stepStart;
    private static int scenario;
    private static final List<String> results = new ArrayList<>();
    private static final List<Scenario> SCENARIOS = List.of(
        new Scenario("Autopilot AI passive vanilla", WorldMeta.VANILLA, 6, "passive"),
        new Scenario("Autopilot AI passive delve", WorldMeta.DELVE, 6, "passive"),
        new Scenario("Autopilot AI slow then win", WorldMeta.VANILLA, 1, "win"));

    // Server thread
    private static volatile Scenario bot;
    private static boolean registered;
    private static int ticks;
    private static volatile String rate = "?";
    private static volatile int retotem = -1;
    private static volatile String deathScreen = "?";

    private AiAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal ai check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static WorldStore.Entry world(Scenario s) {
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals(s.name())) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = s.name();
        m.ruleset = s.ruleset();
        m.preset = "ai_combat";
        m.settings.addProperty("crystal_speed", s.speed());
        return store.create(m, System.currentTimeMillis());
    }

    private static void startBot(Scenario s) {
        ticks = 0;
        rate = "?";
        retotem = -1;
        bot = s;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(AiAutopilot::botTick);
        }
    }

    /** "win": at 10 s, note the bot's crystal rate, weaken it, then walk up and hit it until it dies. */
    private static void botTick(MinecraftServer server) {
        Scenario s = bot;
        if (s == null || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING || !"win".equals(s.plan())) {
            return;
        }
        ticks++;
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        Dummy d = DrillProbe.aiBot();
        if (d == null) {
            return;
        }
        if (ticks == 200) {
            int[] c = DrillProbe.aiCrystals();
            rate = String.format(java.util.Locale.ROOT, "%.2f", c[0] / (c[1] / 20.0));
            DrillProbe.aiWeaken();
        }
        if (d.lastRetotemTicks() >= 0) {
            retotem = d.lastRetotemTicks();
        }
        if (ticks > 200 && ticks % 13 == 0 && !d.isDeadOrDying()) {
            p.teleportTo((net.minecraft.server.level.ServerLevel) p.level(), d.getX(), d.getY(), d.getZ() - 2.0, Set.of(), 0.0f, 0.0f, false);
            DrillManager.select(p, 0);
            p.attack(d);
            p.resetAttackStrengthTicker();
        }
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
                }
            }
            case 1 -> {
                if (scenario >= SCENARIOS.size()) {
                    step = 99;
                    return;
                }
                if (mc.level == null && (mc.screen instanceof TitleScreen || mc.screen instanceof PracticeScreen)) {
                    bot = null;
                    deathScreen = "?";
                    PracticeWorlds.play(world(SCENARIOS.get(scenario)), TitleScreen::new);
                    next(now);
                }
            }
            case 2 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    Scenario s = SCENARIOS.get(scenario);
                    mc.getSingleplayerServer().execute(() -> startBot(s));
                    next(now);
                }
            }
            case 3 -> {
                if (t > 4.0 && t < 4.1) {
                    Screenshot.grab(mc.gameDirectory, "crystal_ai_" + scenario + ".png", mc.getMainRenderTarget(), 1, msg -> {});
                }
                if (mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                    deathScreen = "shown";
                }
                if (t > 150) {
                    check(SCENARIOS.get(scenario).name() + ": a result within 150 s", false);
                    next(now);
                } else if (mc.screen instanceof ResultsScreen r && r.stampLandedMillis() > 900) {
                    judge(mc, r, SCENARIOS.get(scenario));
                    Screenshot.grab(mc.gameDirectory, "crystal_ai_results_" + scenario + ".png", mc.getMainRenderTarget(), 1, msg -> {});
                    next(now);
                }
            }
            case 4 -> {
                bot = null;
                scenario++;
                step = 1;
                stepStart = now;
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            }
            case 99 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal ai check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    private static void judge(Minecraft mc, ResultsScreen r, Scenario s) {
        String n = s.name();
        LOGGER.info("Crystal ai: {} won={} {} {} {} {} {}", n, r.won(), r.stat("crystal.stat.pops_dealt"), r.stat("crystal.stat.pops_taken"),
            r.stat("crystal.stat.damage_dealt"), r.stat("crystal.stat.damage_taken"), r.stat("crystal.stat.fight_time"));
        check(n + ": no score and no best score, a win or a loss (" + r.won() + ", best " + r.previousBest() + ")",
            r.won() != null && r.previousBest() == -1);
        if ("passive".equals(s.plan())) {
            int[] c = mc.getSingleplayerServer().submit(DrillProbe::aiCrystals).join();
            double perSecond = c[0] / (c[1] / 20.0);
            check(n + ": a player who never fights back loses (" + r.won() + ")", Boolean.FALSE.equals(r.won()));
            check(n + ": after popping totems (" + r.stat("crystal.stat.pops_taken") + " pops taken, "
                + r.stat("crystal.stat.damage_taken") + " damage)", Integer.parseInt(r.stat("crystal.stat.pops_taken")) >= 1);
            check(String.format("%s: the bot crystals near its set 6 a second (%.2f, walking up included)", n, perSecond), perSecond >= 3.0);
            check(n + ": no death screen (" + deathScreen + "), the player alive (" + mc.player.getHealth() + ")",
                "?".equals(deathScreen) && mc.player.getHealth() > 0.0f);
            int totems = 0;
            for (int i = 0; i <= 40; i++) {
                if (mc.player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                    totems += mc.player.getInventory().getItem(i).getCount();
                }
            }
            check(n + ": the loss came from a real death: no totem left in either hand (" + totems + " anywhere)",
                !mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING) && !mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING));
        } else {
            check(n + ": at speed 1 the bot crystals about once a second (" + rate + " in the first 10 s, walking up included)",
                !"?".equals(rate) && Double.parseDouble(rate) >= 0.5 && Double.parseDouble(rate) <= 1.2);
            check(n + ": killing the bot is a win (" + r.won() + ", " + r.stat("crystal.stat.pops_dealt") + " pops dealt)",
                Boolean.TRUE.equals(r.won()) && Integer.parseInt(r.stat("crystal.stat.pops_dealt")) >= 1);
            check(n + ": the bot re-totems 0.25 s after a pop (" + retotem + " ticks)", retotem == 5);
        }
    }
}
