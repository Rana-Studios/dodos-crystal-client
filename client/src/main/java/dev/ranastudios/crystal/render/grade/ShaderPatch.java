package dev.ranastudios.crystal.render.grade;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text patches on vanilla's world shaders (DESIGN §Visuals, D-34). Every
 * vanilla shader that draws in the world includes {@code fog.glsl}, so the
 * Fog uniform block gets one more field, {@code CrystalGrade}, and every such
 * fragment shader runs its result through {@link #GRADE}. GUI shaders don't
 * include fog.glsl and are never touched.
 *
 * <p>The grade is per draw: the world's fog buffer carries the world
 * saturation, CC's "keep" fog buffers carry none, and the GUI's empty fog
 * buffer is all zeros. So the same shader greys a zombie and leaves a
 * player, the hand and every GUI item in full colour, with no extra pass.
 *
 * <p>Every patch is by text match; a shader whose text doesn't match is
 * left exactly as it was.
 */
public final class ShaderPatch {
    /** x = how much to desaturate (0 = none), y = tint (-1 cool .. 1 warm), z = rim light, w = unused. */
    public static final String FIELD = "CrystalGrade";

    private static final Pattern FOG_BLOCK = Pattern.compile("(uniform\\s+Fog\\s*\\{[^}]*?)(\\n?\\s*\\}\\s*;)");
    private static final Pattern MAIN = Pattern.compile("void\\s+main\\s*\\(\\s*\\)");
    private static final String FRAG_OUT = "out vec4 fragColor;";

    static final String GRADE = """

        vec4 crystal_grade(vec4 c) {
            if (CrystalGrade.x <= 0.0) {
                return c;
            }
            float l = dot(c.rgb, vec3(0.2126, 0.7152, 0.0722));
            vec3 g = vec3(l) * (vec3(1.0) + CrystalGrade.y * vec3(0.06, 0.0, -0.08));
            return vec4(mix(c.rgb, g, CrystalGrade.x), c.a);
        }

        vec3 crystal_rim(vec3 n, vec3 v) {
            if (CrystalGrade.z <= 0.0) {
                return vec3(0.0);
            }
            float f = 1.0 - clamp(abs(dot(normalize(n), normalize(v))), 0.0, 1.0);
            return vec3(pow(f, 3.0) * CrystalGrade.z);
        }
        """;

    private ShaderPatch() {}

    /**
     * @param path the shader's file path, e.g. {@code shaders/core/entity.fsh}
     * @return the patched source, or {@code source} unchanged when it doesn't use fog or doesn't match
     */
    public static String patch(String path, String source) {
        //? if >=26.1 {
        /*return patch26(path, source);
    }

    /^* 26.1: the Fog block lives in include/fog.glsl, loaded on its own; it gets the field and the grading functions. ^/
    public static String patchInclude(String path, String source) {
        if (!path.endsWith("fog.glsl") || source.contains(FIELD)) {
            return source;
        }
        Matcher fog = FOG_BLOCK.matcher(source);
        if (!fog.find()) {
            return source;
        }
        return source.substring(0, fog.end(1)) + "\n    vec4 " + FIELD + ';' + source.substring(fog.start(2), fog.end(2)) + GRADE
            + source.substring(fog.end(2));
    }

    private static final String FOG_INCLUDE = "#include <minecraft:fog.glsl>";
    private static final String FRAG_OUT_26 = "layout(location = 0) out vec4 fragColor;";
    /^* Varying slots for the rim light, above the ones vanilla's entity shaders use (0..7). ^/
    private static final String RIM_LOCATIONS = "layout(location = 14) %s vec3 crystalRimNormal;\nlayout(location = 15) %s vec3 crystalRimView;\n";

    /^* 26.1: world fragment shaders that include the fog wrap their main in the grade; entity shaders add the rim light. ^/
    private static String patch26(String path, String source) {
        boolean fragment = path.endsWith(".fsh");
        boolean vertex = path.endsWith(".vsh");
        if ((!fragment && !vertex) || !source.contains(FOG_INCLUDE) || count(MAIN, source) != 1 || source.contains("crystal_main")) {
            return source;
        }
        boolean rim = path.endsWith("core/entity.fsh") || path.endsWith("core/entity.vsh");
        if (fragment && !source.contains(FRAG_OUT_26)) {
            return source;
        }
        if (vertex && !rim) {
            return source;
        }
        String body = MAIN.matcher(source).replaceFirst("void crystal_main()");
        int at = body.indexOf("void crystal_main()");
        StringBuilder sb = new StringBuilder(body.substring(0, at));
        if (rim) {
            sb.append(String.format(RIM_LOCATIONS, fragment ? "in" : "out", fragment ? "in" : "out"));
        }
        sb.append(body.substring(at));
        sb.append("\nvoid main() {\n    crystal_main();\n");
        if (vertex) {
            sb.append("    crystalRimNormal = Normal;\n    crystalRimView = -Position;\n}\n");
            return sb.toString();
        }
        // Only where the fog was included (some shaders include it only in the world, not the GUI), and not in the
        // alpha-only pass of order-independent transparency, which has no colour output
        sb.append("#if defined(MINECRAFT_FOG_GLSL) && !defined(OIT_ALPHA_ONLY)\n");
        if (rim) {
            sb.append("    fragColor.rgb += crystal_rim(crystalRimNormal, crystalRimView) * fragColor.a;\n");
        }
        sb.append("    fragColor = crystal_grade(fragColor);\n#endif\n}\n");
        return sb.toString();
        *///?} else {
        return patch121(path, source);
        //?}
    }

    private static String patch121(String path, String source) {
        boolean fragment = path.endsWith(".fsh");
        boolean vertex = path.endsWith(".vsh");
        if (!fragment && !vertex) {
            return source;
        }
        Matcher fog = FOG_BLOCK.matcher(source);
        if (!fog.find() || source.contains(FIELD)) {
            return source;
        }
        // The Fog block must have the same layout in both stages of a program, so the field is
        // always added; only the grading itself depends on the shader's shape
        boolean wrap = fragment && source.contains(FRAG_OUT) && count(MAIN, source) == 1;
        // Rim light needs both entity stages; their shape is checked on both sides with the same test
        boolean rim = (path.endsWith("core/entity.fsh") || path.endsWith("core/entity.vsh")) && count(MAIN, source) == 1;
        StringBuilder sb = new StringBuilder();
        sb.append(source, 0, fog.end(1));
        sb.append("\n    vec4 ").append(FIELD).append(';');
        sb.append(source, fog.start(2), fog.end(2));
        if (wrap) {
            sb.append(GRADE);
        }
        String rest = source.substring(fog.end(2));
        if (fragment && !wrap) {
            sb.append(rest);
        } else if (fragment) {
            rest = MAIN.matcher(rest).replaceFirst("void crystal_main()");
            if (rim) {
                rest = "\nin vec3 crystalRimNormal;\nin vec3 crystalRimView;\n" + rest;
            }
            sb.append(rest);
            sb.append("\nvoid main() {\n    crystal_main();\n");
            if (rim) {
                sb.append("    fragColor.rgb += crystal_rim(crystalRimNormal, crystalRimView) * fragColor.a;\n");
            }
            sb.append("    fragColor = crystal_grade(fragColor);\n}\n");
        } else {
            if (rim) {
                rest = MAIN.matcher(rest).replaceFirst("void crystal_main()");
                rest = "\nout vec3 crystalRimNormal;\nout vec3 crystalRimView;\n" + rest
                    + "\nvoid main() {\n    crystal_main();\n    crystalRimNormal = Normal;\n    crystalRimView = -Position;\n}\n";
            }
            sb.append(rest);
        }
        return sb.toString();
    }

    private static int count(Pattern p, String s) {
        Matcher m = p.matcher(s);
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }
}
