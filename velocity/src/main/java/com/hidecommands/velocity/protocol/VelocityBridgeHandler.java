package com.hidecommands.velocity.protocol;

import com.hidecommands.core.ChannelConstants;
import com.hidecommands.core.protocol.BridgeCodec;
import com.hidecommands.core.protocol.BridgePacket;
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
import com.hidecommands.velocity.config.BackendConfig;
import com.hidecommands.velocity.HideCommandsVelocityPlugin;
import com.hidecommands.velocity.command.CommandRegistry;
import com.hidecommands.velocity.config.ConfigService;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class VelocityBridgeHandler {

    private final HideCommandsVelocityPlugin plugin;
    private final ProxyServer proxyServer;
    private final Logger logger;
    private final ConfigService configService;
    private final CommandRegistry commandRegistry;
    private final ChannelIdentifier channelIdentifier;
    private final AtomicLong outboundRequestCounter;

    public VelocityBridgeHandler(HideCommandsVelocityPlugin plugin,
                                 ProxyServer proxyServer,
                                 Logger logger,
                                 ConfigService configService,
                                 CommandRegistry commandRegistry) {
        this.plugin = plugin;
        this.proxyServer = proxyServer;
        this.logger = logger;
        this.configService = configService;
        this.commandRegistry = commandRegistry;
        this.channelIdentifier = MinecraftChannelIdentifier.from(ChannelConstants.CHANNEL_ID);
        this.outboundRequestCounter = new AtomicLong(0L);
    }

    public void registerChannel() {
        proxyServer.getChannelRegistrar().register(channelIdentifier);
    }

    public ChannelIdentifier getChannelIdentifier() {
        return channelIdentifier;
    }

    @Subscribe
    public void onPluginMessage(PluginMessageEvent event) {
        if (!event.getIdentifier().equals(channelIdentifier)) {
            return;
        }

        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (!(event.getSource() instanceof ServerConnection serverConnection)) {
            return;
        }
        String sourceBackend = serverConnection.getServerInfo().getName();
        configService.markCompanionDetected(sourceBackend);

        BridgePacket packet;
        try {
            packet = BridgeCodec.decode(event.getData());
        } catch (IOException exception) {
            logger.warn("Could not decode HideCommands packet", exception);
            return;
        }

        BridgePacket response = switch (packet) {
            case CommandRootHintsPacket request -> {
                handleCommandRootHints(sourceBackend, request);
                yield null;
            }
            case BackendPluginsPacket request -> {
                handleBackendPlugins(sourceBackend, request);
                yield null;
            }
            case ForceCommandRefreshRequestPacket request -> {
                yield null;
            }
            case BackendsRequestPacket request -> handleBackends(serverConnection, request);
            case ChildrenRequestPacket request -> handleChildren(serverConnection, request);
            case CycleRequestPacket request -> handleCycle(serverConnection, request);
            case CycleSubtreeRequestPacket request -> handleCycleSubtree(serverConnection, request);
            case CycleCategoryRequestPacket request -> handleCycleCategory(serverConnection, request);
            case CycleBackendRequestPacket request -> handleCycleBackend(serverConnection, request);
            case SetGroupRequestPacket request -> handleSetGroup(serverConnection, request);
            case SetFilteringRequestPacket request -> handleSetFiltering(serverConnection, request);
            case SetReconnectBounceRequestPacket request -> handleSetReconnectBounce(serverConnection, request);
            case StatusRequestPacket request -> handleStatus(serverConnection, request);
            case ReloadRequestPacket request -> handleReload(serverConnection, request);
            default -> null;
        };

        if (response == null) {
            return;
        }

        serverConnection.sendPluginMessage(channelIdentifier, BridgeCodec.encode(response));
    }

    private BridgePacket handleBackends(ServerConnection serverConnection, BackendsRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new BackendsResponsePacket(
                request.requestId(),
                false,
                "You do not have permission.",
                List.of(),
                List.of(),
                List.of(),
                false
            );
        }

        List<String> backends = new ArrayList<>(configService.getBackendNames());
        backends.sort(String.CASE_INSENSITIVE_ORDER);
        return new BackendsResponsePacket(
            request.requestId(),
            true,
            "ok",
            backends,
            configService.getBackendIconAssignments(backends),
            configService.getBackendStateAssignments(backends),
            false
        );
    }

    private BridgePacket handleChildren(ServerConnection serverConnection, ChildrenRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new ChildrenResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), request.parentPath(), List.of(), List.of());
        }

        if (!configService.getBackendNames().contains(request.backend())) {
            return new ChildrenResponsePacket(request.requestId(), false, "Backend not found.", request.backend(), request.parentPath(), List.of(), List.of());
        }

        String parentPath = normalizePath(request.parentPath());
        List<com.hidecommands.core.protocol.CommandNodeView> nodes = commandRegistry.getChildrenForGui(request.backend(), parentPath);
        return new ChildrenResponsePacket(
            request.requestId(),
            true,
            "ok",
            request.backend(),
            parentPath,
            commandRegistry.getGroupsForBackend(request.backend()),
            nodes
        );
    }

    private BridgePacket handleCycle(ServerConnection serverConnection, CycleRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), request.commandPath(), "");
        }

        String path = normalizePath(request.commandPath());
        if (!configService.getBackendNames().contains(request.backend())) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", request.backend(), path, "");
        }

        String currentGroup = configService.getBackendConfig(request.backend()).getGroupForPath(path);
        String nextGroup = commandRegistry.nextGroup(request.backend(), currentGroup);

        try {
            configService.setCommandGroup(request.backend(), path, nextGroup);
            commandRegistry.refreshCommandTreeForBackend(request.backend());
            pushBackendCommandRefresh(request.backend(), "cycle:" + path);
            return new OperationResponsePacket(request.requestId(), true, "Updated.", request.backend(), path, nextGroup);
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", request.backend(), path, "");
        }
    }

    private BridgePacket handleSetGroup(ServerConnection serverConnection, SetGroupRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), request.commandPath(), "");
        }

        String path = normalizePath(request.commandPath());
        String group = commandRegistry.normalizeGroup(request.group());

        if (!configService.getBackendNames().contains(request.backend())) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", request.backend(), path, "");
        }
        if (!commandRegistry.isValidGroup(group)) {
            return new OperationResponsePacket(request.requestId(), false, "Invalid group.", request.backend(), path, "");
        }

        try {
            configService.setCommandGroup(request.backend(), path, group);
            commandRegistry.refreshCommandTreeForBackend(request.backend());
            pushBackendCommandRefresh(request.backend(), "set-group:" + path);
            return new OperationResponsePacket(request.requestId(), true, "Updated.", request.backend(), path, group);
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", request.backend(), path, "");
        }
    }

    private BridgePacket handleSetFiltering(ServerConnection serverConnection, SetFilteringRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), "", "");
        }

        String backend = request.backend();
        if (!configService.getBackendNames().contains(backend)) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", backend, "", "");
        }

        try {
            configService.setFilteringEnabled(backend, request.enabled());
            commandRegistry.refreshCommandTreeForBackend(backend);
            pushBackendCommandRefresh(backend, request.enabled() ? "filtering:on" : "filtering:off");
            boolean after = configService.isFilteringEnabled(backend);
            return new OperationResponsePacket(
                request.requestId(),
                true,
                request.enabled() ? "Filtering enabled." : "Filtering disabled.",
                backend,
                "",
                request.enabled() ? "enabled" : "disabled"
            );
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", backend, "", "");
        }
    }

    private BridgePacket handleSetReconnectBounce(ServerConnection serverConnection, SetReconnectBounceRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", "global", "reconnect-bounce", "");
        }

        // Reconnect rebounce is intentionally disabled while hot refresh is stable.
        // This handler is preserved for protocol compatibility and future rollback.
        return new OperationResponsePacket(
            request.requestId(),
            false,
            "Reconnect rebounce is currently disabled.",
            "global",
            "reconnect-bounce",
            "disabled"
        );
    }

    private BridgePacket handleCycleSubtree(ServerConnection serverConnection, CycleSubtreeRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), request.commandPath(), "");
        }

        String backend = request.backend();
        String parentPath = normalizePath(request.commandPath());
        if (parentPath.isBlank()) {
            return new OperationResponsePacket(request.requestId(), false, "Invalid command path.", backend, parentPath, "");
        }
        if (!configService.getBackendNames().contains(backend)) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", backend, parentPath, "");
        }

        BackendConfig backendConfig = configService.getBackendConfig(backend);
        List<String> descendants = new ArrayList<>();
        String prefix = parentPath + " ";
        for (String path : backendConfig.getCommandPaths()) {
            if (path != null && path.startsWith(prefix)) {
                descendants.add(path);
            }
        }

        if (descendants.isEmpty()) {
            return new OperationResponsePacket(request.requestId(), false, "No subcommands found.", backend, parentPath, "");
        }

        descendants.sort(String.CASE_INSENSITIVE_ORDER);
        String seedPath = descendants.get(0);
        String seedGroup = backendConfig.getGroupForPath(seedPath);
        String targetGroup = commandRegistry.nextGroup(backend, seedGroup);

        int changed;
        try {
            changed = configService.setCommandGroups(backend, descendants, targetGroup);
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", backend, parentPath, "");
        }

        commandRegistry.refreshCommandTreeForBackend(backend);
        pushBackendCommandRefresh(backend, "cycle-subtree:" + parentPath);
        return new OperationResponsePacket(
            request.requestId(),
            true,
            "Updated " + changed + " subcommands to " + targetGroup + ".",
            backend,
            parentPath,
            targetGroup
        );
    }

    private BridgePacket handleStatus(ServerConnection serverConnection, StatusRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new StatusResponsePacket(request.requestId(), false, "You do not have permission.", List.of());
        }

        return new StatusResponsePacket(request.requestId(), true, "ok", plugin.buildStatusLines());
    }

    private BridgePacket handleCycleCategory(ServerConnection serverConnection, CycleCategoryRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), request.category(), "");
        }

        String backend = request.backend();
        if (!configService.getBackendNames().contains(backend)) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", backend, request.category(), "");
        }

        String category = normalizePath(request.category());
        BackendConfig backendConfig = configService.getBackendConfig(backend);
        Set<String> paths = backendConfig.getCommandPaths();
        List<String> matchingPaths = new ArrayList<>();
        List<String> backendPaths = new ArrayList<>(paths);

        for (String path : paths) {
            if (configService.resolveCategory(backend, path, backendPaths).equals(category)) {
                matchingPaths.add(path);
            }
        }

        if (matchingPaths.isEmpty()) {
            return new OperationResponsePacket(request.requestId(), false, "No commands found in that category.", backend, request.category(), "");
        }

        matchingPaths.sort(String.CASE_INSENSITIVE_ORDER);
        String seedPath = matchingPaths.get(0);
        String seedGroup = backendConfig.getGroupForPath(seedPath);
        String targetGroup = commandRegistry.nextGroup(backend, seedGroup);
        int changed;
        try {
            changed = configService.setCommandGroups(backend, matchingPaths, targetGroup);
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", backend, request.category(), "");
        }

        commandRegistry.refreshCommandTreeForBackend(backend);
        pushBackendCommandRefresh(backend, "cycle-category:" + category);
        return new OperationResponsePacket(
            request.requestId(),
            true,
            "Updated " + changed + " commands to " + targetGroup + ".",
            backend,
            request.category(),
            targetGroup
        );
    }

    private BridgePacket handleCycleBackend(ServerConnection serverConnection, CycleBackendRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new OperationResponsePacket(request.requestId(), false, "You do not have permission.", request.backend(), "", "");
        }

        String backend = request.backend();
        if (!configService.getBackendNames().contains(backend)) {
            return new OperationResponsePacket(request.requestId(), false, "Backend not found.", backend, "", "");
        }

        BackendConfig backendConfig = configService.getBackendConfig(backend);
        List<String> allPaths = new ArrayList<>(backendConfig.getCommandPaths());
        if (allPaths.isEmpty()) {
            return new OperationResponsePacket(request.requestId(), false, "No commands found in this backend.", backend, "", "");
        }

        allPaths.sort(String.CASE_INSENSITIVE_ORDER);
        String seedPath = allPaths.get(0);
        String seedGroup = backendConfig.getGroupForPath(seedPath);
        String targetGroup = commandRegistry.nextGroup(backend, seedGroup);
        int changed;
        try {
            changed = configService.setCommandGroups(backend, allPaths, targetGroup);
        } catch (IOException exception) {
            return new OperationResponsePacket(request.requestId(), false, "Could not save changes.", backend, "", "");
        }

        commandRegistry.refreshCommandTreeForBackend(backend);
        pushBackendCommandRefresh(backend, "cycle-backend:" + targetGroup);
        return new OperationResponsePacket(
            request.requestId(),
            true,
            "Updated " + changed + " commands in backend " + backend + " to " + targetGroup + ".",
            backend,
            "",
            targetGroup
        );
    }

    private BridgePacket handleReload(ServerConnection serverConnection, ReloadRequestPacket request) {
        if (!isAllowed(serverConnection, request.playerId())) {
            return new ReloadResponsePacket(request.requestId(), false, "You do not have permission.");
        }

        try {
            plugin.reloadPlugin();
            for (String backend : configService.getBackendNames()) {
                commandRegistry.refreshCommandTreeForBackend(backend);
                pushBackendCommandRefresh(backend, "reload");
            }
            return new ReloadResponsePacket(request.requestId(), true, "Reload completed.");
        } catch (IOException exception) {
            return new ReloadResponsePacket(request.requestId(), false, "Reload failed: " + exception.getMessage());
        }
    }

    private boolean isAllowed(ServerConnection sourceConnection, java.util.UUID playerId) {
        Player player = proxyServer.getPlayer(playerId).orElse(null);
        if (player == null) {
            return false;
        }

        String sourceBackend = sourceConnection.getServerInfo().getName();
        String currentBackend = player.getCurrentServer()
            .map(connection -> connection.getServerInfo().getName())
            .orElse("");

        if (!sourceBackend.equalsIgnoreCase(currentBackend)) {
            return false;
        }

        return commandRegistry.isAdmin(player);
    }

    private void pushBackendCommandRefresh(String backendName, String reason) {
        if (backendName == null || backendName.isBlank()) {
            return;
        }

        ServerConnection targetConnection = null;
        for (Player online : proxyServer.getAllPlayers()) {
            ServerConnection connection = online.getCurrentServer().orElse(null);
            if (connection == null) {
                continue;
            }
            String currentBackend = connection.getServerInfo().getName();
            if (!backendName.equalsIgnoreCase(currentBackend)) {
                continue;
            }
            targetConnection = connection;
            break;
        }

        if (targetConnection == null) {
            return;
        }

        long requestId = outboundRequestCounter.incrementAndGet();
        String normalizedReason = normalizeReason(reason);
        byte[] payload = BridgeCodec.encode(new ForceCommandRefreshRequestPacket(requestId, normalizedReason));
        targetConnection.sendPluginMessage(channelIdentifier, payload);
    }

    private String normalizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "manual";
        }
        String normalized = reason.trim();
        if (normalized.length() <= 120) {
            return normalized;
        }
        return normalized.substring(0, 120);
    }

    private void handleCommandRootHints(String backendName, CommandRootHintsPacket request) {
        Map<String, String> assignments = parseRootPluginAssignments(request.assignments());
        if (assignments.isEmpty()) {
            return;
        }

        try {
            configService.mergeRootPlugins(backendName, assignments);
        } catch (IOException exception) {
            logger.warn("Could not persist command root plugin hints for backend {}", backendName, exception);
        }
    }

    private void handleBackendPlugins(String backendName, BackendPluginsPacket request) {
        List<String> plugins = parsePluginNames(request.plugins());
        if (plugins.isEmpty()) {
            return;
        }

        try {
            configService.mergeLocalPlugins(backendName, plugins);
        } catch (IOException exception) {
            logger.warn("Could not persist backend local plugin inventory for backend {}", backendName, exception);
        }
    }

    private Map<String, String> parseRootPluginAssignments(List<String> assignments) {
        Map<String, String> parsed = new LinkedHashMap<>();
        if (assignments == null || assignments.isEmpty()) {
            return parsed;
        }

        for (String assignment : assignments) {
            if (assignment == null || assignment.isBlank()) {
                continue;
            }
            int separator = assignment.lastIndexOf(':');
            if (separator <= 0 || separator + 1 >= assignment.length()) {
                continue;
            }
            String root = assignment.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            String plugin = assignment.substring(separator + 1).trim().toLowerCase(Locale.ROOT);
            if (root.isBlank() || plugin.isBlank()) {
                continue;
            }
            while (root.startsWith("/")) {
                root = root.substring(1);
            }
            while (root.endsWith(":")) {
                root = root.substring(0, root.length() - 1);
            }
            while (plugin.startsWith(":")) {
                plugin = plugin.substring(1);
            }
            if (root.isBlank()) {
                continue;
            }
            if (plugin.isBlank()) {
                continue;
            }
            parsed.put(root, plugin);
        }
        return parsed;
    }

    private List<String> parsePluginNames(List<String> plugins) {
        List<String> parsed = new ArrayList<>();
        if (plugins == null || plugins.isEmpty()) {
            return parsed;
        }

        for (String plugin : plugins) {
            if (plugin == null || plugin.isBlank()) {
                continue;
            }
            String normalized = plugin.trim().toLowerCase(Locale.ROOT);
            if (!normalized.isBlank() && !parsed.contains(normalized)) {
                parsed.add(normalized);
            }
        }
        parsed.sort(String.CASE_INSENSITIVE_ORDER);
        return parsed;
    }

    private String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        return path.trim().toLowerCase(Locale.ROOT);
    }

}
