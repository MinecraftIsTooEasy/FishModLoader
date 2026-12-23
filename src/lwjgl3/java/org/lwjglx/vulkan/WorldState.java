package org.lwjglx.vulkan;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Set;

import static org.lwjgl.opengl.GL11.*;

/** Fixed-function state evaluated at draw time, including during display-list playback. */
final class WorldState {
    // std430 State in legacy.vert, two matrices and eleven vec4 records.
    static final int STRIDE = 304;
    final Vector4f fog = new Vector4f(), ambient = new Vector4f(.2f,.2f,.2f,1);
    final Vector4f[] direction = {new Vector4f(0,0,1,0), new Vector4f(0,0,1,0)};
    final Vector4f[] diffuse = {new Vector4f(1), new Vector4f()};
    final Vector4f normal = new Vector4f(0,0,1,0);
    final Matrix4f planes = new Matrix4f();
    final int[] generators = new int[4];
    int fogMode = GL_EXP, material = GL_AMBIENT_AND_DIFFUSE;
    float start, end = 1, density = 1, lightU, lightV, lineWidth = 1, factor, units;
    private final ArrayDeque<Runnable> attributes = new ArrayDeque<>();

    void push(LegacyScene s, int mask) {
        var caps = Set.copyOf(s.enabled);
        var color = new Vector4f(s.color);
        int depth = s.depthFunc, cull = s.cull;
        var blend = s.blend;
        var scissor = s.scissor;
        float alpha = s.alpha;
        int channels = s.mask, shading = s.shading;
        boolean texture = s.textures.enabled[0], lightmap = s.textures.enabled[1];
        boolean write = s.depthMask;
        float width = lineWidth;
        attributes.push(() -> {
            if ((mask & GL_ENABLE_BIT) != 0) {
                s.enabled.clear();
                s.enabled.addAll(caps);
                s.textures.enabled[0] = texture;
                s.textures.enabled[1] = lightmap;
            }
            if ((mask & GL_SCISSOR_BIT) != 0) {
                s.scissor = scissor;
                if (caps.contains(GL_SCISSOR_TEST)) s.enabled.add(GL_SCISSOR_TEST);
                else s.enabled.remove(GL_SCISSOR_TEST);
            }
            if ((mask & GL_COLOR_BUFFER_BIT) != 0) {
                s.blend = blend;
                s.alpha = alpha;
                s.mask = channels;
            }
            if ((mask & GL_LIGHTING_BIT) != 0) s.shading = shading;
            if ((mask & GL_CURRENT_BIT) != 0) s.color.set(color);
            if ((mask & GL_LINE_BIT) != 0) lineWidth = width;
            if ((mask & GL_POLYGON_BIT) != 0) s.cull = cull;
            if ((mask & GL_DEPTH_BUFFER_BIT) != 0) {
                s.depthFunc = depth;
                s.depthMask = write;
                if (caps.contains(GL_DEPTH_TEST)) s.enabled.add(GL_DEPTH_TEST);
                else s.enabled.remove(GL_DEPTH_TEST);
            }
        });
    }

    void pop() { attributes.pop().run(); }

    void store(LegacyScene s, LegacyScene.Mesh mesh, ByteBuffer out) {
        var caps = s.enabled;
        int at = out.position();
        s.model.get(at, out);
        if (caps.contains(GL_TEXTURE_GEN_S)) s.texture[0].mul(planes, new Matrix4f()).get(at + 64, out);
        else s.texture[0].get(at + 64, out);
        var light = s.texture[1];
        out.position(at + 128);
        out.putFloat(light.m00()).putFloat(light.m11()).putFloat(light.m30()).putFloat(light.m31());
        out.putFloat(lightU).putFloat(lightV).putFloat(mesh.light ? 1 : 0).putFloat(caps.contains(GL_TEXTURE_GEN_S) ? 1 : 0);
        fog.get(out.position(), out);
        out.position(at + 176);
        out.putFloat(start).putFloat(end).putFloat(density).putFloat(caps.contains(GL_FOG) ? fogMode : 0);
        normal.get(at + 192, out);
        out.putFloat(at + 204, mesh.normals ? 1 : 0);
        ambient.get(at + 208, out);
        out.putFloat(at + 220, caps.contains(GL_LIGHTING) ? 1 : 0);
        for (int i = 0; i < 2; i++) {
            direction[i].get(at + 224 + i * 32, out);
            diffuse[i].get(at + 240 + i * 32, out);
            out.putFloat(at + 252 + i * 32, caps.contains(GL_LIGHT0 + i) ? 1 : 0);
        }
        out.position(at + 288);
        out.putFloat(caps.contains(GL_COLOR_MATERIAL) ? material : 0)
                .putFloat(s.shading == GL_FLAT ? 1 : 0).putLong(0);
    }
}
