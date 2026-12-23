package org.moddedmite.fishloader.builtin.probe_support.api;

public enum Phase {
    PRE_LAUNCH("preLaunch"), MAIN("main"), CLIENT("client"), SERVER("server");

    public final String key;

    Phase(String key) {
        this.key = key;
    }
}
