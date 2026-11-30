package dev.ranastudios.crystal.render.compat.sodium;

// Sodium 0.6-0.8 (Minecraft 1.21.x) only: Sodium 0.9 for 26.1 has no GL shader classes (M10, D-68)
//? if <26.1 {

import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniform;
import org.lwjgl.opengl.GL20C;

/** A vec4 array uniform; sets the first n elements from a flat float array. */
public final class GlUniformVec4Array extends GlUniform<float[]> {
    public GlUniformVec4Array(int index) {
        super(index);
    }

    @Override
    public void set(float[] value) {
        GL20C.glUniform4fv(index, value);
    }
}
//?}
