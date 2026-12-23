package org.moddedmite.fishloader.builtin.debug.game.mixin;

import net.minecraft.DebugAttack;
import net.minecraft.Minecraft;
import net.minecraft.server.MinecraftServer;
import org.moddedmite.fishloader.builtin.debug.DebugSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.io.PrintStream;

@Mixin(DebugAttack.class)
public class DebugAttackTrans {
    @Redirect(method = "start", at = @At(value = "INVOKE", target = "Lnet/minecraft/Minecraft;inDevMode()Z"))
    private static boolean redirectShouldPrintDamageInfo() {
        return DebugSettings.printEntityDamageInfo() || Minecraft.inDevMode();
    }

    @Redirect(method = "flushInstance", at = @At(value = "INVOKE", target = "Ljava/io/PrintStream;println(Ljava/lang/Object;)V"))
    private void flushInstance(PrintStream stream, Object info) {
        MinecraftServer.getServer().getLogAgent().logInfo(info.toString());
    }
}
