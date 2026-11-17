package dev.ranastudios.crystal.mixin.grade;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {
    @Accessor("entityRenderDispatcher")
    EntityRenderDispatcher crystal$entityRenderDispatcher();

    @Accessor("submitNodeStorage")
    SubmitNodeStorage crystal$submitNodeStorage();

    @Accessor("featureRenderDispatcher")
    FeatureRenderDispatcher crystal$featureRenderDispatcher();

    @Accessor("levelRenderState")
    LevelRenderState crystal$levelRenderState();

    @Accessor("renderBuffers")
    RenderBuffers crystal$renderBuffers();
}
