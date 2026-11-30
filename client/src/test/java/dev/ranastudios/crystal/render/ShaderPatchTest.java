package dev.ranastudios.crystal.render;

import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import dev.ranastudios.crystal.render.grade.ShaderPatch;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class ShaderPatchTest {
    /** The shape of vanilla's fog.glsl block as the preprocessor inlines it. */
    private static final String FOG = """
        layout(std140) uniform Fog {
            vec4 FogColor;
            float FogEnvironmentalStart;
            float FogEnvironmentalEnd;
            float FogRenderDistanceStart;
            float FogRenderDistanceEnd;
            float FogSkyEnd;
            float FogCloudsEnd;
        };
        """;

    private static final String FRAGMENT = "#version 330\n" + FOG + """
        uniform sampler2D Sampler0;
        in vec2 texCoord0;
        out vec4 fragColor;
        void main() {
            fragColor = texture(Sampler0, texCoord0);
        }
        """;

    private static final String ENTITY_VERTEX = "#version 330\n" + FOG + """
        in vec3 Position;
        in vec3 Normal;
        void main() {
            gl_Position = vec4(Position, 1.0);
        }
        """;

    private static int count(String s, String needle) {
        return s.split(Pattern.quote(needle), -1).length - 1;
    }

    /** A shader file from the game's or Sodium's jar on the test classpath. */
    private static String resource(String path) throws Exception {
        try (InputStream in = ShaderPatchTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, path + " is on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void shadersWithoutFogAreUntouched() {
        String gui = "#version 330\nuniform sampler2D Sampler0;\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n";
        assertSame(gui, ShaderPatch.patch("shaders/core/gui.fsh", gui));
        assertSame(FRAGMENT, ShaderPatch.patch("shaders/include/fog.glsl", FRAGMENT));
    }

    //? if >=26.1 {
    /*// 26.1+ (D-69): checked on the game's own shaders, which load the fog block as an include

    @Test
    void theFogIncludeCarriesTheGradeOnce() throws Exception {
        String fog = resource("assets/minecraft/shaders/include/fog.glsl");
        String out = ShaderPatch.patchInclude("shaders/include/fog.glsl", fog);
        assertEquals(1, count(out, "vec4 CrystalGrade;"));
        // After vanilla's last field, inside the block, so their offsets don't move
        assertTrue(out.indexOf("float FogCloudsEnd;") < out.indexOf("vec4 CrystalGrade;"));
        assertTrue(out.indexOf("vec4 CrystalGrade;") < out.indexOf("};"));
        assertTrue(out.contains("crystal_grade("));
        assertEquals(out, ShaderPatch.patchInclude("shaders/include/fog.glsl", out), "patching twice changes nothing");
        assertSame(fog, ShaderPatch.patchInclude("shaders/include/light.glsl", fog), "only fog.glsl");
    }

    @Test
    void worldFragmentShadersAreGradedOnce() throws Exception {
        String particle = resource("assets/minecraft/shaders/core/particle.fsh");
        String out = ShaderPatch.patch("shaders/core/particle.fsh", particle);
        assertEquals(1, count(out, "void crystal_main()"));
        assertEquals(1, count(out, "void main()"));
        assertTrue(out.contains("fragColor = crystal_grade(fragColor);"));
        // Not where the fog wasn't included, nor in the alpha-only pass, which has no fragColor
        assertTrue(out.contains("#if defined(MINECRAFT_FOG_GLSL) && !defined(OIT_ALPHA_ONLY)"));
        assertFalse(out.contains("crystal_rim(crystalRimNormal"), "rim light is for entities only");
        assertEquals(out, ShaderPatch.patch("shaders/core/particle.fsh", out), "patching twice changes nothing");
    }

    @Test
    void entityShadersCarryTheRimLightBetweenStages() throws Exception {
        String vsh = ShaderPatch.patch("shaders/core/entity.vsh", resource("assets/minecraft/shaders/core/entity.vsh"));
        String fsh = ShaderPatch.patch("shaders/core/entity.fsh", resource("assets/minecraft/shaders/core/entity.fsh"));
        assertTrue(vsh.contains("layout(location = 14) out vec3 crystalRimNormal;") && vsh.contains("crystalRimNormal = Normal;"));
        assertTrue(fsh.contains("layout(location = 14) in vec3 crystalRimNormal;") && fsh.contains("crystal_rim(crystalRimNormal, crystalRimView)"));
        // Slots 14 and 15 must be free: vanilla's entity shaders use 0 to 7
        assertFalse(resource("assets/minecraft/shaders/core/entity.vsh").contains("location = 14"));
        assertFalse(resource("assets/minecraft/shaders/core/entity.vsh").contains("location = 15"));
    }

    @Test
    void aShaderThatCantBeWrappedIsLeftAlone() {
        String odd = "#version 330\n#include <minecraft:fog.glsl>\nlayout(location = 0) out vec4 colour;\nvoid main() { colour = vec4(1.0); }\n";
        assertSame(odd, ShaderPatch.patch("shaders/core/odd.fsh", odd));
    }

    @Test
    void sodiumsTerrainShadersStillHaveTheShapeThePatchNeeds() throws Exception {
        String fsh = TerrainSaturation.patchFragment09(resource("assets/sodium/shaders/blocks/block_layer_opaque.fsh"));
        String vsh = TerrainSaturation.patchVertex09(resource("assets/sodium/shaders/blocks/block_layer_opaque.vsh"));
        assertTrue(TerrainSaturation.patched(), "both Sodium shaders matched");
        assertTrue(fsh.contains("color = crystal_terrain(color, v_Color);"));
        assertTrue(fsh.contains("layout(location = 4) flat in int v_CrystalAccent;"));
        assertEquals(1, count(fsh, "uniform " + TerrainSaturation.BLOCK));
        assertTrue(vsh.contains("layout(location = 4) flat out int v_CrystalAccent;"));
        assertTrue(vsh.contains("v_CrystalAccent = crystal_accent(v_TexCoord);"));
        assertEquals(1, count(vsh, "uniform " + TerrainSaturation.BLOCK));
    }

    @Test
    void aChangedSodiumShaderIsLeftAlone() {
        String changed = "#version 330 core\nlayout(location = 0) out vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n";
        assertSame(changed, TerrainSaturation.patchFragment09(changed));
    }
    *///?} else {

    @Test
    void worldFragmentShadersAreGradedOnce() {
        String out = ShaderPatch.patch("shaders/core/particle.fsh", FRAGMENT);
        assertEquals(1, count(out, "vec4 CrystalGrade;"));
        assertTrue(out.indexOf("vec4 CrystalGrade;") < out.indexOf("};"), "inside the Fog block, after vanilla's fields");
        assertTrue(out.indexOf("float FogCloudsEnd;") < out.indexOf("vec4 CrystalGrade;"), "after vanilla's last field, so their offsets don't move");
        assertEquals(1, count(out, "void crystal_main()"));
        assertEquals(1, count(out, "void main()"));
        assertTrue(out.contains("fragColor = crystal_grade(fragColor);"));
        assertFalse(out.contains("crystal_rim(crystalRimNormal"), "rim light is for entities only");
        assertEquals(out, ShaderPatch.patch("shaders/core/particle.fsh", out), "patching twice changes nothing");
    }

    @Test
    void entityShadersCarryTheRimLightBetweenStages() {
        String vsh = ShaderPatch.patch("shaders/core/entity.vsh", ENTITY_VERTEX);
        String fsh = ShaderPatch.patch("shaders/core/entity.fsh", FRAGMENT);
        assertTrue(vsh.contains("out vec3 crystalRimNormal;") && vsh.contains("crystalRimNormal = Normal;"));
        assertTrue(fsh.contains("in vec3 crystalRimNormal;") && fsh.contains("crystal_rim(crystalRimNormal, crystalRimView)"));
        assertEquals(1, count(vsh, "vec4 CrystalGrade;"));
    }

    @Test
    void theFogBlockGrowsEvenWhenTheShaderCantBeWrapped() {
        // Both stages of a program must agree on the block, or the program fails to link
        String odd = "#version 330\n" + FOG + "out vec4 colour;\nvoid main() { colour = vec4(1.0); }\n";
        String out = ShaderPatch.patch("shaders/core/odd.fsh", odd);
        assertEquals(1, count(out, "vec4 CrystalGrade;"));
        assertFalse(out.contains("crystal_main"));
    }

    @Test
    void sodiumsTerrainShadersStillHaveTheShapeThePatchNeeds() throws Exception {
        String fsh = TerrainSaturation.patchFragment(resource("assets/sodium/shaders/blocks/block_layer_opaque.fsh"));
        String vsh = TerrainSaturation.patchVertex(resource("assets/sodium/shaders/blocks/block_layer_opaque.vsh"));
        assertTrue(TerrainSaturation.patched(), "both Sodium shaders matched");
        assertTrue(fsh.contains("color = crystal_terrain(color, v_Color);"));
        assertTrue(fsh.contains("flat in int v_CrystalAccent;"));
        assertTrue(vsh.contains("flat out int v_CrystalAccent;"));
        assertTrue(vsh.contains("v_CrystalAccent = crystal_accent(v_TexCoord);"));
        // Fog still comes after the grade: the fog colour is greyed at its source instead
        assertTrue(fsh.indexOf("crystal_terrain(color, v_Color)") < fsh.indexOf("fragColor = _linearFog("));
    }

    @Test
    void aChangedSodiumShaderIsLeftAlone() {
        String changed = "#version 330 core\nout vec4 fragColor;\nvoid main() { fragColor = vec4(1.0); }\n";
        assertSame(changed, TerrainSaturation.patchFragment(changed));
    }
    //?}
}
