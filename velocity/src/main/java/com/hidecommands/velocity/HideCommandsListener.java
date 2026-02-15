package com.hidecommands.velocity;

import com.hidecommands.velocity.command.CommandRegistry;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import com.velocitypowered.api.event.player.ServerConnectedEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import org.slf4j.Logger;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class HideCommandsListener {

    private final Logger logger;
    private final CommandRegistry commandRegistry;
    private final Map<UUID, String> lastKnownBackendByPlayer;

    public HideCommandsListener(Logger logger, CommandRegistry commandRegistry) {
        this.logger = logger;
        this.commandRegistry = commandRegistry;
        this.lastKnownBackendByPlayer = new ConcurrentHashMap<>();
    }

    @Subscribe(order = PostOrder.EARLY)
    public void onServerPreConnect(ServerPreConnectEvent event) {
        event.getResult().getServer().ifPresent(server -> {
            String backend = server.getServerInfo().getName();
            lastKnownBackendByPlayer.put(event.getPlayer().getUniqueId(), backend);
        });
    }

    @Subscribe
    public void onServerConnected(ServerConnectedEvent event) {
        String backend = event.getServer().getServerInfo().getName();
        if (backend != null && !backend.isBlank()) {
            lastKnownBackendByPlayer.put(event.getPlayer().getUniqueId(), backend);
        }
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        lastKnownBackendByPlayer.remove(event.getPlayer().getUniqueId());
    }

    @Subscribe(order = PostOrder.EARLY)
    public void onAvailableCommands(PlayerAvailableCommandsEvent event) {
        String currentBackend = event.getPlayer().getCurrentServer()
            .map(connection -> connection.getServerInfo().getName())
            .orElse(null);
        String fallbackBackend = lastKnownBackendByPlayer.get(event.getPlayer().getUniqueId());
        String backendName = currentBackend;

        if (backendName == null || backendName.isBlank()) {
            backendName = fallbackBackend;
        }

        if (backendName == null || backendName.isBlank()) {
            return;
        }

        try {
            commandRegistry.handleAvailableCommands(event.getPlayer(), backendName, event.getRootNode());
        } catch (Exception exception) {
            logger.error("Could not process command tree for {}", backendName, exception);
        }
    }
}
