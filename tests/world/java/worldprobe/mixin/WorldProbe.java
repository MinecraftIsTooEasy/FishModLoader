package worldprobe.mixin;

import net.minecraft.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import worldprobe.BlockIdProbe;
import worldprobe.Scenario;
import worldprobe.WorldProfile;
import org.lwjglx.graphics.FrameMetrics;

import java.nio.file.Files;
import java.nio.file.Path;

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
        if (Scenario.requested == 0 && mc.theWorld != null) {
            // Freeze the rendered sky, leaving the server clock and player movement untouched.
            mc.theWorld.setTotalWorldTime(6000L);
            mc.prev_raining_strength_for_render_view_entity = mc.raining_strength_for_render_view_entity = 0;
        }
        try {
            if (Scenario.requested == 0 && mc.theWorld != null && probeFrames >= 150 && mc.renderViewEntity != null)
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
            boolean terrain = FrameMetrics.ENABLED && Scenario.TERRAIN_ONLY;
            if (probeRuns == (terrain ? 1 : FrameMetrics.ENABLED ? 5 : 2)) {
                if (FrameMetrics.ENABLED) WorldProfile.finish();
                if (!terrain) Scenario.checkScreenshots();
                Files.writeString(Path.of("verified.txt"), terrain ? "Terrain benchmark passed" : "World re-entry passed");
                mc.shutdown();
                return;
            }
            mc.gameSettings.pauseOnLostFocus = false;
            if (BlockIdProbe.PERSIST) {
                if (probeRuns == 0) BlockIdProbe.install();
                else Scenario.requested = 5;
            }
            mc.launchIntegratedServer("WorldProbe", "WorldProbe",
                    new WorldSettings(7837L, EnumGameType.SURVIVAL, true, false, WorldType.DEFAULT, false));
            return;
        }
        if (Scenario.TERRAIN_ONLY && mc.thePlayer != null && mc.thePlayer.isDead)
            throw new AssertionError("Player died during terrain benchmark");
        if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) return;
        int step = Scenario.requested;
        if (step != Scenario.completed || mc.thePlayer.dimension != (step == 3 ? -1 : 0)) return;
        probeFrames++;
        if (Scenario.STRESS && step == 1 && probeFrames == 50) mc.refreshResources();
        if (probeFrames == 100 && probeRuns < 2) {
            mc.take_screenshot_next_tick = true;
        }
        if (probeFrames == 110) {
            if (BlockIdProbe.PERSIST && (step == 1 || step == 5)) {
                BlockIdProbe.checkBoundary(mc.theWorld, step == 1 ? "client update" : "client re-entry");
            }
            if (Scenario.STRESS && (step == 1 || step == 2)) {
                int x = Scenario.baseX + 15, z = Scenario.baseZ + 22;
                int lamp = mc.theWorld.getBlockId(x, 150, z);
                int chest = mc.theWorld.getBlockId(x + 1, 150, z);
                boolean entity = mc.theWorld.getBlockTileEntity(x + 1, 150, z) != null;
                if (lamp != (step == 1 ? Block.glowStone.blockID : 0)
                        || chest != (step == 1 ? Block.chest.blockID : 0) || entity != (step == 1))
                    throw new AssertionError("Missing cross-chunk block change at step " + step);
                System.out.println("Verified cross-chunk light and block entity at step " + step);
            }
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
            if (step == 0) BlockIdProbe.verify(mc.theWorld);
            if (step < 4 && !(FrameMetrics.ENABLED && Scenario.TERRAIN_ONLY)) {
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
