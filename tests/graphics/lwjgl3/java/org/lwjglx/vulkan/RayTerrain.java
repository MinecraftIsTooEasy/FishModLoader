package org.lwjglx.vulkan;

import java.util.List;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionKey;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionSurface;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelWindow;

/** A foreground wall, a wall beyond the next Z boundary and an X/Y seam through the foreground. */
final class RayTerrain {
    private static final SectionKey ORIGIN = new SectionKey(-1_500_001, 6, -1_500_003);
    private final VoxelWindow window = new VoxelWindow();
    private final SectionSurface surface = new SectionSurface();
    private final TerrainLightingData grid = new TerrainLightingData(false);
    private int stage;

    enum Mode {
        TRIANGLE, EDITS, SUN, DRAIN;

        int stage(int frame) {
            return switch (this) {
                case TRIANGLE -> -1;
                case EDITS -> frame % 4;
                case SUN -> 0;
                case DRAIN -> (frame & 2) == 0 ? 0 : 4;
            };
        }
    }

    RayTerrain() {
        grid.x = ORIGIN.x() * 16.0;
        grid.y = ORIGIN.y() * 16.0;
        grid.z = ORIGIN.z() * 16.0;
    }

    record Scene(TerrainLightingData grid, SectionSurface.Mesh mesh, Mode mode, int originX) {
        static final Scene TRIANGLE = new Scene(new TerrainLightingData(false),
                new SectionSurface.Mesh(List.of(new SectionSurface.Instance(
                        new float[]{0,0,0, 16,0,0, 0,16,0}, 0, 0, 0)), 1, 1), Mode.TRIANGLE, 0);

        // Independent analytic reference for the two axis-aligned walls and the unavailable section.
        static float expected(int stage, int frame, int x, int y) {
            int u = ((x + frame) & 31) - 8, v = (y & 31) - 8;
            if (stage < 0) return u >= 0 && v >= 0 && u + v < 16 ? frame + 2 : -1;
            if (stage == 4) return 24;
            double slope = switch (frame & 3) { case 1 -> .25; case 2 -> -.25; default -> 0; };
            double px = u + .3125;
            double distance = 24;
            if (v >= -4 && v < 20) distance = wall(px, slope, -5, 22, -4, -3);
            if (stage != 1 && v >= -2 && v < 14)
                distance = Math.min(distance, wall(px, slope, -3, 19, 9, 11));
            if (stage == 2 && v >= 0 && v < 16) {
                double unavailable = wall(px, slope, 0, 16, 0, 16);
                if (unavailable < distance) return -1;
            }
            return (float) distance;
        }

        private static double wall(double x, double slope, int left, int right, int back, int front) {
            double near = 18.5 - front, far = 18.5 - back;
            if (slope == 0) return x >= left && x < right ? near : 24;
            double a = (left - x) / slope, b = (right - x) / slope;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
            return near < far ? Math.min(24, near * Math.sqrt(1 + slope*slope)) : 24;
        }
    }

    Scene next(Mode mode) {
        boolean sun = mode == Mode.SUN;
        int frame = stage++;
        int current = mode.stage(frame);
        int shift = sun ? (frame / 2) & 1 : 0;
        var center = new SectionKey(ORIGIN.x() + shift, ORIGIN.y(), ORIGIN.z());
        grid.x = center.x() * 16.0;
        if (!sun && stage > 1) {
            for (int dx = -1; dx <= 1; dx++) {
                window.changed(ORIGIN.x() + dx, ORIGIN.z(), 3 << (ORIGIN.y() - 1), true);
                if (mode == Mode.DRAIN) window.changed(ORIGIN.x() + dx, ORIGIN.z() - 1, 7 << (ORIGIN.y() - 1), true);
            }
        }
        int reads = window.update(center, (key, page) -> {
            if (current == 4) return true;
            if (current == 2 && key.equals(ORIGIN)) return false;
            int sx = 16 * (key.x() - ORIGIN.x()), sy = 16 * (key.y() - ORIGIN.y()), sz = 16 * (key.z() - ORIGIN.z());
            // Rotate both walls into horizontal platforms for the sun test. Shadows travel upward at fixed Z.
            if (sun) {
                for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
                    int u = sx + x, v = sz + z;
                    if (sy == 0 && u >= -5 && u < 22 && v >= -4 && v < 20) page.occupy(x, 3, z);
                    if (sy == -16 && u >= -3 && u < 19 && v >= -2 && v < 14) {
                        page.occupy(x, 5, z);
                        page.occupy(x, 6, z);
                    }
                }
                return true;
            }
            if (sz != -16 && sz != 0) return true;
            for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
                int u = sx + x, v = sy + y;
                if (sz == -16 && u >= -5 && u < 22 && v >= -4 && v < 20) page.occupy(x, y, 12);
                if (sz == 0 && current != 1 && u >= -3 && u < 19 && v >= -2 && v < 14) {
                    page.occupy(x, y, 9);
                    page.occupy(x, y, 10);
                }
            }
            return true;
        }, (x, y, z, words) -> {
            grid.put(x, y, z, words);
            surface.put(x, y, z, words);
        }, 512, Long.MAX_VALUE);
        var mesh = surface.snapshot(center);
        int expectedReads = frame == 0 ? 512 : switch (mode) {
            case DRAIN -> 15;
            case SUN -> (frame & 1) == 0 ? 64 : 1;
            default -> 6;
        };
        if (reads != expectedReads || (frame > 0 && mesh.rebuilt() > 7 * reads) ||
                mesh.instances().isEmpty() != (current == 4))
            throw new AssertionError("Unexpected section invalidation");
        if (mode == Mode.EDITS && stage <= 4) System.out.printf("Terrain %d, %d reads, %d rebuilt, %d solid and %d unknown triangles%n",
                current, reads, mesh.rebuilt(), mesh.solidTriangles(), mesh.triangles() - mesh.solidTriangles());
        return new Scene(grid, mesh, mode, shift * 16);
    }
}
