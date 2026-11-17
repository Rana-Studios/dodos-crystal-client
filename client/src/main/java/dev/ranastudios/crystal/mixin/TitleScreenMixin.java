package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.EssentialTitle;
import dev.ranastudios.crystal.ui.PracticeScreen;
import dev.ranastudios.crystal.ui.TitleArrange;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlainTextButton;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Both button sets live in the one vanilla title screen; the crystal-mode spring
 * slides one set out and the other in, so toggling never switches screens. The
 * bottom row (Options, Quit, Accessibility) and the copyright line belong to both
 * sets and stay put. The crystal button replaces the language button in both
 * modes (language stays reachable in Options); it is the one CC trace with
 * crystal mode off. Buttons other mods add (Mod Menu's "Mods") belong to the
 * vanilla set: shown in vanilla mode where that mod put them, hidden in crystal
 * mode.
 */
@Mixin(TitleScreen.class)
abstract class TitleScreenMixin extends Screen implements TitleArrange.Target {
    /** How far a button set travels while fading, in GUI pixels. */
    @Unique private static final int SLIDE = 24;
    @Unique private static final Set<String> SHARED = Set.of("menu.options", "menu.quit", "options.accessibility",
        "accessibility.onboarding.accessibility.button");
    @Unique private static final Component SOON = Component.translatable("crystal.menu.soon");

    @Unique private final List<AbstractWidget> crystal$vanilla = new ArrayList<>();
    @Unique private final List<AbstractWidget> crystal$crystal = new ArrayList<>();
    @Unique private final Map<AbstractWidget, Integer> crystal$baseY = new IdentityHashMap<>();
    /** Every widget already sorted (or deliberately left alone), so late arrivals are spotted. */
    @Unique private final Set<GuiEventListener> crystal$seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());

    private TitleScreenMixin() {
        super(Component.empty());
    }

    /** Runs after init and after every mod's after-init listener (see TitleArrange). */
    @Override
    public void crystal$arrange() {
        crystal$vanilla.clear();
        crystal$crystal.clear();
        crystal$baseY.clear();
        crystal$seen.clear();
        AbstractWidget language = null;

        // Everything vanilla or other mods put on the title screen slides out,
        // except the shared bottom row and the copyright line
        // The crystal set starts where Singleplayer is: other mods' widgets can sit
        // anywhere (Essential keeps hidden helper buttons near the top)
        int topY = height / 4 + 48;
        for (GuiEventListener child : List.copyOf(children())) {
            crystal$seen.add(child);
            if (!(child instanceof AbstractWidget w) || w instanceof PlainTextButton) {
                continue;
            }
            String key = crystal$key(w);
            if ("options.language".equals(key)) {
                language = w;
            } else if (!SHARED.contains(key)) {
                crystal$vanilla.add(w);
                if ("menu.singleplayer".equals(key)) {
                    topY = w.getY();
                }
            }
        }

        int x = width / 2 - 100;
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("crystal.menu.practice"),
                b -> minecraft.setScreen(new PracticeScreen(this)))
            .bounds(x, topY, 200, 20).build()));
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("menu.multiplayer"), b ->
                minecraft.setScreen(minecraft.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this)))
            .bounds(x, topY + 24, 200, 20).build()));
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("crystal.menu.mods"), b -> {})
            .bounds(x, topY + 48, 200, 20).tooltip(Tooltip.create(SOON)).build()));
        crystal$crystal.get(2).active = false;

        SpriteIconButton toggle = SpriteIconButton.builder(Component.translatable("crystal.menu.toggle"), b -> CrystalMode.toggle(), true)
            .width(20)
            .sprite(Identifier.fromNamespaceAndPath("crystal", "icon/crystal_mode"), 15, 15)
            .build();
        toggle.setTooltip(Tooltip.create(Component.translatable("crystal.menu.toggle")));
        if (language != null) {
            toggle.setPosition(language.getX(), language.getY());
            removeWidget(language);
        }
        addRenderableWidget(toggle);
        crystal$seen.addAll(crystal$crystal);
        crystal$seen.add(toggle);

        for (AbstractWidget w : crystal$vanilla) {
            crystal$baseY.put(w, w.getY());
        }
        for (AbstractWidget w : crystal$crystal) {
            crystal$baseY.put(w, w.getY());
        }
        crystal$apply(CrystalMode.progress());
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void crystal$animate(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        crystal$apply(CrystalMode.progress());
    }

    @Unique
    private void crystal$apply(float p) {
        // Widgets other mods add later (Essential's notice badges, once its
        // notifications arrive) belong to the vanilla set too
        for (GuiEventListener child : children()) {
            if (crystal$seen.add(child) && child instanceof AbstractWidget w && !(w instanceof PlainTextButton)
                && !SHARED.contains(crystal$key(w))) {
                crystal$vanilla.add(w);
                crystal$baseY.put(w, w.getY());
            }
        }
        for (AbstractWidget w : crystal$vanilla) {
            crystal$place(w, crystal$baseY.get(w) - Math.round(p * SLIDE), 1.0f - p);
        }
        for (AbstractWidget w : crystal$crystal) {
            crystal$place(w, crystal$baseY.get(w) + Math.round((1.0f - p) * SLIDE), p);
        }
        // Essential draws its title UI itself, badges included: off with the vanilla set
        EssentialTitle.update(1.0f - p <= 0.01f);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void crystal$restoreEssential(CallbackInfo ci) {
        EssentialTitle.update(false);
    }

    @Unique
    private static void crystal$place(AbstractWidget w, int y, float alpha) {
        w.setY(y);
        w.setAlpha(alpha);
        // Hidden widgets can't be hovered, focused or narrated
        w.visible = alpha > 0.01f;
    }

    @Unique
    private static String crystal$key(AbstractWidget w) {
        return w.getMessage().getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void crystal$blockClicksWhileMoving(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (CrystalMode.animating()) {
            cir.setReturnValue(false);
        }
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == CrystalMode.toggleKey()) {
            // Works mid-animation too: the spring reverses from where it is
            CrystalMode.toggle();
            return true;
        }
        return super.keyPressed(event);
    }
}
