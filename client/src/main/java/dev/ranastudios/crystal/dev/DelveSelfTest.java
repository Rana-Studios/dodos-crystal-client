package dev.ranastudios.crystal.dev;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mixin.delve.LivingEntityAccessor;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveMath;
import dev.ranastudios.crystal.rules.DelveRules;
import dev.ranastudios.crystal.rules.DelveTestHooks;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Dev-only check of the Delve rules on the integrated server: every number
 * worked out by hand from delve-rules.json, then compared with what the game
 * actually did to the player. "Crystal delve check" lines in the log.
 */
public final class DelveSelfTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Standing spot on the Stand Still arena floor (y 100). */
    private static final Vec3 SPOT = new Vec3(0.5, 101.0, 0.5);
    static final BlockPos SHOW_ANCHOR = new BlockPos(-2, 101, -2);

    private record Step(int delay, Consumer<ServerPlayer> run) {}

    private static final Deque<Step> steps = new ArrayDeque<>();
    private static final List<String> results = new ArrayList<>();
    private static MinecraftServer server;
    private static int countdown;
    private static boolean registered;
    static volatile boolean done;

    private DelveSelfTest() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal delve check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.01;
    }

    private static void then(int wait, Consumer<ServerPlayer> run) {
        steps.add(new Step(wait, run));
    }

    /** Puts the player back on the spot: survival, full health, nothing worn or held. */
    private static void reset(ServerPlayer p) {
        p.setGameMode(GameType.SURVIVAL);
        p.getInventory().clearContent();
        p.removeAllEffects();
        p.setHealth(20.0f);
        p.getFoodData().setFoodLevel(20);
        p.teleportTo(p.level(), SPOT.x, SPOT.y, SPOT.z, Set.<Relative>of(), 135.0f, 20.0f, true);
        p.setDeltaMovement(Vec3.ZERO);
    }

    private static void netherite(ServerPlayer p) {
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        ItemStack chest = new ItemStack(Items.NETHERITE_CHESTPLATE);
        Holder<Enchantment> prot = p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
        chest.enchant(prot, 4);
        p.setItemSlot(EquipmentSlot.CHEST, chest);
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
    }

    private static void use(ServerPlayer p, BlockPos pos) {
        p.gameMode.useItemOn(p, p.level(), p.getMainHandItem(), InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static EndCrystal crystal(ServerLevel level, Vec3 at) {
        EndCrystal c = new EndCrystal(level, at.x, at.y, at.z);
        c.setShowBottom(false);
        level.addFreshEntity(c);
        return c;
    }

    /** Delve world: every rule. */
    public static void startDelve(MinecraftServer s) {
        start(s);
        DelveRules r = DelveRules.get();
        double[] before = new double[1];

        // 1. Crystal in open air, through full netherite with Protection IV on the chest (ignored in Delve)
        Vec3 c1 = new Vec3(1.0, 101.5, 0.5);
        then(1, p -> { reset(p); netherite(p); });
        then(2, p -> {
            EndCrystal c = crystal(p.level(), c1);
            double cover = DelveTestHooks.exposure(p.level(), c1, p);
            check("crystal in open air has full cover (" + cover + ")", cover == 1.0);
            c.hurtServer(p.level(), p.level().damageSources().playerAttack(p), 1.0f);
        });
        then(2, p -> {
            double falloff = DelveMath.falloff(SPOT.distanceTo(c1), r.crystal.full, r.crystal.range);
            double expected = 20.0 - r.crystal.damage * falloff * (1 - 0.68);
            check(String.format("crystal through netherite: health %.3f, expected %.3f", p.getHealth(), expected), near(p.getHealth(), expected));
        });

        // 2. Crystal behind an obsidian wall: no damage
        then(1, p -> {
            reset(p);
            for (int y = 101; y <= 104; y++) {
                for (int z = -2; z <= 3; z++) {
                    p.level().setBlockAndUpdate(new BlockPos(2, y, z), Blocks.OBSIDIAN.defaultBlockState());
                }
            }
        });
        then(2, p -> crystal(p.level(), new Vec3(3.5, 101.0, 0.5)).hurtServer(p.level(), p.level().damageSources().playerAttack(p), 1.0f));
        then(2, p -> {
            check(String.format("crystal behind a wall: health %.3f, expected 20", p.getHealth()), near(p.getHealth(), 20.0));
            for (int y = 101; y <= 104; y++) {
                for (int z = -2; z <= 3; z++) {
                    p.level().setBlockAndUpdate(new BlockPos(2, y, z), Blocks.AIR.defaultBlockState());
                }
            }
        });

        // 3. Anchor: charged with glowstone by a real right-click, detonated by an empty hand, one blow per charge
        BlockPos anchor = new BlockPos(3, 101, 0);
        then(1, p -> {
            reset(p);
            p.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            p.level().setBlockAndUpdate(anchor, Blocks.RESPAWN_ANCHOR.defaultBlockState());
            p.level().setBlockAndUpdate(SHOW_ANCHOR, Blocks.RESPAWN_ANCHOR.defaultBlockState());
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GLOWSTONE, 64));
            use(p, anchor);
            use(p, anchor);
            for (int i = 0; i < 5; i++) {
                use(p, SHOW_ANCHOR);
            }
        });
        then(1, p -> {
            check("two right-clicks charged the anchor to " + DelveAnchors.get(p.level(), anchor), DelveAnchors.get(p.level(), anchor) == 2);
            check("the block itself stays at charge 0", p.level().getBlockState(anchor).getValue(RespawnAnchorBlock.CHARGE) == 0);
            check("seven glowstone used (" + (64 - p.getMainHandItem().getCount()) + ")", p.getMainHandItem().getCount() == 57);
            check("display anchor at 5 charges", DelveAnchors.get(p.level(), SHOW_ANCHOR) == 5);
            // Up to the maximum; one more glowstone click would detonate it, as live does
            for (int i = 5; i < r.anchor.maxCharges; i++) {
                use(p, SHOW_ANCHOR);
            }
            check("charges up to " + r.anchor.maxCharges + " (" + DelveAnchors.get(p.level(), SHOW_ANCHOR) + ")",
                DelveAnchors.get(p.level(), SHOW_ANCHOR) == r.anchor.maxCharges);
        });
        then(1, p -> {
            // Back to 5 for the screenshot: the texture shows the count
            DelveTestHooks.setCharges(p.level(), SHOW_ANCHOR, 5);
            p.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            use(p, anchor);
        });
        then(3, p -> {
            check("the anchor block is gone", p.level().getBlockState(anchor).isAir());
            check(String.format("two lethal-sized blows popped the totem: health %.2f, expected %.1f", p.getHealth(), r.totem.popHealth),
                near(p.getHealth(), r.totem.popHealth));
            check("the totem was used", p.getOffhandItem().isEmpty());
            check("Ward Stone: fire resistance, no absorption, no regeneration",
                p.hasEffect(MobEffects.FIRE_RESISTANCE) && !p.hasEffect(MobEffects.ABSORPTION) && !p.hasEffect(MobEffects.REGENERATION));
            check("obsidian floor under the anchor broke (3x3, one layer down)",
                p.level().getBlockState(new BlockPos(3, 100, 0)).isAir() && p.level().getBlockState(new BlockPos(2, 100, 1)).isAir());
            check("charges forgotten with the block", DelveAnchors.get(p.level(), anchor) == 0);
        });

        // 4. Melee: Delve sword damage by charge, nothing below 20%, no invulnerability between hits
        then(1, p -> {
            reset(p);
            FakePlayer attacker = FakePlayer.get(p.level(), new GameProfile(UUID.nameUUIDFromBytes("crystal-attacker".getBytes()), "Attacker"));
            attacker.setPos(SPOT.x + 1.5, SPOT.y, SPOT.z);
            attacker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
            LivingEntityAccessor swing = (LivingEntityAccessor) attacker;
            swing.crystal$setAttackStrengthTicker(1000);
            attacker.attack(p);
            double afterFull = p.getHealth();
            check(String.format("full-charge netherite sword: health %.3f, expected %.3f", afterFull, 20.0 - 2.2), near(afterFull, 20.0 - 2.2));
            swing.crystal$setAttackStrengthTicker(1000);
            attacker.attack(p);
            check(String.format("second hit in the same tick lands (no invulnerability): health %.3f", p.getHealth()), near(p.getHealth(), 20.0 - 4.4));
            swing.crystal$setAttackStrengthTicker(0);
            float c0 = attacker.getAttackStrengthScale(0.5f);
            before[0] = p.getHealth();
            attacker.attack(p);
            check(String.format("swing at %.0f%% charge does nothing", c0 * 100), near(p.getHealth(), before[0]));
            swing.crystal$setAttackStrengthTicker(6);
            float c = attacker.getAttackStrengthScale(0.5f);
            before[0] = p.getHealth();
            attacker.attack(p);
            check(String.format("swing at %.0f%% charge: lost %.3f, expected %.3f", c * 100, before[0] - p.getHealth(), 2.2 * c),
                near(before[0] - p.getHealth(), 2.2 * c));
        });

        // 5. Stacks, attack speed, gapple, crystal cooldown, environmental timer
        then(1, p -> {
            reset(p);
            p.getInventory().setItem(9, new ItemStack(Items.TOTEM_OF_UNDYING));
            p.getInventory().setItem(10, new ItemStack(Items.RESPAWN_ANCHOR));
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        });
        then(3, p -> {
            check("totems stack to 16 (" + p.getInventory().getItem(9).getMaxStackSize() + ")", p.getInventory().getItem(9).getMaxStackSize() == 16);
            check("anchors stack to 16 (" + p.getInventory().getItem(10).getMaxStackSize() + ")", p.getInventory().getItem(10).getMaxStackSize() == 16);
            double base = p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED).getBaseValue();
            check(String.format("netherite sword cooldown %.2f s", 1.0 / (base - 2.4)), near(1.0 / (base - 2.4), 0.50));
            p.getFoodData().setFoodLevel(5);
            p.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.ABSORPTION, 200, 1));
            new ItemStack(Items.GOLDEN_APPLE).finishUsingItem(p.level(), p);
            var regen = p.getEffect(MobEffects.REGENERATION);
            check("golden apple: Regeneration II for 5 s, food 20, absorption removed",
                regen != null && regen.getAmplifier() == 1 && regen.getDuration() == 100 && p.getFoodData().getFoodLevel() == 20
                    && !p.hasEffect(MobEffects.ABSORPTION));
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.END_CRYSTAL, 4));
            use(p, new BlockPos(-3, 100, 3));
            check("crystal placement cooldown", p.getCooldowns().isOnCooldown(new ItemStack(Items.END_CRYSTAL)));
            p.setHealth(20.0f);
            p.hurtServer(p.level(), p.level().damageSources().lava(), 4.0f);
            p.hurtServer(p.level(), p.level().damageSources().lava(), 4.0f);
            check(String.format("lava twice in one tick hits once: health %.2f", p.getHealth()), near(p.getHealth(), 16.0));
        });
        then(11, p -> {
            // Regeneration from the apple heals in between: measure the drop, not the health
            float h = p.getHealth();
            p.hurtServer(p.level(), p.level().damageSources().lava(), 4.0f);
            check(String.format("lava again after 10 ticks hits: lost %.2f", h - p.getHealth()), near(h - p.getHealth(), 4.0));
        });
        then(1, DelveSelfTest::finish);
    }

    /** Minecraft CPVP world: the same crystal must do vanilla damage, proving Delve stays in Delve worlds. */
    public static void startVanilla(MinecraftServer s) {
        start(s);
        Vec3 c1 = new Vec3(1.0, 101.5, 0.5);
        then(1, p -> { reset(p); netherite(p); });
        then(2, p -> crystal(p.level(), c1).hurtServer(p.level(), p.level().damageSources().playerAttack(p), 1.0f));
        then(2, p -> {
            check(String.format("vanilla world: same crystal does vanilla damage (health %.2f, Delve would leave 15.99)", p.getHealth()),
                p.getHealth() < 15.0);
            check("vanilla world: totems still stack to 1",
                new ItemStack(Items.TOTEM_OF_UNDYING).getMaxStackSize() == 1);
        });
        then(1, DelveSelfTest::finish);
    }

    private static void start(MinecraftServer s) {
        server = s;
        steps.clear();
        done = false;
        countdown = 0;
        if (!registered) {
            registered = true;
            ServerTickEvents.END_SERVER_TICK.register(DelveSelfTest::tick);
        }
    }

    private static void tick(MinecraftServer s) {
        if (s != server || steps.isEmpty()) {
            return;
        }
        if (++countdown < steps.peek().delay()) {
            return;
        }
        countdown = 0;
        ServerPlayer p = s.getPlayerList().getPlayers().getFirst();
        try {
            steps.poll().run().accept(p);
        } catch (RuntimeException e) {
            LOGGER.error("Crystal delve check: step threw", e);
            check("step ran without throwing: " + e, false);
        }
    }

    private static void finish(ServerPlayer p) {
        LOGGER.info("Crystal delve check: {} of {} passed so far",
            results.stream().filter(r -> r.contains("PASS")).count(), results.size());
        done = true;
    }
}
