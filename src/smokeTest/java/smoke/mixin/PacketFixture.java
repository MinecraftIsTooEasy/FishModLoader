package smoke.mixin;

import net.minecraft.Chunk;
import net.minecraft.Packet97MultiBlockChange;
import net.minecraft.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Supply deterministic world reads without booting a world in the launch probes. */
@Mixin(Packet97MultiBlockChange.class)
public class PacketFixture {
    @Redirect(method = "<init>(II[SILnet/minecraft/World;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/World;getChunkFromChunkCoords(II)Lnet/minecraft/Chunk;"))
    private Chunk chunk(World world, int x, int z) {
        return null;
    }

    @Redirect(method = "<init>(II[SILnet/minecraft/World;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/Chunk;getBlockID(III)I"))
    private int blockId(Chunk chunk, int x, int y, int z) {
        return (x << 8) | y;
    }

    @Redirect(method = "<init>(II[SILnet/minecraft/World;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/Chunk;getBlockMetadata(III)I"))
    private int metadata(Chunk chunk, int x, int y, int z) {
        return z;
    }
}
