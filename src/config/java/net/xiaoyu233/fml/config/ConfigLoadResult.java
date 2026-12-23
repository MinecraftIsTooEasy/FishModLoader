package net.xiaoyu233.fml.config;

import java.nio.file.Path;

/** A failed read preserves the previous settings and never runs the reload callback. */
public record ConfigLoadResult(Path path, boolean rewritten, boolean restartRequired, Exception error) {
    public boolean successful() {
        return error == null;
    }
}
