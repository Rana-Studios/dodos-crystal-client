package dev.ranastudios.crystal.ui;

import com.google.gson.JsonObject;
import dev.ranastudios.crystal.drills.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Controls generated from a drill's settings schema: a stepper for numbers, a
 * toggle for on/off, a cycling button for choices. Used by the Create, Edit and
 * in-game Drill screens, so every drill gets its settings UI for free.
 */
public final class SettingsForm {
    public static final int ROW = 22;

    private final List<Setting<?>> schema;
    private final JsonObject values;
    /** Called when a choice changes, so the screen can lay the form out again (settings shown only for one choice). */
    private Runnable onChange = () -> {};
    private int x, y, w;

    public SettingsForm(List<Setting<?>> schema, JsonObject stored) {
        this.schema = schema;
        this.values = new JsonObject();
        for (Setting<?> s : schema) {
            values.add(s.id(), copy(s, stored));
        }
    }

    private static <T> com.google.gson.JsonElement copy(Setting<T> s, JsonObject stored) {
        return s.toJson(s.read(stored));
    }

    public JsonObject values() {
        return values.deepCopy();
    }

    public SettingsForm onChange(Runnable r) {
        this.onChange = r;
        return this;
    }

    private List<Setting<?>> shown() {
        return schema.stream().filter(s -> !(s instanceof Setting.Conditional<?> c) || c.shown(values)).toList();
    }

    /** The setting a row draws: a conditional one draws its inner setting. */
    private static Setting<?> drawn(Setting<?> s) {
        return s instanceof Setting.Conditional<?> c ? c.inner() : s;
    }

    public int height() {
        return shown().size() * ROW;
    }

    public boolean isEmpty() {
        return schema.isEmpty();
    }

    /** Widgets for a w-wide block at (x, y); the caller adds them to its screen. */
    public List<AbstractWidget> layout(int x, int y, int w) {
        List<AbstractWidget> out = new ArrayList<>();
        int row = y;
        for (Setting<?> s : shown()) {
            int ry = row;
            switch (drawn(s)) {
                case Setting.IntSetting i -> {
                    out.add(new CButton(x + w - 72, ry + 2, 16, 16, Component.literal("-"), b -> step(i, -i.step())));
                    out.add(new CButton(x + w - 16, ry + 2, 16, 16, Component.literal("+"), b -> step(i, i.step())));
                }
                case Setting.BoolSetting b -> {
                    out.add(new CButton(x + w - 64, ry + 2, 64, 16, onOff(b.read(values)), btn -> {
                        boolean v = !b.read(values);
                        values.add(b.id(), b.toJson(v));
                        btn.setMessage(onOff(v));
                        btn.selected(v);
                    }).selected(b.read(values)));
                }
                case Setting.ChoiceSetting c -> out.add(new CButton(x + w - 64, ry + 2, 64, 16, choice(c, c.read(values)), btn -> {
                    int next = (c.options().indexOf(c.read(values)) + 1) % c.options().size();
                    values.add(c.id(), c.toJson(c.options().get(next)));
                    btn.setMessage(choice(c, c.read(values)));
                    onChange.run();
                }));
                case Setting.Conditional<?> c -> {}
            }
            row += ROW;
        }
        this.x = x;
        this.y = y;
        this.w = w;
        return out;
    }

    private void step(Setting.IntSetting s, int delta) {
        values.add(s.id(), s.toJson(s.read(values) + delta));
    }

    private static Component onOff(boolean v) {
        return Component.translatable(v ? "options.on" : "options.off");
    }

    private static Component choice(Setting.ChoiceSetting c, String option) {
        return Component.translatable(c.label() + "." + option);
    }

    /** Labels and number values; call from the screen's render. */
    public void render(GuiGraphics g) {
        Font font = Minecraft.getInstance().font;
        int row = y;
        for (Setting<?> s : shown()) {
            g.drawString(font, Component.translatable(s.label()), x, row + 6, Style.TEXT_DIM, false);
            if (drawn(s) instanceof Setting.IntSetting i) {
                String v = i.read(values) + (i.unit().isEmpty() ? "" : " " + i.unit());
                // Centred between the - and + buttons
                g.drawString(font, v, x + w - 36 - font.width(v) / 2, row + 6, Style.TEXT, false);
            }
            row += ROW;
        }
    }
}
