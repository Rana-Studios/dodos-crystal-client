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
    private static final BlockPos O = DrillManager.ORIGIN;
    /** Safe Anchor: the anchor two blocks from the player in turn to each side, the cover in between. */
    private static final int[][] SIDES = {{0, 2}, {2, 0}, {-2, 0}, {0, -2}};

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
        // Long enough to go down past 100 layers, where the arena and the player go back up
        SCENARIOS.add(new Scenario("Autopilot Anchor long", "anchor_drill", WorldMeta.VANILLA, timer(30), 1, 0, 0, false, false, "perfect"));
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
        DrillManager.select(p, slot(p, item));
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
            // An anchor on the floor behind the player, not on the ledge: removed by the end of the tick, and a miss
            use(p, Items.RESPAWN_ANCHOR, O.offset(3, 0, -2));
            strayResult = "pending";
            return;
        }
        if ("pending".equals(strayResult)) {
            strayResult = level.getBlockState(O.offset(3, 1, -2)).getBlock().toString();
        }
        int length = 3 + s.extraCharges() + (s.cover() ? 1 : 0);
        int index = botAction / length;
        // Where this anchor goes: along the ledge (Anchor Drill) or around the player (Safe Anchor)
        BlockPos under;
        BlockPos coverUnder;
        if ("anchor_drill".equals(s.preset())) {
            // Every anchor takes the arena down a layer; every 100 it goes back up 100
            under = O.offset(index % 9 - 4, 1 - index % 100, 2);
            coverUnder = under;
        } else {
            int[] side = SIDES[index % SIDES.length];
            under = O.offset(side[0], 0, side[1]);
            coverUnder = O.offset(side[0] / 2, 0, side[1] / 2);
        }
        BlockPos anchor = under.above();
        List<Runnable> cycle = new ArrayList<>();
        cycle.add(() -> use(p, Items.RESPAWN_ANCHOR, under));
        for (int i = 0; i <= s.extraCharges(); i++) {
            cycle.add(() -> use(p, Items.GLOWSTONE, anchor));
        }
        if (s.cover()) {
            cycle.add(() -> use(p, Items.GLOWSTONE, coverUnder));
        }
        cycle.add(() -> {
            // Set it off with the anchor item in hand (not glowstone)
            use(p, Items.RESPAWN_ANCHOR, anchor);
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
            case "perfect", "sloppy" -> checkLedge(mc, n, Integer.parseInt(anchors));
            default -> checkPlatform(mc, n);
        }
        switch (s.check()) {
            case "perfect" -> {
                check(n + ": Unreal (" + r.score() + ", " + r.stat("crystal.stat.anchors_per_s") + " anchors/s, " + anchors + " anchors)", r.score() >= 95);
                if (s.strayFirst()) {
                    check(n + ": an anchor off the ledge is removed (" + strayResult + ")", strayResult.contains("air"));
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
        check(n + ": the player isn't burning (" + mc.player.isOnFire() + ")", !mc.player.isOnFire());
        int serverSlot = mc.getSingleplayerServer().submit(() -> mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst().getInventory().getSelectedSlot()).join();
        check(n + ": the held slot on screen matches the server's (" + mc.player.getInventory().getSelectedSlot() + ", " + serverSlot + ")",
            mc.player.getInventory().getSelectedSlot() == serverSlot);
        Vec3 pos = mc.player.position();
        boolean ledge = "anchor_drill".equals(s.preset());
        double startZ = ledge ? 1.5 : 0.5;
        // Anchor Drill: the player goes down with the floor, a layer an anchor
        double startY = ledge ? 101.0 - Integer.parseInt(anchors) % 100 : 101.0;
        check(String.format("%s: the player wasn't pushed, only taken down with the floor (%.2f, %.2f, %.2f)", n, pos.x, pos.y, pos.z),
            Math.abs(pos.x - 0.5) < 0.05 && Math.abs(pos.z - startZ) < 0.05 && Math.abs(pos.y - startY) < 0.05);
    }

    /**
     * After the run: {@code anchors} layers down (past 100, back up 100), the arena keeps
     * its exact shape: stone floor, the ledge one above it, air above; stone to the bottom.
     */
    private static void checkLedge(Minecraft mc, String n, int anchors) {
        int sunk = anchors % 100;
        MinecraftServer server = mc.getSingleplayerServer();
        String r = server.submit(() -> {
            var level = server.overworld();
            var stone = net.minecraft.world.level.block.Blocks.STONE;
            int wrong = 0;
            StringBuilder which = new StringBuilder();
            for (int x = -4; x <= 4; x++) {
                for (int z = -3; z <= 6; z++) {
                    for (int y = -sunk - 6; y <= -sunk + 4; y++) {
                        boolean solid = y <= -sunk || (y == 1 - sunk && z == 2);
                        var state = level.getBlockState(O.offset(x, y, z));
                        // The anchor in play when the time ran out may still sit on the ledge
                        boolean lastAnchor = y == 2 - sunk && z == 2 && state.is(net.minecraft.world.level.block.Blocks.RESPAWN_ANCHOR);
                        if (!lastAnchor && (solid ? !state.is(stone) : !state.isAir())) {
                            wrong++;
                            which.append(String.format("[%d,%d,%d %s]", x, y + sunk, z, state.getBlock()));
                        }
                    }
                }
            }
            if (wrong > 0) {
                LOGGER.info("Crystal anchor: wrong blocks (y from the floor): {}", which);
            }
            boolean deep = level.getBlockState(O.offset(0, -160, 0)).is(stone);
            boolean edge = level.getBlockState(O.offset(5, -sunk, 0)).isAir();
            long items = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new net.minecraft.world.phys.AABB(O.offset(0, -sunk, 0)).inflate(12)).size();
            return wrong + " " + deep + " " + edge + " " + items;
        }).join();
        String[] v = r.split(" ");
        check(n + ": " + anchors + " anchors took the arena down " + sunk + " layers (after going back up "
            + (anchors / 100 * 100) + "), its shape exact (" + v[0] + " blocks wrong)", "0".equals(v[0]));
        check(n + ": the stone goes down to the bottom of the world (" + v[1] + "), with nothing beside it (" + v[2] + ")",
            "true".equals(v[1]) && "true".equals(v[2]));
        check(n + ": no dropped blocks lying around (" + v[3] + ")", "0".equals(v[3]));
    }

    /** The Safe Anchor platform: 16 by 16 obsidian, whole again after the blasts. */
    private static void checkPlatform(Minecraft mc, String n) {
        MinecraftServer server = mc.getSingleplayerServer();
        String r = server.submit(() -> {
            var level = server.overworld();
            int missing = 0;
            for (int x = -8; x <= 7; x++) {
                for (int z = -8; z <= 7; z++) {
                    if (!level.getBlockState(O.offset(x, 0, z)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)) {
                        missing++;
                    }
                }
            }
            boolean edge = level.getBlockState(O.offset(8, 0, 0)).isAir() && level.getBlockState(O.offset(-9, 0, 0)).isAir();
            return missing + " " + edge;
        }).join();
        String[] v = r.split(" ");
        check(n + ": a 16 by 16 obsidian platform, whole after the blasts (" + v[0] + " missing, edge " + v[1] + ")",
            "0".equals(v[0]) && "true".equals(v[1]));
    }
}
