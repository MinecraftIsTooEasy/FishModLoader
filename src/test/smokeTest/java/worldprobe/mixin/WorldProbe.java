package worldprobe.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import worldprobe.Scenario;
import worldprobe.WorldProfile;
import org.lwjglx.graphics.FrameMetrics;

import java.nio.file.Files;
import java.nio.file.Path;

/** Test-only driver. Run on the client thread with a disposable copy of the world. */
@Mixin(Minecraft.class)
public class WorldProbe {
    private int probeFrames, probeRuns, probeWait;

    // Keep the benchmark sky and precipitation identical without changing the server's clock.
    @Inject(method = "runGameLoop", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/EntityRenderer;updateCameraAndRender(F)V"))
    private void fixBenchmarkWeather(CallbackInfo ci) {
        if (!FrameMetrics.ENABLED || Scenario.requested != 0) return;
        Minecraft mc = (Minecraft)(Object)this;
        if (mc.theWorld == null) return;
        mc.theWorld.setTotalWorldTime(6000L);
        mc.prev_raining_strength_for_render_view_entity = mc.raining_strength_for_render_view_entity = 0;
    }

    @Inject(method = "runGameLoop", at = @At("RETURN"))
    private void verifyWorld(CallbackInfo ci) throws Exception {
        if (FrameMetrics.ENABLED) WorldProfile.frame();
        Minecraft mc = (Minecraft)(Object)this;
        if (mc.currentScreen instanceof GuiMainMenu) {
            if (++probeWait < (FrameMetrics.ENABLED ? 60 : 30)) return;
            probeWait = 0;
            if (org.lwjglx.opengl.Display.isVulkan() != Boolean.getBoolean("probe.expectVulkan"))
                throw new AssertionError("Unexpected world renderer");
            if (FrameMetrics.ENABLED) WorldProfile.menu(probeRuns);
            if (probeRuns == (FrameMetrics.ENABLED ? 5 : 2)) {
                if (FrameMetrics.ENABLED) WorldProfile.finish();
                Scenario.checkScreenshots();
                Files.writeString(Path.of("verified.txt"), "World re-entry passed");
                mc.shutdown();
                return;
            }
            mc.gameSettings.pauseOnLostFocus = false;
            mc.launchIntegratedServer("WorldProbe", "WorldProbe",
                    new WorldSettings(7837L, EnumGameType.SURVIVAL, true, false, WorldType.DEFAULT, false));
            return;
        }
        if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) return;
        int step = Scenario.requested;
        if (step != Scenario.completed || mc.thePlayer.dimension != (step == 3 ? -1 : 0)) return;
        probeFrames++;
        if (probeFrames == 100 && probeRuns < 2) {
            mc.take_screenshot_next_tick = true;
        }
        if (probeFrames == 110) {
            if (step == 1 && (mc.objectMouseOver == null || !mc.objectMouseOver.isBlockAt(Scenario.baseX + 15, 151, Scenario.baseZ + 17)))
                throw new AssertionError("Missing selection on glass");
            if (step == 2 && (Math.abs(mc.thePlayer.posX - Scenario.baseX - 16.5) > .01
                    || Math.abs(mc.thePlayer.posZ - Scenario.baseZ - 16.5) > .01))
                throw new AssertionError("Camera moved away from chunk boundary");
            if (step == 1 && mc.theWorld.getBlockId(Scenario.baseX + 12, 150, Scenario.baseZ + 20) != Block.portal.blockID)
                throw new AssertionError("Portal missing");
            System.out.println("World step " + step + " run " + probeRuns + " at " + mc.thePlayer.posX + ", " + mc.thePlayer.posY + ", " + mc.thePlayer.posZ);
        }
        if (probeFrames >= 120) {
            if (FrameMetrics.ENABLED && step == 0 && (probeFrames < WorldProfile.WARMUP || WorldProfile.sample())) return;
            if (step < 4) {
                probeFrames = 0;
                Scenario.requested = step + 1;
                return;
            }
            probeRuns++;
            probeFrames = 0;
            // loadWorld(null) flushes the region cache on the client. Finish server writes first.
            var server = mc.getIntegratedServer();
            mc.theWorld.sendQuittingDisconnectingPacket();
            server.initiateShutdown();
            for (int i = 0; i < 600 && !server.isServerStopped(); i++) Thread.sleep(50);
            if (!server.isServerStopped()) throw new AssertionError("Timed out saving the integrated world");
            ThreadedFileIOBase.waitForFinish();
            mc.loadWorld(null);
            mc.displayGuiScreen(new GuiMainMenu());
        }
    }
}
