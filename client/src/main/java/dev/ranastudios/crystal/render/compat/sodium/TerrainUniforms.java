package dev.ranastudios.crystal.render.compat.sodium;

//? if >=26.1 {
/*import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import net.minecraft.client.renderer.MappableRingBuffer;

import java.nio.ByteBuffer;

/^*
 * Sodium 0.9 (Minecraft 26.1+): TerrainSaturation's values reach the terrain shaders as a uniform block of CC's own,
 * CrystalTerrain, since 26.1's renderer has no loose uniforms. Its layout is added to Sodium's terrain pipelines and
 * the block is bound next to Sodium's own globals (mixins sodium.ShaderChunkRendererMixin and DefaultChunkRendererMixin). Touches Sodium only through
 * those mixins: call only when SodiumCompat.usable().
 ^/
public final class TerrainUniforms {
    /^* std140 size of the block in TerrainSaturation.UNIFORMS_09. ^/
    private static final int SIZE = 544;
    public static final BindGroupLayout LAYOUT = BindGroupLayout.builder().withUniform(TerrainSaturation.BLOCK, UniformType.UNIFORM_BUFFER).build();

    private static MappableRingBuffer ring;
    private static GpuBufferSlice slice;
    private static final float[] grade = new float[4];

    private TerrainUniforms() {}

    /^* This frame's values, written on first use in the frame. ^/
    public static GpuBufferSlice slice() {
        if (slice == null) {
            if (ring == null) {
                ring = new MappableRingBuffer(() -> "Crystal terrain", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, SIZE);
            }
            GpuBuffer buffer = ring.currentBuffer();
            try (GpuBufferSlice.MappedView view = buffer.map(false, true)) {
                write(view.data());
            }
            slice = buffer.slice(0L, SIZE);
        }
        return slice;
    }

    private static void write(ByteBuffer b) {
        TerrainSaturation.grade(grade);
        int n = TerrainSaturation.count();
        b.position(0);
        Std140Builder.intoBuffer(b).putVec4(grade[0], grade[1], grade[2], grade[3]).putInt(n);
        float[] rects = TerrainSaturation.rects();
        float[] info = TerrainSaturation.info();
        b.position(32);
        Std140Builder r = Std140Builder.intoBuffer(b);
        for (int i = 0; i < TerrainSaturation.MAX; i++) {
            r.putVec4(rects[i * 4], rects[i * 4 + 1], rects[i * 4 + 2], rects[i * 4 + 3]);
        }
        b.position(288);
        Std140Builder f = Std140Builder.intoBuffer(b);
        for (int i = 0; i < TerrainSaturation.MAX; i++) {
            f.putVec4(info[i * 4], info[i * 4 + 1], info[i * 4 + 2], info[i * 4 + 3]);
        }
    }

    public static void endFrame() {
        if (ring != null && slice != null) {
            ring.rotate();
        }
        slice = null;
    }
}
*///?}
