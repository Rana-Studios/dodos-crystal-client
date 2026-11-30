package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.render.compat.SodiumCompat;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** CC's mixins into Sodium apply only with a Sodium they fit (M9, D-61): without it the game still starts. */
public final class CrystalMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return !mixinClassName.contains(".mixin.sodium.") || SodiumCompat.usable();
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    /** Mixins for one Minecraft version only (M10, D-68): their classes exist only in that version's build. */
    @Override
    public List<String> getMixins() {
        // Mixin skips shouldApplyMixin for the mixins listed here, so the Sodium ones are only listed with a Sodium they
        // fit: a missing target class would stop the game from starting (a first launch, before the pack is downloaded)
        boolean sodium = SodiumCompat.usable();
        //? if >=26.1 {
        /*List<String> all = new java.util.ArrayList<>(List.of("grade.PreparedRenderTypeMixin", "grade.RenderTypeAccessor",
            "render.TotemPopMixin", "ui.GuiGraphicsAccessor"));
        if (sodium) {
            all.addAll(List.of("sodium.ShaderChunkRendererMixin", "sodium.DefaultChunkRendererMixin"));
        }
        return all;
        *///?} else {
        return sodium ? List.of("sodium.DefaultShaderInterfaceMixin", "sodium.ShaderLoaderMixin") : List.of();
        //?}
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
