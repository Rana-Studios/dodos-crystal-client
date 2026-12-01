package dev.ranastudios.crystal.render.preview;

import com.mojang.blaze3d.platform.NativeImage;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mixin.preview.SpriteContentsAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import java.util.HashMap;
import java.util.Map;

/**
 * Block faces for the Crystal Options preview. Accent blocks are made on
 * the CPU with the terrain shader's maths (accent recolour and face
 * styles); ordinary blocks keep their own colours here, because the preview
 * greys them with the world's own shaders (PreviewRenderer). Faces are 64
 * pixels across, so thin face-style lines like the grid show. Rebuilt when a
 * setting changes.
 */
public final class PreviewTextures {
    public enum Face {
        STONE("block/stone", Kind.GREY),
        GRASS("block/grass_block_top", Kind.GRASS),
        RED_WOOL("block/red_wool", Kind.GREY),
        BLUE_WOOL("block/blue_wool", Kind.GREY),
        OBSIDIAN("block/obsidian", Kind.STYLED_CRYSTAL),
        GLOWSTONE("block/glowstone", Kind.STYLED_ANCHOR),
        ANCHOR_SIDE("block/respawn_anchor_side4", Kind.RECOLOUR_ANCHOR),
        ANCHOR_TOP("block/respawn_anchor_top", Kind.ANCHOR_TOP),
        ANCHOR_BOTTOM("block/respawn_anchor_bottom", Kind.RECOLOUR_ANCHOR);

        final String sprite;
        final Kind kind;

        Face(String sprite, Kind kind) {
            this.sprite = sprite;
            this.kind = kind;
        }

        public Identifier id() {
            return Identifier.fromNamespaceAndPath("crystal", "preview/" + name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    enum Kind { GREY, GRASS, STYLED_CRYSTAL, STYLED_ANCHOR, RECOLOUR_ANCHOR, ANCHOR_TOP }

    private static final Map<Face, DynamicTexture> textures = new HashMap<>();
    /** Pixels per face side: 16-pixel textures are upscaled so styles drawn between texels show. */
    private static final int SIZE = 64;
    private static int builtFor = -1;

    private PreviewTextures() {}

    /** Makes sure every face is current; call before drawing the preview. */
    public static void refresh() {
        int rev = CrystalConfig.revision();
        if (rev == builtFor && !textures.isEmpty()) {
            return;
        }
        builtFor = rev;
        TextureAtlas atlas;
        try {
            atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        } catch (RuntimeException e) {
            return;
        }
        for (Face f : Face.values()) {
            TextureAtlasSprite sprite = atlas.getSprite(Identifier.withDefaultNamespace(f.sprite));
            NativeImage src = ((SpriteContentsAccessor) sprite.contents()).crystal$image();
            int w = src.getWidth(), h = Math.min(src.getHeight(), w);
            NativeImage out = new NativeImage(SIZE, SIZE, false);
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE; x++) {
                    int texel = src.getPixel(x * w / SIZE, y * h / SIZE);
                    out.setPixel(x, y, shade(f.kind, texel, (x + 0.5f) / SIZE, (y + 0.5f) / SIZE));
                }
            }
            DynamicTexture tex = textures.get(f);
            if (tex == null) {
                tex = new DynamicTexture(() -> "Crystal preview " + f, out);
                textures.put(f, tex);
                Minecraft.getInstance().getTextureManager().register(f.id(), tex);
            } else {
                tex.setPixels(out);
                tex.upload();
            }
        }
    }

    private static int shade(Kind kind, int argb, float u, float v) {
        float r = ARGB.red(argb) / 255f, g = ARGB.green(argb) / 255f, b = ARGB.blue(argb) / 255f;
        int a = ARGB.alpha(argb);
        if (kind == Kind.GRASS) {
            // The grass top is grey in the texture and tinted by the biome; use plains green
            r *= 0.57f;
            g *= 0.74f;
            b *= 0.35f;
        }
        boolean crystalAccent = kind == Kind.STYLED_CRYSTAL;
        int accent = Settings.rgb(CrystalConfig.s(crystalAccent ? Settings.ACCENT_CRYSTAL : Settings.ACCENT_ANCHOR));
        float[] c;
        if (kind == Kind.GREY || kind == Kind.GRASS) {
            // Greyed by the shader, exactly as in the world
            c = new float[]{r, g, b};
        } else if (accent == 0) {
            c = new float[]{r, g, b};
        } else {
            // Anchor face like obsidian (D-73), as the terrain shader does it
            boolean anchorFace = kind == Kind.RECOLOUR_ANCHOR && CrystalConfig.on(Settings.ANCHOR_FACE)
                && "pips".equals(CrystalConfig.s(Settings.ANCHOR_MODEL));
            float level = kind == Kind.STYLED_CRYSTAL ? 0.42f : anchorFace ? 0.5f : 1f;
            float ar = ARGB.red(accent) / 255f * level, ag = ARGB.green(accent) / 255f * level, ab = ARGB.blue(accent) / 255f * level;
            String style = CrystalConfig.s(Settings.BLOCK_FACE);
            boolean styled = (kind == Kind.STYLED_CRYSTAL || kind == Kind.STYLED_ANCHOR || anchorFace) && !"vanilla".equals(style);
            if (styled) {
                float k = switch (style) {
                    case "flat" -> 1f;
                    case "grid" -> bevel(u, v) * grid(u, v);
                    default -> bevel(u, v);
                };
                c = new float[]{ar * k, ag * k, ab * k};
            } else if (kind == Kind.ANCHOR_TOP && "pips".equals(CrystalConfig.s(Settings.ANCHOR_MODEL))) {
                float k = 0.28f * bevel(u, v);
                c = new float[]{ar * k, ag * k, ab * k};
            } else {
                float l = luma(r, g, b), la = Math.max(luma(ar, ag, ab), 0.05f);
                float s = l / la * 1.1f;
                c = new float[]{Math.min(1, ar * s), Math.min(1, ag * s), Math.min(1, ab * s)};
            }
        }
        // Clamped like the shader's output: a bevel highlight goes past 1, and past 255 one channel would spill into the next
        return ARGB.color(a, channel(c[0]), channel(c[1]), channel(c[2]));
    }

    private static int channel(float v) {
        return Math.clamp(Math.round(v * 255), 0, 255);
    }

    private static float luma(float r, float g, float b) {
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    /** Same as crystal_bevel in the terrain shader. */
    private static float bevel(float u, float v) {
        float edge = Math.min(Math.min(u, 1 - u), Math.min(v, 1 - v));
        float t = Math.clamp(edge / 0.14f, 0f, 1f);
        float b = 1f - t * t * (3 - 2 * t);
        boolean topOrLeft = Math.min(u, v) < Math.min(1 - u, 1 - v);
        return 1f + b * (topOrLeft ? 0.30f : -0.30f);
    }

    private static float grid(float u, float v) {
        float gx = Math.abs((u * 4f) % 1f - 0.5f), gy = Math.abs((v * 4f) % 1f - 0.5f);
        float m = Math.max(gx, gy);
        float t = Math.clamp((m - 0.44f) / 0.06f, 0f, 1f);
        return 1f - 0.16f * t * t * (3 - 2 * t);
    }
}
