package com.hidecommands.paper.bridge;

import com.hidecommands.core.ChannelConstants;
import com.hidecommands.core.protocol.BridgeCodec;
import com.hidecommands.core.protocol.BridgePacket;
import com.hidecommands.core.protocol.BridgePacket.ForceCommandRefreshRequestPacket;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

public final class PaperBridgeClient implements PluginMessageListener {

    private final JavaPlugin plugin;
    private final AtomicLong requestCounter;
    private final Map<Long, PendingRequest> pendingRequests;
    private final AtomicLong lastSuccessfulResponseAt;
    private final AtomicReference<UUID> lastSuccessfulPlayerId;

    public PaperBridgeClient(JavaPlugin plugin) {
        this.plugin = plugin;
        this.requestCounter = new AtomicLong(0L);
        this.pendingRequests = new ConcurrentHashMap<>();
        this.lastSuccessfulResponseAt = new AtomicLong(0L);
        this.lastSuccessfulPlayerId = new AtomicReference<>(null);
    }

    public void registerChannels() {
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, ChannelConstants.CHANNEL_ID);
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, ChannelConstants.CHANNEL_ID, this);

        plugin.getServer().getScheduler().runTaskTimer(plugin, this::cleanupExpiredRequests, 20L, 20L);
    }

    public long nextRequestId() {
        return requestCounter.incrementAndGet();
    }

    public boolean send(Player player, BridgePacket packet) {
        byte[] payload = BridgeCodec.encode(packet);
        player.sendPluginMessage(plugin, ChannelConstants.CHANNEL_ID, payload);
        return true;
    }

    public boolean send(Player player, BridgePacket packet, Consumer<BridgePacket> onResponse) {
        return send(player, packet, onResponse, null);
    }

    public boolean send(Player player, BridgePacket packet, Consumer<BridgePacket> onResponse, Runnable onTimeout) {
        pendingRequests.put(packet.requestId(), new PendingRequest(player.getUniqueId(), onResponse, onTimeout, Instant.now().plusSeconds(8)));
        byte[] payload = BridgeCodec.encode(packet);
        player.sendPluginMessage(plugin, ChannelConstants.CHANNEL_ID, payload);
        return true;
    }

    public boolean hasRecentResponse(long timeoutMillis) {
        if (timeoutMillis <= 0L) {
            return lastSuccessfulResponseAt.get() > 0L;
        }
        long last = lastSuccessfulResponseAt.get();
        if (last <= 0L) {
            return false;
        }
        return (System.currentTimeMillis() - last) <= timeoutMillis;
    }

    public long lastResponseAgeMillis() {
        long last = lastSuccessfulResponseAt.get();
        if (last <= 0L) {
            return -1L;
        }
        return Math.max(0L, System.currentTimeMillis() - last);
    }

    public int pendingRequestCount() {
        return pendingRequests.size();
    }

    public void markProxyUnavailable() {
        lastSuccessfulResponseAt.set(0L);
        lastSuccessfulPlayerId.set(null);
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!ChannelConstants.CHANNEL_ID.equals(channel)) {
            return;
        }

        BridgePacket packet;
        try {
            packet = BridgeCodec.decode(message);
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not decode HideCommands packet: " + exception.getMessage());
            return;
        }

        PendingRequest pending = pendingRequests.remove(packet.requestId());
        if (pending == null) {
            if (packet instanceof ForceCommandRefreshRequestPacket forceRefreshRequest) {
                handleForceCommandRefresh(player, forceRefreshRequest);
                return;
            }
            return;
        }

        if (!pending.playerId().equals(player.getUniqueId())) {
            return;
        }

        lastSuccessfulResponseAt.set(System.currentTimeMillis());
        lastSuccessfulPlayerId.set(player.getUniqueId());
        pending.onResponse().accept(packet);
    }

    private void handleForceCommandRefresh(Player player, ForceCommandRefreshRequestPacket request) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            int total = 0;
            int refreshed = 0;
            for (Player online : Bukkit.getOnlinePlayers()) {
                total++;
                try {
                    online.updateCommands();
                    refreshed++;
                } catch (Throwable throwable) {
                    // Ignore per-player refresh failure and continue.
                }
            }
        });
    }

    private void cleanupExpiredRequests() {
        Instant now = Instant.now();
        pendingRequests.entrySet().removeIf(entry -> {
            PendingRequest pending = entry.getValue();
            if (!pending.expiresAt().isBefore(now)) {
                return false;
            }
            if (pending.onTimeout() != null) {
                try {
                    pending.onTimeout().run();
                } catch (Exception ignored) {
                    // Ignore timeout callback failures.
                }
            }
            return true;
        });
    }

    private record PendingRequest(UUID playerId,
                                  Consumer<BridgePacket> onResponse,
                                  Runnable onTimeout,
                                  Instant expiresAt) {
    }
}
