package worldprobe;

import javax.imageio.ImageIO;
import java.nio.file.Path;
import java.util.Locale;

/** Compare matching cameras. Ignore HUD and allow moving entities, animated sprites and particles. */
public final class CompareWorld {
    public static void main(String[] args) throws Exception {
        var reference = ImageIO.read(Path.of(args[0]).toFile());
        var actual = ImageIO.read(Path.of(args[1]).toFile());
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
        System.out.printf(Locale.ROOT, "terrain mean absolute RGB difference %.3f / 255%n", mean);
        if (mean > 12) throw new AssertionError("Inspect " + Path.of(args[0]) + " and " + Path.of(args[1]));
    }
}
