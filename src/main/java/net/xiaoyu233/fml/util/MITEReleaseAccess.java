package net.xiaoyu233.fml.util;

import java.io.IOException;
import java.util.Arrays;

public class MITEReleaseAccess {
    public static final int miteRelease;
    public static final int[] normal_releases = new int[]{153, 155, 156, 157, 162, 163, 167, 168, 171, 173, 174, 179, 180, 181, 183, 186, 187, 190, 191, 194, 195};

    static {
        try (var input = MITEReleaseAccess.class.getResourceAsStream("/net/minecraft/Minecraft.class")) {
            miteRelease = MITEReleaseReader.read(input);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static boolean isExperimental() {
        return Arrays.stream(normal_releases).noneMatch(i -> i == miteRelease);
    }
}
