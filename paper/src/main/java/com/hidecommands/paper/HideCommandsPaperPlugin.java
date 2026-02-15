package com.hidecommands.paper;

import com.hidecommands.core.protocol.BridgePacket.BackendsRequestPacket;
import com.hidecommands.paper.bridge.CommandRootHintsReporter;
import com.hidecommands.paper.bridge.PaperBridgeClient;
import com.hidecommands.paper.command.HideCommandsBackendCommand;
import com.hidecommands.paper.gui.InventoryGuiService;
import com.hidecommands.paper.model.RuntimeMode;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class HideCommandsPaperPlugin extends JavaPlugin {

    private PaperBridgeClient bridgeClient;
    private InventoryGuiService inventoryGuiService;
    private CommandRootHintsReporter commandRootHintsReporter;
    private boolean detectionProbeSent;
    private RuntimeMode lastRuntimeMode;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        long proxyTimeoutMillis = Math.max(1000L, getConfig().getLong("companion.proxy-detection-timeout-seconds", 12L) * 1000L);

        this.bridgeClient = new PaperBridgeClient(this);
        this.bridgeClient.registerChannels();
        this.commandRootHintsReporter = new CommandRootHintsReporter(bridgeClient);
        this.detectionProbeSent = false;
        this.lastRuntimeMode = RuntimeMode.WAITING_COMPANION_LINK;

        this.inventoryGuiService = new InventoryGuiService(
            this,
            bridgeClient,
            proxyTimeoutMillis
        );
        getServer().getPluginManager().registerEvents(inventoryGuiService, this);
        getServer().getPluginManager().registerEvents(new PaperDetectionListener(), this);

        HideCommandsBackendCommand commandHandler = new HideCommandsBackendCommand(inventoryGuiService);
        registerCommand("hc", commandHandler);
        registerCommand("hcgui", commandHandler);
        registerCommand("hcstatus", commandHandler);

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            RuntimeMode currentMode = inventoryGuiService.getRuntimeMode();
            if (currentMode != lastRuntimeMode) {
                inventoryGuiService.onRuntimeModeChanged(lastRuntimeMode, currentMode);
                String modeLine = "HideCommands Paper companion link changed: " + runtimeStateLabel(lastRuntimeMode)
                    + " -> " + runtimeStateLabel(currentMode)
                    + " (" + inventoryGuiService.runtimeModeDiagnostics() + ")";
                getLogger().info(modeLine);
                lastRuntimeMode = currentMode;
            }

            if (!Bukkit.getOnlinePlayers().isEmpty()) {
                Player player = Bukkit.getOnlinePlayers().iterator().next();
                inventoryGuiService.sendCompanionProbe(player);
                commandRootHintsReporter.sendIfDue(player);
            }
        }, 40L, 40L);
        getLogger().info("HideCommands Paper loaded.");
    }

    @Override
    public void onDisable() {
        // no-op
    }

    private void registerCommand(String name, HideCommandsBackendCommand handler) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().warning("Command missing in plugin.yml: " + name);
            return;
        }

        command.setExecutor(handler);
        command.setTabCompleter(handler);
    }

    private String runtimeStateLabel(RuntimeMode mode) {
        return mode == RuntimeMode.COMPANION ? "connected" : "waiting-companion-link";
    }

    private final class PaperDetectionListener implements Listener {
        @EventHandler
        public void onPlayerJoin(PlayerJoinEvent event) {
            if (detectionProbeSent) {
                return;
            }
            detectionProbeSent = true;

            Bukkit.getScheduler().runTaskLater(HideCommandsPaperPlugin.this, () -> {
                if (!event.getPlayer().isOnline()) {
                    detectionProbeSent = false;
                    return;
                }
                long requestId = bridgeClient.nextRequestId();
                bridgeClient.send(event.getPlayer(), new BackendsRequestPacket(requestId, event.getPlayer().getUniqueId()), packet -> {
                    // No-op: this request is only to let proxy detect Paper bridge on this backend.
                });
                commandRootHintsReporter.sendIfDue(event.getPlayer());
            }, 20L);
        }
    }
}
