import java.nio.file.Files;
import java.nio.file.Path;

import static org.lwjgl.util.shaderc.Shaderc.*;

/** Build-time compiler. Keep host paths and native compiler dependencies out of the bridge. */
public final class ShaderCompiler {
    private static String read(Path path) throws java.io.IOException {
        return Files.readString(path).replace("\r\n", "\n");
    }

    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]), output = Path.of(args[1]);
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        try {
            if (compiler == 0 || options == 0) throw new IllegalStateException("Cannot initialize shaderc");
            shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_4);
            shaderc_compile_options_set_target_spirv(options, shaderc_spirv_version_1_6);
            Path module = Path.of(args[2]);
            if (args.length == 3) {
                String reference = read(module.resolve("voxel.glsl"))
                        .replace("set = GRID_SET, binding = 0", "set = 0, binding = 5")
                        + "\n" + read(module.resolve("dda.glsl"));
                try (var files = Files.newDirectoryStream(source, "*.comp")) {
                    for (var file : files) compile(compiler, options,
                            read(file).replace("// REFERENCE_DDA", reference), shaderc_compute_shader,
                            file.getFileName().toString(), output);
                }
                return;
            }
            String voxel = read(module.resolve("voxel.glsl"));
            String shadows = read(module.resolve("dda.glsl")) + "\n" + read(module.resolve("sun_shadow.glsl"));
            String shapes = read(module.resolve("shapes.glsl")) + "\n";
            String albedo = read(module.resolve("albedo.glsl")) + "\n";
            String nativeSource = read(module.resolve("native.glsl")) + "\n";
            String reflections = nativeSource + albedo + read(module.resolve("water.glsl"));
            String indirect = albedo + read(module.resolve("indirect.glsl"));
            String history = read(module.resolve("history.glsl"));
            for (int i = 3; i < args.length; i++) {
                String name = args[i];
                boolean batch = name.endsWith("-batch.vert");
                boolean gbuffer = name.endsWith("/legacy-gbuffer.frag");
                boolean compute = name.endsWith(".comp");
                boolean quality = name.contains("-quality.");
                boolean gi = name.contains("/shadow-gi") || name.endsWith("/shadow-quality.comp");
                boolean water = name.contains("/legacy-water");
                boolean detailed = water || gbuffer || compute || name.endsWith("/legacy-lighting.frag");
                boolean grid = detailed || name.contains("/legacy-grid");
                String input = compute ? "shadow.comp" : name
                        .replace("-quality.", ".")
                        .replaceAll("legacy-water(-metal|-khr|-position)?", "legacy").replace("legacy-gbuffer", "legacy").replace("legacy-lighting", "legacy").replace("legacy-grid", "legacy")
                        .replace("legacy-batch.vert", "legacy.vert");
                String filename = Path.of(input).getFileName().toString();
                Path path = compute || filename.startsWith("composite.") || filename.equals("bounce.frag") ? module.resolve(filename) : source.resolve(input);
                String text = read(path).replace("// HISTORY_SOURCE", history).replace("// NATIVE_SOURCE", nativeSource);
                if (quality) text = text.replace("#version 460", "#version 460\n#define QUALITY");
                if (name.endsWith("/legacy-water-position.frag")) text = text.replace("#version 460", "#version 460\n#define WATER_POSITION");
                if (name.contains("-metal.")) text = text.replace("#version 460",
                        "#version 460\n#define NATIVE_METAL");
                if (name.contains("-khr.")) text = text.replace("#version 460",
                        "#version 460\n#extension GL_EXT_ray_query : require\n#define NATIVE_KHR");
                if (gi) text = text.replace("#version 460", "#version 460\n#define GI")
                        .replace("// GI_SOURCE", indirect);
                if (water) text = text.replace("#version 460", "#version 460\n#define WATER")
                        .replace("// WATER_SOURCE", reflections);
                if (gbuffer) text = text.replace("#version 460", "#version 460\n#define GBUFFER");
                if (detailed) text = text.replace("#version 460", "#version 460\n#define DETAILED");
                if (grid) text = text.replace("#version 460", "#version 460\n#define VOXEL_GRID")
                        .replace("// VOXEL_SOURCE", voxel).replace("// SHADOW_SOURCE", detailed ? shapes + shadows : shadows);
                if (batch) text = text.replace("#version 460", "#version 460\n#define TERRAIN_BATCH");
                int stage = compute ? shaderc_compute_shader : name.endsWith(".vert") ? shaderc_vertex_shader : shaderc_fragment_shader;
                compile(compiler, options, text, stage, name, output);
            }
        } finally {
            if (options != 0) shaderc_compile_options_release(options);
            if (compiler != 0) shaderc_compiler_release(compiler);
        }
    }

    private static void compile(long compiler, long options, String text, int stage, String name, Path output)
            throws java.io.IOException {
        long result = shaderc_compile_into_spv(compiler, text, stage, name, "main", options);
        if (result == 0) throw new IllegalStateException("No output for " + name);
        try {
            if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success)
                throw new IllegalStateException(shaderc_result_get_error_message(result));
            var code = shaderc_result_get_bytes(result);
            byte[] bytes = new byte[code.remaining()];
            code.get(bytes);
            Path file = output.resolve(name + ".spv");
            Files.createDirectories(file.getParent());
            Files.write(file, bytes);
        } finally {
            shaderc_result_release(result);
        }
    }
}
