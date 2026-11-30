package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Refill (M7 stage 3, D-52). At a random moment the drill pops the player twice, 0.2 s apart: two lethal blows from
 * nowhere, each taking the totem in hand; one time in three a third follows
 * 0.4 s after the second. No totem in hand at a blow is a death, which ends
 * the run. After the pops the player puts totems back in the off-hand and the
 * kit's hotbar totem slots; refill time runs from the last pop until both hold
 * one. The next double pop comes 0.5 to 1.5 s after the refill is done (3 s
 * after the last pop if it never is). A totem put in a slot the kit never had one
 * in is a wrong slot. The run ends when there is nothing left to refill with,
 * or at a death.
 */
public final class RefillDrill implements Drill {
    /** An average refill under a second scores 100 (Edo). */
    static final double TOP_SECONDS = 1.0;
    static final double CURVE = 0.75;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    /** The double pop: the second blow 0.2 s after the first (Edo: fixed, no setting). */
    static final int GAP_TICKS = 4;
    /**
     * The next double pop comes 0.5 to 1.5 seconds after the refill is done (Edo: 2 to 4 s was
     * far too easy; counted from the last pop instead, it landed before a human could refill).
     */
    static final int WAIT_MIN = 10;
    static final int WAIT_MAX = 30;
    /** Never refilled: the next double pop comes this long after the last pop anyway (3 s). */
    static final int STALL_TICKS = 60;
    /** The first double pop of a run: 1 to 2 seconds after the start. */
    static final int FIRST_MIN = 20;
    static final int FIRST_MAX = 40;
    /** One double pop in three gets a third pop, 0.4 s after the second (Edo). */
    static final int TRIPLE_ONE_IN = 3;
    static final int THIRD_TICKS = 8;
    /** A blow no armour, enchantment or absorption survives: only a totem does. */
    static final float BLOW = 1000.0f;

    @Override
    public String id() {
        return "refill";
    }

    @Override
    public Item icon() {
        return Items.TOTEM_OF_UNDYING;
    }

    /**
     * Minecraft CPVP only (D-52): Delve totems stack to 16, so a pop never empties
     * a slot and there is nothing to refill.
     */
    @Override
    public boolean allows(String ruleset) {
        return dev.ranastudios.crystal.practice.WorldMeta.VANILLA.equals(ruleset);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        return new Run();
    }

    /** 0 to 100 from the average refill time and the wrong slots. Pure: unit-tested. */
    static int score(double averageSeconds, int refills, int wrongSlots) {
        if (refills <= 0 || averageSeconds <= 0.0) {
            return 0;
        }
        double speed = Math.pow(Math.clamp(TOP_SECONDS / averageSeconds, 0.0, 1.0), CURVE);
        double accuracy = (double) refills / (refills + Math.max(0, wrongSlots));
        return (int) Math.round(Math.clamp(100.0 * speed * accuracy, 0.0, 100.0));
    }

    private enum Phase { WAIT, SECOND, REFILL }

    static final class Run implements DrillRun {
        private final Arena arena = FreeplayDrill.ground();
        /** Hotbar slots the kit keeps totems in (any hotbar slot counts when it keeps none there). */
        private final Set<Integer> hotbarSlots = new TreeSet<>();
        /** Every slot the kit keeps a totem in: putting one back there is never a wrong slot. */
        private final Set<Integer> kitSlots = new TreeSet<>();
        private final List<Integer> refillTicks = new ArrayList<>();
        private boolean[] hadTotem = new boolean[Inventory.SLOT_OFFHAND + 1];
        private Phase phase = Phase.WAIT;
        private int tick;
        private int nextBlow;
        private int secondPopTick;
        private int rounds;
        /** When the third pop comes, -1 = none pending. */
        private int thirdAt = -1;
        private int triples;
        private int wrongSlots;
        private boolean died;
        private boolean outOfTotems;
        private int endTick = -1;

        @Override
        public Arena arena() {
            return arena;
        }

        @Override
        public boolean endsOnDeath() {
            return true;
        }

        @Override
        public void playerDied() {
            died = true;
        }

        @Override
        public void stop(ServerLevel level) {
            if (current == this) {
                current = null;
            }
        }

        @Override
        public void setup(ServerLevel level, ServerPlayer player, BlockPos origin, @Nullable Map<Integer, ItemStack> kit) {
            if (kit == null) {
                // No kit: a totem in the off-hand, one in the last hotbar slot, nine to refill with
                Inventory inv = player.getInventory();
                inv.clearContent();
                inv.setItem(Inventory.SLOT_OFFHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                inv.setItem(8, new ItemStack(Items.TOTEM_OF_UNDYING));
                for (int s = 9; s < 18; s++) {
                    inv.setItem(s, new ItemStack(Items.TOTEM_OF_UNDYING));
                }
            }
            current = this;
            followKit(player);
            // The held slot stays whatever the player holds (D-52)
        }

        @Override
        public void kitLoaded(ServerPlayer player, Map<Integer, ItemStack> kit) {
            followKit(player);
        }

        private static Inventory inv(ServerPlayer player) {
            return player.getInventory();
        }

        /** The kit as it is in the inventory now: where its totems are. */
        private void followKit(ServerPlayer player) {
            hotbarSlots.clear();
            kitSlots.clear();
            Inventory inv = inv(player);
            for (int s = 0; s <= Inventory.SLOT_OFFHAND; s++) {
                if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                    kitSlots.add(s);
                    if (s < 9) {
                        hotbarSlots.add(s);
                    }
                }
            }
            kitSlots.add(Inventory.SLOT_OFFHAND);
            snapshot(inv);
        }

        private void snapshot(Inventory inv) {
            for (int s = 0; s < hadTotem.length; s++) {
                hadTotem[s] = inv.getItem(s).is(Items.TOTEM_OF_UNDYING);
            }
        }

        @Override
        public void start(ServerLevel level, ServerPlayer player, BlockPos origin) {
            nextBlow = FIRST_MIN + level.getRandom().nextInt(FIRST_MAX - FIRST_MIN + 1);
            snapshot(inv(player));
        }

        private static int wait(ServerLevel level) {
            return WAIT_MIN + level.getRandom().nextInt(WAIT_MAX - WAIT_MIN + 1);
        }

        /** Both refill targets hold a totem: the off-hand and the kit's hotbar totem slot(s). */
        private boolean filled(Inventory inv) {
            if (!inv.getItem(Inventory.SLOT_OFFHAND).is(Items.TOTEM_OF_UNDYING)) {
                return false;
            }
            if (hotbarSlots.isEmpty()) {
                for (int s = 0; s < 9; s++) {
                    if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                        return true;
                    }
                }
                return false;
            }
            return hotbarSlots.stream().allMatch(s -> inv.getItem(s).is(Items.TOTEM_OF_UNDYING));
        }

        /** Totems anywhere but the off-hand and the hotbar totem slots: what's left to refill with. */
        private int spare(Inventory inv) {
            int n = 0;
            for (int s = 0; s < 36; s++) {
                if (!hotbarSlots.contains(s) && inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                    n += inv.getItem(s).getCount();
                }
            }
            return n;
        }

        private static int totems(Inventory inv) {
            int n = 0;
            for (int s = 0; s <= Inventory.SLOT_OFFHAND; s++) {
                if (inv.getItem(s).is(Items.TOTEM_OF_UNDYING)) {
                    n += inv.getItem(s).getCount();
                }
            }
            return n;
        }

        private void blow(ServerLevel level, ServerPlayer player, String which) {
            boolean main = player.getMainHandItem().is(Items.TOTEM_OF_UNDYING);
            boolean off = player.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
            // No hit protection between the blows: each one must take a totem
            dev.ranastudios.crystal.compat.Mc.setInvulnerableTime(player, 0);
            player.hurtServer(level, level.damageSources().generic(), BLOW);
            String took = died ? "nothing in hand: died"
                : main && !player.getMainHandItem().is(Items.TOTEM_OF_UNDYING) ? "popped the main-hand totem"
                : off && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) ? "popped the off-hand totem" : "popped a totem";
            LOGGER.info("Crystal refill: {} pop at {} s: {}", which, String.format(Locale.ROOT, "%.2f", tick / 20.0), took);
        }

        @Override
        public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int t) {
            tick = t + 1;
            if (died) {
                endTick = tick;
                return true;
            }
            Inventory inv = inv(player);
            // A totem landing in a slot the kit never kept one in
            for (int s = 0; s < hadTotem.length; s++) {
                boolean has = inv.getItem(s).is(Items.TOTEM_OF_UNDYING);
                if (has && !hadTotem[s] && !kitSlots.contains(s) && s < 36) {
                    wrongSlots++;
                }
                hadTotem[s] = has;
            }
            if (thirdAt >= 0 && tick >= thirdAt) {
                // The third pop, whether the refill is done or not: refill again, timed from this pop
                thirdAt = -1;
                blow(level, player, "third");
                if (died) {
                    endTick = tick;
                    return true;
                }
                triples++;
                phase = Phase.REFILL;
                secondPopTick = tick;
                nextBlow = tick + STALL_TICKS;
            }
            switch (phase) {
                case WAIT -> {
                    if (tick >= nextBlow) {
                        blow(level, player, "first");
                        phase = Phase.SECOND;
                        nextBlow = tick + GAP_TICKS;
                    }
                }
                case SECOND -> {
                    if (tick >= nextBlow) {
                        blow(level, player, "second");
                        if (died) {
                            endTick = tick;
                            return true;
                        }
                        rounds++;
                        phase = Phase.REFILL;
                        secondPopTick = tick;
                        if (level.getRandom().nextInt(TRIPLE_ONE_IN) == 0) {
                            thirdAt = tick + THIRD_TICKS;
                        }
                        // The next double pop is timed from the refill being done; this is only for a refill that never ends
                        nextBlow = tick + STALL_TICKS;
                    }
                }
                case REFILL -> {
                    if (filled(inv)) {
                        refillTicks.add(tick - secondPopTick);
                        phase = Phase.WAIT;
                        // 0.5 to 1.5 s after the refill is done (a pending third pop comes first and starts a new refill)
                        nextBlow = tick + wait(level);
                        if (spare(inv) == 0) {
                            // Nothing left to refill with after the next double pop
                            outOfTotems = true;
                            endTick = tick;
                            return true;
                        }
                    } else if (spare(inv) == 0) {
                        // Everything left is already in place and it isn't enough
                        outOfTotems = true;
                        endTick = tick;
                        return true;
                    } else if (tick >= nextBlow) {
                        // Too slow: the next double pop comes anyway
                        blow(level, player, "first (refill not done)");
                        phase = Phase.SECOND;
                        nextBlow = tick + GAP_TICKS;
                    }
                }
            }
            snapshot(inv);
            return false;
        }

        private double average() {
            return refillTicks.isEmpty() ? 0.0 : refillTicks.stream().mapToInt(Integer::intValue).average().orElse(0.0) / 20.0;
        }

        @Override
        public int score() {
            return RefillDrill.score(average(), refillTicks.size(), wrongSlots);
        }

        private static String seconds(double s) {
            return String.format(Locale.ROOT, "%.2f s", s);
        }

        @Override
        public List<Field> hud(int t) {
            return List.of(
                new Field("crystal.hud.refills", Integer.toString(refillTicks.size()), false),
                new Field("crystal.hud.refill_avg", refillTicks.isEmpty() ? "-" : seconds(average()), false),
                new Field("crystal.hud.refill_last", refillTicks.isEmpty() ? "-" : seconds(refillTicks.getLast() / 20.0), false),
                new Field("crystal.hud.wrong_slots", Integer.toString(wrongSlots), false));
        }

        @Override
        public List<Stat> results() {
            int best = refillTicks.stream().mapToInt(Integer::intValue).min().orElse(-1);
            List<Stat> out = new ArrayList<>();
            out.add(new Stat("crystal.stat.refills", Integer.toString(refillTicks.size())));
            out.add(new Stat("crystal.stat.refill_avg", refillTicks.isEmpty() ? "-" : seconds(average())));
            out.add(new Stat("crystal.stat.refill_best", best < 0 ? "-" : seconds(best / 20.0)));
            out.add(new Stat("crystal.stat.wrong_slots", Integer.toString(wrongSlots)));
            out.add(new Stat("crystal.stat.double_pops", Integer.toString(rounds)));
            out.add(new Stat("crystal.stat.triple_pops", Integer.toString(triples)));
            out.add(new Stat("crystal.stat.ended", died ? "died" : "out of totems"));
            out.add(new Stat("crystal.stat.time", String.format(Locale.ROOT, "%.1f s", Math.max(0, endTick) / 20.0)));
            return out;
        }

        // For the self test
        boolean diedForTest() {
            return died;
        }

        boolean outOfTotemsForTest() {
            return outOfTotems;
        }

        int wrongSlotsForTest() {
            return wrongSlots;
        }

        List<Integer> refillTicksForTest() {
            return refillTicks;
        }

        int nextBlowForTest() {
            return nextBlow;
        }

        String phaseForTest() {
            return phase.name();
        }
    }

    private static volatile @Nullable Run current;

    /** The running Refill, for the self test; server thread. */
    static @Nullable Run current() {
        return current;
    }
}
