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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * Dev-only (-Dcrystal.anchorTest=true): a bot plays Anchor Drill and Safe Anchor
 * (M7 stage 2) through the real game paths (right-click to place, charge, set
 * off) in both rulesets, with clicks counted like real ones. Perfect runs must
 * be Unreal, a sloppy run must show exactly its misses, extra charges aren't
 * misses, an anchor off the spot is removed, a covered Safe Anchor is safe and an
 * uncovered one isn't, and the player comes out untouched. "Crystal anchor check"
 * lines in the log.
 */
public final class AnchorAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final BlockPos SPOT = DrillManager.ORIGIN.offset(0, 0, 2);
    private static final BlockPos ANCHOR = SPOT.above();
    /** Where the cover goes: on the floor between the player (z 0) and the anchor (z 2). */
    private static final BlockPos COVER = DrillManager.ORIGIN.offset(0, 1, 1);

    /** One world played start to finish. */
    private record Scenario(String name, String preset, String ruleset, JsonObject settings,
                            int every, int extraClicks, int extraCharges, boolean cover, boolean strayFirst, String check) {}

    private static boolean enabled = Boolean.getBoolean("crystal.anchorTest");
    private static int step;
    private static long stepStart;
    private static int scenario;
    private static final List<String> results = new ArrayList<>();
    private static final List<Scenario> SCENARIOS = new ArrayList<>();

    // Bot, server thread
    private static volatile Scenario bot;
    private static int botTick;
    private static int botAction;
    private static boolean registered;
    private static volatile String strayResult = "?";

    private AnchorAutopilot() {}

    private static JsonObject timer(int seconds) {
        JsonObject o = new JsonObject();
        o.addProperty("mode", "time");
        o.addProperty("duration", seconds);
        return o;
    }

    private static JsonObject rounds(int n) {
        JsonObject o = new JsonObject();
        o.addProperty("mode", "rounds");
        o.addProperty("rounds", n);
        return o;
    }

    static {
        SCENARIOS.add(new Scenario("Autopilot Anchor vanilla", "anchor_drill", WorldMeta.VANILLA, timer(10), 1, 0, 0, false, true, "perfect"));
        SCENARIOS.add(new Scenario("Autopilot Anchor sloppy", "anchor_drill", WorldMeta.VANILLA, rounds(5), 3, 2, 1, false, false, "sloppy"));
        SCENARIOS.add(new Scenario("Autopilot Anchor delve", "anchor_drill", WorldMeta.DELVE, timer(10), 1, 0, 0, false, false, "perfect"));
        SCENARIOS.add(new Scenario("Autopilot Safe vanilla", "safe_anchor", WorldMeta.VANILLA, timer(10), 1, 0, 0, true, false, "safe"));
        SCENARIOS.add(new Scenario("Autopilot Safe uncovered", "safe_anchor", WorldMeta.VANILLA, rounds(5), 2, 0, 0, false, false, "unsafe"));
        SCENARIOS.add(new Scenario("Autopilot Safe delve", "safe_anchor", WorldMeta.DELVE, timer(10), 1, 0, 0, true, false, "safe"));
        SCENARIOS.add(new Scenario("Autopilot Safe delve uncovered", "safe_anchor", WorldMeta.DELVE, rounds(5), 2, 0, 0, false, false, "unsafe"));
    }

    private static void check(String what, boolean ok) {
        String line = "Crystal anchor check: " + (ok ? "PASS " : "FAIL ") + what;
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
        m.preset = s.preset();
        s.settings().entrySet().forEach(e -> m.settings.add(e.getKey(), e.getValue()));
        return store.create(m, System.currentTimeMillis());
    }

    private static void startBot(Scenario s) {
        botTick = 0;
        botAction = 0;
        bot = s;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(AnchorAutopilot::botTick);
        }
    }

    private static int slot(ServerPlayer p, Item item) {
        for (int i = 0; i < 9; i++) {
            if (p.getInventory().getItem(i).is(item)) {
                return i;
            }
        }
        return 0;
    }

    private static void use(ServerPlayer p, Item item, BlockPos on) {
        p.getInventory().setSelectedSlot(slot(p, item));
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(on).add(0, 0.5, 0), Direction.UP, on, false));
        DrillClicks.click();
    }

    /** One action every {@code every} ticks: anchor, charge (+extra), [cover], set off (+extra clicks). */
    private static void botTick(MinecraftServer server) {
        Scenario s = bot;
        if (s == null || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING) {
            return;
        }
        if (botTick++ % s.every() != 0) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        var level = p.level();
        if (s.strayFirst() && botAction == 0 && "?".equals(strayResult)) {
            // An anchor off the spot: removed by the end of the tick, and a miss
            BlockPos off = DrillManager.ORIGIN.offset(3, 0, 3);
            use(p, Items.RESPAWN_ANCHOR, off);
            strayResult = "pending";
            return;
        }
        if ("pending".equals(strayResult)) {
            strayResult = level.getBlockState(DrillManager.ORIGIN.offset(3, 1, 3)).getBlock().toString();
        }
        List<Runnable> cycle = new ArrayList<>();
        cycle.add(() -> use(p, Items.RESPAWN_ANCHOR, SPOT));
        for (int i = 0; i <= s.extraCharges(); i++) {
            cycle.add(() -> use(p, Items.GLOWSTONE, ANCHOR));
        }
        if (s.cover()) {
            cycle.add(() -> use(p, Items.GLOWSTONE, COVER.below()));
        }
        cycle.add(() -> {
            // Set it off with the anchor item in hand (not glowstone)
            use(p, Items.RESPAWN_ANCHOR, ANCHOR);
            for (int i = 0; i < s.extraClicks(); i++) {
                DrillClicks.click();
            }
        });
        cycle.get(botAction % cycle.size()).run();
        botAction++;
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
                    PracticeWorlds.play(world(SCENARIOS.get(scenario)), TitleScreen::new);
                    next(now);
                }
            }
            case 2 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    Scenario s = SCENARIOS.get(scenario);
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> startBot(s));
                    next(now);
                }
            }
            case 3 -> {
                if (t > 3.0 && t < 3.1) {
                    shot("anchor_" + scenario);
                }
                if (t > 90) {
                    check(SCENARIOS.get(scenario).name() + ": results within 90 s", false);
                    next(now);
                } else if (mc.screen instanceof ResultsScreen r && r.stampLandedMillis() > 900) {
                    judge(mc, r, SCENARIOS.get(scenario));
                    shot("anchor_results_" + scenario);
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
                LOGGER.info("Crystal anchor check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    private static void judge(Minecraft mc, ResultsScreen r, Scenario s) {
        String n = s.name();
        String anchors = r.stat("crystal.stat.anchors");
        switch (s.check()) {
            case "perfect" -> {
                check(n + ": Unreal (" + r.score() + ", " + r.stat("crystal.stat.anchors_per_s") + " anchors/s, " + anchors + " anchors)", r.score() >= 95);
                if (s.strayFirst()) {
                    check(n + ": an anchor off the spot is removed (" + strayResult + ")", strayResult.contains("air"));
                    check(n + ": and counts as a miss (" + r.stat("crystal.stat.misses") + ")", "1".equals(r.stat("crystal.stat.misses")));
                } else {
                    check(n + ": no misses (" + r.stat("crystal.stat.misses") + ")", "0".equals(r.stat("crystal.stat.misses")));
                }
            }
            case "sloppy" -> {
                check(n + ": 5 anchors in rounds mode (" + anchors + ")", "5".equals(anchors));
                check(n + ": 2 extra clicks an anchor = 10 misses; the extra charge isn't one (" + r.stat("crystal.stat.misses") + ")",
                    "10".equals(r.stat("crystal.stat.misses")));
                check(n + ": accuracy 20 of 30 = 67% (" + r.stat("crystal.stat.accuracy") + ")", "67%".equals(r.stat("crystal.stat.accuracy")));
            }
            case "safe" -> {
                check(n + ": every covered anchor is safe (" + r.stat("crystal.stat.safe") + ", worst " + r.stat("crystal.stat.worst_hit") + ")",
                    "100%".equals(r.stat("crystal.stat.safe")));
                check(n + ": Unreal (" + r.score() + ", " + r.stat("crystal.stat.anchors_per_s") + " anchors/s)", r.score() >= 95);
            }
            case "unsafe" -> {
                check(n + ": no uncovered anchor is safe (" + r.stat("crystal.stat.safe") + ", worst " + r.stat("crystal.stat.worst_hit") + ")",
                    "0%".equals(r.stat("crystal.stat.safe")));
                check(n + ": so it scores 0 (" + r.score() + ")", r.score() == 0);
            }
            default -> {}
        }
        check(n + ": the player took no damage (health " + mc.player.getHealth() + ")", mc.player.getHealth() >= 20.0f);
        Vec3 pos = mc.player.position();
        check(String.format("%s: the player wasn't pushed (%.2f, %.2f, %.2f)", n, pos.x, pos.y, pos.z),
            Math.abs(pos.x - 0.5) < 0.05 && Math.abs(pos.z - 0.5) < 0.05 && Math.abs(pos.y - 101.0) < 0.05);
    }
}
