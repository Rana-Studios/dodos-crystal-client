package dev.ranastudios.crystal.render.compat.sodium;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.render.AnchorPips;
import dev.ranastudios.crystal.render.grade.Grade;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;

import java.util.List;

/**
 * Terrain grading, patched into Sodium's terrain shaders (DESIGN §Visuals,
 * D-05, D-34). Terrain is greyed here and nowhere else; accent blocks
 * (obsidian, respawn anchors, glowstone) get their accent colour and face
 * style here too.
 *
 * <p>Accent blocks are found by where their textures sit in the block
 * atlas: the vertex shader tests each vertex's texture coordinate against a
 * short list of sprite rectangles once and passes the result on, so the
 * fragment shader does no searching and Sodium's chunk data is untouched.
 * Face styles are drawn from the position inside the sprite, so switching
 * them is instant, with no chunk rebuild and no geometry.
 *
 * <p>Patching is by text match on Sodium's source; if the match fails (a
 * Sodium update changed the shader) the shader is left untouched and terrain
 * stays vanilla, never broken.
 */
public final class TerrainSaturation {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String GRADE = "u_CrystalGrade";
    public static final String COUNT = "u_CrystalAccentCount";
    public static final String RECTS = "u_CrystalAccentRect";
    public static final String INFO = "u_CrystalAccentInfo";
    public static final int MAX = 16;

    // Fragment shader anchors
    private static final String F_DECLARE_AFTER = "out vec4 fragColor;";
    private static final String F_IN_AFTER = "flat in uint v_Material;";
    private static final String F_SHADE = "color *= v_Color; // Apply per-vertex color modulator";
    private static final String F_FOG = "fragColor = _linearFog(";
    // Vertex shader anchors
    private static final String V_OUT_AFTER = "flat out uint v_Material;";
    private static final String V_UV = "v_TexCoord = (_vert_tex_diffuse_coord_bias * u_TexCoordShrink) + _vert_tex_diffuse_coord; // FMA for precision";

    private static final String UNIFORMS = """

        uniform vec4 u_CrystalGrade; // x desaturate, y tint, z face style (0 vanilla, 1 flat, 2 bevel, 3 grid), w anchor pips
        uniform int u_CrystalAccentCount;
        uniform vec4 u_CrystalAccentRect[16]; // u0 v0 u1 v1 in the block atlas
        """;

    private static final String FRAGMENT_INFO = """
        uniform vec4 u_CrystalAccentInfo[16]; // rgb accent x brightness, a = kind (+10: keep vanilla colours)
        """;
    private static final String FRAGMENT_FUNCTIONS = """

        float crystal_luma(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        vec3 crystal_grey(vec3 c) {
            if (u_CrystalGrade.x <= 0.0) {
                return c;
            }
            vec3 g = vec3(crystal_luma(c)) * (vec3(1.0) + u_CrystalGrade.y * vec3(0.06, 0.0, -0.08));
            return mix(c, g, u_CrystalGrade.x);
        }

        // Soft bevel: shading only, lit from the top left; never geometry
        float crystal_bevel(vec2 p) {
            float edge = min(min(p.x, 1.0 - p.x), min(p.y, 1.0 - p.y));
            float b = 1.0 - smoothstep(0.0, 0.14, edge);
            bool topOrLeft = min(p.x, p.y) < min(1.0 - p.x, 1.0 - p.y);
            return 1.0 + b * (topOrLeft ? 0.30 : -0.30);
        }

        vec3 crystal_face(vec3 accent, vec2 p) {
            float style = u_CrystalGrade.z;
            if (style < 1.5) {
                return accent;
            }
            if (style < 2.5) {
                return accent * crystal_bevel(p);
            }
            vec2 g = abs(fract(p * 4.0) - 0.5);
            float line = smoothstep(0.44, 0.5, max(g.x, g.y));
            return accent * (1.0 - 0.16 * line) * crystal_bevel(p);
        }

        // The texture's light and dark kept, its hue replaced by the accent
        vec3 crystal_recolour(vec3 tex, vec3 accent) {
            float l = crystal_luma(tex);
            float la = max(crystal_luma(accent), 0.05);
            return clamp(accent * (l / la) * 1.1, 0.0, 1.0);
        }

        vec4 crystal_terrain(vec4 tex, vec4 shade) {
            int i = v_CrystalAccent;
            if (i < 0) {
                return vec4(crystal_grey((tex * shade).rgb), tex.a * shade.a);
            }
            vec4 info = u_CrystalAccentInfo[i];
            if (info.a >= 9.5) {
                return tex * shade; // accent "vanilla": the block's own colours, never greyed
            }
            vec4 r = u_CrystalAccentRect[i];
            vec2 p = clamp((v_TexCoord - r.xy) / max(r.zw - r.xy, vec2(1e-6)), 0.0, 1.0);
            vec3 c;
            if (info.a < 0.5 && u_CrystalGrade.z > 0.5) {
                c = crystal_face(info.rgb, p);
            } else if (info.a > 1.5 && u_CrystalGrade.w > 0.5) {
                c = info.rgb * 0.28 * crystal_bevel(p); // anchor top: plain face, CC's pips are drawn over it
            } else {
                c = crystal_recolour(tex.rgb, info.rgb);
            }
            return vec4(c, tex.a) * shade;
        }
        """;

    private static final String VERTEX_OUT = "\nflat out int v_CrystalAccent;";
    private static final String VERTEX_FUNCTIONS = """

        
        int crystal_accent(vec2 uv) {
            for (int i = 0; i < u_CrystalAccentCount; i++) {
                vec4 r = u_CrystalAccentRect[i];
                if (uv.x > r.x && uv.x < r.z && uv.y > r.y && uv.y < r.w) {
                    return i;
                }
            }
            return -1;
        }
        """;

    /** Bench only (Autopilot): forces terrain saturation (1 = vanilla); negative = use the settings. */
    public static volatile float saturation = -1f;

    private static boolean patchedFragment;
    private static boolean patchedVertex;

    // CPU side: rebuilt when the atlas, the mode or a setting changes
    private static final float[] rects = new float[MAX * 4];
    private static final float[] info = new float[MAX * 4];
    private static int count;
    private static Object atlasSeen;
    private static int revisionSeen = -1;
    private static boolean modeSeen;

    private record Accent(String sprite, boolean crystalAccent, float level, int kind) {}

    private static final List<Accent> ACCENTS = List.of(
        new Accent("block/obsidian", true, 0.42f, 0),
        new Accent("block/glowstone", false, 1.0f, 0),
        new Accent("block/respawn_anchor_side0", false, 1.0f, 1),
        new Accent("block/respawn_anchor_side1", false, 1.0f, 1),
        new Accent("block/respawn_anchor_side2", false, 1.0f, 1),
        new Accent("block/respawn_anchor_side3", false, 1.0f, 1),
        new Accent("block/respawn_anchor_side4", false, 1.0f, 1),
        new Accent("block/respawn_anchor_bottom", false, 1.0f, 1),
        new Accent("block/respawn_anchor_top", false, 1.0f, 2),
        new Accent("block/respawn_anchor_top_off", false, 1.0f, 2));

    private TerrainSaturation() {}

    public static boolean patched() {
        return patchedFragment && patchedVertex;
    }

    // ------------------------------------------------------------------ source patches

    public static String patchFragment(String source) {
        if (Boolean.getBoolean("crystal.bench.nopatch")) {
            return source;
        }
        if (!once(source, F_DECLARE_AFTER) || !once(source, F_IN_AFTER) || !once(source, F_SHADE) || !once(source, F_FOG)) {
            LOGGER.warn("Crystal: Sodium terrain fragment shader changed shape; terrain desaturation and accents disabled");
            return source;
        }
        String s = source;
        s = s.replace(F_IN_AFTER, F_IN_AFTER + "\nflat in int v_CrystalAccent;");
        s = s.replace(F_DECLARE_AFTER, F_DECLARE_AFTER + UNIFORMS + FRAGMENT_INFO + FRAGMENT_FUNCTIONS);
        s = s.replace(F_SHADE, "color = crystal_terrain(color, v_Color);");
        patchedFragment = true;
        return s;
    }

    public static String patchVertex(String source) {
        if (Boolean.getBoolean("crystal.bench.nopatch")) {
            return source;
        }
        if (!once(source, V_OUT_AFTER) || !once(source, V_UV)) {
            LOGGER.warn("Crystal: Sodium terrain vertex shader changed shape; terrain desaturation and accents disabled");
            return source;
        }
        String s = source;
        s = s.replace(V_OUT_AFTER, V_OUT_AFTER + VERTEX_OUT + UNIFORMS + VERTEX_FUNCTIONS);
        s = s.replace(V_UV, V_UV + "\n    v_CrystalAccent = crystal_accent(v_TexCoord);");
        patchedVertex = true;
        return s;
    }

    // Sodium 0.9 (Minecraft 26.1+): explicit varying locations, and the values arrive in a uniform block of CC's own
    // (TerrainUniforms) because 26.1's renderer has no loose uniforms
    private static final String F9_DECLARE_AFTER = "uniform sampler2D u_BlockTex; // The block texture";
    private static final String F9_IN_AFTER = "layout(location = 1) in vec2 v_TexCoord; // The interpolated block texture coordinates";
    private static final String V9_OUT_AFTER = "layout(location = 1) out vec2 v_TexCoord;";
    /** std140: grade at 0, count at 16, rects at 32, info at 288; 544 bytes (TerrainUniforms writes it). */
    public static final String BLOCK = "CrystalTerrain";
    private static final String UNIFORMS_09 = """

        layout(std140) uniform CrystalTerrain {
            vec4 u_CrystalGrade; // x desaturate, y tint, z face style (0 vanilla, 1 flat, 2 bevel, 3 grid), w anchor pips
            int u_CrystalAccentCount;
            vec4 u_CrystalAccentRect[16]; // u0 v0 u1 v1 in the block atlas
            vec4 u_CrystalAccentInfo[16]; // rgb accent x brightness, a = kind (+10: keep vanilla colours)
        };
        """;

    public static String patchFragment09(String source) {
        if (Boolean.getBoolean("crystal.bench.nopatch")) {
            return source;
        }
        if (!once(source, F9_DECLARE_AFTER) || !once(source, F9_IN_AFTER) || !once(source, F_SHADE)) {
            LOGGER.warn("Crystal: Sodium terrain fragment shader changed shape; terrain desaturation and accents disabled");
            return source;
        }
        String s = source;
        s = s.replace(F9_IN_AFTER, F9_IN_AFTER + "\nlayout(location = 4) flat in int v_CrystalAccent;");
        s = s.replace(F9_DECLARE_AFTER, F9_DECLARE_AFTER + UNIFORMS_09 + FRAGMENT_FUNCTIONS);
        s = s.replace(F_SHADE, "color = crystal_terrain(color, v_Color);");
        patchedFragment = true;
        return s;
    }

    public static String patchVertex09(String source) {
        if (Boolean.getBoolean("crystal.bench.nopatch")) {
            return source;
        }
        if (!once(source, V9_OUT_AFTER) || !once(source, V_UV)) {
            LOGGER.warn("Crystal: Sodium terrain vertex shader changed shape; terrain desaturation and accents disabled");
            return source;
        }
        String s = source;
        s = s.replace(V9_OUT_AFTER, V9_OUT_AFTER + "\nlayout(location = 4) flat out int v_CrystalAccent;" + UNIFORMS_09 + VERTEX_FUNCTIONS);
        s = s.replace(V_UV, V_UV + "\n    v_CrystalAccent = crystal_accent(v_TexCoord);");
        patchedVertex = true;
        return s;
    }

    private static boolean once(String s, String needle) {
        int i = s.indexOf(needle);
        return i >= 0 && s.indexOf(needle, i + 1) < 0;
    }

    // ------------------------------------------------------------------ uniform values

    /** x desaturate, y tint, z face style, w anchor pips. */
    public static void grade(float[] out) {
        boolean on = Grade.active();
        boolean cc = CrystalMode.on();
        out[0] = saturation >= 0f ? 1f - saturation : on ? Grade.amount() : 0f;
        out[1] = on ? Grade.tint() : 0f;
        out[2] = !cc ? 0f : switch (CrystalConfig.s(Settings.BLOCK_FACE)) {
            case "flat" -> 1f;
            case "bevel" -> 2f;
            case "grid" -> 3f;
            default -> 0f;
        };
        out[3] = cc && AnchorPips.on() ? 1f : 0f;
    }

    public static int count() {
        refresh();
        return count;
    }

    public static float[] rects() {
        return rects;
    }

    public static float[] info() {
        return info;
    }

    /** The accent list: only in crystal mode; empty means plain terrain. */
    private static void refresh() {
        Minecraft mc = Minecraft.getInstance();
        TextureAtlas atlas;
        try {
            atlas = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        } catch (RuntimeException e) {
            count = 0;
            return;
        }
        boolean mode = CrystalMode.on();
        if (atlas == atlasSeen && CrystalConfig.revision() == revisionSeen && modeSeen == mode) {
            return;
        }
        atlasSeen = atlas;
        revisionSeen = CrystalConfig.revision();
        modeSeen = mode;
        count = 0;
        if (!mode) {
            return;
        }
        String crystal = CrystalConfig.s(Settings.ACCENT_CRYSTAL);
        String anchor = CrystalConfig.s(Settings.ACCENT_ANCHOR);
        boolean anchorFace = CrystalConfig.on(Settings.ANCHOR_FACE) && "pips".equals(CrystalConfig.s(Settings.ANCHOR_MODEL));
        for (Accent a : ACCENTS) {
            if (count == MAX) {
                break;
            }
            TextureAtlasSprite sprite = atlas.getSprite(Identifier.withDefaultNamespace(a.sprite()));
            if (sprite == null || "missingno".equals(sprite.contents().name().getPath())) {
                continue;
            }
            int rgb = Settings.rgb(a.crystalAccent() ? crystal : anchor);
            // Anchor face like obsidian (D-73): the anchor's sides and bottom take the block face style, dimmer like obsidian
            boolean face = a.kind() == 1 && anchorFace;
            float level = face ? 0.5f : a.level();
            int kind = face ? 0 : a.kind();
            int k = count * 4;
            rects[k] = sprite.getU0();
            rects[k + 1] = sprite.getV0();
            rects[k + 2] = sprite.getU1();
            rects[k + 3] = sprite.getV1();
            info[k] = ((rgb >> 16) & 0xFF) / 255f * level;
            info[k + 1] = ((rgb >> 8) & 0xFF) / 255f * level;
            info[k + 2] = (rgb & 0xFF) / 255f * level;
            info[k + 3] = rgb == 0 ? 10f + kind : kind;
            count++;
        }
    }
}
