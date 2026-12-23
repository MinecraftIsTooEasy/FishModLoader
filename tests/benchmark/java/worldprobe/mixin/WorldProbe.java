package worldprobe.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import worldprobe.WorldProfile;
import worldprobe.ShadowScene;
import org.lwjglx.graphics.FrameMetrics;

/** Test-only driver. Run on the client thread with a disposable copy of the world. */
@Mixin(Minecraft.class)
public class WorldProbe {
    private int probeFrames, probeRuns, probeWait;

    @Inject(method = "runGameLoop", at = @At("HEAD"))
    private void startLoop(CallbackInfo ci) {
        if (FrameMetrics.ENABLED) {
            WorldProfile.begin();
            FrameMetrics.readback = ((Minecraft)(Object)this).take_screenshot_next_tick;
        }
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    private void startTick(CallbackInfo ci) {
        if (FrameMetrics.DETAIL) WorldProfile.tickStart = System.nanoTime();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void endTick(CallbackInfo ci) {
        if (FrameMetrics.DETAIL) WorldProfile.tickNanos += System.nanoTime() - WorldProfile.tickStart;
    }

    // Keep limitFramerate=3 so EntityRenderer still uses its original chunk update deadline.
    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;sync(I)V"))
    private void paceClient(int fps) {
        if (FrameMetrics.ENABLED) WorldProfile.sync(fps);
        else org.lwjglx.opengl.Display.sync(fps);
    }

    @Redirect(method = "runGameLoop", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/EntityRenderer;updateCameraAndRender(F)V"))
    private void renderProbeCamera(EntityRenderer renderer, float partial) {
        if (!FrameMetrics.ENABLED) {
            renderer.updateCameraAndRender(partial);
            return;
        }
        Minecraft mc = (Minecraft)(Object)this;
        WorldProfile.camera();
        if (mc.theWorld != null) {
            // Freeze the rendered sky, leaving the server clock and player movement untouched.
            if (ShadowScene.ENABLED && probeFrames >= 100 && mc.renderViewEntity != null)
                ShadowScene.frame(mc.theWorld, mc.renderViewEntity, probeFrames);
            else mc.theWorld.setTotalWorldTime(6000L);
            mc.prev_raining_strength_for_render_view_entity = mc.raining_strength_for_render_view_entity = 0;
        }
        try {
            if (mc.theWorld != null && probeFrames >= 150 && mc.renderViewEntity != null)
                WorldProfile.renderTerrain(mc.renderViewEntity, renderer, partial);
            else renderer.updateCameraAndRender(partial);
        } finally {
            if (FrameMetrics.DETAIL) WorldProfile.cameraNanos += System.nanoTime() - WorldProfile.cameraStart;
        }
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
            if (probeRuns == 1) {
                WorldProfile.finish();
                mc.shutdown();
                return;
            }
            mc.gameSettings.pauseOnLostFocus = false;
            if (ShadowScene.ENABLED) mc.gameSettings.gui_mode = 2;
            mc.launchIntegratedServer("WorldProbe", "WorldProbe",
                    new WorldSettings(7837L, EnumGameType.SURVIVAL, true, false, WorldType.DEFAULT, false));
            return;
        }
        if (mc.thePlayer != null && mc.thePlayer.isDead)
            throw new AssertionError("Player died during terrain benchmark");
        if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) return;
        if (mc.thePlayer.dimension != 0) return;
        probeFrames++;
        if (ShadowScene.ENABLED ? ShadowScene.capture(probeFrames) : probeFrames == 100)
            mc.take_screenshot_next_tick = true;
        if (probeFrames < WorldProfile.WARMUP || WorldProfile.sample()) return;
        probeRuns++;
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
