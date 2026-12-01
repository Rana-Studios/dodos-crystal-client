package dev.ranastudios.crystal.render.model;

import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * The end crystal as parameters (DESIGN §Procedural models). A preset is
 * just a set of these, so switching is instant: the mesh is rebuilt from the
 * parameters once, on change, and never per frame. Hitboxes never change;
 * only what is drawn does.
 */
public record CrystalModel(
    String shape,      // cube | octahedron
    float radius,      // 0 sharp .. 1 sphere (cube only)
    float size,        // 0.5 .. 1.5
    int layers,        // 1 .. 3 nested shells
    String shell,      // solid | frosted | edges
    String colour,     // accent | a named colour
    String colour2,    // none | a named colour (gradient, top to bottom)
    float glow,        // 0 .. 1 core brightness
    float pulse,       // 0 .. 1 pulse speed
    float spin,        // 0 .. 3, 1 = vanilla speed
    String axis,       // upright | tilted | tumble
    float bob,         // 0 .. 2, 1 = vanilla height
    boolean ring,
    float height,      // blocks above the default float height, -0.5 .. 1
    float opacity,     // 0.1 .. 1, the frosted and edges shells' fill (D-73)
    String coreShape,  // sphere | cube | octahedron | none
    float coreSize,    // 0.5 .. 2
    String coreColour, // crystal (its colour, whitened by brightness) | a named colour
    float coreBrightness, // 0 .. 1
    float pulseAmount, // 0 .. 1, how much the core and glow swell
    float coreSpin) {  // 0 .. 3, 1.6 = the core's default

    public static final List<String> PRESETS = List.of("pebble", "orb", "prism", "shard", "halo");

    /** A built-in preset; null for "vanilla" and "custom". */
    public static CrystalModel preset(String id) {
        return switch (id) {
            case "pebble" -> new CrystalModel("cube", 0.35f, 1f, 2, "frosted", "accent", "none", 0.6f, 0.3f, 1f, "upright", 1f, false, 0f,
                0.4f, "sphere", 1f, "crystal", 0.6f, 0.3f, 1.6f);
            case "orb" -> new CrystalModel("cube", 1f, 0.95f, 1, "frosted", "accent", "none", 1f, 0.45f, 0.6f, "upright", 1f, false, 0f,
                0.4f, "sphere", 1f, "crystal", 1f, 0.3f, 1.6f);
            case "prism" -> new CrystalModel("cube", 0f, 1f, 2, "frosted", "accent", "white", 0.5f, 0.2f, 0.4f, "tilted", 0.8f, false, 0f,
                0.4f, "sphere", 1f, "crystal", 0.5f, 0.3f, 1.6f);
            case "shard" -> new CrystalModel("octahedron", 0f, 1.1f, 2, "edges", "accent", "none", 0.7f, 0.35f, 1.2f, "upright", 1f, false, 0f,
                0.15f, "sphere", 1f, "crystal", 0.7f, 0.3f, 1.6f);
            case "halo" -> new CrystalModel("cube", 0.35f, 1f, 2, "frosted", "accent", "none", 0.6f, 0.3f, 1f, "upright", 1f, true, 0f,
                0.4f, "sphere", 1f, "crystal", 0.6f, 0.3f, 1.6f);
            default -> null;
        };
    }

    /** The model Crystal Options asks for; null = vanilla. */
    public static CrystalModel current() {
        String id = CrystalConfig.s(Settings.CRYSTAL_MODEL);
        if ("vanilla".equals(id)) {
            return null;
        }
        if (!"custom".equals(id)) {
            return preset(id);
        }
        return new CrystalModel(
            CrystalConfig.s(Settings.CRYSTAL_SHAPE),
            CrystalConfig.i(Settings.CRYSTAL_RADIUS) / 100f,
            CrystalConfig.i(Settings.CRYSTAL_SIZE) / 100f,
            CrystalConfig.i(Settings.CRYSTAL_LAYERS),
            CrystalConfig.s(Settings.CRYSTAL_SHELL),
            CrystalConfig.s(Settings.CRYSTAL_COLOUR),
            CrystalConfig.s(Settings.CRYSTAL_COLOUR2),
            CrystalConfig.i(Settings.CRYSTAL_GLOW) / 100f,
            CrystalConfig.i(Settings.CRYSTAL_PULSE) / 100f,
            CrystalConfig.i(Settings.CRYSTAL_SPIN) / 100f,
            CrystalConfig.s(Settings.CRYSTAL_AXIS),
            CrystalConfig.i(Settings.CRYSTAL_BOB) / 100f,
            CrystalConfig.on(Settings.CRYSTAL_RING),
            CrystalConfig.i(Settings.CRYSTAL_HEIGHT) / 10f,
            CrystalConfig.i(Settings.CRYSTAL_OPACITY) / 100f,
            CrystalConfig.s(Settings.CORE_SHAPE),
            CrystalConfig.i(Settings.CORE_SIZE) / 100f,
            CrystalConfig.s(Settings.CORE_COLOUR),
            CrystalConfig.i(Settings.CORE_BRIGHTNESS) / 100f,
            CrystalConfig.i(Settings.CORE_PULSE) / 100f,
            CrystalConfig.i(Settings.CORE_SPIN) / 100f);
    }

    /** This model's value for one of the custom crystal settings (what the Models tab shows while a preset is picked). */
    public Object valueOf(dev.ranastudios.crystal.config.Opt<?> o) {
        return switch (o.id()) {
            case "crystal_shape" -> shape;
            case "crystal_radius" -> Math.round(radius * 100);
            case "crystal_size" -> Math.round(size * 100);
            case "crystal_layers" -> layers;
            case "crystal_shell" -> shell;
            case "crystal_colour" -> colour;
            case "crystal_colour2" -> colour2;
            case "crystal_glow" -> Math.round(glow * 100);
            case "crystal_pulse" -> Math.round(pulse * 100);
            case "crystal_spin" -> Math.round(spin * 100);
            case "crystal_axis" -> axis;
            case "crystal_bob" -> Math.round(bob * 100);
            case "crystal_ring" -> ring;
            case "crystal_height" -> Math.round(height * 10);
            case "crystal_opacity" -> Math.round(opacity * 100);
            case "core_shape" -> coreShape;
            case "core_size" -> Math.round(coreSize * 100);
            case "core_colour" -> coreColour;
            case "core_brightness" -> Math.round(coreBrightness * 100);
            case "core_pulse" -> Math.round(pulseAmount * 100);
            case "core_spin" -> Math.round(coreSpin * 100);
            default -> CrystalConfig.get(o);
        };
    }

    /** Writes this model into the custom settings (the first slider moved after picking a preset). */
    public void toCustom() {
        CrystalConfig.set(Settings.CRYSTAL_SHAPE, shape);
        CrystalConfig.set(Settings.CRYSTAL_RADIUS, Math.round(radius * 100));
        CrystalConfig.set(Settings.CRYSTAL_SIZE, Math.round(size * 100));
        CrystalConfig.set(Settings.CRYSTAL_LAYERS, layers);
        CrystalConfig.set(Settings.CRYSTAL_SHELL, shell);
        CrystalConfig.set(Settings.CRYSTAL_COLOUR, colour);
        CrystalConfig.set(Settings.CRYSTAL_COLOUR2, colour2);
        CrystalConfig.set(Settings.CRYSTAL_GLOW, Math.round(glow * 100));
        CrystalConfig.set(Settings.CRYSTAL_PULSE, Math.round(pulse * 100));
        CrystalConfig.set(Settings.CRYSTAL_SPIN, Math.round(spin * 100));
        CrystalConfig.set(Settings.CRYSTAL_AXIS, axis);
        CrystalConfig.set(Settings.CRYSTAL_BOB, Math.round(bob * 100));
        CrystalConfig.set(Settings.CRYSTAL_RING, ring);
        CrystalConfig.set(Settings.CRYSTAL_HEIGHT, Math.round(height * 10));
        CrystalConfig.set(Settings.CRYSTAL_OPACITY, Math.round(opacity * 100));
        CrystalConfig.set(Settings.CORE_SHAPE, coreShape);
        CrystalConfig.set(Settings.CORE_SIZE, Math.round(coreSize * 100));
        CrystalConfig.set(Settings.CORE_COLOUR, coreColour);
        CrystalConfig.set(Settings.CORE_BRIGHTNESS, Math.round(coreBrightness * 100));
        CrystalConfig.set(Settings.CORE_PULSE, Math.round(pulseAmount * 100));
        CrystalConfig.set(Settings.CORE_SPIN, Math.round(coreSpin * 100));
        CrystalConfig.set(Settings.CRYSTAL_MODEL, "custom");
    }

    // ------------------------------------------------------------------ meshes

    /** Triangles as flat arrays: x y z nx ny nz per vertex, 3 vertices each. */
    public record Mesh(float[] data, int triangles) {}

    /** Line segments (x y z, x y z) along the shape's hard edges, for the edges style. */
    public record Edges(float[] data, int segments) {}

    /**
     * A rounded cube of half-size 1: every point of a subdivided cube is
     * pulled onto a box of half-size (1 - r) with a radius-r rounding, so r=0
     * is a sharp cube and r=1 a sphere. Normals are exact.
     */
    public static Mesh roundedCube(float r, int n) {
        List<float[]> verts = new ArrayList<>();
        int[][] faces = {{0, 1, 2, 1}, {0, 1, 2, -1}, {1, 2, 0, 1}, {1, 2, 0, -1}, {2, 0, 1, 1}, {2, 0, 1, -1}};
        float inner = 1f - r;
        for (int[] f : faces) {
            int a = f[0], b = f[1], c = f[2];
            float side = f[3];
            for (int i = 0; i < n; i++) {
                for (int j = 0; j < n; j++) {
                    float[][] q = new float[4][];
                    int[][] corners = {{i, j}, {i + 1, j}, {i + 1, j + 1}, {i, j + 1}};
                    for (int k = 0; k < 4; k++) {
                        float[] p = new float[3];
                        p[a] = -1f + 2f * corners[k][0] / n;
                        p[b] = -1f + 2f * corners[k][1] / n;
                        p[c] = side;
                        q[k] = round(p, inner, r, c, side);
                    }
                    // Counter-clockwise seen from outside, checked against the face normal
                    float[] e1 = {q[1][0] - q[0][0], q[1][1] - q[0][1], q[1][2] - q[0][2]};
                    float[] e2 = {q[2][0] - q[0][0], q[2][1] - q[0][1], q[2][2] - q[0][2]};
                    float[] cr = {e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]};
                    if (cr[c] * side < 0) {
                        float[] t = q[1];
                        q[1] = q[3];
                        q[3] = t;
                    }
                    verts.add(q[0]);
                    verts.add(q[1]);
                    verts.add(q[2]);
                    verts.add(q[0]);
                    verts.add(q[2]);
                    verts.add(q[3]);
                }
            }
        }
        float[] data = new float[verts.size() * 6];
        for (int i = 0; i < verts.size(); i++) {
            System.arraycopy(verts.get(i), 0, data, i * 6, 6);
        }
        return new Mesh(data, verts.size() / 3);
    }

    private static float[] round(float[] p, float inner, float r, int axis, float side) {
        float cx = Math.clamp(p[0], -inner, inner);
        float cy = Math.clamp(p[1], -inner, inner);
        float cz = Math.clamp(p[2], -inner, inner);
        float dx = p[0] - cx, dy = p[1] - cy, dz = p[2] - cz;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float nx, ny, nz;
        if (len < 1e-5f || r < 1e-4f) {
            nx = axis == 0 ? side : 0;
            ny = axis == 1 ? side : 0;
            nz = axis == 2 ? side : 0;
        } else {
            nx = dx / len;
            ny = dy / len;
            nz = dz / len;
        }
        if (r < 1e-4f) {
            return new float[]{p[0], p[1], p[2], nx, ny, nz};
        }
        return new float[]{cx + nx * r, cy + ny * r, cz + nz * r, nx, ny, nz};
    }

    /** An octahedron with points at distance 1 along each axis; flat-shaded. */
    public static Mesh octahedron() {
        float[][] v = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        int[][] tris = {{0, 2, 4}, {4, 2, 1}, {1, 2, 5}, {5, 2, 0}, {4, 3, 0}, {1, 3, 4}, {5, 3, 1}, {0, 3, 5}};
        float[] data = new float[tris.length * 18];
        int o = 0;
        for (int[] t : tris) {
            float[] a = v[t[0]], b = v[t[1]], c = v[t[2]];
            float nx = a[0] + b[0] + c[0], ny = a[1] + b[1] + c[1], nz = a[2] + b[2] + c[2];
            float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            float cx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]);
            float cy = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]);
            float cz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
            float[][] order = cx * nx + cy * ny + cz * nz >= 0 ? new float[][]{a, b, c} : new float[][]{a, c, b};
            for (float[] p : order) {
                data[o++] = p[0];
                data[o++] = p[1];
                data[o++] = p[2];
                data[o++] = nx / len;
                data[o++] = ny / len;
                data[o++] = nz / len;
            }
        }
        return new Mesh(data, tris.length);
    }

    /**
     * A torus around the y axis: tube centre at distance 1 from the axis, tube radius {@code tube}; smooth normals.
     */
    public static Mesh torus(float tube, int around, int sides) {
        float[] data = new float[around * sides * 6 * 6];
        int o = 0;
        for (int i = 0; i < around; i++) {
            for (int j = 0; j < sides; j++) {
                float[][] q = new float[4][];
                int[][] corners = {{i, j}, {i, j + 1}, {i + 1, j + 1}, {i + 1, j}};
                for (int k = 0; k < 4; k++) {
                    double u = corners[k][0] * Math.PI * 2 / around, v = corners[k][1] * Math.PI * 2 / sides;
                    float nx = (float) (Math.cos(v) * Math.cos(u)), ny = (float) Math.sin(v), nz = (float) (Math.cos(v) * Math.sin(u));
                    float cx = (float) Math.cos(u), cz = (float) Math.sin(u);
                    q[k] = new float[]{cx + nx * tube, ny * tube, cz + nz * tube, nx, ny, nz};
                }
                for (int idx : new int[]{0, 1, 2, 0, 2, 3}) {
                    System.arraycopy(q[idx], 0, data, o, 6);
                    o += 6;
                }
            }
        }
        return new Mesh(data, around * sides * 2);
    }

    public static Edges cubeEdges() {
        List<float[]> segs = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            for (int s1 = -1; s1 <= 1; s1 += 2) {
                for (int s2 = -1; s2 <= 1; s2 += 2) {
                    float[] a = new float[3], b = new float[3];
                    int u = (axis + 1) % 3, w = (axis + 2) % 3;
                    a[axis] = -1;
                    b[axis] = 1;
                    a[u] = b[u] = s1;
                    a[w] = b[w] = s2;
                    segs.add(new float[]{a[0], a[1], a[2], b[0], b[1], b[2]});
                }
            }
        }
        return edges(segs);
    }

    public static Edges octahedronEdges() {
        float[][] v = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        List<float[]> segs = new ArrayList<>();
        for (int i = 0; i < v.length; i++) {
            for (int j = i + 1; j < v.length; j++) {
                // Opposite points are not edges
                if (i / 2 != j / 2) {
                    segs.add(new float[]{v[i][0], v[i][1], v[i][2], v[j][0], v[j][1], v[j][2]});
                }
            }
        }
        return edges(segs);
    }

    private static Edges edges(List<float[]> segs) {
        float[] data = new float[segs.size() * 6];
        for (int i = 0; i < segs.size(); i++) {
            System.arraycopy(segs.get(i), 0, data, i * 6, 6);
        }
        return new Edges(data, segs.size());
    }
}
