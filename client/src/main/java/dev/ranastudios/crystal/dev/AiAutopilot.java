package dev.ranastudios.crystal.dev;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.drills.DrillProbe;
import dev.ranastudios.crystal.drills.Dummy;
import dev.ranastudios.crystal.drills.ai.Engine;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Dev-only (-Dcrystal.aiTest=true): AI Combat v1.5's engine (Stage B, D-56, D-57). A player who
 * never fights back loses in both rulesets, to crystals and anchors, with no death screen; the bot
 * never clicks faster or turns faster than its limits, has to turn before it clicks, never charges
 * and sets off an anchor in the same tick, never sets one off with a sword, never uses an elytra,
 * mace or spear, and breaks crystals the player places (a reaction time later at the soonest). A slow
 * bot eats a golden apple when low and, weakened and hit, swaps its hotbar totem in a reaction time
 * after the pop, then dies: a win. Climb (D-75): the player stands on a 7-high obsidian tower 10 blocks
 * away, out of reach from the ground; the bot climbs at least 3 blocks up beside it, close enough to reach the
 * top (towering, or a pearl as the last resort), within 30 s, and wins. CCC: four fast-forwarded fights, HT4 against LT5, all counted.
 * "Crystal ai check" lines in the log.
 */
public final class AiAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Scenario(String name, String ruleset, String preset, String plan, String tier, int clicks, int reaction, int turn) {}

    private static boolean enabled = Boolean.getBoolean("crystal.aiTest");
    private static int step;
    private static long stepStart;
    private static int scenario;
    private static final List<String> results = new ArrayList<>();
    private static final List<Scenario> SCENARIOS = List.of(
        // One AI Combat fight per opener: LT5 aggressive (Delve), LT3 defensive (Minecraft CPVP), Custom
        new Scenario("Autopilot AI passive delve", WorldMeta.DELVE, "ai_combat", "passive", "lt5", 0, 0, 0),
        new Scenario("Autopilot AI passive vanilla", WorldMeta.VANILLA, "ai_combat", "steal", "lt3", 0, 0, 0),
        new Scenario("Autopilot AI slow then win", WorldMeta.VANILLA, "ai_combat", "win", "custom", 4, 450, 25),
        new Scenario("Autopilot AI climb", WorldMeta.VANILLA, "ai_combat", "climb", "lt3", 0, 0, 0),
        new Scenario("Autopilot CCC", WorldMeta.VANILLA, "ccc", "ccc", "", 0, 0, 0));

    // Server thread
    private static volatile Scenario bot;
    private static boolean registered;
    private static int ticks;
    private static int placed;
    private static volatile int gapplesAt300 = -1;
    private static volatile int gapplesAt400 = -1;
    private static volatile int retotem = -1;
    private static volatile String deathScreen = "?";
    // Climb (D-75): the top of the player's tower, where it stands, and how long the bot took to get up
    private static int climbTop = Integer.MIN_VALUE;
    private static @org.jspecify.annotations.Nullable BlockPos climbAt;
    private static volatile int climbTicks = -1;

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
        m.preset = s.preset();
        if ("ccc".equals(s.preset())) {
            m.settings.addProperty("tier_a", "ht4");
            m.settings.addProperty("tier_b", "lt5");
            m.settings.addProperty("fights", 4);
            m.settings.addProperty("fast", true);
        } else {
            m.settings.addProperty("tier", s.tier());
            m.settings.addProperty("clicks", s.clicks());
            m.settings.addProperty("reaction", s.reaction());
            m.settings.addProperty("turn", s.turn());
        }
        return store.create(m, System.currentTimeMillis());
    }

    private static void startBot(Scenario s) {
        ticks = 0;
        placed = 0;
        gapplesAt300 = -1;
        gapplesAt400 = -1;
        retotem = -1;
        climbTop = Integer.MIN_VALUE;
        climbAt = null;
        climbTicks = -1;
        bot = s;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(AiAutopilot::botTick);
        }
    }

    /**
     * The test player: re-totems at once from the inventory so the fight lasts. "steal": every 3 s
     * puts a crystal on obsidian beside themselves, on the bot's side. "win": at 15 s drops the bot to
     * 5 hearts (it should eat), at 20 s weakens it, then walks up and hits it until it dies.
     */
    private static void botTick(MinecraftServer server) {
        Scenario s = bot;
        if (s == null || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING || "ccc".equals(s.plan())) {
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
        ticks++;
        if (ticks == 1) {
            // A realistic fight length: 10 totems, whatever the ruleset stacks them to
            int left = 10;
            for (int i = 0; i < 36; i++) {
                ItemStack st = inv.getItem(i);
                if (st.is(Items.TOTEM_OF_UNDYING)) {
                    int keep = Math.min(left, st.getCount());
                    st.setCount(keep);
                    left -= keep;
                    if (keep == 0) {
                        inv.setItem(i, ItemStack.EMPTY);
                    }
                }
            }
        }
        Dummy d = DrillProbe.aiBot();
        if (d == null) {
            return;
        }
        if ("steal".equals(s.plan()) && ticks % 60 == 30 && placed < 8) {
            // Obsidian beside the player toward the bot, a crystal on it: the bot should break it (it hurts the player more)
            ServerLevel level = (ServerLevel) p.level();
            Vec3 toBot = d.position().subtract(p.position());
            BlockPos spot = p.blockPosition().relative(Direction.getApproximateNearest(toBot.x, 0, toBot.z));
            if (level.getBlockState(spot).isAir() && level.getBlockState(spot.above()).isAir()) {
                level.setBlockAndUpdate(spot, Blocks.OBSIDIAN.defaultBlockState());
                inv.setItem(7, new ItemStack(Items.END_CRYSTAL, 8));
                DrillManager.select(p, 7);
                p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(spot).add(0, 0.5, 0), Direction.UP, spot, false));
                placed++;
            }
        }
        if ("climb".equals(s.plan())) {
            climb(p, d);
            return;
        }
        if (!"win".equals(s.plan())) {
            return;
        }
        Engine.Stats st = DrillProbe.aiStats();
        if (ticks == 300 && st != null) {
            gapplesAt300 = st.gapples;
            d.setHealth(10.0f);
            d.setAbsorptionAmount(0.0f);
            // An apple eaten just before leaves up to 5 s of Regeneration, and the bot rightly waits that out:
            // this window is for the low-health rule only
            d.removeEffect(net.minecraft.world.effect.MobEffects.REGENERATION);
        }
        if (ticks == 400 && st != null) {
            gapplesAt400 = st.gapples;
            DrillProbe.aiWeaken();
            st.retotemTicks.clear();
        }
        if (ticks > 400 && st != null && !st.retotemTicks.isEmpty() && retotem < 0) {
            retotem = st.retotemTicks.getFirst();
        }
        if (ticks > 400 && ticks % 13 == 0 && !d.isDeadOrDying()) {
            p.teleportTo((ServerLevel) p.level(), d.getX(), d.getY(), d.getZ() - 2.0, Set.of(), 0.0f, 0.0f, false);
            DrillManager.select(p, 0);
            p.attack(d);
            p.resetAttackStrengthTicker();
        }
    }

    /**
     * At 3 s: a 3 by 3 obsidian tower, 7 high, 10 blocks behind the player, and the player on top of it (out of
     * reach from the ground, so the bot has to climb). Knocked off, the player is put back up.
     */
    private static void climb(ServerPlayer p, Dummy d) {
        ServerLevel level = (ServerLevel) p.level();
        if (ticks == 60) {
            Vec3 away = p.position().subtract(d.position()).multiply(1, 0, 1).normalize();
            BlockPos base = BlockPos.containing(p.position().add(away.scale(10)));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int y = 0; y < 7; y++) {
                        level.setBlockAndUpdate(base.offset(dx, y, dz), Blocks.OBSIDIAN.defaultBlockState());
                    }
                }
            }
            climbAt = base.above(7);
            climbTop = climbAt.getY();
        }
        if (climbAt == null) {
            return;
        }
        if (ticks % 20 == 0 && p.getY() < climbTop - 0.5) {
            p.teleportTo(level, climbAt.getX() + 0.5, climbTop, climbAt.getZ() + 0.5, Set.of(), p.getYRot(), 0.0f, false);
        }
        if (climbTicks < 0 && d.getY() >= climbTop - 4.0 && Math.hypot(d.getX() - p.getX(), d.getZ() - p.getZ()) < 5.0) {
            climbTicks = ticks - 60;
            LOGGER.info("Crystal ai: climb reached in {} ticks", climbTicks);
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
                String only = System.getenv("CRYSTAL_AI_ONLY");
                if (only != null && !only.equals(SCENARIOS.get(scenario).plan())) {
                    scenario++; // a single scenario while debugging: CRYSTAL_AI_ONLY=<plan>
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
                if (t > 6.0 && t < 6.1) {
                    Screenshot.grab(mc.gameDirectory, "crystal_ai_" + scenario + ".png", mc.getMainRenderTarget(), 1, msg -> {});
                }
                if (mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                    deathScreen = "shown";
                }
                if (t > 300) {
                    check(SCENARIOS.get(scenario).name() + ": a result within 300 s", false);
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
        if ("ccc".equals(s.plan())) {
            int[] c = mc.getSingleplayerServer().submit(DrillProbe::ccc).join();
            LOGGER.info("Crystal ai: {} {}", n, c == null ? "?" : java.util.Arrays.toString(c));
            check(n + ": four fights, all counted (" + (c == null ? "?" : c[0] + " + " + c[1] + " + " + c[2] + " draws of " + c[3]) + ")",
                c != null && c[3] == 4 && c[0] + c[1] + c[2] == 4);
            check(n + ": HT4 beats LT5 at least 3 times in 4 (" + (c == null ? "?" : c[0]) + ")", c != null && c[0] >= 3);
            check(n + ": the spectator was never shown a death screen (" + deathScreen + ")", "?".equals(deathScreen));
            return;
        }
        check(n + ": no score and no best score, a win or a loss (" + r.won() + ", best " + r.previousBest() + ")",
            r.won() != null && r.previousBest() == -1);
        Engine.Stats st = mc.getSingleplayerServer().submit(DrillProbe::aiStats).join();
        Engine.Limits lim = mc.getSingleplayerServer().submit(DrillProbe::aiLimits).join();
        if (st == null || lim == null) {
            check(n + ": the engine's numbers", false);
            return;
        }
        LOGGER.info("Crystal ai: {} actions {} placed {} broken {} stolen {} dtaps {} obsidian {} anchors {}/{}/{} hits {} waited {} dropped {} swaps {} inventories {} gapples {} max clicks {} max turn {} items {} lowest y {}",
            n, st.actions, st.crystalsPlaced, st.crystalsBroken, st.stolen, st.dtaps, st.obsidian, st.anchorsPlaced, st.anchorsCharged, st.anchorsSetOff,
            st.hits, st.waitedForAim, st.plansDropped, st.swaps, st.inventories, st.gapples, st.maxClicksInASecond, st.maxTurn, st.itemsUsed, st.minY);
        check(n + ": never more clicks in a second than its limit (" + st.maxClicksInASecond + " of " + lim.clicks() + ")",
            st.maxClicksInASecond <= lim.clicks() && st.actions > 0);
        check(n + ": never turns faster than its limit (" + String.format(java.util.Locale.ROOT, "%.1f", st.maxTurn) + " of " + lim.turn() + " degrees a tick)",
            st.maxTurn <= lim.turn() + 0.01f);
        check(n + ": it has to turn before it clicks (" + st.waitedForAim + " ticks waiting for its aim)", st.waitedForAim > 0);
        check(n + ": anchors never charged and set off in the same tick, never set off with a sword (" + st.sameTickChargeSetOff + ", " + st.setOffWithSword + ")",
            st.sameTickChargeSetOff == 0 && st.setOffWithSword == 0);
        boolean banned = st.itemsUsed.stream().anyMatch(i -> i.contains("elytra") || i.contains("mace") || i.contains("spear") || i.contains("crossbow") || i.contains("firework"));
        check(n + ": no elytra, mace, spear or crossbow (" + st.itemsUsed + ")", !banned);
        if ("climb".equals(s.plan())) {
            LOGGER.info("Crystal ai: {} paths {} towers {} bridges {} path pearls {} pearls {}", n, st.paths, st.towers, st.bridges, st.pathPearls, st.pearls);
            check(n + ": the bot climbs 3 blocks up the player's 7-high tower, within reach of its top, within 30 s (" + climbTicks + " ticks; " + st.towers + " towered, "
                + st.bridges + " bridged, " + st.pathPearls + " path pearls)", climbTicks >= 0 && climbTicks <= 600);
            check(n + ": it planned a way there (" + st.paths + " paths)", st.paths > 0);
            check(n + ": a player who never fights back loses (" + r.won() + ")", Boolean.FALSE.equals(r.won()));
            return;
        }
        if ("win".equals(s.plan())) {
            check(n + ": at 5 hearts with no absorption it eats a golden apple (" + gapplesAt300 + " -> " + gapplesAt400 + ")",
                gapplesAt300 >= 0 && gapplesAt400 > gapplesAt300);
            check(n + ": killing the bot is a win (" + r.won() + ", " + r.stat("crystal.stat.pops_dealt") + " pops dealt)",
                Boolean.TRUE.equals(r.won()) && Integer.parseInt(r.stat("crystal.stat.pops_dealt")) >= 1);
            int react = Math.round(lim.reactionMs() / 50.0f);
            check(n + ": after an off-hand pop it swaps its hotbar totem in a reaction time later (" + retotem + " ticks, reaction " + react + ")",
                retotem >= react && retotem <= react + 1);
            return;
        }
        check(n + ": a player who never fights back loses (" + r.won() + ")", Boolean.FALSE.equals(r.won()));
        String opener = "lt5".equals(s.tier()) ? "opener aggressive" : "opener defensive";
        check(n + ": the " + s.tier().toUpperCase(java.util.Locale.ROOT) + " bot plays its tier's opener (" + opener + ": "
            + st.modes.keySet().stream().filter(k -> k.startsWith("opener")).toList() + ")",
            st.modes.keySet().stream().anyMatch(k -> k.startsWith(opener)));
        check(n + ": never idle for more than 2 s with the player in range (longest " + st.idleMax + " ticks)", st.idleMax <= 40);
        check(n + ": it crystals (" + st.crystalsPlaced + " placed, " + st.crystalsBroken + " broken)", st.crystalsBroken >= 3);
        check(n + ": it anchors (" + st.anchorsPlaced + " placed, " + st.anchorsSetOff + " set off)", st.anchorsSetOff >= 1);
        if ("steal".equals(s.plan())) {
            int react = Math.round(lim.reactionMs() / 50.0f);
            check(n + ": it breaks crystals the player places, a reaction time later at the soonest (" + st.stolen + ", soonest " + st.minStealTicks + " ticks, reaction " + react + ")",
                st.stolen >= 1 && st.minStealTicks >= react);
        }
        check(n + ": after popping totems (" + r.stat("crystal.stat.pops_taken") + " pops taken)", Integer.parseInt(r.stat("crystal.stat.pops_taken")) >= 1);
        check(n + ": no death screen (" + deathScreen + "), the player alive (" + mc.player.getHealth() + ")",
            "?".equals(deathScreen) && mc.player.getHealth() > 0.0f);
        check(n + ": the loss came from a real death: no totem left in either hand",
            !mc.player.getMainHandItem().is(Items.TOTEM_OF_UNDYING) && !mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING));
    }
}
