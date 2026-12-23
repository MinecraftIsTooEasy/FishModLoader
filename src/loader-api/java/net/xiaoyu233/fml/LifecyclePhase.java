package net.xiaoyu233.fml;

/** Progress of the loader's built-in entrypoints. Game registries may initialize at any point. */
public enum LifecyclePhase {
    NEW,
    DISCOVERED,
    PRE_LAUNCH,
    /** Pre-launch hooks completed. Waiting for the game entrypoint. */
    READY,
    MAIN,
    CLIENT,
    SERVER,
    /** Common and side-specific entrypoints have returned successfully. */
    INITIALIZED,
    FAILED
}
