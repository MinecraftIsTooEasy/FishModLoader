package worldprobe.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import worldprobe.Scenario;

@Mixin(MinecraftServer.class)
public class ServerProbe {
    @Inject(method = "tick", at = @At("RETURN"))
    private void advanceScenario(CallbackInfo ci) {
        Scenario.tick((MinecraftServer)(Object)this);
    }
}
