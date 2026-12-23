package org.moddedmite.fishloader.builtin.id_extend.game.mixin;

import net.minecraft.BlockFire;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(BlockFire.class)
public class BlockFireMixin {
    @ModifyConstant(method = "<init>", constant = @Constant(intValue = 256))
    private int modifyChanceTableSize(int val){
        return 4096;
    }
}
