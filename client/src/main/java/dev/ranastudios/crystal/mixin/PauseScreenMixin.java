package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.ui.DrillScreen;
import dev.ranastudios.crystal.ui.KitsScreen;
import dev.ranastudios.crystal.ui.ModsScreen;
import dev.ranastudios.crystal.ui.Style;
import dev.ranastudios.crystal.ui.TitleArrange;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Crystal mode Esc menu: Give Feedback → Kits, Report Bugs → Drill, in the
 * same slots; Open to LAN stays vanilla's (D-60). Options → Mods (CC's Mods
 * screen), with a small gear just left of it that opens Options; Mod Menu's own
 * button is taken out and every button goes back where vanilla put it (D-73).
 * Off mode: untouched.
 */
@Mixin(PauseScreen.class)
abstract class PauseScreenMixin extends Screen implements TitleArrange.Target {
    /** Where vanilla put each button, before other mods' after-init listeners (Mod Menu) moved them. */
    @Unique private final Map<AbstractWidget, int[]> crystal$vanilla = new IdentityHashMap<>();

    private PauseScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void crystal$replaceButtons(CallbackInfo ci) {
        crystal$vanilla.clear();
        if (!CrystalMode.on()) {
            return;
        }
        AbstractWidget feedback = null;
        AbstractWidget bugs = null;
        AbstractWidget modMenu = null;
        for (GuiEventListener child : List.copyOf(children())) {
            if (!(child instanceof AbstractWidget w)) {
                continue;
            }
            String key = crystal$key(w);
            if (key.equals("menu.sendFeedback") || key.equals("menu.feedback")) {
                feedback = w;
            } else if (key.equals("menu.reportBugs")) {
                bugs = w;
            } else if (crystal$modMenu(w)) {
                // Mod Menu puts its button in the grid before this runs, in Give Feedback's slot (or both slots)
                if (modMenu == null || w.getWidth() > modMenu.getWidth()) {
                    modMenu = w;
                }
                removeWidget(w);
            }
        }
        int[] kits = feedback != null ? new int[] {feedback.getX(), feedback.getY(), feedback.getWidth(), feedback.getHeight()} : null;
        int[] drill = bugs != null ? new int[] {bugs.getX(), bugs.getY(), bugs.getWidth(), bugs.getHeight()} : null;
        if (modMenu != null && modMenu.getWidth() > 20) {
            int x = modMenu.getX();
            int y = modMenu.getY();
            int h = modMenu.getHeight();
            if (kits == null && drill != null && drill[1] == y) {
                kits = new int[] {x, y, drill[0] - 8 - x, h};
            } else if (kits == null && drill == null) {
                int half = (modMenu.getWidth() - 8) / 2;
                kits = new int[] {x, y, half, h};
                drill = new int[] {x + modMenu.getWidth() - half, y, half, h};
            } else if (kits == null) {
                kits = new int[] {x, y, modMenu.getWidth(), h};
            }
        }
        if (feedback != null) {
            removeWidget(feedback);
        }
        if (bugs != null) {
            removeWidget(bugs);
        }
        if (kits != null) {
            crystal$add(kits, Component.translatable("crystal.pause.kits"), () -> minecraft.setScreen(new KitsScreen(this)), null);
        }
        if (drill != null) {
            crystal$add(drill, Component.translatable("crystal.pause.drill"),
                PracticeWorlds.playing() != null ? () -> minecraft.setScreen(new DrillScreen(this)) : null,
                Component.translatable("crystal.pause.drill.none"));
        }
        for (GuiEventListener child : children()) {
            if (child instanceof AbstractWidget w) {
                crystal$vanilla.put(w, new int[] {w.getX(), w.getY()});
            }
        }
    }

    /** After every mod's after-init listener (see TitleArrange): Mod Menu's button out, Options → Mods and a gear. */
    @Override
    public void crystal$arrange() {
        if (!CrystalMode.on() || crystal$vanilla.isEmpty()) {
            return;
        }
        AbstractWidget options = null;
        for (GuiEventListener child : List.copyOf(children())) {
            if (!(child instanceof AbstractWidget w)) {
                continue;
            }
            int[] at = crystal$vanilla.get(w);
            if (at != null) {
                w.setPosition(at[0], at[1]);
                if ("menu.options".equals(crystal$key(w))) {
                    options = w;
                }
            } else if (crystal$modMenu(w)) {
                removeWidget(w);
            }
        }
        if (options == null) {
            return;
        }
        Button mods = Button.builder(Component.translatable("crystal.menu.mods"), b -> minecraft.setScreen(new ModsScreen(this)))
            .bounds(options.getX(), options.getY(), options.getWidth(), options.getHeight())
            .build();
        SpriteIconButton gear = SpriteIconButton.builder(Component.translatable("menu.options"),
                b -> minecraft.setScreen(new OptionsScreen(this, minecraft.options)), true)
            .width(20)
            .sprite(Style.GEAR, Style.GEAR_SIZE, Style.GEAR_SIZE)
            .build();
        gear.setPosition(options.getX() - 24, options.getY());
        gear.setTooltip(Tooltip.create(Component.translatable("menu.options")));
        removeWidget(options);
        addRenderableWidget(mods);
        addRenderableWidget(gear);
    }

    /** A button at {x, y, width, height}; null action = greyed out with {@code why} as the tooltip. */
    @Unique
    private void crystal$add(int[] at, Component label, Runnable action, Component why) {
        Button b = Button.builder(label, btn -> {
                if (action != null) {
                    action.run();
                }
            })
            .bounds(at[0], at[1], at[2], at[3])
            .build();
        if (action == null) {
            b.active = false;
            b.setTooltip(Tooltip.create(why));
        }
        addRenderableWidget(b);
    }

    @Unique
    private static boolean crystal$modMenu(AbstractWidget w) {
        return crystal$key(w).startsWith("modmenu.") || w.getClass().getName().startsWith("com.terraformersmc.modmenu.");
    }

    @Unique
    private static String crystal$key(AbstractWidget w) {
        return w.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }
}
