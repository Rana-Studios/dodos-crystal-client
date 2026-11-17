package dev.ranastudios.crystal.render.compat.sodium;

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
