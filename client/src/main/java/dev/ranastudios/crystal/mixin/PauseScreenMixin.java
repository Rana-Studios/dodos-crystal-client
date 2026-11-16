package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.ui.DrillScreen;
import dev.ranastudios.crystal.ui.KitsScreen;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Crystal mode Esc menu: Give Feedback → Kits, Report Bugs → Drill, Open to
 * LAN → Invite Friends, in the same slots. Off mode: untouched.
 */
@Mixin(PauseScreen.class)
abstract class PauseScreenMixin extends Screen {

    private PauseScreenMixin() {
        super(Component.empty());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void crystal$replaceButtons(CallbackInfo ci) {
        if (!CrystalMode.on()) {
            return;
        }
        for (GuiEventListener child : List.copyOf(children())) {
            if (!(child instanceof AbstractWidget w) || !(w.getMessage().getContents() instanceof TranslatableContents t)) {
                continue;
            }
            switch (t.getKey()) {
                case "menu.sendFeedback", "menu.feedback" -> crystal$swap(w, Component.translatable("crystal.pause.kits"),
                    () -> minecraft.setScreen(new KitsScreen(this)), null);
                case "menu.reportBugs" -> crystal$swap(w, Component.translatable("crystal.pause.drill"),
                    PracticeWorlds.playing() != null ? () -> minecraft.setScreen(new DrillScreen(this)) : null,
                    Component.translatable("crystal.pause.drill.none"));
                case "menu.shareToLan" -> crystal$swap(w, Component.translatable("crystal.pause.invite"), null,
                    Component.translatable("crystal.soon.invite"));
                default -> {}
            }
        }
    }

    /** Same slot, new label; null action = greyed out with {@code why} as the tooltip. */
    @Unique
    private void crystal$swap(AbstractWidget old, Component label, Runnable action, Component why) {
        Button b = Button.builder(label, btn -> {
                if (action != null) {
                    action.run();
                }
            })
            .bounds(old.getX(), old.getY(), old.getWidth(), old.getHeight())
            .build();
        if (action == null) {
            b.active = false;
            b.setTooltip(Tooltip.create(why));
        }
        removeWidget(old);
        addRenderableWidget(b);
    }
}
