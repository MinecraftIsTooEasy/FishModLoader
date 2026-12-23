package org.moddedmite.fishloader.smoke;

import net.minecraft.CompressedStreamTools;
import net.minecraft.EnumGameType;
import net.minecraft.NBTTagCompound;
import net.minecraft.WorldInfoShared;
import net.minecraft.WorldSettings;
import net.minecraft.WorldType;

/** Exercise the transformed level metadata without touching a player's world. */
public final class SaveBaseline {
    private SaveBaseline() {}

    public static void verify() {
        var settings = new WorldSettings(7837L, EnumGameType.SURVIVAL, true, false, WorldType.DEFAULT, false);
        var level = write(new WorldInfoShared(settings, "Baseline"), 1);
        level.removeTag("fml_version");
        write(new WorldInfoShared(level), 1);
        // A non-default value distinguishes reading the stored version from always writing 1.
        level.setInteger("fml_version", 7);
        write(new WorldInfoShared(level), 7);
    }

    private static NBTTagCompound write(WorldInfoShared world, int version) {
        var data = new NBTTagCompound();
        world.updateTagCompound(data, null);
        var saved = CompressedStreamTools.decompress(CompressedStreamTools.compress(data));
        if (saved.getInteger("fml_version") != version || saved.getLong("RandomSeed") != 7837L
                || !saved.getString("LevelName").equals("Baseline")) {
            throw new AssertionError("Unexpected world metadata for fml_version=" + version);
        }
        return saved;
    }
}
