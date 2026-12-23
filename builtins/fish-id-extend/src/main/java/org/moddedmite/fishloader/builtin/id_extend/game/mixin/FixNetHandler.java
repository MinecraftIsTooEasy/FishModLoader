package org.moddedmite.fishloader.builtin.id_extend.game.mixin;

import net.minecraft.NetClientHandler;
import net.minecraft.Packet97MultiBlockChange;
import net.minecraft.WorldClient;
import net.xiaoyu233.fml.reload.utils.MultiBlockChanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(NetClientHandler.class)
public class FixNetHandler {
    @Shadow private WorldClient worldClient;

    @Overwrite
    public void handleMultiBlockChange(Packet97MultiBlockChange packet) {
        MultiBlockChanges.decode(packet.getBytes(), packet.num_blocks, packet.chunk_x, packet.chunk_z,
                (x, y, z, id, metadata) -> {
                    worldClient.setBlockAndMetadataAndInvalidate(x, y, z, id, metadata);
                    if (worldClient.hasSkylight()) {
                        worldClient.getChunkFromBlockCoords(x, z).addPendingSkylightUpdate(x, y, z);
                    }
                });
    }
}
