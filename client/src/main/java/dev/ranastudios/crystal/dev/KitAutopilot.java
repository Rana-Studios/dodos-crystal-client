package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.kits.ClientFacts;
import dev.ranastudios.crystal.kits.KitLoader;
import dev.ranastudios.crystal.kits.KitStacks;
import dev.ranastudios.crystal.kits.KitStore;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Message;
import dev.ranastudios.crystal.protocol.kit.DefaultKits;
import dev.ranastudios.crystal.protocol.kit.DelveKitItems;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitItem;
import dev.ranastudios.crystal.protocol.kit.KitRules;
import dev.ranastudios.crystal.protocol.kit.ShareCode;
import dev.ranastudios.crystal.ui.KitEditScreen;
import dev.ranastudios.crystal.ui.KitsScreen;
import dev.ranastudios.crystal.ui.PracticeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Dev-only (-Dcrystal.kitTest=true): checks M4 through the real game.
 * Default kits decode with Minecraft's own codec and pass their own rules
 * against Minecraft's real item data; a world kit loads on drill reset and
 * Obi Cycle refills the kit's own slots; Replace and Refill; Delve kits stack
 * totems and anchors to 16. With -Dcrystal.kitServer=host:port it then joins
 * a server running CrystalCore (allowed rule sets: tt, delve) and loads kits
 * through the Bridge. "Crystal kit check" lines in the log.
 */
public final class KitAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String TOTEM = "minecraft:totem_of_undying";

    private static boolean enabled = Boolean.getBoolean("crystal.kitTest");
    private static final String serverAddress = System.getProperty("crystal.kitServer", "");
    private static int step;
    private static long stepStart;
    private static long statusSeen;
    private static final List<String> results = new ArrayList<>();

    private KitAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal kit check: " + (ok ? "PASS " : "FAIL ") + what;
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

    private static KitStore.Entry kit(String id) {
        return KitLoader.store().get(id).orElseThrow(() -> new IllegalStateException("no kit " + id));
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
        m.settings.addProperty("duration", 120);
        return store.create(m, System.currentTimeMillis());
    }

    /** Runs on the integrated server thread and waits for the answer. */
    private static <T> T onServer(Function<ServerPlayer, T> f) {
        MinecraftServer s = Minecraft.getInstance().getSingleplayerServer();
        return s.submit(() -> f.apply(s.getPlayerList().getPlayers().getFirst())).join();
    }

    private static int totems(Inventory inv) {
        int n = 0;
        for (int i = 0; i < Kit.SLOTS; i++) {
            if (inv.getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                n += inv.getItem(i).getCount();
            }
        }
        return n;
    }

    private static int level(ItemStack s, HolderLookup.Provider reg, String ench) {
        var holder = reg.lookupOrThrow(Registries.ENCHANTMENT)
            .getOrThrow(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(ench)));
        return s.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY).getLevel(holder);
    }

    /** A new status from KitLoader since the last call, or null. */
    private static KitLoader.Status newStatus() {
        KitLoader.Status s = KitLoader.status();
        if (s != null && s.at() > statusSeen) {
            statusSeen = s.at();
            return s;
        }
        return null;
    }

    private static List<String> wire(Kit kit) {
        List<String> items = new ArrayList<>();
        for (int i = 0; i < Kit.SLOTS; i++) {
            JsonObject item = kit.items.get(i);
            items.add(item == null ? null : item.toString());
        }
        return items;
    }

    // ------------------------------------------------------------------ title-screen checks

    private static void titleChecks() {
        List<String> ids = KitLoader.store().list().stream().map(KitStore.Entry::id).toList();
        check("default kits written on first run (" + ids + ")", ids.containsAll(DefaultKits.ids()));

        HolderLookup.Provider reg = KitStacks.registries();
        ClientFacts facts = new ClientFacts(reg);
        boolean allDecode = true;
        boolean roundTrip = true;
        for (String id : DefaultKits.ids()) {
            Kit k = DefaultKits.get(id);
            Map<Integer, ItemStack> stacks = KitStacks.stacks(k, reg, false);
            if (stacks.size() != k.items.size()) {
                allDecode = false;
                LOGGER.warn("Crystal kit {}: {} of {} items decode", id, stacks.size(), k.items.size());
            }
            for (var e : k.items.entrySet()) {
                ItemStack decoded = stacks.get(e.getKey());
                JsonObject back = decoded == null ? null : KitStacks.encode(decoded, reg);
                if (back == null || !Kit.fromJson(wrap(back)).items.get(0).equals(Kit.fromJson(wrap(e.getValue())).items.get(0))
                        || !KitItem.enchantments(back).equals(KitItem.enchantments(e.getValue()))
                        || KitItem.count(back) != KitItem.count(e.getValue())
                        || !java.util.Objects.equals(KitItem.potion(back), KitItem.potion(e.getValue()))) {
                    roundTrip = false;
                    LOGGER.warn("Crystal kit {} slot {}: {} came back as {}", id, e.getKey(), e.getValue(), back);
                }
            }
        }
        check("every default kit decodes with Minecraft's item codec", allDecode);
        check("every default item survives decode + encode unchanged", roundTrip);

        ItemStack sword = KitStacks.stacks(DefaultKits.get("tt"), reg, false).get(0);
        check("TT sword: Sharpness V, Knockback I (" + level(sword, reg, "minecraft:sharpness") + ", "
            + level(sword, reg, "minecraft:knockback") + ")", level(sword, reg, "minecraft:sharpness") == 5
            && level(sword, reg, "minecraft:knockback") == 1);
        ItemStack strength = KitStacks.stacks(DefaultKits.get("ht3"), reg, false).get(11);
        check("HT3+ inventory row 1, column 3 is a splash Strength potion (" + strength.getHoverName().getString() + ")",
            strength.is(Items.SPLASH_POTION) && strength.getHoverName().getString().contains("Strength"));

        int palette = DelveKitItems.palette(facts).size();
        check("Delve palette: every live item exists in Minecraft (" + palette + " of " + DelveKitItems.candidates().size()
            + " candidates; live drops the 4 shapes that don't exist)", palette == DelveKitItems.candidates().size() - 4);

        // Hovering an enchanted item on the title screen crashed the game once (tooltips need tags)
        boolean tipOk;
        String tip;
        try {
            tip = KitStacks.tooltip(sword).stream().map(c -> c.getString()).toList().toString();
            tipOk = tip.contains("Sharpness V");
        } catch (RuntimeException e) {
            tip = e.toString();
            tipOk = false;
        }
        check("title-screen tooltip of an enchanted item (" + tip + ")", tipOk);

        // The M4 editor saved "!max_stack_size" into every item (pearls stopped stacking, servers refused the kit)
        String pearl = String.valueOf(KitStacks.encode(new ItemStack(Items.ENDER_PEARL, 16), reg));
        check("a saved pearl carries no stack-size marker (" + pearl + ")", !pearl.contains("max_stack_size"));

        Kit fromCode = ShareCode.decode(ShareCode.encode(kit("tt").kit()));
        check("share code of TT decodes to the same items", fromCode.items.equals(kit("tt").kit().items));
    }

    /** Needs a world: whether an enchantment fits an item is decided by item tags, which only a world has. */
    private static void ruleChecks(ClientFacts facts) {
        // The rules against Minecraft's real item data, not the unit tests' table
        Map<String, KitRules.RuleSet> own = Map.of("tt", KitRules.RuleSet.TT, "ht3", KitRules.RuleSet.HT3,
            "excrystal", KitRules.RuleSet.EXCRYSTAL, "meta", KitRules.RuleSet.META, "smp", KitRules.RuleSet.SMP,
            "delve", KitRules.RuleSet.DELVE);
        own.forEach((id, rules) -> {
            String why = KitRules.check(DefaultKits.get(id), rules, facts);
            check(id + " passes " + rules.label + " with real item data" + (why == null ? "" : " (" + why + ")"), why == null);
        });
        for (String id : List.of("tt", "ht3", "excrystal", "meta", "smp")) {
            String why = KitRules.check(DefaultKits.get(id), KitRules.RuleSet.ANY, facts);
            check(id + " is vanilla-legal" + (why == null ? "" : " (" + why + ")"), why == null);
        }
    }

    private static JsonObject wrap(JsonObject item) {
        JsonObject k = new JsonObject();
        JsonObject items = new JsonObject();
        JsonObject copy = item.deepCopy();
        // Vanilla writes count 1 explicitly or not at all; compare the id and count only here
        copy.remove("components");
        copy.addProperty("count", KitItem.count(item));
        items.add("0", copy);
        k.add("items", items);
        return k;
    }

    // ------------------------------------------------------------------ steps

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        if (t > 90 && step > 0) {
            check("step " + step + " finished within 90 s", false);
            step = 99;
        }
        switch (step) {
            case 0 -> {
                if (mc.screen instanceof TitleScreen title && mc.getOverlay() == null) {
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    // Default kits written by the old layout code are replaced; edited ones are not (D-32)
                    for (String id : DefaultKits.OLD_LAYOUTS.keySet()) {
                        String fp = DefaultKits.fingerprint(kit(id).kit());
                        boolean updated = fp.equals(DefaultKits.fingerprint(DefaultKits.get(id)));
                        check(id + " on disk has Edo's layout or was edited by hand (" + (updated ? "new layout" : "edited") + ")",
                            !fp.equals(DefaultKits.OLD_LAYOUTS.get(id)));
                    }
                    // The test starts from the default selection (D-31)
                    KitLoader.select(kit("tt"));
                    KitLoader.select(kit("delve"));
                    check("Tier Test and Delve are the selected kits (" + KitLoader.store().selected(Kit.VANILLA).map(KitStore.Entry::id)
                        + ", " + KitLoader.store().selected(Kit.DELVE).map(KitStore.Entry::id) + ")",
                        KitLoader.store().selected(Kit.VANILLA).map(KitStore.Entry::id).orElse("").equals("tt")
                            && KitLoader.store().selected(Kit.DELVE).map(KitStore.Entry::id).orElse("").equals("delve"));
                    titleChecks();
                    next(now);
                    mc.setScreen(new KitsScreen(title));
                }
            }
            case 1 -> {
                if (t > 2.0) {
                    shot("kits_title");
                    next(now);
                    mc.setScreen(new KitEditScreen(mc.screen, kit("tt"), kit("tt").kit()));
                }
            }
            case 2 -> {
                if (t > 2.0) {
                    shot("kit_editor");
                    next(now);
                    mc.setScreen(new TitleScreen());
                    PracticeWorlds.play(world("Autopilot Kits", WorldMeta.VANILLA), TitleScreen::new);
                }
            }
            // ---- vanilla world, TT as world kit
            case 3 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    HolderLookup.Provider reg = mc.getSingleplayerServer().registryAccess();
                    String inv = onServer(p -> {
                        Inventory i = p.getInventory();
                        return i.getItem(0).getItem() + "," + i.getItem(2).getItem() + "x" + i.getItem(2).getCount() + ","
                            + i.getItem(3).getItem() + "x" + i.getItem(3).getCount() + "," + i.getItem(Kit.HELMET).getItem() + ","
                            + level(i.getItem(Kit.HELMET), reg, "minecraft:protection") + "," + i.getItem(Kit.OFFHAND).getItem()
                            + "," + totems(i) + ",sel" + i.getSelectedSlot();
                    });
                    ruleChecks(new ClientFacts(mc.level.registryAccess()));
                    check("selected kit TT loaded on drill reset (" + inv + ")", inv.equals(
                        "minecraft:netherite_sword,minecraft:obsidianx64,minecraft:end_crystalx64,minecraft:netherite_helmet,4,"
                            + "minecraft:totem_of_undying,14,sel2"));
                    onServer(p -> {
                        p.getInventory().setItem(2, new ItemStack(Items.OBSIDIAN, 3));
                        return null;
                    });
                    next(now);
                }
            }
            case 4 -> {
                if (t > 0.4) {
                    String inv = onServer(p -> p.getInventory().getItem(2).getCount() + "," + p.getInventory().getItem(0).getItem());
                    check("Obi Cycle refills the kit's own obsidian slot and leaves the sword (" + inv + ")",
                        inv.equals("64,minecraft:netherite_sword"));
                    KitLoader.load(kit("meta"), false);
                    next(now);
                }
            }
            case 5 -> {
                if (t > 0.5) {
                    int n = onServer(p -> totems(p.getInventory()));
                    check("Replace: Meta Tier loaded mid-drill, 20 totems (" + n + ")", n == 20);
                    check("loading mid-drill doesn't restart it (" + PracticeSession.hud().phase() + ")",
                        PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING);
                    onServer(p -> {
                        p.getInventory().setItem(5, ItemStack.EMPTY);
                        p.getInventory().setItem(0, new ItemStack(Items.STICK));
                        p.getInventory().setItem(4, new ItemStack(Items.GOLDEN_APPLE, 10));
                        return null;
                    });
                    KitLoader.load(kit("meta"), true);
                    next(now);
                }
            }
            case 6 -> {
                if (t > 0.5) {
                    String inv = onServer(p -> p.getInventory().getItem(5).getItem() + "x" + p.getInventory().getItem(5).getCount()
                        + "," + p.getInventory().getItem(0).getItem() + "," + p.getInventory().getItem(4).getCount());
                    check("Refill: empty slot refilled, a moved item kept, a short stack topped up (" + inv + ")",
                        inv.equals("minecraft:respawn_anchorx64,minecraft:stick,64"));
                    check("a Delve kit can't load in a Minecraft world", KitLoader.whyNot(kit("delve").kit()) != null);
                    check("a Minecraft kit can load here", KitLoader.whyNot(kit("tt").kit()) == null);
                    String sel = KitLoader.store().selected(Kit.VANILLA).map(KitStore.Entry::id).orElse("");
                    check("loading Meta Tier made it the selected kit (" + sel + ")", sel.equals("meta"));
                    MinecraftServer s = mc.getSingleplayerServer();
                    s.execute(() -> dev.ranastudios.crystal.drills.DrillManager.get().restart(null));
                    next(now);
                }
            }
            case 7 -> {
                if (PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING && t > 0.5) {
                    int n = onServer(p -> totems(p.getInventory()));
                    check("the selected kit (Meta Tier) loads on the next drill reset (" + n + " totems)", n == 20);
                    KitLoader.select(kit("tt"));
                    next(now);
                    mc.setScreen(new KitsScreen(new PauseScreen(true)));
                }
            }
            case 8 -> {
                if (t > 2.0) {
                    shot("kits_ingame");
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            // ---- Delve world, live's default kit
            case 9 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    next(now);
                    PracticeWorlds.play(world("Autopilot Kits delve", WorldMeta.DELVE), TitleScreen::new);
                }
            }
            case 10 -> {
                if (mc.player != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    HolderLookup.Provider reg = mc.getSingleplayerServer().registryAccess();
                    String inv = onServer(p -> {
                        Inventory i = p.getInventory();
                        return i.getItem(5).getCount() + "/" + i.getItem(5).getMaxStackSize() + ","
                            + i.getItem(3).getCount() + "/" + i.getItem(3).getMaxStackSize() + ","
                            + i.getItem(Kit.OFFHAND).getCount() + "," + level(i.getItem(0), reg, "minecraft:sharpness");
                    });
                    check("selected Delve kit: totems and anchors 16/16, offhand 16, no enchantments (" + inv + ")",
                        inv.equals("16/16,16/16,16,0"));
                    check("a Minecraft kit can't load in a Delve world", KitLoader.whyNot(kit("tt").kit()) != null);
                    String why = KitRules.delve(kit("tt").kit(), new ClientFacts(reg));
                    check("TT isn't a valid Delve kit (" + why + ")", why != null);
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            case 11 -> {
                if (mc.level == null && mc.screen instanceof PracticeScreen) {
                    if (serverAddress.isEmpty()) {
                        step = 99;
                    } else {
                        next(now);
                        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(serverAddress),
                            new ServerData("Kit test", serverAddress, ServerData.Type.OTHER), false, null);
                    }
                }
            }
            // ---- a real server with CrystalCore (kit-rules: tt, delve)
            case 12 -> {
                if (mc.player != null && !BridgeClient.features().isEmpty()) {
                    List<String> f = BridgeClient.features();
                    check("CrystalCore offers kit.load and kit.delve (" + f + ")",
                        f.contains(Bridge.FEATURE_KIT_LOAD) && f.contains(Bridge.FEATURE_KIT_DELVE));
                    newStatus();
                    KitLoader.load(kit("tt"), false);
                    next(now);
                }
            }
            case 13 -> {
                KitLoader.Status s = newStatus();
                if (s != null && !s.text().getString().startsWith("Loading")) {
                    check("server: TT loaded (" + s.text().getString() + ")", s.ok());
                }
                if (t > 1.0 && mc.player != null) {
                    Inventory i = mc.player.getInventory();
                    check("server: TT is in the inventory (" + totems(i) + " totems, helmet Protection "
                        + level(i.getItem(Kit.HELMET), mc.level.registryAccess(), "minecraft:protection") + ")",
                        totems(i) == 14 && level(i.getItem(Kit.HELMET), mc.level.registryAccess(), "minecraft:protection") == 4);
                    next(now);
                }
            }
            case 14 -> {
                if (t > 3.3) {
                    newStatus();
                    BridgeClient.send(new Message.KitLoad(wire(kit("meta").kit()), false));
                    next(now);
                }
            }
            case 15 -> {
                KitLoader.Status s = newStatus();
                if (s == null) {
                    break;
                }
                String text = s.text().getString();
                if (text.contains("too many totems")) {
                    check("server: Meta Tier refused under tt/delve (" + text + ")", !s.ok());
                    // At once: inside CrystalCore's 3 s limit
                    BridgeClient.send(new Message.KitLoad(wire(kit("tt").kit()), false));
                } else {
                    check("server: second load within 3 s refused (" + text + ")", !s.ok() && text.contains("one kit every"));
                    next(now);
                }
            }
            case 16 -> {
                if (t > 3.3) {
                    newStatus();
                    KitLoader.load(kit("delve"), false);
                    next(now);
                }
            }
            case 17 -> {
                KitLoader.Status s = newStatus();
                if (s != null && !s.text().getString().startsWith("Loading")) {
                    check("server: Delve kit loaded (" + s.text().getString() + ")", s.ok());
                }
                if (t > 1.0 && mc.player != null) {
                    ItemStack off = mc.player.getInventory().getItem(Kit.OFFHAND);
                    check("server: Delve offhand totems 16/16 (" + off.getCount() + "/" + off.getMaxStackSize() + ")",
                        off.getCount() == 16 && off.getMaxStackSize() == 16);
                    next(now);
                }
            }
            case 18 -> {
                if (t > 3.3) {
                    Kit bad = new Kit("bad", Kit.VANILLA);
                    bad.put(0, KitItem.enchant(KitItem.of("netherite_sword"), "sharpness", 10));
                    BridgeClient.send(new Message.KitLoad(wire(bad), false));
                    next(now);
                }
            }
            case 19 -> {
                KitLoader.Status s = newStatus();
                if (s != null) {
                    check("server: Sharpness X refused (" + s.text().getString() + ")", !s.ok() && s.text().getString().contains("Sharpness 10"));
                    next(now);
                }
            }
            case 20 -> {
                if (t > 3.3) {
                    Kit bad = new Kit("bad", Kit.VANILLA);
                    JsonObject named = KitItem.of("totem_of_undying");
                    JsonObject comps = new JsonObject();
                    comps.addProperty("minecraft:custom_name", "Free stuff");
                    named.add("components", comps);
                    bad.put(40, named);
                    BridgeClient.send(new Message.KitLoad(wire(bad), false));
                    next(now);
                }
            }
            case 21 -> {
                KitLoader.Status s = newStatus();
                if (s != null) {
                    check("server: item with a custom name refused (" + s.text().getString() + ")",
                        !s.ok() && s.text().getString().contains("extra item data"));
                    mc.player.getInventory().setSelectedSlot(0);
                    dev.ranastudios.crystal.compat.Mc.dropStack(mc);
                    next(now);
                }
            }
            case 22 -> {
                if (t > 3.3) {
                    newStatus();
                    KitLoader.load(kit("delve"), true);
                    next(now);
                }
            }
            case 23 -> {
                KitLoader.Status s = newStatus();
                if (s != null && !s.text().getString().startsWith("Loading")) {
                    check("server: Delve kit refilled (" + s.text().getString() + ")", s.ok());
                }
                if (t > 1.0 && mc.player != null) {
                    ItemStack sword = mc.player.getInventory().getItem(0);
                    check("server: Refill put the dropped sword back (" + sword.getItem() + ")", sword.is(Items.NETHERITE_SWORD));
                    step = 99;
                }
            }
            case 99 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal kit check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }
}
