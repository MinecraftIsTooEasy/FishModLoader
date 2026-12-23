package org.moddedmite.fishloader.builtin.raytracing.scene;

/** Byte codes consumed by shapes.glsl. Occupied cells with code zero are full cubes. */
public final class VoxelShape {
    public static final int LEAVES = 1;  // + species 0..3
    public static final int WATER = 5; // receiver only, no occupancy bit
    public static final int CUBE = 64; // + atlas palette index
    public static final int FENCE = 16;  // + rails toward -X,+X,-Z,+Z
    public static final int LOWER = 32, UPPER = 48; // + four occupied quarters on the other half
    private static final int[] HALF = {0xa, 0x5, 0xc, 0x3}; // +X,-X,+Z,-Z, bit (x + 2*z)

    /** R196 joins only perpendicular steps on the same half. Non-stair neighbors use -1. */
    public static int stairs(int meta, int east, int west, int south, int north) {
        int side = meta & 3;
        int base = (meta & 4) == 0 ? LOWER : UPPER;
        int mask = HALF[side];
        int[] neighbors = {east, west, south, north};
        int front = neighbors[side], rear = neighbors[side ^ 1];
        if (turn(meta, front) && neighbors[(front & 3) ^ 1] != meta)
            return base | (mask & HALF[front & 3]);
        if (turn(meta, rear) && neighbors[rear & 3] != meta)
            return base | mask | HALF[rear & 3];
        return base | mask;
    }

    private static boolean turn(int meta, int other) {
        return other >= 0 && ((meta ^ other) & 6) == 2;
    }
}
