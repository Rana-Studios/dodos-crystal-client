package dev.ranastudios.crystal.dev;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.ui.PracticeScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Dev-only (-Dcrystal.recorderTest=true, the temporary Fight Recorder loaded beside CC; D-56).
 * In a Minecraft CPVP Freeplay world it clicks through a short fight with the game's own click
 * paths (hit the dummy, obsidian, crystal, break it, two off-hand swaps, hit again), waits for the
 * recorder to end the fight, and checks the file counts each click exactly. Then a Delve Freeplay
 * world: a hit on the dummy must record nothing. "Crystal recorder check" lines in the log.
 */
public final class RecorderAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();

    private static boolean enabled = Boolean.getBoolean("crystal.recorderTest");
    private static int step;
    private static long stepStart;
    private static int action;
    private static long lastAction;
    private static String ruleset = WorldMeta.VANILLA;
    private static int filesBefore;
    private static BlockPos obsidian;
    private static BlockPos anchor;
    private static int hitsSent;
    private static final List<String> results = new ArrayList<>();

    private RecorderAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal recorder check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static Path dir() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("crystal-recordings");
    }

    private static List<Path> recordings() {
        if (!Files.isDirectory(dir())) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(dir())) {
            return s.filter(p -> p.toString().endsWith(".jsonl")).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static WorldStore.Entry world(String rules) {
        String name = "Autopilot recorder " + rules;
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals(name)) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = name;
        m.ruleset = rules;
        m.preset = "freeplay";
        return store.create(m, System.currentTimeMillis());
    }

    private static AbstractClientPlayer dummy(Minecraft mc) {
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p != mc.player) {
                return p;
            }
        }
        return null;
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
                    check("the recorder mod is loaded beside CC", FabricLoader.getInstance().isModLoaded("crystal_recorder"));
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    next(now);
                }
            }
            case 1 -> {
                if (mc.level == null && (mc.screen instanceof TitleScreen || mc.screen instanceof PracticeScreen)) {
                    filesBefore = recordings().size();
                    PracticeWorlds.play(world(ruleset), TitleScreen::new);
                    next(now);
                }
            }
            case 2 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING && dummy(mc) != null && t > 2.0) {
                    // Sword, obsidian, crystals; a totem in the off-hand
                    mc.getSingleplayerServer().execute(() -> {
                        ServerPlayer p = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                        Inventory inv = p.getInventory();
                        inv.clearContent();
                        inv.setItem(0, new ItemStack(Items.NETHERITE_SWORD));
                        inv.setItem(1, new ItemStack(Items.OBSIDIAN, 64));
                        inv.setItem(2, new ItemStack(Items.END_CRYSTAL, 64));
                        inv.setItem(3, new ItemStack(Items.RESPAWN_ANCHOR, 16));
                        inv.setItem(4, new ItemStack(Items.GLOWSTONE, 64));
                        inv.setItem(5, new ItemStack(Items.ENDER_PEARL, 16));
                        inv.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                        p.inventoryMenu.broadcastChanges();
                    });
                    BlockPos feet = mc.player.blockPosition();
                    obsidian = feet.offset(2, 0, 0);
                    action = 0;
                    hitsSent = 0;
                    lastAction = now;
                    next(now);
                }
            }
            case 3 -> {
                if ((now - lastAction) / 1e9 < 0.4) {
                    return;
                }
                lastAction = now;
                if (WorldMeta.DELVE.equals(ruleset)) {
                    if (action == 0) {
                        mc.player.getInventory().setSelectedSlot(0);
                        mc.gameMode.attack(mc.player, dummy(mc));
                        hitsSent++;
                    }
                    if (++action > 8) {
                        next(now);
                    }
                    return;
                }
                switch (action++) {
                    case 0 -> {
                        mc.player.getInventory().setSelectedSlot(0);
                        mc.gameMode.attack(mc.player, dummy(mc));
                        hitsSent++;
                    }
                    case 1 -> {
                        mc.player.getInventory().setSelectedSlot(1);
                        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(obsidian.below()).add(0, 0.5, 0), Direction.UP, obsidian.below(), false));
                    }
                    case 2 -> {
                        mc.player.getInventory().setSelectedSlot(2);
                        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(obsidian).add(0, 0.5, 0), Direction.UP, obsidian, false));
                    }
                    case 3 -> {
                        mc.player.getInventory().setSelectedSlot(0);
                        List<EndCrystal> c = mc.level.getEntitiesOfClass(EndCrystal.class, mc.player.getBoundingBox().inflate(5.0));
                        if (!c.isEmpty()) {
                            mc.gameMode.attack(mc.player, c.getFirst());
                        }
                    }
                    case 4, 5 -> mc.getConnection().send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
                    case 6 -> {
                        mc.player.getInventory().setSelectedSlot(0);
                        mc.gameMode.attack(mc.player, dummy(mc));
                        hitsSent++;
                    }
                    case 7 -> {
                        // An anchor right beside the dummy, on the player's side
                        AbstractClientPlayer d = dummy(mc);
                        Vec3 toMe = mc.player.position().subtract(d.position());
                        anchor = d.blockPosition().relative(Direction.getApproximateNearest(toMe.x, 0, toMe.z));
                        mc.player.getInventory().setSelectedSlot(3);
                        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(anchor.below()).add(0, 0.5, 0), Direction.UP, anchor.below(), false));
                    }
                    case 8 -> {
                        mc.player.getInventory().setSelectedSlot(4);
                        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(anchor).add(0, 0.5, 0), Direction.UP, anchor, false));
                    }
                    case 9 -> {
                        // Set off with the sword in hand
                        mc.player.getInventory().setSelectedSlot(0);
                        mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(anchor).add(0, 0.5, 0), Direction.UP, anchor, false));
                    }
                    case 10 -> mc.options.keyJump.setDown(true);
                    case 11 -> {
                        mc.options.keyJump.setDown(false);
                        mc.player.getInventory().setSelectedSlot(5);
                        mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    }
                    case 12 -> {
                        mc.player.getInventory().setSelectedSlot(0);
                        AbstractClientPlayer d = dummy(mc);
                        if (d != null && d.distanceTo(mc.player) < 3.0) {
                            mc.gameMode.attack(mc.player, d);
                            hitsSent++;
                        }
                    }
                    default -> next(now);
                }
            }
            case 4 -> {
                // The recorder ends a fight after crystal.recorder.idleTicks (100 here) without fighting
                if (t > 9.0) {
                    judge();
                    next(now);
                }
            }
            case 5 -> {
                // Step first: leaving draws frames, and this would run again inside them
                if (WorldMeta.VANILLA.equals(ruleset)) {
                    ruleset = WorldMeta.DELVE;
                    step = 1;
                } else {
                    step = 99;
                }
                stepStart = now;
                mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
            }
            case 99 -> {
                if (mc.level == null && t > 2.0) {
                    results.forEach(LOGGER::info);
                    LOGGER.info("Crystal recorder check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                    enabled = false;
                    mc.stop();
                }
            }
            default -> {}
        }
    }

    private static void judge() {
        List<Path> files = recordings();
        int added = files.size() - filesBefore;
        if (WorldMeta.DELVE.equals(ruleset)) {
            check("Delve world: a hit on the dummy records nothing (" + added + " new files)", added == 0);
            return;
        }
        check("Minecraft CPVP world: the fight was saved to one file (" + added + " new)", added == 1);
        if (added < 1) {
            return;
        }
        Path file = files.getLast();
        Map<String, Integer> count = new HashMap<>();
        JsonObject start = null;
        boolean opponentSeen = false;
        boolean named = false;
        boolean jumped = false;
        boolean pearl = false;
        int snapshotBlocks = 0;
        java.util.Set<String> blocks = new java.util.HashSet<>();
        java.util.Set<String> damage = new java.util.HashSet<>();
        try {
            for (String line : Files.readAllLines(file)) {
                JsonObject e = GSON.fromJson(line, JsonObject.class);
                String type = e.get("e").getAsString();
                count.merge(type, 1, Integer::sum);
                switch (type) {
                    case "start" -> start = e;
                    case "tick" -> {
                        opponentSeen |= !e.getAsJsonArray("op").isEmpty();
                        jumped |= e.get("keys").getAsString().contains("j");
                        pearl |= e.has("ent") && e.get("ent").toString().contains("ender_pearl");
                    }
                    case "snapshot" -> {
                        for (var en : e.getAsJsonObject("blocks").entrySet()) {
                            snapshotBlocks += en.getValue().getAsJsonArray().size();
                        }
                    }
                    case "block" -> {
                        String st = e.get("state").getAsString();
                        if (e.getAsJsonArray("pos").toString().equals("[" + anchor.getX() + "," + anchor.getY() + "," + anchor.getZ() + "]")) {
                            blocks.add("anchor:" + st);
                        } else if (e.getAsJsonArray("pos").toString().equals("[" + obsidian.getX() + "," + obsidian.getY() + "," + obsidian.getZ() + "]")) {
                            blocks.add("obsidian spot:" + st);
                        }
                    }
                    case "damage" -> damage.add(e.get("who").getAsString().replaceAll("\\d+", "N") + " " + e.get("type").getAsString()
                        + (e.has("by") ? " by " + e.get("by").getAsString() : ""));
                    default -> {}
                }
                named |= line.contains("CrystalTest") || line.contains("\"Dummy\"");
            }
        } catch (IOException ex) {
            check("the file can be read (" + ex + ")", false);
            return;
        }
        LOGGER.info("Crystal recorder: {} {} blocks {} damage {}", file.getFileName(), count, blocks, damage);
        check("it started on the hit, Minecraft CPVP, format 2 (" + start + ")",
            start != null && "hit".equals(start.get("why").getAsString()) && "cpvp".equals(start.get("ruleset").getAsString())
                && start.get("format").getAsInt() == 2);
        check("the blocks around at the start (" + snapshotBlocks + ")", snapshotBlocks > 1000);
        check("every hit on the dummy (" + count.get("hit") + " of " + hitsSent + ")", hitsSent >= 2 && count.getOrDefault("hit", 0) == hitsSent);
        check("five right-clicks on blocks: obsidian, crystal, anchor, glowstone, set off (" + count.get("use_block") + ")", count.getOrDefault("use_block", 0) == 5);
        check("the crystal appeared and went (" + count.get("entity_add") + " added, " + count.get("entity_gone") + " gone)",
            count.getOrDefault("entity_add", 0) >= 1 && count.getOrDefault("entity_gone", 0) >= 1);
        check("it was broken once (" + count.get("break") + ")", count.getOrDefault("break", 0) == 1);
        check("two explosions: crystal and anchor (" + count.get("explode") + ")", count.getOrDefault("explode", 0) == 2);
        check("block changes: obsidian placed (" + blocks + ")", blocks.contains("obsidian spot:obsidian"));
        check("block changes: the anchor placed, charged and blown (" + blocks + ")",
            blocks.contains("anchor:respawn_anchor[charges=0]") && blocks.contains("anchor:respawn_anchor[charges=1]") && blocks.contains("anchor:air"));
        check("damage with its cause: the dummy hit by me, and hurt by the anchor (" + damage + ")",
            damage.contains("opponent N player_attack by me") && damage.stream().anyMatch(d -> d.startsWith("opponent N bad_respawn_point")));
        check("inventory changes as items are used (" + count.get("inventory") + ")", count.getOrDefault("inventory", 0) >= 4);
        check("two off-hand swaps (" + count.get("offhand") + ")", count.getOrDefault("offhand", 0) == 2);
        check("slot changes 0 1 2 0 3 4 0 5 0 (" + count.get("slot") + ")", count.getOrDefault("slot", 0) == 8);
        check("the jump key held (" + jumped + ")", jumped);
        check("the thrown pearl, as an entity in the frames (" + pearl + ")", pearl);
        check("tick frames, with the dummy in them as an opponent (" + count.get("tick") + ", " + opponentSeen + ")",
            count.getOrDefault("tick", 0) > 100 && opponentSeen);
        check("no player names in the file", !named);
        check("it ended on its own after the idle time (" + count.get("end") + ")", count.getOrDefault("end", 0) == 1);
    }
}
