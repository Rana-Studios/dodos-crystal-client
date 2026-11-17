package dev.ranastudios.crystal.mixin.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.ui.MenuGrey;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Crystal mode: other mods' full-screen menu backgrounds fade to grey (MenuGrey, D-46). */
@Mixin(GuiGraphics.class)
abstract class GuiGraphicsGreyMixin {
    private static final String BLIT = "blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V";

    @ModifyVariable(method = BLIT, at = @At("HEAD"), argsOnly = true)
    private RenderPipeline crystal$greyPipeline(RenderPipeline pipeline, RenderPipeline same, Identifier texture,
                                                int x, int y, float u, float v, int w, int h) {
        return MenuGrey.applies((GuiGraphics) (Object) this, pipeline, texture, x, y, w, h) ? MenuGrey.GREY : pipeline;
    }

    @ModifyVariable(method = BLIT, at = @At("HEAD"), argsOnly = true, ordinal = 8)
    private int crystal$greyAmount(int colour, RenderPipeline pipeline, Identifier texture,
                                   int x, int y, float u, float v, int w, int h) {
        return MenuGrey.applies((GuiGraphics) (Object) this, pipeline, texture, x, y, w, h) ? MenuGrey.colour(colour) : colour;
    }
}
