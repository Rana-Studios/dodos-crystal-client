package dev.ranastudios.crystal.dev;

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
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Dev-only (-Dcrystal.aiTest=true): AI Combat (M7 stage 4, bot of D-55). A player who never
 * fights back loses to the bot in both rulesets, with no death screen: sprint hits, crystals
 * in the air, obsidian only when none is there, anchors on a player standing still. A player
 * strafing left and right gets no crystals on the ground and no anchors. At speed 1 the bot
 * crystals about once a second; low, it eats a golden apple; weakened and hit, it swaps its
 * hotbar totem in a reaction time after the pop, then dies: a win. "Crystal ai check" lines.
 */
public final class AiAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Scenario(String name, String ruleset, int speed, int reaction, String plan) {}

    private static boolean enabled = Boolean.getBoolean("crystal.aiTest");
    private static int step;
    private static long stepStart;
    private static int scenario;
    private static final List<String> results = new ArrayList<>();
    private static final List<Scenario> SCENARIOS = List.of(
        new Scenario("Autopilot AI passive delve", WorldMeta.DELVE, 3, 300, "passive"),
        new Scenario("Autopilot AI passive vanilla", WorldMeta.VANILLA, 3, 300, "passive"),
        new Scenario("Autopilot AI mover vanilla", WorldMeta.VANILLA, 3, 300, "mover"),
        new Scenario("Autopilot AI slow then win", WorldMeta.VANILLA, 1, 400, "win"));

    // Server thread
    private static volatile Scenario bot;
    private static boolean registered;
    private static int ticks;
    private static volatile int[] slowStats;
    private static volatile int[] eatStats;
    private static volatile int refillsBefore;
    private static volatile boolean hotbarRefilled;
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
        m.settings.addProperty("reaction", s.reaction());
        return store.create(m, System.currentTimeMillis());
    }

    private static void startBot(Scenario s) {
        ticks = 0;
        slowStats = null;
        eatStats = null;
        retotem = -1;
        bot = s;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(AiAutopilot::botTick);
        }
    }

    /**
     * Every plan: a player who re-totems at once from the inventory, so the fight lasts.
     * "win": at 15 s note the bot's crystal rate and drop it to 5 hearts (it should eat), at
     * 20 s weaken it, then walk up and hit it until it dies.
     */
    private static void botTick(MinecraftServer server) {
        Scenario s = bot;
        if (s == null || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        var inv = p.getInventory();
        if (!p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            for (int i = 0; i < 36; i++) {
                if (inv.getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                    inv.setItem(net.minecraft.world.entity.player.Inventory.SLOT_OFFHAND, inv.getItem(i).split(1));
                    break;
                }
            }
        }
        if (!"win".equals(s.plan())) {
            return;
        }
        ticks++;
        Dummy d = DrillProbe.aiBot();
        if (d == null) {
            return;
        }
        if (ticks == 200) {
            // Its hotbar totems used up, and the player 8 blocks away: safe, so it should open its inventory
            for (int i = 0; i < 9; i++) {
                if (d.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                    d.getInventory().setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
            }
            refillsBefore = DrillProbe.aiBotStats()[15];
            p.teleportTo((net.minecraft.server.level.ServerLevel) p.level(), d.getX(), d.getY(), d.getZ() - 9.0, Set.of(), 0.0f, 0.0f, false);
        }
        if (ticks == 300) {
            slowStats = DrillProbe.aiBotStats();
            hotbarRefilled = false;
            for (int i = 0; i < 9; i++) {
                hotbarRefilled |= d.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING);
            }
            d.setHealth(10.0f);
        }
        if (ticks == 400) {
            eatStats = DrillProbe.aiBotStats();
            DrillProbe.aiWeaken();
        }
        if (ticks > 400) {
            int r = DrillProbe.aiBotStats()[13];
            if (r >= 0) {
                retotem = r;
            }
        }
        if (ticks > 400 && ticks % 13 == 0 && !d.isDeadOrDying()) {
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
                if ("mover".equals(SCENARIOS.get(scenario).plan())) {
                    // Strafe left and right, a second each way, like a player who keeps moving
                    boolean left = ((int) t) % 2 == 0;
                    mc.options.keyLeft.setDown(left);
                    mc.options.keyRight.setDown(!left);
                    // Blocked (the bot's obsidian): jump over it, as a player would, rather than stand still
                    mc.options.keyJump.setDown(mc.player != null && mc.player.horizontalCollision);
                }
                if (t > 4.0 && t < 4.1) {
                    Screenshot.grab(mc.gameDirectory, "crystal_ai_" + scenario + ".png", mc.getMainRenderTarget(), 1, msg -> {});
                }
                if (mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                    deathScreen = "shown";
                }
                if (t > 240) {
                    check(SCENARIOS.get(scenario).name() + ": a result within 240 s", false);
                    next(now);
                } else if (mc.screen instanceof ResultsScreen r && r.stampLandedMillis() > 900) {
                    judge(mc, r, SCENARIOS.get(scenario));
                    Screenshot.grab(mc.gameDirectory, "crystal_ai_results_" + scenario + ".png", mc.getMainRenderTarget(), 1, msg -> {});
                    next(now);
                }
            }
            case 4 -> {
                mc.options.keyLeft.setDown(false);
                mc.options.keyRight.setDown(false);
                mc.options.keyJump.setDown(false);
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

    private static boolean between(int v, int lo, int hi) {
        return v >= lo && v <= hi;
    }

    private static void judge(Minecraft mc, ResultsScreen r, Scenario s) {
        String n = s.name();
        LOGGER.info("Crystal ai: {} won={} {} {} {} {} {}", n, r.won(), r.stat("crystal.stat.pops_dealt"), r.stat("crystal.stat.pops_taken"),
            r.stat("crystal.stat.damage_dealt"), r.stat("crystal.stat.damage_taken"), r.stat("crystal.stat.fight_time"));
        check(n + ": no score and no best score, a win or a loss (" + r.won() + ", best " + r.previousBest() + ")",
            r.won() != null && r.previousBest() == -1);
        if (!"win".equals(s.plan())) {
            // See AiCombatDrill.Run.botStatsForTest for what each number is
            int[] b = mc.getSingleplayerServer().submit(DrillProbe::aiBotStats).join();
            LOGGER.info("Crystal ai: {} stats {}", n, Arrays.toString(b));
            double perCombo = b[3] == 0 ? 0.0 : (double) b[4] / b[3];
            check(n + ": a player who never fights back loses (" + r.won() + ")", Boolean.FALSE.equals(r.won()));
            check(n + ": KB hits: sprint hits that land (" + b[0] + " landed, " + b[1] + " sprinting, of " + b[2] + ")",
                b[2] >= 2 && b[0] >= b[2] - 1 && b[1] == b[0]);
            check(n + ": crystals in the air, at least 2 a hit-up at speed 3 ("
                + String.format(Locale.ROOT, "%.2f", perCombo) + ": " + b[4] + " in " + b[3] + ")", perCombo >= 2.0);
            check(n + ": its first action comes right after its own hit, no reaction wait (" + b[8] + " ticks)", between(b[8], 1, 5));
            check(n + ": no crystal on a player on the ground (" + b[6] + ")", b[6] == 0);
            check(n + ": obsidian only when there is none to use (" + b[10] + " placed, " + b[11] + " with some there)", b[10] >= 1 && b[11] == 0);
            check(n + ": never a crystal that hurts it more than the player (" + b[7] + ")", b[7] == 0);
            check(n + ": no crystal spam at speed 3: never two crystals closer than 0.2 s (" + b[9] + " ticks)", b[9] < 0 || b[9] >= 4);
            if ("mover".equals(s.plan())) {
                check(n + ": a moving player gets no anchor (" + b[12] + ")", b[12] == 0);
            } else {
                check(n + ": a player standing still gets anchored (" + b[12] + ")", b[12] >= 1);
            }
            check(n + ": after popping totems (" + r.stat("crystal.stat.pops_taken") + " pops taken, "
                + r.stat("crystal.stat.damage_taken") + " damage)", Integer.parseInt(r.stat("crystal.stat.pops_taken")) >= 1);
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
            int[] b = slowStats;
            int[] e = eatStats;
            LOGGER.info("Crystal ai: {} at 15 s {} at 20 s {}", n, Arrays.toString(b), Arrays.toString(e));
            check(n + ": at speed 1 it crystals, at least 0.75 s apart (" + (b == null ? "?" : b[9] + " ticks, " + b[5] + " crystals in 15 s") + ")",
                b != null && b[5] >= 1 && (b[9] < 0 || b[9] >= 15));
            check(n + ": hotbar totems gone and the player far: it opens its inventory and refills the hotbar ("
                + (b == null ? "?" : b[15] - refillsBefore) + " times, totem back " + hotbarRefilled + ")",
                b != null && b[15] - refillsBefore >= 1 && hotbarRefilled);
            check(n + ": at 5 hearts it eats a golden apple (" + (e == null || b == null ? "?" : e[14] - b[14]) + ")",
                e != null && b != null && e[14] - b[14] >= 1);
            check(n + ": killing the bot is a win (" + r.won() + ", " + r.stat("crystal.stat.pops_dealt") + " pops dealt)",
                Boolean.TRUE.equals(r.won()) && Integer.parseInt(r.stat("crystal.stat.pops_dealt")) >= 1);
            check(n + ": after a pop it swaps its hotbar totem in a reaction time later (" + retotem + " ticks, 0.4 s = 8)", between(retotem, 6, 10));
        }
    }
}
