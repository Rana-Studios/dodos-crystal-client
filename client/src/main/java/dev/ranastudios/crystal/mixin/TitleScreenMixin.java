package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.EssentialTitle;
import dev.ranastudios.crystal.ui.ModsScreen;
import dev.ranastudios.crystal.ui.PracticeScreen;
import dev.ranastudios.crystal.ui.TitleArrange;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.LogoRenderer;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.util.ARGB;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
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
 * Both title screens live in the one vanilla title screen as two pages: the
 * crystal-mode spring pushes the vanilla page (panorama, logo, splash, every
 * button and line) up off the screen and the crystal page in from below, flat,
 * with no fading (D-73). Toggling never switches screens. Options, Quit and the
 * crystal button are on both pages: the crystal page has its own copies (D-70).
 * The crystal button replaces the language button in both modes (language stays
 * reachable in Options); it is the one CC trace with crystal mode off. Buttons
 * other mods add (Mod Menu's "Mods") belong to the vanilla page: shown in vanilla
 * mode where that mod put them, gone in crystal mode.
 */
@Mixin(TitleScreen.class)
abstract class TitleScreenMixin extends Screen implements TitleArrange.Target {
    /** On both pages: crystal mode keeps only Practice, Multiplayer, Mods, the crystal button and these (D-70). */
    @Unique private static final Set<String> SHARED = Set.of("menu.options", "menu.quit");

    @Unique private final List<AbstractWidget> crystal$vanilla = new ArrayList<>();
    @Unique private final List<AbstractWidget> crystal$crystal = new ArrayList<>();
    @Unique private final Map<AbstractWidget, Integer> crystal$baseY = new IdentityHashMap<>();
    /** Where the crystal page's first button (Practice) is: the logo fills the space above it (D-73). */
    @Unique private int crystal$topY;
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

        // Everything vanilla or other mods put on the title screen is on the vanilla page.
        // The crystal set starts where Singleplayer is: other mods' widgets can sit
        // anywhere (Essential keeps hidden helper buttons near the top)
        int topY = height / 4 + 48;
        List<AbstractWidget> shared = new ArrayList<>();
        for (GuiEventListener child : List.copyOf(children())) {
            crystal$seen.add(child);
            if (!(child instanceof AbstractWidget w)) {
                continue;
            }
            String key = crystal$key(w);
            if ("options.language".equals(key)) {
                language = w;
                continue;
            }
            crystal$vanilla.add(w);
            if ("menu.singleplayer".equals(key)) {
                topY = w.getY();
            } else if (SHARED.contains(key)) {
                shared.add(w);
            }
        }
        crystal$topY = topY;

        int x = width / 2 - 100;
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("crystal.menu.practice"),
                b -> minecraft.setScreen(new PracticeScreen(this)))
            .bounds(x, topY, 200, 20).build()));
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("menu.multiplayer"), b ->
                minecraft.setScreen(minecraft.options.skipMultiplayerWarning ? new JoinMultiplayerScreen(this) : new SafetyScreen(this)))
            .bounds(x, topY + 24, 200, 20).build()));
        crystal$crystal.add(addRenderableWidget(Button.builder(Component.translatable("crystal.menu.mods"),
                b -> minecraft.setScreen(new ModsScreen(this)))
            .bounds(x, topY + 48, 200, 20).build()));

        // Options and Quit: the crystal page has its own, where the vanilla page has them
        for (AbstractWidget w : shared) {
            boolean options = "menu.options".equals(crystal$key(w));
            crystal$crystal.add(addRenderableWidget(Button.builder(w.getMessage(), options
                    ? b -> minecraft.setScreen(new net.minecraft.client.gui.screens.options.OptionsScreen(this, minecraft.options))
                    : b -> minecraft.stop())
                .bounds(w.getX(), w.getY(), w.getWidth(), w.getHeight()).build()));
        }

        // The crystal button, on both pages, where the language button was
        for (int page = 0; page < 2; page++) {
            SpriteIconButton toggle = SpriteIconButton.builder(Component.translatable("crystal.menu.toggle"), b -> CrystalMode.toggle(), true)
                .width(20)
                .sprite(Identifier.fromNamespaceAndPath("crystal", "icon/crystal_mode"), 15, 15)
                .build();
            toggle.setTooltip(Tooltip.create(Component.translatable("crystal.menu.toggle")));
            if (language != null) {
                toggle.setPosition(language.getX(), language.getY());
            }
            addRenderableWidget(toggle);
            (page == 0 ? crystal$vanilla : crystal$crystal).add(toggle);
        }
        if (language != null) {
            removeWidget(language);
        }
        crystal$seen.addAll(children());

        for (AbstractWidget w : crystal$vanilla) {
            crystal$baseY.put(w, w.getY());
        }
        for (AbstractWidget w : crystal$crystal) {
            crystal$baseY.put(w, w.getY());
        }
        crystal$apply(CrystalMode.progress());
    }

    // ---------------------------------------------------------------- logo and splash (M9 polish, D-65)

    @Unique
    private static final Identifier CRYSTAL$LOGO = Identifier.fromNamespaceAndPath("crystal", "textures/gui/title/logo.png");
    /** logo.png is pixel art, 256 x 37 (tools/make_title_art.py, D-66), drawn pixel for pixel like Minecraft's logo. */
    @Unique
    private static final int CRYSTAL$LOGO_H = 37;
    @Unique
    private static SplashRenderer crystal$version;
    @Unique
    private static Component crystal$versionText;

    /** Crystal mode: "Dodo's Crystal Client" in place of MINECRAFT / JAVA EDITION, faded with the switch. */
    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/LogoRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphics;IF)V"))
    *///?} else {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/LogoRenderer;renderLogo(Lnet/minecraft/client/gui/GuiGraphics;IF)V"))
    //?}
    private void crystal$logo(LogoRenderer logo, GuiGraphics g, int width, float alpha, Operation<Void> original) {
        float p = CrystalMode.progress();
        if (p < 1f) {
            g.pose().pushMatrix();
            g.pose().translate(0f, -p * height);
            original.call(logo, g, width, alpha);
            g.pose().popMatrix();
        }
        if (p > 0f) {
            float[] l = crystal$logoLayout();
            g.pose().pushMatrix();
            g.pose().translate(l[1], l[2] + (1f - p) * height);
            g.pose().scale(l[0], l[0]);
            g.blit(RenderPipelines.GUI_TEXTURED, CRYSTAL$LOGO, 0, 0, 0f, 0f, 256, CRYSTAL$LOGO_H, 256, CRYSTAL$LOGO_H, 256, CRYSTAL$LOGO_H,
                ARGB.white(alpha));
            g.pose().popMatrix();
        }
    }

    /** The version splash's text size against the logo's pixel size. */
    @Unique private static final float CRYSTAL$SPLASH_SIZE = 1.1f;
    /** How far the splash's raised right end reaches up into the logo picture, in logo pixels: its bottom rows are
     * only the y's tail, so the splash tucks under "nt" without touching it. */
    @Unique private static final float CRYSTAL$SPLASH_TUCK = 8f;
    @Unique private static final float CRYSTAL$SIN = (float) Math.sin(Math.PI / 9);
    @Unique private static final float CRYSTAL$COS = (float) Math.cos(Math.PI / 9);

    /**
     * The crystal logo fills the space above Practice (D-73): as big as fits between the top of the window and
     * Practice with the splash under its right end, at most 90% of the width, in whole screen pixels per logo
     * pixel so the pixel art stays sharp. {scale, x, y} of the logo's top-left corner.
     */
    @Unique
    private float[] crystal$logoLayout() {
        float margin = 8f;
        float j = crystal$splashW();
        // Splash under the logo: from its raised right end down to its lower left end (rotated 20 degrees, text 9 high)
        float below = CRYSTAL$SPLASH_SIZE * (CRYSTAL$SIN * j + 9f * CRYSTAL$COS) - CRYSTAL$SPLASH_TUCK;
        float tall = CRYSTAL$LOGO_H + below;
        float fit = Math.min(width * 0.9f / 256f, (crystal$topY - 2f * margin) / tall);
        float gui = (float) minecraft.getWindow().getGuiScale();
        float s = Math.max(1f, (float) Math.floor(fit * gui)) / gui;
        float x = Math.round((width - 256f * s) / 2f * gui) / gui;
        float y = Math.round(Math.max(2f, (crystal$topY - tall * s) / 2f) * gui) / gui;
        return new float[] {s, x, y};
    }

    @Unique
    private float crystal$splashW() {
        return crystal$versionText == null ? 36f : font.width(crystal$versionText);
    }

    /** Crystal mode: the version as the yellow splash ("v0.1.0"), faded with the switch. */
    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/SplashRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/client/gui/Font;F)V"))
    *///?} else {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/SplashRenderer;render(Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/client/gui/Font;F)V"))
    //?}
    private void crystal$splash(SplashRenderer splash, GuiGraphics g, int width, Font font, float alpha, Operation<Void> original) {
        float p = CrystalMode.progress();
        if (p < 1f) {
            g.pose().pushMatrix();
            g.pose().translate(0f, -p * height);
            original.call(splash, g, width, font, alpha);
            g.pose().popMatrix();
        }
        if (p > 0f) {
            if (crystal$version == null) {
                String v = FabricLoader.getInstance().getModContainer("crystal").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");
                // "0.1.0+1.21.11": the jar's Minecraft version (M10) isn't part of what players see
                int plus = v.indexOf('+');
                if (plus > 0) {
                    v = v.substring(0, plus);
                }
                crystal$versionText = Component.literal("v" + v).withStyle(ChatFormatting.YELLOW);
                crystal$version = new SplashRenderer(crystal$versionText);
            }
            // Under the logo's right end, its raised end just touching the logo's bottom edge, sized with the logo
            // (D-73). Vanilla draws it at (width / 2 + 123, 69) at 1.8 x 100 / (text + 32), pulsing 1.8 to 1.7:
            // moved and rescaled from there, keeping the pulse
            float[] l = crystal$logoLayout();
            float s = l[0];
            float j = crystal$splashW();
            float k = CRYSTAL$SPLASH_SIZE * s;
            float right = l[1] + 256f * s;
            float bottom = l[2] + CRYSTAL$LOGO_H * s;
            float cx = right - k * (j / 2f * CRYSTAL$COS + 8f * CRYSTAL$SIN);
            float cy = bottom + k * (CRYSTAL$SIN * j / 2f + 8f * CRYSTAL$COS) - CRYSTAL$SPLASH_TUCK * s;
            float f = k * (j + 32f) / 180f;
            g.pose().pushMatrix();
            g.pose().translate(cx, cy + (1f - p) * height);
            g.pose().scale(f, f);
            g.pose().translate(-(width / 2f + 123f), -69f);
            original.call(crystal$version, g, width, font, alpha);
            g.pose().popMatrix();
        }
    }

    /** Crystal mode: the version line in the bottom-left corner fades out in place (D-70). */
    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphics;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"))
    *///?} else {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V"))
    //?}
    private void crystal$versionLine(GuiGraphics g, Font font, String text, int x, int y, int colour, Operation<Void> original) {
        // On the vanilla page: pushed up with it
        float p = CrystalMode.progress();
        if (p < 1f) {
            original.call(g, font, text, x, y - Math.round(p * height), colour);
        }
    }

    //? if >=26.1 {
    /*@Inject(method = "extractRenderState", at = @At("HEAD"))
    *///?} else {
    @Inject(method = "render", at = @At("HEAD"))
    //?}
    private void crystal$animate(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        crystal$apply(CrystalMode.progress());
    }

    @Unique
    private void crystal$apply(float p) {
        // Widgets other mods add later (Essential's notice badges, once its
        // notifications arrive) belong to the vanilla set too
        for (GuiEventListener child : children()) {
            if (crystal$seen.add(child) && child instanceof AbstractWidget w) {
                crystal$vanilla.add(w);
                crystal$baseY.put(w, w.getY());
            }
        }
        // Two flat pages: the vanilla one p of a screen up, the crystal one right under it
        int up = Math.round(p * height);
        for (AbstractWidget w : crystal$vanilla) {
            crystal$place(w, crystal$baseY.get(w) - up);
        }
        for (AbstractWidget w : crystal$crystal) {
            crystal$place(w, crystal$baseY.get(w) + height - up);
        }
        // Essential draws its title UI itself, badges included, and can't move with the page: off as soon as it moves
        // (and on every other screen while crystal mode is on: GameRendererMixin, D-73)
        EssentialTitle.update(p > 0f);
    }

    @Unique
    private void crystal$place(AbstractWidget w, int y) {
        w.setY(y);
        // Off the screen: can't be hovered, focused or narrated
        w.visible = y + w.getHeight() > 0 && y < height;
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
