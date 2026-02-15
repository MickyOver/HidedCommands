package com.hidecommands.core;

public final class ChannelConstants {

    public static final String CHANNEL_ID = "hidecommands:bridge";
    // Wire protocol stays on v4 for rolling upgrades with existing backends.
    public static final int PROTOCOL_VERSION = 4;
    // Accept packets produced by the temporary v5 build during transition.
    public static final int COMPAT_PROTOCOL_VERSION = 5;

    private ChannelConstants() {
    }
}
