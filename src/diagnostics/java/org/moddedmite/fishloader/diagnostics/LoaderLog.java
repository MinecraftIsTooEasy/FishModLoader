package org.moddedmite.fishloader.diagnostics;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Early logging can run before the loader configuration and registry exist. */
public final class LoaderLog {
    public static final String LOG_FILE = "fabric.log.file";
    public static final String LOG_LEVEL = "fabric.log.level";
    public static final Logger LOGGER = LogManager.getLogger("fishloader");

    private LoaderLog() {}
}
