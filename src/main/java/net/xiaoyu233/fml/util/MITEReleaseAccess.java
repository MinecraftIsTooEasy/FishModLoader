package net.xiaoyu233.fml.util;

import java.io.IOException;
import java.util.Arrays;

public class MITEReleaseAccess {
    public static final int miteRelease;
    public static final int[] normal_releases = new int[]{153, 155, 156, 157, 162, 163, 167, 168, 171, 173, 174, 179, 180, 181, 183, 186, 187, 190, 191, 194, 195};

    static {
        var loader = MITEReleaseAccess.class.getClassLoader();
        var resource = loader.getResource("net/minecraft/Minecraft.class");
        if (resource == null) resource = loader.getResource("net/minecraft/client/MinecraftClient.class");
        if (resource == null) resource = loader.getResource("atv.class");
        if (resource == null) throw new IllegalStateException("Missing MITE game class for release detection");
        try (var input = resource.openStream()) {
            miteRelease = MITEReleaseReader.read(input);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static boolean isExperimental() {
        return Arrays.stream(normal_releases).noneMatch(i -> i == miteRelease);
    }
}
