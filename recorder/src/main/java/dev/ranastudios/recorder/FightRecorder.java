package dev.ranastudios.recorder;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Temporary Fight Recorder (D-56), format 2: everything the game sees and does during a Minecraft
 * CPVP fight. The blocks around the player when it starts, then every block change within 24 blocks;
 * every player near (position, look, pose, items, armour, health as the server sends it, effects,
 * swings, crits, entity events); damage with its cause; every other entity near (crystals, pearls,
 * items...); the player's inventory, open screen, keys, clicks, health, food, effects and ping;
 * explosions with the push they gave. A fight starts when the player hits a player, takes damage, or
 * sees a pop, blast or anchor/crystal/obsidian near them with a player near, and ends 15 s after the
 * last of those. One JSON-lines file per fight in crystal-recordings/. Off in Delve worlds and on
 * servers whose address contains "delve". No chat, no names (opponents are numbered per fight), no
 * server address. Nothing is ever sent anywhere.
 */
public final class FightRecorder implements ClientModInitializer {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Gson GSON = new Gson();
    private static final int FORMAT = 2;
    /** Ticks without fighting before a fight ends: 15 s (tests shorten it). */
    private static final int IDLE = Integer.getInteger("crystal.recorder.idleTicks", 300);
    /** Tests: record from joining, without waiting for a fight. */
    private static final boolean ALWAYS = Boolean.getBoolean("crystal.recorder.always");
    /** Players and entities this close are in the frames; block changes this close are recorded. */
    private static final double RANGE = 24.0;
    /** The block snapshot at the start: this far around the player. */
    private static final int SNAPSHOT = 12;

    private static boolean enabled;
    private static boolean recording;
    private static int tick;
    private static int lastFight;
    private static int startTick;
    private static String where = "?";
    private static final List<String> lines = new ArrayList<>();
    private static final Map<UUID, Integer> opponents = new HashMap<>();
    // Last tick's state, to turn changes into events
    private static int lastSlot = -1;
    private static String lastOff = "";
    private static boolean lastUsing;
    private static float lastLife = -1.0f;
    private static boolean lastSwinging;
    private static String lastInventory = "";
    private static String lastScreen = "";
    private static String lastEffects = "";
    private static final Map<Integer, String> lastEquipment = new HashMap<>();
    /** The newest file written, for the self test. */
    public static volatile Path lastFile;

    @Override
    public void onInitializeClient() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(FightRecorder::joined));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            stop("disconnect");
            enabled = false;
        }));
        ClientTickEvents.END_CLIENT_TICK.register(FightRecorder::tick);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && enabled) {
                attacked(entity);
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() && enabled && recording) {
                // Obsidian, crystals, anchors, glowstone: fighting, so the fight goes on
                String item = id(player.getItemInHand(hand));
                if (item.startsWith("obsidian") || item.startsWith("end_crystal") || item.startsWith("respawn_anchor") || item.startsWith("glowstone")) {
                    lastFight = tick;
                }
                JsonObject e = event("use_block");
                e.addProperty("item", item);
                e.addProperty("hand", hand.name().toLowerCase(Locale.ROOT));
                e.add("pos", pos(hit.getBlockPos()));
                e.addProperty("face", hit.getDirection().getName());
                e.addProperty("on", state(level.getBlockState(hit.getBlockPos())));
                add(e);
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() && enabled && recording) {
                JsonObject e = event("use_item");
                e.addProperty("item", id(player.getItemInHand(hand)));
                e.addProperty("hand", hand.name().toLowerCase(Locale.ROOT));
                add(e);
            }
            return InteractionResult.PASS;
        });
        ClientEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (!enabled || entity instanceof Player) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            if (entity instanceof EndCrystal && mc.player != null && entity.distanceTo(mc.player) < 6.0 && someoneNear(entity.position(), 8.0)) {
                fight("crystal");
            }
            if (recording && mc.player != null && entity.distanceTo(mc.player) < RANGE) {
                JsonObject e = event("entity_add");
                e.addProperty("id", entity.getId());
                e.addProperty("type", type(entity));
                e.add("pos", vec(entity.position()));
                if (entity instanceof ItemEntity item) {
                    e.addProperty("item", id(item.getItem()));
                }
                add(e);
            }
        });
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            Minecraft mc = Minecraft.getInstance();
            if (enabled && recording && !(entity instanceof Player) && mc.player != null && entity.distanceTo(mc.player) < RANGE) {
                JsonObject e = event("entity_gone");
                e.addProperty("id", entity.getId());
                e.addProperty("type", type(entity));
                add(e);
            }
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("crystal_recorder", "rec"), FightRecorder::render);
    }

    /** Minecraft CPVP only: off in a Delve practice world and on a server whose address says delve. */
    private static void joined() {
        Minecraft mc = Minecraft.getInstance();
        enabled = true;
        where = "multiplayer";
        if (mc.getSingleplayerServer() != null) {
            where = "singleplayer";
            Path meta = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("crystal.json").normalize();
            try {
                if (Files.isRegularFile(meta)) {
                    JsonObject m = GSON.fromJson(Files.readString(meta), JsonObject.class);
                    if (m != null && m.has("ruleset") && "delve".equals(m.get("ruleset").getAsString())) {
                        enabled = false;
                    }
                }
            } catch (Exception ex) {
                LOGGER.warn("Crystal recorder: couldn't read {}", meta, ex);
            }
        } else {
            ServerData server = mc.getCurrentServer();
            if (server != null && server.ip.toLowerCase(Locale.ROOT).contains("delve")) {
                enabled = false;
            }
        }
        LOGGER.info("Crystal recorder: joined {}, recording {}", where, enabled ? "Minecraft CPVP fights" : "nothing (Delve)");
        if (enabled && ALWAYS) {
            start("test");
        }
    }

    private static boolean someoneNear(Vec3 at, double distance) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return false;
        }
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p != mc.player && p.position().distanceTo(at) < distance) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ events from the game

    private static void attacked(Entity target) {
        if (target instanceof Player p && p != Minecraft.getInstance().player) {
            fight("hit");
        } else if (target instanceof EndCrystal && recording) {
            lastFight = tick;
        }
        if (!recording) {
            return;
        }
        JsonObject e = event(target instanceof EndCrystal ? "break" : target instanceof Player ? "hit" : "attack");
        e.addProperty("who", label(target));
        e.addProperty("id", target.getId());
        e.add("pos", vec(target.position()));
        LocalPlayer me = Minecraft.getInstance().player;
        if (me != null) {
            e.addProperty("item", id(me.getMainHandItem()));
            e.addProperty("charge", round(me.getAttackStrengthScale(0.5f)));
            e.addProperty("sprint", me.isSprinting());
            e.addProperty("fall", round((float) me.fallDistance));
            e.addProperty("g", me.onGround());
        }
        add(e);
    }

    /** Any entity event; 35 is a totem pop. */
    public static void entityEvent(@Nullable Entity who, int event) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || who == null || mc.player == null || who.distanceTo(mc.player) > RANGE) {
            return;
        }
        if (event == 35 && who instanceof Player p && (p == mc.player || p.distanceTo(mc.player) < 16.0)) {
            fight("pop");
        }
        if (recording) {
            JsonObject e = event(event == 35 ? "pop" : "entity_event");
            e.addProperty("who", label(who));
            if (event != 35) {
                e.addProperty("event", event);
            }
            add(e);
        }
    }

    /** An explosion: near the player with another player near it, it starts a fight. */
    public static void explosion(Vec3 at, @Nullable Vec3 push) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null) {
            return;
        }
        if (someoneNear(at, 8.0) && mc.player.position().distanceTo(at) < 6.0) {
            fight("blast");
        }
        if (recording && mc.player.position().distanceTo(at) < RANGE) {
            JsonObject e = event("explode");
            e.add("pos", vec(at));
            if (push != null) {
                e.add("push", vec(push));
            }
            add(e);
        }
    }

    /** Damage the server reports: to whom, what kind, and by whom when it knows. */
    public static void damage(int entityId, String type, int causeId, int directId, @Nullable Vec3 at) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.level == null || mc.player == null) {
            return;
        }
        Entity who = mc.level.getEntity(entityId);
        if (who == null || who.distanceTo(mc.player) > RANGE) {
            return;
        }
        if (who == mc.player && someoneNear(mc.player.position(), 8.0)) {
            fight("damage");
        }
        if (!recording) {
            return;
        }
        JsonObject e = event("damage");
        e.addProperty("who", label(who));
        e.addProperty("type", type);
        // The packet's ids are entity ids, -1 for none
        Entity cause = causeId >= 0 ? mc.level.getEntity(causeId) : null;
        Entity direct = directId >= 0 ? mc.level.getEntity(directId) : null;
        if (cause != null) {
            e.addProperty("by", label(cause));
        }
        if (direct != null && direct != cause) {
            e.addProperty("direct", label(direct));
        }
        if (at != null) {
            e.add("at", vec(at));
        }
        if (who instanceof LivingEntity l) {
            e.addProperty("hp", round(l.getHealth()));
        }
        add(e);
    }

    /** Swings (0 main hand, 3 off-hand) and crits (4, 5). */
    public static void animate(int entityId, int action) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || !recording || mc.level == null || mc.player == null) {
            return;
        }
        Entity who = mc.level.getEntity(entityId);
        if (who == null || who == mc.player || who.distanceTo(mc.player) > RANGE) {
            return;
        }
        JsonObject e = event(action == 4 || action == 5 ? "crit" : action == 0 || action == 3 ? "swing" : "animate");
        e.addProperty("who", label(who));
        if (action != 0) {
            e.addProperty("action", action);
        }
        add(e);
    }

    /** A block change near the player; an anchor, crystal base or glowstone appearing near them with a player near starts a fight. */
    public static void block(BlockPos at, BlockState now) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null) {
            return;
        }
        double d = Math.sqrt(at.distToCenterSqr(mc.player.position()));
        if (d > RANGE) {
            return;
        }
        String s = state(now);
        if (d < 6.0 && (s.startsWith("respawn_anchor") || s.startsWith("obsidian") || s.startsWith("glowstone"))
                && someoneNear(Vec3.atCenterOf(at), 8.0)) {
            fight("block");
        }
        if (recording) {
            JsonObject e = event("block");
            e.add("pos", pos(at));
            e.addProperty("state", s);
            add(e);
        }
    }

    // ------------------------------------------------------------------ fights

    /** Something fight-like happened: start a fight, or keep the current one going. */
    private static void fight(String why) {
        lastFight = tick;
        if (!recording) {
            start(why);
        }
    }

    private static void start(String why) {
        Minecraft mc = Minecraft.getInstance();
        recording = true;
        startTick = tick;
        lastFight = tick;
        lines.clear();
        opponents.clear();
        lastEquipment.clear();
        lastSlot = -1;
        lastLife = -1.0f;
        lastInventory = "";
        lastScreen = "";
        lastEffects = "";
        JsonObject e = event("start");
        e.addProperty("format", FORMAT);
        e.addProperty("ruleset", "cpvp");
        e.addProperty("where", where);
        e.addProperty("why", why);
        e.addProperty("date", LocalDateTime.now().toString());
        add(e);
        if (mc.player != null && mc.level != null) {
            // The blocks around the player, grouped by block state
            Map<String, JsonArray> blocks = new LinkedHashMap<>();
            BlockPos c = mc.player.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(c.offset(-SNAPSHOT, -SNAPSHOT, -SNAPSHOT), c.offset(SNAPSHOT, SNAPSHOT, SNAPSHOT))) {
                BlockState s = mc.level.getBlockState(p);
                if (!s.isAir()) {
                    blocks.computeIfAbsent(state(s), k -> new JsonArray()).add(pos(p));
                }
            }
            JsonObject snap = event("snapshot");
            snap.add("center", pos(c));
            snap.addProperty("radius", SNAPSHOT);
            JsonObject b = new JsonObject();
            blocks.forEach(b::add);
            snap.add("blocks", b);
            add(snap);
            // Entities already there
            for (Entity en : mc.level.getEntities(mc.player, new AABB(mc.player.blockPosition()).inflate(RANGE))) {
                if (!(en instanceof Player)) {
                    JsonObject a = event("entity_add");
                    a.addProperty("id", en.getId());
                    a.addProperty("type", type(en));
                    a.add("pos", vec(en.position()));
                    add(a);
                }
            }
        }
    }

    private static void stop(String why) {
        if (!recording) {
            return;
        }
        recording = false;
        JsonObject e = event("end");
        e.addProperty("why", why);
        e.addProperty("ticks", tick - startTick);
        add(e);
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("crystal-recordings");
        Path file = dir.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".jsonl");
        try {
            Files.createDirectories(dir);
            Files.write(file, lines, StandardCharsets.UTF_8);
            lastFile = file;
            LOGGER.info("Crystal recorder: fight saved to {} ({} lines, {} s)", file, lines.size(), (tick - startTick) / 20);
        } catch (IOException ex) {
            LOGGER.warn("Crystal recorder: couldn't save {}", file, ex);
        }
        lines.clear();
    }

    // ------------------------------------------------------------------ every tick

    private static void tick(Minecraft mc) {
        tick++;
        LocalPlayer me = mc.player;
        if (!enabled || me == null || mc.level == null) {
            return;
        }
        float life = me.getHealth() + me.getAbsorptionAmount();
        if (lastLife >= 0.0f && life < lastLife - 0.01f && someoneNear(me.position(), 8.0)) {
            fight("damage");
        }
        if (!recording) {
            lastLife = life;
            return;
        }
        if (!ALWAYS && tick - lastFight > IDLE) {
            stop("idle");
            lastLife = life;
            return;
        }
        changes(mc, me);
        lastLife = life;
        // The frame
        JsonObject f = event("tick");
        f.add("me", body(me));
        f.addProperty("hp", round(me.getHealth()));
        f.addProperty("abs", round(me.getAbsorptionAmount()));
        f.addProperty("food", me.getFoodData().getFoodLevel());
        f.addProperty("sat", round(me.getFoodData().getSaturationLevel()));
        f.addProperty("slot", me.getInventory().getSelectedSlot());
        f.addProperty("main", id(me.getMainHandItem()));
        f.addProperty("off", id(me.getOffhandItem()));
        f.addProperty("charge", round(me.getAttackStrengthScale(0.5f)));
        f.addProperty("keys", keys(mc.options));
        if (me.isUsingItem()) {
            f.addProperty("using", id(me.getUseItem()));
        }
        if (tick % 20 == 0) {
            PlayerInfo info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(me.getUUID());
            if (info != null) {
                f.addProperty("ping", info.getLatency());
            }
        }
        JsonArray ops = new JsonArray();
        JsonArray things = new JsonArray();
        for (Entity en : mc.level.getEntities(me, new AABB(me.blockPosition()).inflate(RANGE))) {
            if (en instanceof AbstractClientPlayer p) {
                JsonObject o = body(p);
                o.addProperty("who", label(p));
                o.addProperty("hp", round(p.getHealth()));
                o.addProperty("abs", round(p.getAbsorptionAmount()));
                o.addProperty("main", id(p.getMainHandItem()));
                o.addProperty("off", id(p.getOffhandItem()));
                if (p.isUsingItem()) {
                    o.addProperty("using", id(p.getUseItem()));
                }
                ops.add(o);
                equipment(p);
            } else {
                JsonArray t = new JsonArray();
                t.add(en.getId());
                t.add(type(en));
                Vec3 v = en.position();
                t.add(r3(v.x));
                t.add(r3(v.y));
                t.add(r3(v.z));
                things.add(t);
            }
        }
        f.add("op", ops);
        if (!things.isEmpty()) {
            f.add("ent", things);
        }
        add(f);
    }

    /** Changes since last tick, as events: slot, off-hand, eating, swings, inventory, screen, effects. */
    private static void changes(Minecraft mc, LocalPlayer me) {
        int slot = me.getInventory().getSelectedSlot();
        boolean first = lastSlot < 0;
        if (!first && slot != lastSlot) {
            JsonObject e = event("slot");
            e.addProperty("from", lastSlot);
            e.addProperty("to", slot);
            add(e);
        }
        String off = id(me.getOffhandItem());
        if (!first && !off.equals(lastOff)) {
            JsonObject e = event("offhand");
            e.addProperty("from", lastOff);
            e.addProperty("to", off);
            add(e);
        }
        boolean using = me.isUsingItem();
        if (!first && using != lastUsing) {
            JsonObject e = event(using ? "use_start" : "use_stop");
            e.addProperty("item", id(me.getUseItem().isEmpty() ? me.getMainHandItem() : me.getUseItem()));
            add(e);
        }
        boolean swinging = me.swinging && me.swingTime == 0;
        if (swinging && !lastSwinging) {
            JsonObject e = event("swing");
            e.addProperty("who", "me");
            add(e);
        }
        lastSwinging = swinging;
        // Inventory: the whole of it, whenever anything in it changes
        StringBuilder sig = new StringBuilder();
        JsonArray inv = new JsonArray();
        Inventory in = me.getInventory();
        for (int i = 0; i < 41; i++) {
            ItemStack s = in.getItem(i);
            if (!s.isEmpty()) {
                String id = id(s);
                sig.append(i).append('=').append(id).append(';');
                JsonArray a = new JsonArray();
                a.add(i);
                a.add(id);
                inv.add(a);
            }
        }
        if (!sig.toString().equals(lastInventory)) {
            JsonObject e = event("inventory");
            e.add("slots", inv);
            add(e);
            lastInventory = sig.toString();
        }
        String screen = mc.screen == null ? "" : mc.screen instanceof InventoryScreen ? "inventory"
            : mc.screen instanceof AbstractContainerScreen<?> ? "container" : mc.screen instanceof ChatScreen ? "chat"
            : mc.screen instanceof PauseScreen ? "pause" : "other";
        if (!screen.equals(lastScreen)) {
            JsonObject e = event("screen");
            e.addProperty("screen", screen);
            add(e);
            lastScreen = screen;
        }
        String effects = effects(me);
        if (!effects.equals(lastEffects)) {
            JsonObject e = event("effects");
            e.addProperty("who", "me");
            e.addProperty("effects", effects);
            add(e);
            lastEffects = effects;
        }
        lastSlot = slot;
        lastOff = off;
        lastUsing = using;
    }

    /** An opponent's worn and held items and visible effects, as an event when they change; armour durability every second. */
    private static void equipment(AbstractClientPlayer p) {
        StringBuilder sig = new StringBuilder();
        JsonObject gear = new JsonObject();
        for (EquipmentSlot s : EquipmentSlot.values()) {
            ItemStack st = p.getItemBySlot(s);
            if (st.isEmpty()) {
                continue;
            }
            String id = id(st);
            sig.append(s.getName()).append('=').append(id).append(';');
            gear.addProperty(s.getName(), id);
        }
        String effects = effects(p);
        sig.append(effects);
        String old = lastEquipment.put(p.getId(), sig.toString());
        boolean changed = !sig.toString().equals(old);
        if (changed || tick % 20 == 0) {
            JsonObject e = event("gear");
            e.addProperty("who", label(p));
            if (changed) {
                e.add("items", gear);
                e.addProperty("effects", effects);
            }
            JsonArray armour = new JsonArray();
            for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD}) {
                ItemStack a = p.getItemBySlot(s);
                armour.add(a.isEmpty() || !a.isDamageableItem() ? -1.0 : round(1.0f - (float) a.getDamageValue() / a.getMaxDamage()));
            }
            e.add("armour", armour);
            add(e);
        }
    }

    private static String effects(LivingEntity l) {
        StringBuilder b = new StringBuilder();
        for (MobEffectInstance m : l.getActiveEffects()) {
            if (!b.isEmpty()) {
                b.append(',');
            }
            b.append(m.getEffect().unwrapKey().map(k -> k.identifier().getPath()).orElse("?")).append(':').append(m.getAmplifier());
        }
        return b.toString();
    }

    /** Keys held: f b l r forward/back/left/right, j jump, s sneak, x sprint, a attack, u use. */
    private static String keys(Options o) {
        StringBuilder b = new StringBuilder();
        if (o.keyUp.isDown()) b.append('f');
        if (o.keyDown.isDown()) b.append('b');
        if (o.keyLeft.isDown()) b.append('l');
        if (o.keyRight.isDown()) b.append('r');
        if (o.keyJump.isDown()) b.append('j');
        if (o.keyShift.isDown()) b.append('s');
        if (o.keySprint.isDown()) b.append('x');
        if (o.keyAttack.isDown()) b.append('a');
        if (o.keyUse.isDown()) b.append('u');
        return b.toString();
    }

    private static JsonObject body(Player p) {
        JsonObject b = new JsonObject();
        b.add("p", vec(p.position()));
        b.add("v", vec(p.getDeltaMovement()));
        b.addProperty("yaw", round(p.getYRot()));
        b.addProperty("pitch", round(p.getXRot()));
        b.addProperty("g", p.onGround());
        if (p.isShiftKeyDown()) {
            b.addProperty("sneak", true);
        }
        if (p.isSprinting()) {
            b.addProperty("sprint", true);
        }
        return b;
    }

    // ------------------------------------------------------------------ helpers

    /** "me", "opponent N" for other players (no names), or the entity type and id. */
    private static String label(Entity e) {
        Minecraft mc = Minecraft.getInstance();
        if (e == mc.player) {
            return "me";
        }
        if (e instanceof Player p) {
            return "opponent " + opponents.computeIfAbsent(p.getUUID(), u -> opponents.size() + 1);
        }
        return type(e) + "#" + e.getId();
    }

    private static String type(Entity e) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath();
    }

    private static String state(BlockState s) {
        String full = BlockStateParser.serialize(s);
        return full.startsWith("minecraft:") ? full.substring(10) : full;
    }

    private static JsonObject event(String type) {
        JsonObject e = new JsonObject();
        e.addProperty("t", tick - startTick);
        e.addProperty("e", type);
        return e;
    }

    private static void add(JsonObject e) {
        lines.add(e.toString());
    }

    private static String id(ItemStack s) {
        return s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).getPath() + (s.getCount() > 1 ? "x" + s.getCount() : "");
    }

    private static double r3(double d) {
        return Math.round(d * 1000) / 1000.0;
    }

    private static JsonArray vec(Vec3 v) {
        JsonArray a = new JsonArray();
        a.add(r3(v.x));
        a.add(r3(v.y));
        a.add(r3(v.z));
        return a;
    }

    private static JsonArray pos(BlockPos b) {
        JsonArray a = new JsonArray();
        a.add(b.getX());
        a.add(b.getY());
        a.add(b.getZ());
        return a;
    }

    private static double round(float f) {
        return Math.round(f * 1000) / 1000.0;
    }

    /** A small red REC in the top right while a fight is being recorded. */
    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!recording || mc.options.hideGui) {
            return;
        }
        String text = "● REC";
        g.drawString(mc.font, text, g.guiWidth() - mc.font.width(text) - 4, 4, 0xFFE5484D);
    }

    /** For the self test: recording now. */
    public static boolean recording() {
        return recording;
    }
}
