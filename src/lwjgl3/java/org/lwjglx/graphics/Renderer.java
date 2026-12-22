package org.lwjglx.graphics;

import org.lwjglx.LWJGLException;
import org.lwjglx.opengl.PixelFormat;

/** One rendering session. Display owns the SDL window and closes the session before destroying it. */
public interface Renderer extends AutoCloseable {
    /** Configure any pre-window attributes and return the required SDL window flags. */
    long prepareWindow(PixelFormat format);
    void create(long window) throws LWJGLException;
    void resize(int pixelWidth, int pixelHeight);
    void setSwapInterval(int interval);
    boolean present();
    boolean isCurrent();
    String adapter();
    String version();

    /** Must also tolerate a partially initialized session. */
    @Override void close();
}
