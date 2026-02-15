package com.hidecommands.core.protocol;

import java.util.List;
import java.util.UUID;

public interface BridgePacket {

    PacketType type();

    long requestId();

    record BackendsRequestPacket(long requestId, UUID playerId) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_BACKENDS;
        }
    }

    record BackendsResponsePacket(long requestId,
                                  boolean success,
                                  String message,
                                  List<String> backends,
                                  List<String> backendIcons,
                                  List<String> backendStates,
                                  boolean reconnectBounceEnabled) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.RESPONSE_BACKENDS;
        }
    }

    record ChildrenRequestPacket(long requestId,
                                 UUID playerId,
                                 String backend,
                                 String parentPath) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_CHILDREN;
        }
    }

    record ChildrenResponsePacket(long requestId,
                                  boolean success,
                                  String message,
                                  String backend,
                                  String parentPath,
                                  List<String> groups,
                                  List<CommandNodeView> nodes) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.RESPONSE_CHILDREN;
        }
    }

    record CycleRequestPacket(long requestId,
                              UUID playerId,
                              String backend,
                              String commandPath) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_CYCLE;
        }
    }

    record CycleSubtreeRequestPacket(long requestId,
                                     UUID playerId,
                                     String backend,
                                     String commandPath) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_CYCLE_SUBTREE;
        }
    }

    record CycleCategoryRequestPacket(long requestId,
                                      UUID playerId,
                                      String backend,
                                      String category) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_CYCLE_CATEGORY;
        }
    }

    record CycleBackendRequestPacket(long requestId,
                                     UUID playerId,
                                     String backend) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_CYCLE_BACKEND;
        }
    }

    record SetGroupRequestPacket(long requestId,
                                 UUID playerId,
                                 String backend,
                                 String commandPath,
                                 String group) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_SET_GROUP;
        }
    }

    record SetFilteringRequestPacket(long requestId,
                                     UUID playerId,
                                     String backend,
                                     boolean enabled) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_SET_FILTERING;
        }
    }

    record SetReconnectBounceRequestPacket(long requestId,
                                           UUID playerId,
                                           boolean enabled) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_SET_RECONNECT_BOUNCE;
        }
    }

    record CommandRootHintsPacket(long requestId,
                                  List<String> assignments) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_COMMAND_ROOT_HINTS;
        }
    }

    record BackendPluginsPacket(long requestId,
                                List<String> plugins) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_BACKEND_PLUGINS;
        }
    }

    record ForceCommandRefreshRequestPacket(long requestId,
                                            String reason) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_FORCE_COMMAND_REFRESH;
        }
    }

    record OperationResponsePacket(long requestId,
                                   boolean success,
                                   String message,
                                   String backend,
                                   String commandPath,
                                   String group) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.RESPONSE_OPERATION;
        }
    }

    record StatusRequestPacket(long requestId, UUID playerId) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_STATUS;
        }
    }

    record ReloadRequestPacket(long requestId, UUID playerId) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.REQUEST_RELOAD;
        }
    }

    record StatusResponsePacket(long requestId,
                                boolean success,
                                String message,
                                List<String> lines) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.RESPONSE_STATUS;
        }
    }

    record ReloadResponsePacket(long requestId,
                                boolean success,
                                String message) implements BridgePacket {
        @Override
        public PacketType type() {
            return PacketType.RESPONSE_RELOAD;
        }
    }
}
