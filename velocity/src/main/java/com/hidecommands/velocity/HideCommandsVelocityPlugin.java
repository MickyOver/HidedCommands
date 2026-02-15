package com.hidecommands.velocity;

import com.google.inject.Inject;
import com.hidecommands.velocity.command.CommandRegistry;
import com.hidecommands.velocity.command.HideCommandsCommand;
import com.hidecommands.velocity.config.ConfigService;
import com.hidecommands.velocity.config.GlobalConfig;
import com.hidecommands.velocity.gui.ChatGuiService;
import com.hidecommands.velocity.permissions.LuckPermsBridge;
import com.hidecommands.velocity.protocol.VelocityBridgeHandler;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Plugin(
    id = "hidecommands",
    name = "HideCommands",
    version = "1.1.0",
    description = "Hide and control backend commands from Velocity.",
    authors = {"sanz_"}
)
public final class HideCommandsVelocityPlugin {

    private final ProxyServer proxyServer;
    private final Logger logger;
    private final Path dataDirectory;

    private ConfigService configService;
    private LuckPermsBridge luckPermsBridge;
    private CommandRegistry commandRegistry;
    private ChatGuiService chatGuiService;
    private VelocityBridgeHandler velocityBridgeHandler;

    @Inject
    public HideCommandsVelocityPlugin(ProxyServer proxyServer, Logger logger, @DataDirectory Path dataDirectory) {
        this.proxyServer = proxyServer;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        this.configService = new ConfigService(logger, dataDirectory);
        this.luckPermsBridge = new LuckPermsBridge(logger);
        this.commandRegistry = new CommandRegistry(proxyServer, configService, luckPermsBridge);
        this.chatGuiService = new ChatGuiService(configService, commandRegistry);
        this.velocityBridgeHandler = new VelocityBridgeHandler(this, proxyServer, logger, configService, commandRegistry);

        try {
            reloadPlugin();
        } catch (Exception exception) {
            logger.error("Could not initialize HideCommands", exception);
        }

        registerCommands();
        proxyServer.getEventManager().register(this, new HideCommandsListener(logger, commandRegistry));
        velocityBridgeHandler.registerChannel();
        proxyServer.getEventManager().register(this, velocityBridgeHandler);
        logger.info("HideCommands Velocity loaded.");
    }

    public void reloadPlugin() throws IOException {
        luckPermsBridge.refresh();
        Set<String> backends = getBackendNames();
        configService.reload(backends);
        logger.info("HideCommands reloaded. Backends={}", backends);
    }

    public List<String> buildStatusLines() {
        List<String> lines = new ArrayList<>();
        GlobalConfig config = configService.getGlobalConfig();
        lines.add("Group source: " + config.getGroupSource());
        lines.add("Cycle order: " + String.join(" -> ", config.getCycleOrder()));
        lines.add("Non-companion default group: " + config.getNonCompanionDefaultGroup());
        lines.add("Reconnect rebounce fallback: disabled (kept in code for future use)");
        lines.add("LuckPerms bridge: " + (luckPermsBridge.isAvailable() ? "available" : "not-found")
            + " (" + luckPermsBridge.getAvailabilityReason() + ")");
        lines.add("Backends: " + configService.getBackendNames().size());

        List<String> backendNames = new ArrayList<>(configService.getBackendNames());
        backendNames.sort(String.CASE_INSENSITIVE_ORDER);
        for (String backend : backendNames) {
            int total = configService.countCommands(backend);
            long all = configService.countByGroup(backend, "all");
            long adminPlus = configService.countByGroup(backend, "admin+");
            long none = configService.countByGroup(backend, "none");
            lines.add("- " + backend
                + " total=" + total
                + " all=" + all
                + " admin+=" + adminPlus
                + " none=" + none
                + " filtering=" + (configService.isFilteringEnabled(backend) ? "on" : "off")
                + " companionDetected=" + (configService.isCompanionDetected(backend) ? "yes" : "no"));
        }

        return lines;
    }

    private void registerCommands() {
        CommandManager commandManager = proxyServer.getCommandManager();
        CommandMeta commandMeta = commandManager.metaBuilder("hc")
            .aliases("hidecommands")
            .plugin(this)
            .build();

        commandManager.register(commandMeta, new HideCommandsCommand(this, configService, commandRegistry, chatGuiService));
    }

    private Set<String> getBackendNames() {
        return proxyServer.getAllServers().stream()
            .map(server -> server.getServerInfo().getName())
            .collect(Collectors.toSet());
    }
}
