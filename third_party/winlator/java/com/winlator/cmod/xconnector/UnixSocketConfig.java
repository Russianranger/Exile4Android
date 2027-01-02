package com.winlator.cmod.xconnector;

/** Where a server listens. Changed for Exile4Android: the app says where, and makes the folder. */
public class UnixSocketConfig {
    public final String path;

    public UnixSocketConfig(String path) {
        // The address of a socket holds 108 bytes, and a longer path would be cut off in silence.
        if (path.getBytes().length > 107) throw new IllegalArgumentException("Path too long for a socket: " + path);
        this.path = path;
    }
}
