package org.moddedmite.fishloader.builtin.id_extend.game.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.Packet97MultiBlockChange;
import net.xiaoyu233.fml.reload.utils.MultiBlockChanges;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(Packet97MultiBlockChange.class)
public class PacketMultiBlockChangeMixin {
    @Shadow public int num_blocks;

    // Keep the original chunk read and only allocate high bytes on the first extended ID.
    @ModifyExpressionValue(method = "<init>(II[SILnet/minecraft/World;)V", require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/Chunk;getBlockID(III)I"))
    private int captureBlockId(int id, @Local(index = 8) int index, @Share("highBytes") LocalRef<byte[]> highBytes) {
        if (id > 255) {
            if (highBytes.get() == null) highBytes.set(new byte[num_blocks]);
            highBytes.get()[index] = (byte) (id >>> 8);
        }
        return id;
    }

    @ModifyArg(method = "<init>(II[SILnet/minecraft/World;)V", index = 0, require = 1,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/PacketComponentBytes;<init>([BLnet/minecraft/Packet;)V"))
    private byte[] encodeBlockIds(byte[] bytes, @Share("highBytes") LocalRef<byte[]> highBytes) {
        return MultiBlockChanges.encode(bytes, highBytes.get());
    }
}
