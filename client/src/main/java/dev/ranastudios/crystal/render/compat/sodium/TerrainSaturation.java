package dev.ranastudios.crystal.render.compat.sodium;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

/**
 * M0 spike: a saturation uniform patched into Sodium's terrain fragment shader.
 * Patching is by text match on Sodium's source; if the match fails (a Sodium
 * update changed the shader) the shader is left untouched and terrain stays
 * vanilla, never broken.
 */
public final class TerrainSaturation {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String UNIFORM = "u_CrystalSaturation";
    private static final String DECLARE_AFTER = "out vec4 fragColor;";
    private static final String APPLY_BEFORE = "fragColor = _linearFog(";
    private static final String APPLY =
        "color.rgb = mix(vec3(dot(color.rgb, vec3(0.2126, 0.7152, 0.0722))), color.rgb, " + UNIFORM + ");\n    ";

    /** 1 = vanilla. Read by the shader every terrain pass. */
    public static volatile float saturation = 1.0f;
    private static boolean patched;

    private TerrainSaturation() {}

    public static boolean patched() {
        return patched;
    }

    public static String patch(String source) {
        if (Boolean.getBoolean("crystal.bench.nopatch")) {
            return source;
        }
        int declare = source.indexOf(DECLARE_AFTER);
        int apply = source.indexOf(APPLY_BEFORE);
        if (declare < 0 || apply < 0 || source.indexOf(APPLY_BEFORE, apply + 1) >= 0) {
            LOGGER.warn("Crystal: Sodium terrain shader changed shape; terrain desaturation disabled");
            return source;
        }
        patched = true;
        StringBuilder sb = new StringBuilder(source);
        sb.insert(apply, APPLY);
        sb.insert(declare + DECLARE_AFTER.length(), "\nuniform float " + UNIFORM + ";");
        return sb.toString();
    }
}
