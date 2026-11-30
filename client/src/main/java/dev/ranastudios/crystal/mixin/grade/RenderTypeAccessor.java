package dev.ranastudios.crystal.mixin.grade;

//? if >=26.1 {
/*import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/^* Keep-colour twins of render types (render.grade.Keep): same setup, another name. ^/
@Mixin(RenderType.class)
public interface RenderTypeAccessor {
    @Accessor("name")
    String crystal$name();

    @Accessor("state")
    RenderSetup crystal$state();

    @Invoker("create")
    static RenderType crystal$create(String name, RenderSetup setup) {
        throw new AssertionError();
    }
}
*///?}
