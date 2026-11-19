package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillClicks;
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
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Dev-only (-Dcrystal.stage3Test=true): a bot plays Refill, D-Tap and
 * Hit-Crystal (M7 stage 3) through the real game paths: blows that pop real
 * totems, inventory swaps like the F and number keys, sword hits, obsidian and
 * crystals placed and broken. "Crystal stage3 check" lines in the log.
 */
public final class Stage3Autopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final BlockPos O = DrillManager.ORIGIN;

    /** One world played start to finish; {@code bot} says how the bot plays it. */
    private record Scenario(String name, String preset, String ruleset, JsonObject settings, String bot) {}

    private static boolean enabled = Boolean.getBoolean("crystal.stage3Test");
    private static int step;
    private static long stepStart;
    private static int scenario;
    private static final List<String> results = new ArrayList<>();
    private static final List<Scenario> SCENARIOS = new ArrayList<>();

    // Bot, server thread
    private static volatile Scenario bot;
    private static boolean registered;
    private static int phase;
    private static int wait;
    private static int tries;
    private static int crystalsThisTry;
    private static int lastPhase;
    private static int samePhase;
    private static BlockPos base = BlockPos.ZERO;
    private static volatile int botCrystalsInAir;
    private static volatile int botCrystals;
    private static volatile int refillRound;
    /** "refill_wrong": the one wrong slot has been made. */
    private static boolean wrongDone;
    private static volatile int pops;
    private static volatile String deathScreen = "?";
    /** After the "no swap" run: the totem slot held, then Restart; the screen and the server must still agree. */
    private static boolean restartCheck;

    private Stage3Autopilot() {}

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
        SCENARIOS.add(new Scenario("Autopilot Refill vanilla", "refill", WorldMeta.VANILLA, new JsonObject(), "refill"));
        SCENARIOS.add(new Scenario("Autopilot Refill wrong slot", "refill", WorldMeta.VANILLA, new JsonObject(), "refill_wrong"));
        SCENARIOS.add(new Scenario("Autopilot Refill no swap", "refill", WorldMeta.VANILLA, new JsonObject(), "refill_die"));
        // Refill is Minecraft CPVP only (D-52): a Delve world set to it by hand starts no drill
        SCENARIOS.add(new Scenario("Autopilot Refill delve", "refill", WorldMeta.DELVE, new JsonObject(), "refused"));
        SCENARIOS.add(new Scenario("Autopilot D-Tap vanilla", "d_tap", WorldMeta.VANILLA, timer(15), "dtap"));
        SCENARIOS.add(new Scenario("Autopilot D-Tap misses", "d_tap", WorldMeta.VANILLA, rounds(5), "dtap_half"));
        SCENARIOS.add(new Scenario("Autopilot D-Tap delve", "d_tap", WorldMeta.DELVE, timer(15), "dtap"));
        SCENARIOS.add(new Scenario("Autopilot Hit-Crystal vanilla", "hit_crystal", WorldMeta.VANILLA, timer(15), "hit"));
        SCENARIOS.add(new Scenario("Autopilot Hit-Crystal delve", "hit_crystal", WorldMeta.DELVE, timer(15), "hit"));
        SCENARIOS.add(new Scenario("Autopilot Hit-Crystal ground", "hit_crystal", WorldMeta.VANILLA, timer(10), "ground"));
    }

    private static void check(String what, boolean ok) {
        String line = "Crystal stage3 check: " + (ok ? "PASS " : "FAIL ") + what;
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
        phase = 0;
        wait = 0;
        tries = 0;
        crystalsThisTry = 0;
        botCrystalsInAir = 0;
        botCrystals = 0;
        refillRound = 0;
        wrongDone = false;
        pops = 0;
        bot = s;
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(Stage3Autopilot::botTick);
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

    private static void botTick(MinecraftServer server) {
        Scenario s = bot;
        if (s == null || PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
        if (s.preset().equals("refill")) {
            refillBot(p, s.bot());
        } else {
            airBot(p, (ServerLevel) p.level(), s.bot());
        }
    }

    /** Inventory menu index of inventory slot {@code s}: hotbar 36-44, the rest as is. */
    private static int menuSlot(int s) {
        return s < 9 ? 36 + s : s;
    }

    /** A totem in the inventory (not the hotbar), or -1. */
    private static int spareTotem(Inventory inv) {
        for (int s = 9; s < 36; s++) {
            if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                return s;
            }
        }
        return -1;
    }

    /**
     * Refill: at the first pop, the hotbar totem goes in hand (number key 9) so the
     * second blow pops it; then F onto a spare (off-hand), then 9 onto another
     * (hotbar). "refill_wrong" first presses 4 on a spare (a wrong slot);
     * "refill_die" never takes the hotbar totem.
     */
    private static void refillBot(ServerPlayer p, String how) {
        String phase = DrillProbe.refillPhase();
        Inventory inv = p.getInventory();
        if ("SECOND".equals(phase)) {
            if (!"refill_die".equals(how) && inv.getSelectedSlot() != 8) {
                DrillManager.select(p, 8);
                pops++;
            }
        } else if ("REFILL".equals(phase)) {
            int spare = spareTotem(inv);
            if (spare < 0) {
                return;
            }
            if ("refill_wrong".equals(how) && !wrongDone && !inv.getItem(3).is(Items.TOTEM_OF_UNDYING)) {
                wrongDone = true;
                // Number key 4 on a spare: a totem in hotbar slot 3, where the kit keeps crystals
                p.inventoryMenu.clicked(menuSlot(spare), 3, ClickType.SWAP, p);
            } else if (!inv.getItem(Inventory.SLOT_OFFHAND).is(Items.TOTEM_OF_UNDYING)) {
                // F on a spare
                p.inventoryMenu.clicked(menuSlot(spare), 40, ClickType.SWAP, p);
            } else if (!inv.getItem(8).is(Items.TOTEM_OF_UNDYING)) {
                p.inventoryMenu.clicked(menuSlot(spare), 8, ClickType.SWAP, p);
            }
        } else if ("WAIT".equals(phase) && inv.getSelectedSlot() != 0) {
            DrillManager.select(p, 0);
            refillRound++;
        }
    }

    /**
     * D-Tap / Hit-Crystal: walk up behind the dummy, hit it up, obsidian in front of it,
     * then crystals (two for "dtap", one every other try for "dtap_half", as many as fit
     * in the air for "hit"); wait until it has landed and hit protection is over.
     * "ground" never hits it: crystals next to it on the ground.
     */
    private static void airBot(ServerPlayer p, ServerLevel level, String how) {
        Dummy d = DrillProbe.airDummy();
        if (d == null) {
            return;
        }
        if (wait > 0) {
            wait--;
            return;
        }
        boolean ground = "ground".equals(how);
        samePhase = phase == lastPhase && phase != 0 ? samePhase + 1 : 0;
        lastPhase = phase;
        if (samePhase > 20) {
            // Stuck (obsidian or a crystal that wouldn't go where it should): start a new try
            LOGGER.info("Crystal stage3: bot stuck in phase {} at {}, dummy {} onGround {} state {}", phase, base,
                d.blockPosition(), d.onGround(), DrillProbe.airState());
            phase = 0;
            samePhase = 0;
            return;
        }
        switch (phase) {
            case 0 -> {
                if (!d.onGround() || !"IDLE".equals(DrillProbe.airState()) && !ground) {
                    return;
                }
                // Three blocks behind it, facing it
                p.teleportTo(level, d.getX(), d.getY(), d.getZ() - 3.0, Set.of(), 0.0f, 20.0f, false);
                base = BlockPos.containing(d.getX(), d.getY(), d.getZ() - 1.6);
                crystalsThisTry = 0;
                phase = ground ? 2 : 1;
            }
            case 1 -> {
                DrillManager.select(p, slot(p, Items.NETHERITE_SWORD));
                p.attack(d);
                p.resetAttackStrengthTicker();
                DrillClicks.click();
                tries++;
                phase = 2;
            }
            case 2 -> {
                // Obsidian on the ground in front of it; in a crater, straight onto the spot
                if (level.getBlockState(base).is(Blocks.OBSIDIAN)) {
                    phase = 3;
                } else if (level.getBlockState(base.below()).isSolid()) {
                    use(p, Items.OBSIDIAN, base.below());
                } else {
                    level.setBlock(base, Blocks.OBSIDIAN.defaultBlockState(), 3);
                }
                if (level.getBlockState(base).is(Blocks.OBSIDIAN)) {
                    phase = 3;
                }
            }
            case 3 -> {
                int want = switch (how) {
                    case "dtap" -> 2;
                    case "dtap_half" -> tries % 2 == 0 ? 2 : 1;
                    default -> 99;
                };
                boolean up = !d.onGround();
                if (crystalsThisTry >= want || (!ground && crystalsThisTry > 0 && !up) || (ground && crystalsThisTry >= 2)) {
                    phase = 0;
                    // Landed: let vanilla's hit protection run out before the next hit
                    wait = 12;
                    return;
                }
                List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class, new AABB(base.above()).inflate(0.5));
                double hx = d.getX() - (base.getX() + 0.5), hz = d.getZ() - (base.getZ() + 0.5);
                if ("hit".equals(how) && crystals.isEmpty() && hx * hx + hz * hz > 9.0) {
                    // The blasts pushed it away: follow it, a fresh obsidian in front of it (a T-Tap)
                    p.teleportTo(level, d.getX(), base.getY(), d.getZ() - 3.0, Set.of(), 0.0f, 20.0f, false);
                    base = BlockPos.containing(d.getX(), base.getY(), d.getZ() - 1.6);
                    phase = 2;
                    return;
                }
                if (crystals.isEmpty()) {
                    use(p, Items.END_CRYSTAL, base);
                } else {
                    if (up) {
                        botCrystalsInAir++;
                    }
                    botCrystals++;
                    p.attack(crystals.getFirst());
                    p.resetAttackStrengthTicker();
                    DrillClicks.click();
                    crystalsThisTry++;
                }
            }
            default -> {}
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
                    createScreen(mc);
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
                Scenario sc = SCENARIOS.get(scenario);
                if ("refused".equals(sc.bot())) {
                    if (mc.player != null && t > 5.0) {
                        var refill = dev.ranastudios.crystal.drills.Drills.get("refill").orElseThrow();
                        check(sc.name() + ": Refill allows Minecraft CPVP, not Delve (" + refill.allows(WorldMeta.VANILLA) + ", "
                            + refill.allows(WorldMeta.DELVE) + ")", refill.allows(WorldMeta.VANILLA) && !refill.allows(WorldMeta.DELVE));
                        boolean none = mc.getSingleplayerServer().submit(() -> DrillManager.get() == null).join();
                        check(sc.name() + ": a Delve world set to Refill by hand starts no drill (" + none + ", "
                            + PracticeSession.hud().phase() + ")", none && PracticeSession.hud().phase() != PracticeSession.Phase.RUNNING);
                        step = 4;
                        stepStart = now;
                    }
                    return;
                }
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    Scenario s = SCENARIOS.get(scenario);
                    MinecraftServer server = mc.getSingleplayerServer();
                    server.execute(() -> startBot(s));
                    next(now);
                }
            }
            case 3 -> {
                if (t > 4.0 && t < 4.1) {
                    shot("stage3_" + scenario);
                }
                if (mc.screen instanceof net.minecraft.client.gui.screens.DeathScreen) {
                    deathScreen = "shown";
                }
                if (t > 120) {
                    check(SCENARIOS.get(scenario).name() + ": results within 120 s", false);
                    next(now);
                } else if (mc.screen instanceof ResultsScreen r && r.stampLandedMillis() > 900) {
                    judge(mc, r, SCENARIOS.get(scenario));
                    shot("stage3_results_" + scenario);
                    next(now);
                }
            }
            case 4 -> {
                if (restartCheck) {
                    if (t < 2.0) {
                        return;
                    }
                    restartCheck = false;
                    int serverSlot = mc.getSingleplayerServer().submit(() ->
                        mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst().getInventory().getSelectedSlot()).join();
                    int screenSlot = mc.player.getInventory().getSelectedSlot();
                    check("Refill restart: the held totem slot stays held, on screen and on the server (" + screenSlot + ", " + serverSlot + ")",
                        screenSlot == 8 && serverSlot == 8);
                }
                bot = null;
                scenario++;
                step = 1;
                stepStart = now;
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            }
            case 99 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal stage3 check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    /** The Create screen: the Refill tile is greyed under Delve and pickable under Minecraft CPVP. */
    private static void createScreen(Minecraft mc) {
        String[] state = new String[2];
        String[] rulesets = {WorldMeta.VANILLA, WorldMeta.DELVE};
        for (int i = 0; i < 2; i++) {
            mc.setScreen(dev.ranastudios.crystal.ui.WorldEditScreen.create(new TitleScreen(), rulesets[i]));
            state[i] = mc.screen.children().stream()
                .filter(w -> w instanceof net.minecraft.client.gui.components.AbstractWidget a && "Refill".equals(a.getMessage().getString()))
                .map(w -> Boolean.toString(((net.minecraft.client.gui.components.AbstractWidget) w).active))
                .findFirst().orElse("missing");
        }
        mc.setScreen(new TitleScreen());
        check("Create screen: Refill can be picked under Minecraft CPVP (" + state[0] + ") and is greyed under Delve (" + state[1] + ")",
            "true".equals(state[0]) && "false".equals(state[1]));
    }

    private static void judge(Minecraft mc, ResultsScreen r, Scenario s) {
        String n = s.name();
        MinecraftServer server = mc.getSingleplayerServer();
        LOGGER.info("Crystal stage3: {} score {} refill {} air {}", n, r.score(),
            server.submit(DrillProbe::refillState).join(), server.submit(DrillProbe::airState).join());
        switch (s.bot()) {
            case "refill" -> {
                // Tier Test: 14 totems; two a double pop, one a third pop, until nothing is left to refill with
                int doubles = Integer.parseInt(r.stat("crystal.stat.double_pops"));
                int triples = Integer.parseInt(r.stat("crystal.stat.triple_pops"));
                int left = 0;
                for (int i = 0; i <= Inventory.SLOT_OFFHAND; i++) {
                    if (mc.player.getInventory().getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                        left += mc.player.getInventory().getItem(i).getCount();
                    }
                }
                check(n + ": every pop took a totem: 2 x " + doubles + " double + " + triples + " third pops = 14 - " + left + " left",
                    2 * doubles + triples == 14 - left);
                // The last pops can leave too few totems for a full refill: that one ends the run without a time
                int refills = Integer.parseInt(r.stat("crystal.stat.refills"));
                check(n + ": a refill after every double and third pop but perhaps the last, then out of totems (" + refills + " refills, "
                    + (doubles + triples) + " pops, " + r.stat("crystal.stat.ended") + ")",
                    (refills == doubles + triples || refills == doubles + triples - 1 && left < 2)
                    && "out of totems".equals(r.stat("crystal.stat.ended")));
                check(n + ": two swaps in two ticks, one after a third pop: 0.10 s average or less (" + r.stat("crystal.stat.refill_avg") + ")",
                    Double.parseDouble(r.stat("crystal.stat.refill_avg").replace(" s", "")) <= 0.10);
                check(n + ": no wrong slots (" + r.stat("crystal.stat.wrong_slots") + ")", "0".equals(r.stat("crystal.stat.wrong_slots")));
                check(n + ": Unreal (" + r.score() + ")", r.score() >= 95);
                check(n + ": the bot saw every double pop (" + pops + " first pops, " + doubles + " double pops)", pops == doubles && doubles >= 4);
            }
            case "refill_wrong" -> {
                check(n + ": the totem put in the crystal slot is one wrong slot (" + r.stat("crystal.stat.wrong_slots") + ")",
                    "1".equals(r.stat("crystal.stat.wrong_slots")));
                int refills = Integer.parseInt(r.stat("crystal.stat.refills"));
                int expect = (int) Math.round(100.0 * refills / (refills + 1));
                check(n + ": the score drops by the wrong slot's share (" + r.score() + ", " + refills + " refills, at most " + expect + ")",
                    refills > 0 && r.score() <= expect && r.score() >= expect - 5);
            }
            case "refill_die" -> {
                check(n + ": no totem in hand at the second blow ends the run (" + r.stat("crystal.stat.ended") + ", "
                    + r.stat("crystal.stat.refills") + " refills)", "died".equals(r.stat("crystal.stat.ended")) && "0".equals(r.stat("crystal.stat.refills")));
                check(n + ": with no death screen (" + deathScreen + ") and the player alive (" + mc.player.getHealth() + ")",
                    "?".equals(deathScreen) && mc.player.getHealth() > 0.0f);
                check(n + ": scores 0 (" + r.score() + ")", r.score() == 0);
                // The bug Edo hit: after a restart the server held slot 1 while the screen showed the totem
                bot = null;
                server.submit(() -> {
                    DrillManager.select(server.getPlayerList().getPlayers().getFirst(), 8);
                    DrillManager.get().restart(null);
                }).join();
                restartCheck = true;
            }
            case "dtap" -> {
                String taps = r.stat("crystal.stat.d_taps");
                check(n + ": every try is a D-Tap (" + taps + " D-Taps, " + tries + " tries, " + r.stat("crystal.stat.misses") + " misses)",
                    Integer.parseInt(taps) >= tries - 1 && Integer.parseInt(taps) >= 5 && "0".equals(r.stat("crystal.stat.misses")));
                check(n + ": Unreal (" + r.score() + ", " + r.stat("crystal.stat.d_taps_per_s") + " D-Taps/s)", r.score() >= 95);
                check(n + ": the dummy wears double blast (" + boots(mc) + ")", boots(mc).contains("blast_protection"));
                checkAir(mc, n);
            }
            case "dtap_half" -> {
                check(n + ": 5 D-Taps in rounds mode (" + r.stat("crystal.stat.d_taps") + ")", "5".equals(r.stat("crystal.stat.d_taps")));
                check(n + ": the one-crystal tries are misses (" + r.stat("crystal.stat.misses") + ", " + tries + " tries)",
                    "4".equals(r.stat("crystal.stat.misses")) || "5".equals(r.stat("crystal.stat.misses")));
                check(n + ": accuracy about half (" + r.stat("crystal.stat.accuracy") + ")",
                    "50%".equals(r.stat("crystal.stat.accuracy")) || "56%".equals(r.stat("crystal.stat.accuracy")));
            }
            case "hit" -> {
                int air = Integer.parseInt(r.stat("crystal.stat.air_crystals"));
                check(n + ": crystals in the air counted (" + air + " counted, the bot broke " + botCrystalsInAir + " while it was up, "
                    + botCrystals + " in all)", air > 0 && Math.abs(air - botCrystalsInAir) <= Math.max(2, botCrystalsInAir / 10));
                check(n + ": combos (" + r.stat("crystal.stat.combos") + ", best " + r.stat("crystal.stat.best_combo") + ")",
                    Integer.parseInt(r.stat("crystal.stat.combos")) > 0);
                check(n + ": it popped (" + r.stat("crystal.stat.pps") + " pops/s, " + r.stat("crystal.stat.dps") + " damage/s)",
                    !"0.00".equals(r.stat("crystal.stat.pps")));
                check(n + ": Unreal (" + r.score() + ", " + r.stat("crystal.stat.air_crystals_per_s") + "/s)", r.score() >= 95);
                check(n + ": the dummy wears single blast (" + boots(mc) + ")", !boots(mc).contains("blast_protection") && boots(mc).contains("protection"));
                checkAir(mc, n);
            }
            case "ground" -> {
                check(n + ": crystals on a dummy that was never hit up don't count (" + r.stat("crystal.stat.air_crystals") + ", the bot broke "
                    + botCrystals + ")", "0".equals(r.stat("crystal.stat.air_crystals")) && botCrystals > 2);
                check(n + ": scores 0 (" + r.score() + ")", r.score() == 0);
            }
            default -> {}
        }
        check(n + ": the player took no damage from their own crystals (health " + mc.player.getHealth() + ")",
            s.preset().equals("refill") || mc.player.getHealth() >= 20.0f);
    }

    /** The dummy's boots' enchantments. */
    private static String boots(Minecraft mc) {
        MinecraftServer server = mc.getSingleplayerServer();
        return server.submit(() -> {
            Dummy d = DrillProbe.airDummy();
            return d == null ? "none" : d.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET)
                .getEnchantments().keySet().stream().map(h -> h.getRegisteredName()).toList().toString();
        }).join();
    }

    /**
     * D-Tap / Hit-Crystal after the run: the dummy stayed where it was knocked; ground
     * more than 16 blocks behind the player is plain mycelium again with nothing dropped;
     * the last obsidian, close by, is still there.
     */
    private static void checkAir(Minecraft mc, String n) {
        MinecraftServer server = mc.getSingleplayerServer();
        String r = server.submit(() -> {
            ServerLevel level = server.overworld();
            ServerPlayer p = server.getPlayerList().getPlayers().getFirst();
            Dummy d = DrillProbe.airDummy();
            double dz = d == null ? 0 : d.getZ() - O.getZ();
            int wrong = 0;
            int obsidianNear = 0;
            int far = 0;
            for (int x = -12; x <= 12; x++) {
                for (int z = -12; z <= (int) dz + 4; z++) {
                    BlockPos col = O.offset(x, 0, z);
                    double hx = col.getX() + 0.5 - p.getX(), hz = col.getZ() + 0.5 - p.getZ();
                    double dist = Math.sqrt(hx * hx + hz * hz);
                    for (int y = -6; y <= 4; y++) {
                        var state = level.getBlockState(col.above(y));
                        boolean flat = y > 0 ? state.isAir() : y == 0 ? state.is(Blocks.MYCELIUM) : y >= -3 ? state.is(Blocks.DIRT) : state.is(Blocks.STONE);
                        if (dist > 17.5) {
                            far++;
                            if (!flat) {
                                wrong++;
                            }
                        } else if (dist < 6 && state.is(Blocks.OBSIDIAN)) {
                            obsidianNear++;
                        }
                    }
                }
            }
            long items = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new AABB(O).inflate(12, 10, 12)).stream().filter(i -> i.distanceTo(p) > 17.5).count();
            return String.format("%.1f %d %d %d %d %d", dz, wrong, far, obsidianNear, items, DrillProbe.airChanged());
        }).join();
        String[] v = r.split(" ");
        check(n + ": the dummy stayed where it was knocked, " + v[0] + " blocks from its spot", Double.parseDouble(v[0]) > 8.0);
        check(n + ": ground 16+ blocks behind the player is plain mycelium again (" + v[1] + " of " + v[2] + " blocks wrong)",
            "0".equals(v[1]) && Integer.parseInt(v[2]) > 100);
        check(n + ": nothing dropped lies there (" + v[4] + ")", "0".equals(v[4]));
        check(n + ": the obsidian near the player is still there (" + v[3] + ", " + v[5] + " changed blocks waiting)",
            Integer.parseInt(v[3]) > 0 && Integer.parseInt(v[5]) > 0);
    }
}
