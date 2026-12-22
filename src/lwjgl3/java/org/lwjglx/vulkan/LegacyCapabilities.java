package org.lwjglx.vulkan;

/** Only advertise the paths handled by the legacy renderer. R196 also reads these for telemetry. */
public final class LegacyCapabilities {
    private static final LegacyCapabilities INSTANCE = new LegacyCapabilities();
    private LegacyCapabilities() {}
    public static LegacyCapabilities getCapabilities() { return INSTANCE; }

    public final boolean OpenGL13 = true, GL_ARB_multitexture = true, GL_ARB_texture_non_power_of_two = true;
    public final boolean GL_ARB_fragment_program = false, GL_ARB_fragment_shader = false,
            GL_ARB_framebuffer_object = false, GL_ARB_matrix_palette = false, GL_ARB_multisample = false,
            GL_ARB_occlusion_query = false, GL_ARB_pixel_buffer_object = false, GL_ARB_shader_objects = false,
            GL_ARB_texture_cube_map = false, GL_ARB_uniform_buffer_object = false, GL_ARB_vertex_blend = false,
            GL_ARB_vertex_buffer_object = false, GL_ARB_vertex_program = false, GL_ARB_vertex_shader = false,
            GL_NV_fog_distance = false;
}
