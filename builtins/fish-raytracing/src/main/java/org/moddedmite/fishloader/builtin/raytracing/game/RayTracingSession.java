package org.moddedmite.fishloader.builtin.raytracing.game;

import net.minecraft.Block;
import net.minecraft.EntityLivingBase;
import net.minecraft.Minecraft;
import net.minecraft.Potion;
import net.minecraft.World;
import org.lwjglx.graphics.TerrainLightingScope;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionKey;
import org.moddedmite.fishloader.builtin.raytracing.scene.SectionSurface;
import org.moddedmite.fishloader.builtin.raytracing.scene.Sunlight;
import org.moddedmite.fishloader.builtin.raytracing.scene.VoxelWindow;

import java.lang.ref.WeakReference;

public final class RayTracingSession {
    private static final String MODE = System.getProperty("fish.rt.mode", "").strip();
    public static final boolean WATER = "water".equalsIgnoreCase(MODE) || "gi".equalsIgnoreCase(MODE) || "quality".equalsIgnoreCase(MODE)
            || "native-water".equalsIgnoreCase(MODE) || "native-gi".equalsIgnoreCase(MODE);
    public static final boolean COMPUTE = WATER || "native".equalsIgnoreCase(MODE) || "compute".equalsIgnoreCase(MODE);
    public static final boolean DETAILED = COMPUTE || "lighting".equalsIgnoreCase(MODE);
    public static final boolean SHADOWS = DETAILED || "voxel".equalsIgnoreCase(MODE) || "auto".equalsIgnoreCase(MODE);
    public static final boolean GRID = SHADOWS || "grid".equalsIgnoreCase(MODE);
    private static volatile RayTracingSession current;

    private final WeakReference<World> world;
    private final int dimension;
    private final long sessionId;
    private final VoxelWindow window = new VoxelWindow(DETAILED);
    private final WaterMaterials materials = WATER ? new WaterMaterials() : null;
    private final SectionSurface surfaces;
    private float[][] positions;
    private int[] translations;
    private int solids;
    private SectionKey origin;
    private final float[] leafUV = new float[16];

    private RayTracingSession(World world, long sessionId, boolean nativeRays) {
        surfaces = nativeRays ? new SectionSurface() : null;
        this.world = new WeakReference<>(world);
        dimension = world.getDimensionId();
        this.sessionId = sessionId;
    }

    public static void reset() { current = null; }

    public static void changed(World world, int x, int z, int mask, boolean edit) {
        var session = current;
        if (session == null || !session.world.refersTo(world)) return;
        session.window.changed(x, z, mask, edit);
        if (DETAILED && !edit) {
            session.window.changed(x - 1, z, mask, false);
            session.window.changed(x + 1, z, mask, false);
            session.window.changed(x, z - 1, mask, false);
            session.window.changed(x, z + 1, mask, false);
        }
    }

    public static boolean supportsLighting(World world) {
        var client = Minecraft.getMinecraft();
        return client.theWorld == world && world.isOverworld() && !world.provider.hasNoSky
                && world.lastLightningBolt <= 0 && !Minecraft.night_vision_override && client.thePlayer != null
                && !client.thePlayer.isPotionActive(Potion.nightVision);
    }

    public static Sunlight sunlight(World world, float partialTick) {
        if (!world.isDaytime()) return null;
        return Sunlight.at(world.getCelestialAngleRadians(partialTick), world.getRainStrength(partialTick));
    }

    private void update(TerrainLightingScope.Voxels target, World world, SectionKey center, boolean daylight) {
        boolean geometry = surfaces != null && target.wantsGeometry();
        window.update(center, new SectionReader(world, materials), (x, y, z, words) -> {
            target.put(x, y, z, words);
            if (geometry) surfaces.detailed(x, y, z, words);
        }, 8, 500_000);
        if (geometry && (daylight || WATER)) {
            if (!center.equals(origin) || surfaces.changed()) {
                origin = center;
                var mesh = WATER ? surfaces.snapshot(center, 500_000) : surfaces.sunSnapshot(center, 500_000);
                positions = null;
                translations = null;
                if (mesh != null) {
                    solids = mesh.solidInstances();
                    positions = new float[mesh.instances().size()][];
                    translations = new int[positions.length * 3];
                    for (int i = 0; i < positions.length; i++) {
                        var part = mesh.instances().get(i);
                        positions[i] = part.xyz();
                        translations[3*i] = part.x();
                        translations[3*i+1] = part.y();
                        translations[3*i+2] = part.z();
                    }
                }
            }
            if (positions != null) target.geometry(positions, translations, solids);
        }
    }

    public static void prepare(TerrainLightingScope scope, EntityLivingBase view, double partialTick, Sunlight sun) {
        if (!GRID) return;
        double x = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTick;
        double y = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTick;
        double z = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTick;
        var target = scope.voxels(x, y, z, DETAILED);
        World world = view.worldObj;
        if (target == null) return;
        if (sun != null) target.sun(sun.x(), sun.y(), 0, sun.strength());
        else if (DETAILED) target.sun(0, 1, 0, 0);
        var session = current;
        // Each epoch owns a distinct queue. Late events cannot reach the next world's slots.
        boolean reset = session == null || !session.world.refersTo(world) || session.sessionId != target.sessionId()
                || session.dimension != world.getDimensionId();
        if (COMPUTE) target.compute(reset);
        if (reset) {
            current = session = new RayTracingSession(world, target.sessionId(), target.wantsGeometry());
        }
        session.update(target, world, SectionKey.at(x, y, z), sun != null);
        if (DETAILED) {
            for (int i = 0; i < 4; i++) {
                var icon = Block.leaves.getIcon(1, i);
                session.leafUV[i * 4] = icon == null ? 0 : icon.getMinU();
                session.leafUV[i * 4 + 1] = icon == null ? 0 : icon.getMinV();
                session.leafUV[i * 4 + 2] = icon == null ? 0 : icon.getMaxU();
                session.leafUV[i * 4 + 3] = icon == null ? 0 : icon.getMaxV();
            }
            target.details(session.leafUV, session.window.lights(x, y, z));
            if (WATER) {
                var palette = session.materials.update(world.getSkyColor(view, (float) partialTick));
                // Forty seconds per loop. Reduce the tick count before converting to float.
                palette[63] = (float) ((Math.floorMod(world.getTotalWorldTime(), 800L) + partialTick) / 800.0);
                target.reflections(palette);
            }
        }
    }
}
