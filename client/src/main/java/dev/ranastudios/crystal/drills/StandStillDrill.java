package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.List;

/**
 * Dev-only test drill for the framework: stand on the centre block for the set
 * time. Score = share of running ticks spent on it. Never shipped.
 */
final class StandStillDrill implements Drill {
    static final Setting.IntSetting DURATION =
        new Setting.IntSetting("duration", "crystal.drill.stand_still.duration", 5, 3, 60, 1, "s");

    @Override
    public String id() {
        return "stand_still";
    }

    @Override
    public boolean listed() {
        return false;
    }

    @Override
    public Item icon() {
        return Items.CRYING_OBSIDIAN;
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(DURATION);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        int ticks = DURATION.read(settings) * 20;
        Arena arena = new Arena()
            .floor(-3, 3, 0, -3, 3, Blocks.OBSIDIAN.defaultBlockState())
            .set(0, 0, 0, Blocks.CRYING_OBSIDIAN.defaultBlockState())
            .spawn(0.5, 1.0, 0.5, 0.0f);
        return new DrillRun() {
            private int onCentre;
            private int ran;

            @Override
            public Arena arena() {
                return arena;
            }

            @Override
            public boolean tick(ServerLevel level, ServerPlayer player, BlockPos origin, int tick) {
                ran = tick + 1;
                if (player.blockPosition().equals(origin.above())) {
                    onCentre++;
                }
                return ran >= ticks;
            }

            @Override
            public int score() {
                return ran == 0 ? 0 : Math.round(100f * onCentre / ran);
            }

            @Override
            public List<Field> hud(int tick) {
                return List.of(new Field("crystal.hud.time", String.format("%.1fs", Math.max(0, ticks - tick) / 20.0), false),
                    new Field("crystal.hud.on_centre", Math.round(100f * onCentre / Math.max(1, ran)) + "%", false));
            }

            @Override
            public List<Stat> results() {
                return List.of(new Stat("crystal.hud.on_centre", score() + "%"),
                    new Stat("crystal.stat.time", String.format("%.1f s", ran / 20.0)));
            }
        };
    }
}
