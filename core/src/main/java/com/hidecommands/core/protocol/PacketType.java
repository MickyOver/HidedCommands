package com.hidecommands.core.protocol;

public enum PacketType {
    REQUEST_BACKENDS(1),
    RESPONSE_BACKENDS(2),
    REQUEST_CHILDREN(3),
    RESPONSE_CHILDREN(4),
    REQUEST_CYCLE(5),
    REQUEST_SET_GROUP(6),
    RESPONSE_OPERATION(7),
    REQUEST_STATUS(8),
    RESPONSE_STATUS(9),
    REQUEST_CYCLE_CATEGORY(10),
    REQUEST_RELOAD(11),
    RESPONSE_RELOAD(12),
    REQUEST_SET_FILTERING(13),
    REQUEST_CYCLE_BACKEND(14),
    REQUEST_SET_RECONNECT_BOUNCE(15),
    REQUEST_COMMAND_ROOT_HINTS(16),
    REQUEST_BACKEND_PLUGINS(17),
    REQUEST_FORCE_COMMAND_REFRESH(18),
    REQUEST_CYCLE_SUBTREE(19);

    private final int id;

    PacketType(int id) {
        this.id = id;
    }

    public int id() {
        return id;
    }

    public static PacketType fromId(int id) {
        for (PacketType value : values()) {
            if (value.id == id) {
                return value;
            }
        }
        throw new IllegalArgumentException("Unknown packet type id: " + id);
    }
}
