package dev.ranastudios.crystal.render.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The crystal meshes (D-73): every triangle faces outward, so back-face culling never hides the front. */
class CrystalModelTest {

    private static void outward(CrystalModel.Mesh m, String name) {
        float[] d = m.data();
        for (int t = 0; t < m.triangles(); t++) {
            int a = t * 18, b = a + 6, c = a + 12;
            float e1x = d[b] - d[a], e1y = d[b + 1] - d[a + 1], e1z = d[b + 2] - d[a + 2];
            float e2x = d[c] - d[a], e2y = d[c + 1] - d[a + 1], e2z = d[c + 2] - d[a + 2];
            float cx = e1y * e2z - e1z * e2y, cy = e1z * e2x - e1x * e2z, cz = e1x * e2y - e1y * e2x;
            float nx = d[a + 3] + d[b + 3] + d[c + 3], ny = d[a + 4] + d[b + 4] + d[c + 4], nz = d[a + 5] + d[b + 5] + d[c + 5];
            float area = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (area < 1e-7f) {
                continue;
            }
            assertTrue(cx * nx + cy * ny + cz * nz > 0, name + " triangle " + t + " faces inward");
        }
    }

    @Test
    void meshesFaceOutward() {
        outward(CrystalModel.roundedCube(0.35f, 8), "rounded cube");
        outward(CrystalModel.roundedCube(0f, 1), "cube");
        outward(CrystalModel.octahedron(), "octahedron");
        outward(CrystalModel.torus(0.05f, 48, 10), "torus");
        outward(CrystalModel.torus(0.3f, 12, 6), "thick torus");
    }

    @Test
    void torusSize() {
        CrystalModel.Mesh m = CrystalModel.torus(0.1f, 48, 10);
        assertEquals(48 * 10 * 2, m.triangles());
        float[] d = m.data();
        for (int i = 0; i < d.length; i += 6) {
            double r = Math.hypot(d[i], d[i + 2]);
            assertTrue(r >= 0.9 - 1e-4 && r <= 1.1 + 1e-4, "torus point off the tube");
        }
    }
}
