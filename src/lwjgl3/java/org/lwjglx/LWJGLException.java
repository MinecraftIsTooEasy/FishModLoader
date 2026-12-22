package org.lwjglx;

public class LWJGLException extends Exception {
    public LWJGLException() {}
    public LWJGLException(Throwable cause) { super(cause); }
    public LWJGLException(String message, Throwable cause) { super(message, cause); }
    public LWJGLException(String message) {
        super(message);
    }
}
