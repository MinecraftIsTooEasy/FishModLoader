package org.lwjglx.graphics;

import org.lwjgl.system.MemoryStack;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL33;
import org.lwjgl.opengl.EXTTimerQuery;

import static org.lwjgl.opengl.GL15.*;
import org.lwjglx.LWJGLException;
import org.lwjglx.opengl.PixelFormat;

import static org.lwjgl.sdl.SDLError.SDL_GetError;
import static org.lwjgl.sdl.SDLVideo.*;

final class OpenGLRenderer implements Renderer {
    private long window;
    private long context;
    private int[] queries;
    private int current;
    private long[] pending;
    private boolean timing, arb;

    @Override
    public long prepareWindow(PixelFormat format) {
        // MITE uses display lists, matrix stacks and client-side vertex arrays.
        SDL_GL_ResetAttributes();
        if (format.bits() > 0) SDL_GL_SetAttribute(SDL_GL_BUFFER_SIZE, format.bits());
        SDL_GL_SetAttribute(SDL_GL_ALPHA_SIZE, format.alpha());
        SDL_GL_SetAttribute(SDL_GL_DEPTH_SIZE, format.depthBits());
        SDL_GL_SetAttribute(SDL_GL_STENCIL_SIZE, format.stencil());
        if (format.samples() > 0) {
            SDL_GL_SetAttribute(SDL_GL_MULTISAMPLEBUFFERS, 1);
            SDL_GL_SetAttribute(SDL_GL_MULTISAMPLESAMPLES, format.samples());
        }
        if (format.stereo()) SDL_GL_SetAttribute(SDL_GL_STEREO, 1);
        if (format.srgb()) SDL_GL_SetAttribute(SDL_GL_FRAMEBUFFER_SRGB_CAPABLE, 1);
        SDL_GL_SetAttribute(SDL_GL_DOUBLEBUFFER, 1);
        return SDL_WINDOW_OPENGL;
    }

    @Override
    public void create(long window) throws LWJGLException {
        this.window = window;
        context = SDL_GL_CreateContext(window);
        if (context == 0) throw new LWJGLException("OpenGL context: " + SDL_GetError());
        var caps = GL.createCapabilities();
        arb = caps.GL_ARB_timer_query || caps.OpenGL33;
        if (FrameMetrics.ENABLED && (arb || caps.GL_EXT_timer_query)) {
            queries = new int[8];
            pending = new long[queries.length];
            glGenQueries(queries);
        }
        System.out.println("FishLoader SDL3 / OpenGL " + version() + " / " + adapter());
    }

    // The game updates its own GL viewport, including the fixed-size panorama.
    @Override public void resize(int pixelWidth, int pixelHeight) {}
    @Override public void setSwapInterval(int interval) {
        SDL_GL_SetSwapInterval(interval);
        if (FrameMetrics.ENABLED) {
            try (var stack = MemoryStack.stackPush()) {
                var actual = stack.mallocInt(1);
                if (SDL_GL_GetSwapInterval(actual)) FrameMetrics.swapInterval = actual.get(0);
            }
        }
    }
    @Override public boolean present() {
        if (!FrameMetrics.ENABLED) return SDL_GL_SwapWindow(window);
        long id = FrameMetrics.submitted();
        if (timing) {
            glEndQuery(GL33.GL_TIME_ELAPSED);
            pending[current] = id;
            current = (current + 1) % queries.length;
        }
        long start = FrameMetrics.DETAIL ? System.nanoTime() : 0;
        boolean result = SDL_GL_SwapWindow(window);
        if (FrameMetrics.DETAIL) FrameMetrics.present += System.nanoTime() - start;
        if (result) FrameMetrics.published(FrameMetrics.sceneStart, id);
        if (queries == null) return result;
        int query = queries[current];
        if (pending[current] != 0 && glGetQueryObjecti(query, GL_QUERY_RESULT_AVAILABLE) != 0) {
            long nanos = arb ? GL33.glGetQueryObjectui64(query, GL_QUERY_RESULT)
                    : EXTTimerQuery.glGetQueryObjectui64EXT(query, GL_QUERY_RESULT);
            FrameMetrics.gpuResult.accept(pending[current], nanos);
            pending[current] = 0;
        }
        timing = pending[current] == 0;
        if (timing) glBeginQuery(GL33.GL_TIME_ELAPSED, query);
        return result;
    }
    @Override public boolean isCurrent() { return context != 0 && SDL_GL_GetCurrentContext() == context; }
    @Override public String adapter() { return GL11.glGetString(GL11.GL_RENDERER); }
    @Override public String version() { return GL11.glGetString(GL11.GL_VERSION); }

    @Override
    public void close() {
        if (context == 0) return;
        if (queries != null) {
            if (timing) glEndQuery(GL33.GL_TIME_ELAPSED);
            glDeleteQueries(queries);
        }
        GL.setCapabilities(null);
        SDL_GL_DestroyContext(context);
        context = 0;
        window = 0;
    }
}
