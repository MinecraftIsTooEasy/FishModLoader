package worldprobe;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Compare matching cameras. Ignore HUD and allow moving entities, animated sprites and particles. */
public final class CompareWorld {
    private static final List<String> STAGES = List.of("terrain", "portal", "boundary", "nether", "return", "reload");

    private static List<Path> shots(Path root, String backend) throws Exception {
        try (var files = Files.list(root.resolve("test" + backend + "World/screenshots"))) {
            var frames = files.filter(f -> f.toString().endsWith(".png")).sorted().toList();
            if (frames.size() != STAGES.size()) throw new AssertionError("Missing captures for " + backend);
            return frames;
        }
    }

    public static void main(String[] args) throws Exception {
        // Terrain benchmarks capture only the initial camera, before starting the measured route.
        boolean terrainOnly = args.length == 2;
        var gl = terrainOnly ? List.of(Path.of(args[0])) : shots(Path.of(args[0]), "OpenGL");
        var vk = terrainOnly ? List.of(Path.of(args[1])) : shots(Path.of(args[0]), "Vulkan");
        for (int stage = 0; stage < gl.size(); stage++) {
            var reference = ImageIO.read(gl.get(stage).toFile());
            var actual = ImageIO.read(vk.get(stage).toFile());
            int width = reference.getWidth(), height = reference.getHeight();
            if (actual.getWidth() != width || actual.getHeight() != height) throw new AssertionError("Framebuffer mismatch");
            long error = 0, samples = 0;
            for (int y = height / 6; y < height * 3 / 5; y++) {
                for (int x = width / 8; x < width * 7 / 8; x++) {
                    int a = reference.getRGB(x, y), b = actual.getRGB(x, y);
                    for (int shift = 0; shift < 24; shift += 8) {
                        error += Math.abs((a >> shift & 255) - (b >> shift & 255));
                        samples++;
                    }
                }
            }
            double mean = (double)error / samples;
            System.out.printf(Locale.ROOT, "%s mean absolute RGB difference %.3f / 255%n", STAGES.get(stage), mean);
            if (mean > 12) throw new AssertionError("Inspect " + gl.get(stage) + " and " + vk.get(stage));
        }
    }
}
