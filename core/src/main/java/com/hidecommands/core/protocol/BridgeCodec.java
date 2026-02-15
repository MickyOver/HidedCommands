package com.hidecommands.core.protocol;

import com.hidecommands.core.ChannelConstants;
import com.hidecommands.core.protocol.BridgePacket.BackendsRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.BackendsResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.BackendPluginsPacket;
import com.hidecommands.core.protocol.BridgePacket.ChildrenRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.ChildrenResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.CommandRootHintsPacket;
import com.hidecommands.core.protocol.BridgePacket.ForceCommandRefreshRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleSubtreeRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleCategoryRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleBackendRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.OperationResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.ReloadRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.ReloadResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.SetGroupRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.SetFilteringRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.SetReconnectBounceRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.StatusRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.StatusResponsePacket;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class BridgeCodec {

    private BridgeCodec() {
    }

    public static byte[] encode(BridgePacket packet) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(output);

            data.writeInt(ChannelConstants.PROTOCOL_VERSION);
            data.writeInt(packet.type().id());
            data.writeLong(packet.requestId());

            switch (packet) {
                case BackendsRequestPacket message -> {
                    writeUuid(data, message.playerId());
                }
                case BackendsResponsePacket message -> {
                    data.writeBoolean(message.success());
                    writeString(data, message.message());
                    writeStringList(data, message.backends());
                    writeStringList(data, message.backendIcons());
                    writeStringList(data, message.backendStates());
                    data.writeBoolean(message.reconnectBounceEnabled());
                }
                case ChildrenRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    writeString(data, message.parentPath());
                }
                case ChildrenResponsePacket message -> {
                    data.writeBoolean(message.success());
                    writeString(data, message.message());
                    writeString(data, message.backend());
                    writeString(data, message.parentPath());
                    writeStringList(data, message.groups());
                    writeNodes(data, message.nodes());
                }
                case CycleRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    writeString(data, message.commandPath());
                }
                case CycleSubtreeRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    writeString(data, message.commandPath());
                }
                case CycleCategoryRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    writeString(data, message.category());
                }
                case CycleBackendRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                }
                case SetGroupRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    writeString(data, message.commandPath());
                    writeString(data, message.group());
                }
                case SetFilteringRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    writeString(data, message.backend());
                    data.writeBoolean(message.enabled());
                }
                case SetReconnectBounceRequestPacket message -> {
                    writeUuid(data, message.playerId());
                    data.writeBoolean(message.enabled());
                }
                case CommandRootHintsPacket message -> {
                    writeStringList(data, message.assignments());
                }
                case BackendPluginsPacket message -> {
                    writeStringList(data, message.plugins());
                }
                case ForceCommandRefreshRequestPacket message -> {
                    writeString(data, message.reason());
                }
                case OperationResponsePacket message -> {
                    data.writeBoolean(message.success());
                    writeString(data, message.message());
                    writeString(data, message.backend());
                    writeString(data, message.commandPath());
                    writeString(data, message.group());
                }
                case StatusRequestPacket message -> {
                    writeUuid(data, message.playerId());
                }
                case ReloadRequestPacket message -> {
                    writeUuid(data, message.playerId());
                }
                case StatusResponsePacket message -> {
                    data.writeBoolean(message.success());
                    writeString(data, message.message());
                    writeStringList(data, message.lines());
                }
                case ReloadResponsePacket message -> {
                    data.writeBoolean(message.success());
                    writeString(data, message.message());
                }
                default -> throw new IllegalStateException("Unhandled packet: " + packet.getClass().getName());
            }

            data.flush();
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    public static BridgePacket decode(byte[] data) throws IOException {
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(data))) {
            int protocolVersion = input.readInt();
            if (!isSupportedProtocolVersion(protocolVersion)) {
                throw new IOException("Unsupported protocol version: " + protocolVersion);
            }

            PacketType packetType = PacketType.fromId(input.readInt());
            long requestId = input.readLong();

            return switch (packetType) {
                case REQUEST_BACKENDS -> new BackendsRequestPacket(requestId, readUuid(input));
                case RESPONSE_BACKENDS -> new BackendsResponsePacket(
                    requestId,
                    input.readBoolean(),
                    readString(input),
                    readStringList(input),
                    readStringList(input),
                    input.available() > 0 ? readStringList(input) : List.of(),
                    input.available() > 0 ? input.readBoolean() : true
                );
                case REQUEST_CHILDREN -> new ChildrenRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    readString(input)
                );
                case RESPONSE_CHILDREN -> new ChildrenResponsePacket(
                    requestId,
                    input.readBoolean(),
                    readString(input),
                    readString(input),
                    readString(input),
                    readStringList(input),
                    readNodes(input)
                );
                case REQUEST_CYCLE -> new CycleRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    readString(input)
                );
                case REQUEST_CYCLE_SUBTREE -> new CycleSubtreeRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    readString(input)
                );
                case REQUEST_CYCLE_CATEGORY -> new CycleCategoryRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    readString(input)
                );
                case REQUEST_CYCLE_BACKEND -> new CycleBackendRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input)
                );
                case REQUEST_SET_GROUP -> new SetGroupRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    readString(input),
                    readString(input)
                );
                case REQUEST_SET_FILTERING -> new SetFilteringRequestPacket(
                    requestId,
                    readUuid(input),
                    readString(input),
                    input.readBoolean()
                );
                case REQUEST_SET_RECONNECT_BOUNCE -> new SetReconnectBounceRequestPacket(
                    requestId,
                    readUuid(input),
                    input.readBoolean()
                );
                case REQUEST_COMMAND_ROOT_HINTS -> new CommandRootHintsPacket(
                    requestId,
                    readStringList(input)
                );
                case REQUEST_BACKEND_PLUGINS -> new BackendPluginsPacket(
                    requestId,
                    readStringList(input)
                );
                case REQUEST_FORCE_COMMAND_REFRESH -> new ForceCommandRefreshRequestPacket(
                    requestId,
                    readString(input)
                );
                case RESPONSE_OPERATION -> new OperationResponsePacket(
                    requestId,
                    input.readBoolean(),
                    readString(input),
                    readString(input),
                    readString(input),
                    readString(input)
                );
                case REQUEST_STATUS -> new StatusRequestPacket(requestId, readUuid(input));
                case REQUEST_RELOAD -> new ReloadRequestPacket(requestId, readUuid(input));
                case RESPONSE_STATUS -> new StatusResponsePacket(
                    requestId,
                    input.readBoolean(),
                    readString(input),
                    readStringList(input)
                );
                case RESPONSE_RELOAD -> new ReloadResponsePacket(
                    requestId,
                    input.readBoolean(),
                    readString(input)
                );
            };
        }
    }

    private static boolean isSupportedProtocolVersion(int protocolVersion) {
        return protocolVersion == ChannelConstants.PROTOCOL_VERSION
            || protocolVersion == ChannelConstants.COMPAT_PROTOCOL_VERSION;
    }

    private static void writeUuid(DataOutputStream output, UUID uuid) throws IOException {
        output.writeLong(uuid.getMostSignificantBits());
        output.writeLong(uuid.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream input) throws IOException {
        long mostSignificantBits = input.readLong();
        long leastSignificantBits = input.readLong();
        return new UUID(mostSignificantBits, leastSignificantBits);
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        output.writeUTF(value == null ? "" : value);
    }

    private static String readString(DataInputStream input) throws IOException {
        return input.readUTF();
    }

    private static void writeStringList(DataOutputStream output, List<String> values) throws IOException {
        List<String> safe = values == null ? Collections.emptyList() : values;
        output.writeInt(safe.size());
        for (String value : safe) {
            writeString(output, value);
        }
    }

    private static List<String> readStringList(DataInputStream input) throws IOException {
        int size = input.readInt();
        List<String> values = new ArrayList<>(Math.max(size, 0));
        for (int index = 0; index < size; index++) {
            values.add(readString(input));
        }
        return values;
    }

    private static void writeNodes(DataOutputStream output, List<CommandNodeView> nodes) throws IOException {
        List<CommandNodeView> safe = nodes == null ? Collections.emptyList() : nodes;
        output.writeInt(safe.size());
        for (CommandNodeView node : safe) {
            writeString(output, node.path());
            writeString(output, node.group());
            output.writeBoolean(node.hasChildren());
            writeString(output, node.category());
        }
    }

    private static List<CommandNodeView> readNodes(DataInputStream input) throws IOException {
        int size = input.readInt();
        List<CommandNodeView> nodes = new ArrayList<>(Math.max(size, 0));
        for (int index = 0; index < size; index++) {
            nodes.add(new CommandNodeView(readString(input), readString(input), input.readBoolean(), readString(input)));
        }
        return nodes;
    }
}
