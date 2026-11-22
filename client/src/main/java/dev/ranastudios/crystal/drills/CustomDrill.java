package dev.ranastudios.crystal.drills;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.practice.WorldMeta;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * The Custom preset (M8 stage 1, D-59): not a drill but a Paper server world, Minecraft CPVP only.
 * Its one setting is SimpleWarps on or off; the server's RAM is Crystal Options' (General). Under
 * Delve CPVP the Create screen shows it as "Play on delvepvp.mc.ranastudios.dev" instead.
 */
public final class CustomDrill implements Drill {
    static final Setting.BoolSetting SIMPLEWARPS = new Setting.BoolSetting("simplewarps", "crystal.drill.custom.simplewarps", true);

    @Override
    public String id() {
        return "custom";
    }

    @Override
    public Item icon() {
        return Items.PAPER;
    }

    @Override
    public boolean allows(String ruleset) {
        return WorldMeta.VANILLA.equals(ruleset);
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SIMPLEWARPS);
    }

    @Override
    public DrillRun newRun(JsonObject settings) {
        throw new IllegalStateException("a Custom world runs on a Paper server, not as a drill");
    }
}
