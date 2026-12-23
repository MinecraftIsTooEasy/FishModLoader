package org.moddedmite.fishloader.builtin.id_extend.game.mixin;

import net.minecraft.NetClientHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(NetClientHandler.class)
public class NetClientHandlerMixin {
    @ModifyConstant(method = "handleMultiBlockChange(Lnet/minecraft/Packet52MultiBlockChange;)V", constant = @Constant(intValue = 4095, ordinal = 0))
    private int modifyBlockIdLimit2(int original){
        //Invalid AND operator
        return 0b11111111111111111111111111111111;
    }
    @ModifyConstant(method = "handleMultiBlockChange(Lnet/minecraft/Packet52MultiBlockChange;)V", constant = @Constant(intValue = 4))
    private int modifyBlockIdLimit3(int original){
        return 8;
    }

    @ModifyConstant(method = "handleBlockFX", constant = @Constant(intValue = 0xFF))
    private int invalidateBlockFXAndOP(int original){
        //We now support 12bits!!!!
        return 0b111111111111; // 4095
    }

    @ModifyConstant(method = "handleBlockFX", constant = @Constant(intValue = 8), slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/EnumBlockFX;destroy:Lnet/minecraft/EnumBlockFX;")))
    private int moveBlockFXOriginalBlockReadPtr(int original){
        return 12;
    }

    @ModifyConstant(method = "handleBlockFX", constant = @Constant(intValue = 12), slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/EnumBlockFX;destroy:Lnet/minecraft/EnumBlockFX;")))
    private int moveBlockFXSuccessorBlockReadPtr(int original){
        return 16;
    }

    @ModifyConstant(method = "handleBlockFX", constant = @Constant(intValue = 20), slice = @Slice(from = @At(value = "FIELD", target = "Lnet/minecraft/EnumBlockFX;destroy:Lnet/minecraft/EnumBlockFX;")))
    private int moveBlockFXSuccessorMetaReadPtr(int original){
        return 28;
    }

}
