package dev.ranastudios.crystal.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Codec;
import dev.ranastudios.crystal.protocol.Message;
import dev.ranastudios.crystal.protocol.kit.DelveKitItems;
import dev.ranastudios.crystal.protocol.kit.Kit;
import dev.ranastudios.crystal.protocol.kit.KitItem;
import dev.ranastudios.crystal.protocol.kit.KitRules;
import dev.ranastudios.crystal.protocol.kit.ShareCode;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server end of crystal:bridge: answers hello with the features this player
 * may use, and loads kits after checking every item (DESIGN §Kits,
 * server-side validation). The client's item data is never deserialised: the
 * server reads id, count, enchantments, potion and damage from the JSON,
 * checks them, and builds fresh items from those fields alone (D-27).
 */
public final class CrystalCore extends JavaPlugin implements PluginMessageListener, Listener {
    static final String PERMISSION = "crystal.kit.load";
    static final long COOLDOWN_MS = 3000;

    /** Players already answered: one welcome per join, so a client can't make the server spam. */
    private final Set<UUID> greeted = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastLoad = new ConcurrentHashMap<>();
    /** Welcomes waiting for the client to say it listens on the channel (see onRegister). */
    private final Map<UUID, Message.Welcome> pendingWelcome = new ConcurrentHashMap<>();
    private List<KitRules.RuleSet> allowed = List.of(KitRules.RuleSet.ANY);
    private BukkitFacts facts;

    /** Combat optimizers this server doesn't allow (config.yml disabled-optimizers). */
    private List<String> disabledOptimizers = List.of();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadRules();
        facts = new BukkitFacts();
        getServer().getMessenger().registerIncomingPluginChannel(this, Bridge.CHANNEL, this);
        getServer().getMessenger().registerOutgoingPluginChannel(this, Bridge.CHANNEL);
        getServer().getPluginManager().registerEvents(this, this);
    }

    private void loadRules() {
        List<KitRules.RuleSet> out = new ArrayList<>();
        for (String id : getConfig().getStringList("kit-rules")) {
            Optional<KitRules.RuleSet> r = KitRules.RuleSet.byId(id);
            if (r.isPresent()) {
                out.add(r.get());
            } else {
                getLogger().warning("Unknown kit rule set in config.yml: " + id);
            }
        }
        allowed = List.copyOf(out);
        List<String> off = new ArrayList<>();
        for (String id : getConfig().getStringList("disabled-optimizers")) {
            if (Bridge.OPTIMIZERS.contains(id)) {
                off.add(id);
            } else {
                getLogger().warning("Unknown optimizer in config.yml: " + id + " (known: " + String.join(", ", Bridge.OPTIMIZERS) + ")");
            }
        }
        disabledOptimizers = List.copyOf(off);
        if (!off.isEmpty()) {
            getLogger().info("Dodo's Crystal Client optimizers switched off here: " + String.join(", ", off));
        }
        getLogger().info("Kit rule sets allowed: " + (allowed.isEmpty() ? "none (kit loading off)"
            : String.join(", ", allowed.stream().map(r -> r.label).toList())));
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        if (!Bridge.CHANNEL.equals(channel)) {
            return;
        }
        switch (Codec.decode(data).orElse(null)) {
            case Message.Hello hello when greeted.add(player.getUniqueId()) -> {
                // A protocol mismatch gets a welcome with no features: the client disables them instead of crashing
                List<String> features = new ArrayList<>();
                if (hello.protocol() == Bridge.PROTOCOL && !allowed.isEmpty() && player.hasPermission(PERMISSION)) {
                    features.add(Bridge.FEATURE_KIT_LOAD);
                    if (allowed.contains(KitRules.RuleSet.DELVE)) {
                        features.add(Bridge.FEATURE_KIT_DELVE);
                    }
                }
                // Optimizer opt-outs go out whatever the protocol: a server's "no" must never depend on versions
                for (String id : disabledOptimizers) {
                    features.add(Bridge.FEATURE_OPTIMIZER_OFF + id);
                }
                Message.Welcome welcome = new Message.Welcome(getPluginMeta().getVersion(), features);
                if (player.getListeningPluginChannels().contains(Bridge.CHANNEL)) {
                    send(player, welcome);
                } else {
                    pendingWelcome.put(player.getUniqueId(), welcome);
                }
                getLogger().info(player.getName() + " joined with Dodo's Crystal Client " + hello.clientVersion() + ", features " + features);
            }
            case Message.KitLoad load when greeted.contains(player.getUniqueId()) -> {
                String why = loadKit(player, load);
                send(player, new Message.KitResult(why == null, why == null ? "" : why));
                getLogger().info(why == null ? "Gave " + player.getName() + " a kit" : "Refused " + player.getName() + "'s kit: " + why);
            }
            case null, default -> {
                // Unknown, malformed, repeated or out of order: ignored
            }
        }
    }

    private void send(Player player, Message message) {
        player.sendPluginMessage(this, Bridge.CHANNEL, Codec.encode(message));
    }

    /** Null when the kit was given; otherwise why not. Nothing is given unless every item passes. */
    String loadKit(Player player, Message.KitLoad load) {
        if (!player.hasPermission(PERMISSION)) {
            return "you don't have permission to load kits here";
        }
        long now = System.currentTimeMillis();
        Long last = lastLoad.get(player.getUniqueId());
        if (last != null && now - last < COOLDOWN_MS) {
            return "one kit every " + COOLDOWN_MS / 1000 + " seconds";
        }
        // Every attempt counts, refused ones too: checking a kit isn't free
        lastLoad.put(player.getUniqueId(), now);
        if (load.items().size() > Kit.SLOTS) {
            return "too many slots";
        }
        Kit kit = new Kit("kit", Kit.VANILLA);
        for (int slot = 0; slot < load.items().size(); slot++) {
            String raw = load.items().get(slot);
            if (raw == null) {
                continue;
            }
            if (raw.length() > ShareCode.MAX_ITEM_JSON) {
                return "an item is too big";
            }
            JsonElement e;
            try {
                e = JsonParser.parseString(raw);
            } catch (RuntimeException ex) {
                return "malformed item in slot " + slot;
            }
            if (!e.isJsonObject() || KitItem.id(e.getAsJsonObject()) == null) {
                return "malformed item in slot " + slot;
            }
            kit.put(slot, e.getAsJsonObject());
        }
        Optional<KitRules.RuleSet> passed = KitRules.firstPassing(kit, allowed, facts);
        if (passed.isEmpty()) {
            return KitRules.checkAny(kit, allowed, facts);
        }
        boolean delve = passed.get() == KitRules.RuleSet.DELVE;
        ItemStack[] stacks = new ItemStack[Kit.SLOTS];
        for (Map.Entry<Integer, JsonObject> e : kit.items.entrySet()) {
            stacks[e.getKey()] = build(e.getValue(), delve);
        }
        apply(player.getInventory(), stacks, load.refill());
        player.updateInventory();
        return null;
    }

    /** A fresh item from checked fields only: id, count, enchantments, potion, damage. */
    private ItemStack build(JsonObject item, boolean delve) {
        Material m = BukkitFacts.material(KitItem.id(item));
        ItemStack stack = new ItemStack(m, KitItem.count(item));
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        KitItem.enchantments(item).forEach((id, level) -> {
            Enchantment en = facts.enchantment(id);
            if (en != null) {
                meta.addEnchant(en, level, true);
            }
        });
        String potion = KitItem.potion(item);
        if (potion != null && !potion.isEmpty() && meta instanceof PotionMeta pm) {
            pm.setBasePotionType(facts.potion(potion));
        }
        int damage = KitItem.damage(item);
        if (damage > 0 && meta instanceof Damageable d) {
            d.setDamage(damage);
        }
        if (delve && DelveKitItems.smallStack(KitItem.id(item))) {
            // As live's DelveItems.stack(): totems (Ward Stones) and anchors stack to 16
            meta.setMaxStackSize(DelveKitItems.SMALL_STACK);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    /** Same slot numbers as Bukkit's PlayerInventory: 0-35, 36-39 boots to helmet, 40 offhand. Refill as on the client. */
    static void apply(PlayerInventory inv, ItemStack[] stacks, boolean refill) {
        if (!refill) {
            inv.clear();
        }
        for (int slot = 0; slot < stacks.length; slot++) {
            ItemStack kitStack = stacks[slot];
            if (kitStack == null) {
                continue;
            }
            ItemStack current = inv.getItem(slot);
            if (current == null || current.getType().isAir()) {
                inv.setItem(slot, kitStack.clone());
            } else if (refill && current.isSimilar(kitStack) && current.getAmount() < kitStack.getAmount()) {
                current.setAmount(kitStack.getAmount());
                inv.setItem(slot, current);
            }
        }
    }

    /**
     * Fabric says hello as soon as it joins but registers its channel a moment
     * later, and Paper silently drops plugin messages to a player who hasn't
     * registered the channel yet. So the welcome waits for the registration.
     */
    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent event) {
        if (Bridge.CHANNEL.equals(event.getChannel())) {
            Message.Welcome welcome = pendingWelcome.remove(event.getPlayer().getUniqueId());
            if (welcome != null) {
                send(event.getPlayer(), welcome);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        greeted.remove(event.getPlayer().getUniqueId());
        lastLoad.remove(event.getPlayer().getUniqueId());
        pendingWelcome.remove(event.getPlayer().getUniqueId());
    }
}
