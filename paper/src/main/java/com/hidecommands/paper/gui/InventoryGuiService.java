package com.hidecommands.paper.gui;

import com.hidecommands.core.protocol.BridgePacket.BackendsRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.BackendsResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.ChildrenRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.ChildrenResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.CycleBackendRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleCategoryRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.CycleSubtreeRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.OperationResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.ReloadRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.ReloadResponsePacket;
import com.hidecommands.core.protocol.BridgePacket.SetGroupRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.SetFilteringRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.StatusRequestPacket;
import com.hidecommands.core.protocol.BridgePacket.StatusResponsePacket;
import com.hidecommands.core.protocol.CommandNodeView;
import com.hidecommands.paper.bridge.PaperBridgeClient;
import com.hidecommands.paper.model.GuiView;
import com.hidecommands.paper.model.MenuType;
import com.hidecommands.paper.model.RuntimeMode;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class InventoryGuiService implements Listener {

    private static final int PAGE_SIZE = 45;
    private static final Material NAV_BACK_ICON = Material.OAK_DOOR;
    private static final Material NAV_PREVIOUS_PAGE_ICON = Material.ARROW;
    private static final Material NAV_NEXT_PAGE_ICON = Material.SPECTRAL_ARROW;
    private static final int SLOT_BACK = 45;
    private static final int SLOT_PREVIOUS_PAGE = 47;
    private static final int SLOT_PAGE_LABEL = 48;
    private static final int SLOT_SEARCH = 51;
    private static final int SLOT_CLEAR_SEARCH = 52;
    private static final int SLOT_NEXT_PAGE = 53;
    private static final long COMMAND_REFRESH_DELAY_SHORT_TICKS = 2L;
    private static final long COMMAND_REFRESH_DELAY_LONG_TICKS = 20L;
    private static final long PROBE_INTERVAL_CONNECTED_MILLIS = 15_000L;
    private static final long PROBE_INTERVAL_DISCONNECTED_MILLIS = 3_000L;

    private static final List<Material> BACKEND_ICONS = List.of(
        Material.COMPASS,
        Material.CHEST,
        Material.ENDER_CHEST,
        Material.BOOKSHELF,
        Material.ANVIL,
        Material.CLOCK,
        Material.BEACON,
        Material.EMERALD,
        Material.DIAMOND,
        Material.MAP,
        Material.LODESTONE,
        Material.RECOVERY_COMPASS,
        Material.SPYGLASS,
        Material.CAMPFIRE,
        Material.SOUL_CAMPFIRE,
        Material.BLAST_FURNACE,
        Material.SMOKER,
        Material.STONECUTTER,
        Material.CARTOGRAPHY_TABLE,
        Material.FLETCHING_TABLE,
        Material.SMITHING_TABLE,
        Material.BREWING_STAND,
        Material.BELL,
        Material.JUKEBOX,
        Material.NOTE_BLOCK,
        Material.CAULDRON,
        Material.AMETHYST_BLOCK,
        Material.OBSERVER,
        Material.COMPARATOR
    );

    private static final List<Material> CATEGORY_ICONS = List.of(
        Material.BOOK,
        Material.WRITABLE_BOOK,
        Material.ENCHANTED_BOOK,
        Material.NAME_TAG,
        Material.LANTERN,
        Material.HOPPER,
        Material.CARTOGRAPHY_TABLE,
        Material.CHEST_MINECART,
        Material.ENDER_CHEST,
        Material.BOOKSHELF,
        Material.ANVIL,
        Material.CLOCK,
        Material.BEACON,
        Material.EMERALD,
        Material.DIAMOND,
        Material.MAP,
        Material.LODESTONE,
        Material.RECOVERY_COMPASS,
        Material.SPYGLASS,
        Material.CAMPFIRE,
        Material.SOUL_CAMPFIRE,
        Material.BLAST_FURNACE,
        Material.SMOKER,
        Material.STONECUTTER,
        Material.FLETCHING_TABLE,
        Material.SMITHING_TABLE,
        Material.BREWING_STAND,
        Material.BELL,
        Material.JUKEBOX,
        Material.NOTE_BLOCK,
        Material.CAULDRON,
        Material.AMETHYST_BLOCK,
        Material.OBSERVER,
        Material.COMPARATOR,
        Material.LECTERN,
        Material.BARREL,
        Material.GRINDSTONE,
        Material.CHISELED_BOOKSHELF,
        Material.BEEHIVE,
        Material.REDSTONE_LAMP,
        Material.CHAIN_COMMAND_BLOCK,
        Material.REPEATING_COMMAND_BLOCK
    );

    private static final List<Material> ICON_PICKER_OPTIONS = buildIconPickerOptions();

    private static List<Material> buildIconPickerOptions() {
        List<Material> options = new ArrayList<>();
        for (Material material : Material.values()) {
            if (material == null || material == Material.AIR || !material.isItem()) {
                continue;
            }
            options.add(material);
        }
        options.sort(Comparator.comparing(Enum::name));
        return List.copyOf(options);
    }

    private final JavaPlugin plugin;
    private final PaperBridgeClient bridgeClient;
    private final long proxyTimeoutMillis;
    private final Map<String, Integer> backendIconIndices;
    private final Map<String, Boolean> backendFilteringStates;
    private final Map<String, Boolean> backendCompanionStates;
    private final Map<String, String> backendCycleTargets;
    private final Map<String, Material> backendIconAssignments;
    private final Map<String, Material> categoryIconAssignments;
    private final Map<UUID, CommandContext> commandContextByPlayer;
    private final Map<UUID, PendingInputContext> pendingSearchByPlayer;
    private final Map<UUID, List<GlobalSearchResult>> globalSearchResultsByPlayer;
    private volatile long lastCompanionProbeSentAtMillis;

    public InventoryGuiService(JavaPlugin plugin,
                               PaperBridgeClient bridgeClient,
                               long proxyTimeoutMillis) {
        this.plugin = plugin;
        this.bridgeClient = bridgeClient;
        this.proxyTimeoutMillis = Math.max(1000L, proxyTimeoutMillis);
        this.backendIconIndices = new HashMap<>();
        this.backendFilteringStates = new HashMap<>();
        this.backendCompanionStates = new HashMap<>();
        this.backendCycleTargets = new HashMap<>();
        this.backendIconAssignments = new HashMap<>();
        this.categoryIconAssignments = new HashMap<>();
        this.commandContextByPlayer = new ConcurrentHashMap<>();
        this.pendingSearchByPlayer = new ConcurrentHashMap<>();
        this.globalSearchResultsByPlayer = new ConcurrentHashMap<>();
        this.lastCompanionProbeSentAtMillis = 0L;
        loadPersistedBackendIcons();
        loadPersistedCategoryIcons();
    }

    public RuntimeMode getRuntimeMode() {
        return bridgeClient.hasRecentResponse(proxyTimeoutMillis)
            ? RuntimeMode.COMPANION
            : RuntimeMode.WAITING_COMPANION_LINK;
    }

    public String runtimeModeDiagnostics() {
        boolean companionAvailable = bridgeClient.hasRecentResponse(proxyTimeoutMillis);
        long lastResponseAgeMs = bridgeClient.lastResponseAgeMillis();
        return "companionAvailable=" + companionAvailable
            + " lastResponseAgeMs=" + lastResponseAgeMs
            + " pendingRequests=" + bridgeClient.pendingRequestCount();
    }

    private Component companionWaitingMessageWithPrefix() {
        return Component.text("[HideCommands] " + companionWaitingMessagePlain(), NamedTextColor.RED);
    }

    private String companionWaitingMessagePlain() {
        return "Companion link not ready yet (classic mode). Join this backend once to establish the bridge.";
    }

private void handleProxyTimeout(Player player) {
    bridgeClient.markProxyUnavailable();
    player.sendMessage(companionWaitingMessageWithPrefix());
}

private void requestBackends(Player player, Consumer<BackendsResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    BackendsRequestPacket request = new BackendsRequestPacket(requestId, player.getUniqueId());
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof BackendsResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestChildren(Player player,
                             String backend,
                             String parentPath,
                             Consumer<ChildrenResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    ChildrenRequestPacket request = new ChildrenRequestPacket(requestId, player.getUniqueId(), backend, parentPath);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof ChildrenResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestStatusPacket(Player player, Consumer<StatusResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    StatusRequestPacket request = new StatusRequestPacket(requestId, player.getUniqueId());
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof StatusResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestReloadPacket(Player player, Consumer<ReloadResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    ReloadRequestPacket request = new ReloadRequestPacket(requestId, player.getUniqueId());
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof ReloadResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestCycle(Player player,
                          String backend,
                          String commandPath,
                          Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    CycleRequestPacket request = new CycleRequestPacket(requestId, player.getUniqueId(), backend, commandPath);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestCycleSubtree(Player player,
                                 String backend,
                                 String commandPath,
                                 Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    CycleSubtreeRequestPacket request = new CycleSubtreeRequestPacket(requestId, player.getUniqueId(), backend, commandPath);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestSetGroup(Player player,
                             String backend,
                             String commandPath,
                             String group,
                             Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    SetGroupRequestPacket request = new SetGroupRequestPacket(requestId, player.getUniqueId(), backend, commandPath, group);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestCycleCategory(Player player,
                                  String backend,
                                  String category,
                                  Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    CycleCategoryRequestPacket request = new CycleCategoryRequestPacket(requestId, player.getUniqueId(), backend, category);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestCycleBackend(Player player,
                                 String backend,
                                 Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    CycleBackendRequestPacket request = new CycleBackendRequestPacket(requestId, player.getUniqueId(), backend);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

private void requestSetFiltering(Player player,
                                 String backend,
                                 boolean enabled,
                                 Consumer<OperationResponsePacket> callback) {
    long requestId = bridgeClient.nextRequestId();
    if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(companionWaitingMessageWithPrefix());
        return;
    }

    SetFilteringRequestPacket request = new SetFilteringRequestPacket(requestId, player.getUniqueId(), backend, enabled);
    bridgeClient.send(player, request, packet -> {
        if (packet instanceof OperationResponsePacket response) {
            callback.accept(response);
        }
    }, () -> handleProxyTimeout(player));
}

// NOTE: Reconnect rebounce transport is intentionally disabled.
// Hot command-tree refresh is currently stable and rebounce is kept only on proxy side for potential future use.

public void openBackends(Player player) {
        openBackends(player, 0);
    }

    private void openBackends(Player player, int page) {
        if (getRuntimeMode() == RuntimeMode.WAITING_COMPANION_LINK) {
            player.sendMessage(companionWaitingMessageWithPrefix());
            return;
        }
        player.sendMessage(Component.text("[HideCommands] Loading backends...", NamedTextColor.YELLOW));
        globalSearchResultsByPlayer.remove(player.getUniqueId());
        requestBackends(player, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }
            this.backendIconIndices.clear();
            this.backendIconIndices.putAll(parseBackendIconAssignments(response.backendIcons()));
            this.backendFilteringStates.clear();
            this.backendCompanionStates.clear();
            this.backendCycleTargets.clear();
            parseBackendStates(response.backendStates(), this.backendFilteringStates, this.backendCompanionStates, this.backendCycleTargets);
            int safePage = Math.min(Math.max(0, page), Math.max(0, totalPages(response.backends()) - 1));
            openBackendsInventory(player, response.backends(), safePage);
        });
    }

    private void openGlobalSearch(Player player, String searchQuery, int page) {
        String normalizedQuery = normalizeSearch(searchQuery);
        if (normalizedQuery.isBlank()) {
            player.sendMessage(Component.text("[HideCommands] Search query cannot be empty.", NamedTextColor.RED));
            openBackends(player, 0);
            return;
        }

        player.sendMessage(Component.text("[HideCommands] Searching commands across all backends...", NamedTextColor.YELLOW));
        requestBackends(player, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            List<String> backends = new ArrayList<>(response.backends());
            backends.sort(String.CASE_INSENSITIVE_ORDER);
            if (backends.isEmpty()) {
                globalSearchResultsByPlayer.put(player.getUniqueId(), List.of());
                openGlobalSearchInventory(player, normalizedQuery, page);
                return;
            }

            List<GlobalSearchResult> collected = Collections.synchronizedList(new ArrayList<>());
            AtomicInteger pending = new AtomicInteger(backends.size());

            for (String backend : backends) {
                requestChildren(player, backend, "", childResponse -> {
                    try {
                        if (childResponse.success()) {
                            RuntimeMode modeForCategories = getRuntimeMode();
                            Map<String, String> categoryMap = buildResolvedCategoryMap(childResponse.nodes(), modeForCategories);
                            for (CommandNodeView node : childResponse.nodes()) {
                                if (!matchesPathQuery(node.path(), normalizedQuery)) {
                                    continue;
                                }
                                collected.add(new GlobalSearchResult(
                                    childResponse.backend(),
                                    resolvedCategory(node.path(), categoryMap),
                                    node.path(),
                                    normalizeGroup(node.group()),
                                    node.hasChildren()
                                ));
                            }
                        }
                    } finally {
                        if (pending.decrementAndGet() == 0) {
                            List<GlobalSearchResult> sorted = new ArrayList<>(collected);
                            sorted.sort(Comparator
                                .comparing(GlobalSearchResult::path, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(GlobalSearchResult::backend, String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(GlobalSearchResult::plugin, String.CASE_INSENSITIVE_ORDER));
                            globalSearchResultsByPlayer.put(player.getUniqueId(), sorted);
                            openGlobalSearchInventory(player, normalizedQuery, page);
                        }
                    }
                });
            }
        });
    }

    public void requestStatus(Player player) {
        requestStatusPacket(player, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            player.sendMessage(Component.text("[HideCommands] Status:", NamedTextColor.GOLD));
            for (String line : response.lines()) {
                player.sendMessage(Component.text("- " + line, NamedTextColor.YELLOW));
            }
        });
    }

    public void requestStatus(CommandSender sender) {
        RuntimeMode mode = getRuntimeMode();
        if (mode == RuntimeMode.WAITING_COMPANION_LINK) {
            sendSenderMessage(sender, companionWaitingMessagePlain(), NamedTextColor.RED);
            return;
        }

        Player relayPlayer = relayPlayer(sender);
        if (relayPlayer == null) {
            sendSenderMessage(sender, "An online player with hidecommands.admin is required to query proxy status.", NamedTextColor.RED);
            return;
        }

        requestStatusPacket(relayPlayer, response -> {
            if (!response.success()) {
                sendSenderMessage(sender, response.message(), NamedTextColor.RED);
                return;
            }
            sendSenderMessage(sender, "Status:", NamedTextColor.GOLD);
            for (String line : response.lines()) {
                sendSenderMessage(sender, "- " + line, NamedTextColor.YELLOW);
            }
        });
    }

    public void requestReload(Player player) {
        requestReloadPacket(player, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("reload player");
        });
    }

    public void requestReload(CommandSender sender) {
        RuntimeMode mode = getRuntimeMode();
        if (mode == RuntimeMode.WAITING_COMPANION_LINK) {
            sendSenderMessage(sender, companionWaitingMessagePlain(), NamedTextColor.RED);
            return;
        }

        Player relayPlayer = relayPlayer(sender);
        if (relayPlayer == null) {
            sendSenderMessage(sender, "An online player with hidecommands.admin is required to request proxy reload.", NamedTextColor.RED);
            return;
        }

        requestReloadPacket(relayPlayer, response -> {
            if (!response.success()) {
                sendSenderMessage(sender, response.message(), NamedTextColor.RED);
                return;
            }
            sendSenderMessage(sender, response.message(), NamedTextColor.GREEN);
            refreshBackendCommands("reload sender-companion");
        });
    }

    public void handleChatCommand(Player player, String[] args) {
    if (args.length == 0) {
        sendChatMain(player, "");
        return;
    }

    String action = args[0].toLowerCase(Locale.ROOT);
    switch (action) {
        case "main", "gui" -> sendChatMain(player, "");
        case "search" -> {
            String query = args.length >= 2 ? String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)) : "";
            sendChatMain(player, query);
        }
        case "status" -> requestStatus(player);
        case "reload" -> requestReload(player);
        default -> sendChatMain(player, "");
    }
}

private void sendChatMain(Player player, String searchQuery) {
    RuntimeMode mode = getRuntimeMode();
    player.sendMessage(Component.text("================================", NamedTextColor.DARK_GRAY));
    player.sendMessage(Component.text("[HideCommands] Chat GUI", NamedTextColor.GOLD));

    if (mode == RuntimeMode.WAITING_COMPANION_LINK) {
        player.sendMessage(Component.text(companionWaitingMessagePlain(), NamedTextColor.RED));
        player.sendMessage(Component.text("================================", NamedTextColor.DARK_GRAY));
        return;
    }

    player.sendMessage(clickable(
        "Open proxy chat GUI (/hc gui)",
        "/hc gui",
        "Open Velocity chat GUI",
        NamedTextColor.GREEN
    ));
    player.sendMessage(clickable(
        "Open inventory GUI (/hcgui)",
        "/hcgui",
        "Open inventory GUI",
        NamedTextColor.YELLOW
    ));
    String query = normalizeSearch(searchQuery);
    if (!query.isBlank()) {
        player.sendMessage(Component.text("Search filter: " + query + " (use GUI search to apply)", NamedTextColor.GRAY));
    }
    player.sendMessage(Component.text("Use /hc chat again to refresh this panel.", NamedTextColor.GRAY));
    player.sendMessage(Component.text("================================", NamedTextColor.DARK_GRAY));
}

private Component clickable(String text, String command, String hover, NamedTextColor color) {
        return Component.text(text, color)
            .clickEvent(ClickEvent.runCommand(command))
            .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
    }

    public void applyCommandSearch(Player player, String rawQuery) {
        CommandContext context = commandContextByPlayer.get(player.getUniqueId());
        if (context == null) {
            player.sendMessage(Component.text("[HideCommands] Open the commands menu first to use search.", NamedTextColor.RED));
            return;
        }

        String normalizedQuery = normalizeSearch(rawQuery);
        openCommands(player, context.backend(), context.category(), context.parentPath(), 0, normalizedQuery);
    }

    private void openBackendsInventory(Player player, List<String> backends, int page) {
        commandContextByPlayer.remove(player.getUniqueId());
        pendingSearchByPlayer.remove(player.getUniqueId());
        GuiView view = new GuiView(MenuType.BACKENDS, backends, List.of(), "", "", "", List.of(), List.of(), page, "");
        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(view);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("HideCommands Backends", NamedTextColor.GOLD));
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeBackends(inventory, view);
        placeBackendsNav(inventory, view);

        player.openInventory(inventory);
    }

    private void openGlobalSearchInventory(Player player, String searchQuery, int page) {
        commandContextByPlayer.remove(player.getUniqueId());
        pendingSearchByPlayer.remove(player.getUniqueId());
        List<GlobalSearchResult> results = globalSearchResultsByPlayer.getOrDefault(player.getUniqueId(), List.of());
        int safePage = Math.min(Math.max(0, page), Math.max(0, totalPages(results) - 1));

        GuiView view = new GuiView(MenuType.GLOBAL_SEARCH, List.of(), List.of(), "", "", "", List.of(), List.of(), safePage, normalizeSearch(searchQuery));
        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(view);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("Global Search", NamedTextColor.GOLD));
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeGlobalSearchResults(player, inventory, view);
        placeGlobalSearchNav(player, inventory, view);

        player.openInventory(inventory);
    }

    private void openCategories(Player player, String backend, int page) {
        openCategories(player, backend, page, "");
    }

    private void openCategories(Player player, String backend, int page, String searchQuery) {
        String normalizedSearch = normalizeSearch(searchQuery);
        RuntimeMode modeForCategories = getRuntimeMode();
        requestChildren(player, backend, "", response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            List<String> categories = extractCategories(response.nodes(), modeForCategories);
            openCategoriesInventory(player, response.backend(), categories, response.groups(), response.nodes(), page, normalizedSearch);
        });
    }

    private void openCategoriesInventory(Player player,
                                         String backend,
                                         List<String> categories,
                                         List<String> groups,
                                         List<CommandNodeView> nodes,
                                         int page,
                                         String searchQuery) {
        commandContextByPlayer.remove(player.getUniqueId());
        pendingSearchByPlayer.remove(player.getUniqueId());
        GuiView view = new GuiView(MenuType.CATEGORIES, List.of(), categories, backend, "", "", groups, nodes, page, normalizeSearch(searchQuery));
        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(view);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("Plugins " + backend, NamedTextColor.GOLD));
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeCategories(inventory, view);
        placeCategoriesNav(inventory, view);

        player.openInventory(inventory);
    }

    private void openCommands(Player player, String backend, String category, String parentPath, int page) {
        openCommands(player, backend, category, parentPath, page, "");
    }

    private void openCommands(Player player,
                              String backend,
                              String category,
                              String parentPath,
                              int page,
                              String searchQuery) {
        String normalizedSearch = normalizeSearch(searchQuery);
        requestChildren(player, backend, parentPath, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            openCommandsInventory(player, response.backend(), category, response.parentPath(), response.groups(), response.nodes(), page, normalizedSearch);
        });
    }

    private void openCommandsInventory(Player player,
                                       String backend,
                                       String category,
                                       String parentPath,
                                       List<String> groups,
                                       List<CommandNodeView> nodes,
                                       int page,
                                       String searchQuery) {
        GuiView view = new GuiView(
            MenuType.COMMANDS,
            List.of(),
            List.of(),
            backend,
            normalizeCategory(category),
            parentPath,
            groups,
            nodes,
            page,
            normalizeSearch(searchQuery)
        );
        commandContextByPlayer.put(player.getUniqueId(), new CommandContext(view.backend(), view.category(), view.parentPath(), view.page(), view.searchQuery()));
        pendingSearchByPlayer.remove(player.getUniqueId());

        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(view);
        Component title = Component.text(buildCommandTitle(backend, category, parentPath, view.searchQuery()), NamedTextColor.GOLD);
        Inventory inventory = Bukkit.createInventory(holder, 54, title);
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeCommands(inventory, view);
        placeCommandNav(inventory, view);

        player.openInventory(inventory);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory topInventory = event.getView().getTopInventory();
        if (!(topInventory.getHolder() instanceof HideCommandsInventoryHolder holder)) {
            return;
        }

        event.setCancelled(true);
        int rawSlot = event.getRawSlot();
        if (rawSlot < 0 || rawSlot >= topInventory.getSize()) {
            return;
        }

        GuiView view = holder.getView();
        if (view.menuType() == MenuType.BACKENDS) {
            handleBackendClick(player, view, rawSlot, event.getClick());
            return;
        }
        if (view.menuType() == MenuType.BACKEND_ICON_PICKER) {
            handleBackendIconPickerClick(player, view, rawSlot);
            return;
        }
        if (view.menuType() == MenuType.GLOBAL_SEARCH) {
            handleGlobalSearchClick(player, view, rawSlot);
            return;
        }
        if (view.menuType() == MenuType.CATEGORIES) {
            handleCategoryClick(player, view, rawSlot, event.getClick());
            return;
        }
        if (view.menuType() == MenuType.CATEGORY_ICON_PICKER) {
            handleCategoryIconPickerClick(player, view, rawSlot);
            return;
        }

        handleCommandClick(player, view, rawSlot, event.getClick());
    }

    private void handleBackendClick(Player player, GuiView view, int slot, ClickType clickType) {
        List<String> pageEntries = paginate(view.backends(), view.page());

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot < pageEntries.size()) {
                String backend = pageEntries.get(slot);
                if (clickType.isShiftClick()) {
                    if (clickType.isLeftClick()) {
                        cycleBackend(player, backend, view.page(), view.backends());
                    } else {
                        boolean current = backendFilteringStates.getOrDefault(backend.toLowerCase(Locale.ROOT), false);
                        setBackendFiltering(player, backend, !current, view.page(), view.backends());
                    }
                } else {
                    if (clickType.isRightClick()) {
                        openBackendIconPicker(player, view, backend);
                    } else {
                        openCategories(player, backend, 0);
                    }
                }
            }
            return;
        }

        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openBackendsInventory(player, view.backends(), view.page() - 1);
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(view.backends(), view.page())) {
            openBackendsInventory(player, view.backends(), view.page() + 1);
            return;
        }
        if (slot == SLOT_SEARCH) {
            requestBackendSearchInputCommand(player, view);
            return;
        }
        // Reconnect rebounce toggle intentionally hidden in GUI.
    }

    private void handleCategoryClick(Player player, GuiView view, int slot, ClickType clickType) {
        List<String> pageEntries = paginate(displayedCategories(view), view.page());

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot < pageEntries.size()) {
                String category = pageEntries.get(slot);
                if (clickType.isShiftClick()) {
                    if (clickType.isLeftClick()) {
                        cycleCategory(player, view.backend(), category, view.page(), view.searchQuery());
                    } else {
                        String normalizedBackend = view.backend().toLowerCase(Locale.ROOT);
                        boolean current = backendFilteringStates.getOrDefault(normalizedBackend, false);
                        setBackendFilteringInCategories(player, view.backend(), !current, view.page(), view.searchQuery());
                    }
                } else {
                    if (clickType.isRightClick()) {
                        openCategoryIconPicker(player, view, category);
                    } else {
                        openCommands(player, view.backend(), category, "", 0);
                    }
                }
            }
            return;
        }

        if (slot == SLOT_BACK) {
            openBackends(player);
            return;
        }
        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openCategoriesInventory(player, view.backend(), view.categories(), view.groups(), view.nodes(), view.page() - 1, view.searchQuery());
            return;
        }
        if (slot == SLOT_SEARCH) {
            requestCategorySearchInputCommand(player, view);
            return;
        }
        if (slot == SLOT_CLEAR_SEARCH && !view.searchQuery().isBlank()) {
            openCategories(player, view.backend(), 0, "");
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(displayedCategories(view), view.page())) {
            openCategoriesInventory(player, view.backend(), view.categories(), view.groups(), view.nodes(), view.page() + 1, view.searchQuery());
            return;
        }
    }

    private void handleBackendIconPickerClick(Player player, GuiView view, int slot) {
        List<Material> pageEntries = paginate(ICON_PICKER_OPTIONS, view.page());
        int sourcePage = parseStoredPage(view.parentPath(), 0);

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot < pageEntries.size()) {
                String backend = view.backend();
                String normalizedBackend = normalizeBackendKey(backend);
                Material selected = pageEntries.get(slot);
                Material current = iconForBackend(backend);
                Set<Material> usedByOthers = backendIconsUsedByOthers(view.backends(), backend);
                if (!selected.equals(current) && usedByOthers.contains(selected)) {
                    player.sendMessage(Component.text("[HideCommands] Icon already used by another backend.", NamedTextColor.RED));
                    return;
                }

                backendIconAssignments.put(normalizedBackend, selected);
                persistBackendIcon(normalizedBackend, selected);
                player.sendMessage(Component.text("[HideCommands] Backend icon updated: " + backend + " -> " + selected.name(), NamedTextColor.GREEN));
                openBackends(player, sourcePage);
            }
            return;
        }

        if (slot == SLOT_BACK) {
            openBackends(player, sourcePage);
            return;
        }
        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openBackendIconPickerInventory(player, view.backends(), view.backend(), sourcePage, view.page() - 1);
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(ICON_PICKER_OPTIONS, view.page())) {
            openBackendIconPickerInventory(player, view.backends(), view.backend(), sourcePage, view.page() + 1);
        }
    }

    private void handleCategoryIconPickerClick(Player player, GuiView view, int slot) {
        List<Material> pageEntries = paginate(ICON_PICKER_OPTIONS, view.page());
        int sourcePage = parseStoredPage(view.parentPath(), 0);

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot < pageEntries.size()) {
                String normalizedCategory = normalizeCategory(view.category());
                Material selected = pageEntries.get(slot);
                int fallbackIndex = Math.floorMod(normalizedCategory.hashCode(), CATEGORY_ICONS.size());
                Material current = iconForCategory(normalizedCategory, fallbackIndex);
                Set<Material> usedByOthers = categoryIconsUsedByOthers(normalizedCategory, current);
                if (!selected.equals(current) && usedByOthers.contains(selected)) {
                    player.sendMessage(Component.text("[HideCommands] Icon already used by another plugin.", NamedTextColor.RED));
                    return;
                }

                categoryIconAssignments.put(normalizedCategory, selected);
                persistCategoryIcon(normalizedCategory, selected);
                player.sendMessage(Component.text("[HideCommands] Plugin icon updated: " + normalizedCategory + " -> " + selected.name(), NamedTextColor.GREEN));
                openCategories(player, view.backend(), sourcePage, view.searchQuery());
            }
            return;
        }

        if (slot == SLOT_BACK) {
            openCategories(player, view.backend(), sourcePage, view.searchQuery());
            return;
        }
        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openCategoryIconPickerInventory(player, view.backend(), view.category(), sourcePage, view.searchQuery(), view.page() - 1);
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(ICON_PICKER_OPTIONS, view.page())) {
            openCategoryIconPickerInventory(player, view.backend(), view.category(), sourcePage, view.searchQuery(), view.page() + 1);
        }
    }

    private void handleGlobalSearchClick(Player player, GuiView view, int slot) {
        List<GlobalSearchResult> allResults = globalSearchResultsByPlayer.getOrDefault(player.getUniqueId(), List.of());
        List<GlobalSearchResult> pageEntries = paginate(allResults, view.page());

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot < pageEntries.size()) {
                GlobalSearchResult selected = pageEntries.get(slot);
                openCommands(
                    player,
                    selected.backend(),
                    selected.plugin(),
                    getParentPath(selected.path()),
                    0,
                    view.searchQuery()
                );
            }
            return;
        }

        if (slot == SLOT_BACK) {
            openBackends(player);
            return;
        }
        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openGlobalSearchInventory(player, view.searchQuery(), view.page() - 1);
            return;
        }
        if (slot == SLOT_SEARCH) {
            requestBackendSearchInputCommand(player, view);
            return;
        }
        if (slot == SLOT_CLEAR_SEARCH) {
            openBackends(player);
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(allResults, view.page())) {
            openGlobalSearchInventory(player, view.searchQuery(), view.page() + 1);
            return;
        }
    }

    private void handleCommandClick(Player player, GuiView view, int slot, ClickType clickType) {
        List<CommandNodeView> pageEntries = paginate(displayedNodes(view), view.page());

        if (slot >= 0 && slot < PAGE_SIZE) {
            if (slot >= pageEntries.size()) {
                return;
            }

            CommandNodeView node = pageEntries.get(slot);
            if (node.hasChildren() && clickType == ClickType.LEFT) {
                openCommands(player, view.backend(), view.category(), node.path(), 0, view.searchQuery());
                return;
            }

            if (node.hasChildren() && clickType == ClickType.SHIFT_LEFT) {
                cycleSubcommands(player, view.backend(), view.category(), view.parentPath(), node.path(), view.page(), view.searchQuery());
                return;
            }

            if (clickType == ClickType.LEFT) {
                String nextGroup = nextGroupFromCycle(view.groups(), node.group());
                setCommandGroup(player, view.backend(), view.category(), view.parentPath(), node.path(), nextGroup, view.page(), view.searchQuery());
                return;
            }

            if (clickType == ClickType.RIGHT && node.hasChildren()) {
                openCommands(player, view.backend(), view.category(), node.path(), 0, view.searchQuery());
                return;
            }
            return;
        }

        if (slot == SLOT_BACK) {
            if (view.parentPath().isBlank()) {
                openCategories(player, view.backend(), 0);
            } else {
                openCommands(player, view.backend(), view.category(), getParentPath(view.parentPath()), 0, view.searchQuery());
            }
            return;
        }
        if (slot == SLOT_PREVIOUS_PAGE && view.page() > 0) {
            openCommands(player, view.backend(), view.category(), view.parentPath(), view.page() - 1, view.searchQuery());
            return;
        }
        if (slot == SLOT_SEARCH) {
            requestSearchInputCommand(player, view);
            return;
        }
        if (slot == SLOT_CLEAR_SEARCH && !view.searchQuery().isBlank()) {
            openCommands(player, view.backend(), view.category(), view.parentPath(), 0, "");
            return;
        }
        if (slot == SLOT_NEXT_PAGE && hasNextPage(displayedNodes(view), view.page())) {
            openCommands(player, view.backend(), view.category(), view.parentPath(), view.page() + 1, view.searchQuery());
            return;
        }
    }

    private void cycleGroup(Player player,
                            String backend,
                            String category,
                            String parentPath,
                            String path,
                            int page,
                            String searchQuery) {
        requestCycle(player, backend, path, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }
            player.sendMessage(Component.text("[HideCommands] /" + response.commandPath() + " -> " + response.group(), NamedTextColor.GREEN));
            refreshBackendCommands("cycle-command " + backend + " /" + path);
            openCommands(player, backend, category, parentPath, page, searchQuery);
        });
    }

    private void setCommandGroup(Player player,
                                 String backend,
                                 String category,
                                 String parentPath,
                                 String path,
                                 String group,
                                 int page,
                                 String searchQuery) {
        requestSetGroup(player, backend, path, group, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }
            player.sendMessage(Component.text("[HideCommands] /" + response.commandPath() + " -> " + response.group(), NamedTextColor.GREEN));
            refreshBackendCommands("set-command " + backend + " /" + path + "=" + group);
            openCommands(player, backend, category, parentPath, page, searchQuery);
        });
    }

    private void cycleSubcommands(Player player,
                                  String backend,
                                  String category,
                                  String parentPath,
                                  String path,
                                  int page,
                                  String searchQuery) {
        requestCycleSubtree(player, backend, path, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }
            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("cycle-subcommands " + backend + " /" + path);
            openCommands(player, backend, category, parentPath, page, searchQuery);
        });
    }

    private void cycleCategory(Player player,
                               String backend,
                               String category,
                               int page,
                               String searchQuery) {
        requestCycleCategory(player, backend, category, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }
            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("cycle-category " + backend + " " + category);
            openCategories(player, backend, page, searchQuery);
        });
    }

    private void cycleBackend(Player player,
                              String backend,
                              int page,
                              List<String> backends) {
        requestCycleBackend(player, backend, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            String normalizedBackend = backend.toLowerCase(Locale.ROOT);
            backendCycleTargets.put(normalizedBackend, nextDefaultCycleGroup(response.group()));
            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("cycle-backend " + backend);
            openBackends(player, page);
        });
    }

    private void openBackendIconPicker(Player player, GuiView view, String backend) {
        Material current = iconForBackend(backend);
        int startIndex = ICON_PICKER_OPTIONS.indexOf(current);
        int iconPage = startIndex < 0 ? 0 : (startIndex / PAGE_SIZE);
        openBackendIconPickerInventory(player, view.backends(), backend, view.page(), iconPage);
    }

    private void openBackendIconPickerInventory(Player player,
                                                List<String> backends,
                                                String backend,
                                                int sourcePage,
                                                int iconPage) {
        int safePage = Math.min(Math.max(0, iconPage), Math.max(0, totalPages(ICON_PICKER_OPTIONS) - 1));
        GuiView pickerView = new GuiView(
            MenuType.BACKEND_ICON_PICKER,
            backends == null ? List.of() : backends,
            List.of(),
            backend,
            "",
            Integer.toString(Math.max(0, sourcePage)),
            List.of(),
            List.of(),
            safePage,
            ""
        );
        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(pickerView);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("Backend Icon: " + backend, NamedTextColor.GOLD));
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeBackendIconPicker(inventory, pickerView);
        placeIconPickerNav(inventory, safePage, totalPages(ICON_PICKER_OPTIONS), "Back to backends");

        player.openInventory(inventory);
    }

    private void openCategoryIconPicker(Player player, GuiView view, String category) {
        String normalizedCategory = normalizeCategory(category);
        int fallbackIndex = Math.floorMod(normalizedCategory.hashCode(), CATEGORY_ICONS.size());
        Material current = iconForCategory(normalizedCategory, fallbackIndex);
        int startIndex = ICON_PICKER_OPTIONS.indexOf(current);
        int iconPage = startIndex < 0 ? 0 : (startIndex / PAGE_SIZE);
        openCategoryIconPickerInventory(player, view.backend(), normalizedCategory, view.page(), view.searchQuery(), iconPage);
    }

    private void openCategoryIconPickerInventory(Player player,
                                                 String backend,
                                                 String category,
                                                 int sourcePage,
                                                 String searchQuery,
                                                 int iconPage) {
        int safePage = Math.min(Math.max(0, iconPage), Math.max(0, totalPages(ICON_PICKER_OPTIONS) - 1));
        GuiView pickerView = new GuiView(
            MenuType.CATEGORY_ICON_PICKER,
            List.of(),
            List.of(),
            backend,
            normalizeCategory(category),
            Integer.toString(Math.max(0, sourcePage)),
            List.of(),
            List.of(),
            safePage,
            normalizeSearch(searchQuery)
        );
        HideCommandsInventoryHolder holder = new HideCommandsInventoryHolder(pickerView);
        Inventory inventory = Bukkit.createInventory(holder, 54, Component.text("Plugin Icon: " + pickerView.category(), NamedTextColor.GOLD));
        holder.setInventory(inventory);

        fillBackground(inventory);
        placeCategoryIconPicker(inventory, pickerView);
        placeIconPickerNav(inventory, safePage, totalPages(ICON_PICKER_OPTIONS), "Back to plugins");

        player.openInventory(inventory);
    }

    private void setBackendFiltering(Player player,
                                     String backend,
                                     boolean enabled,
                                     int page,
                                     List<String> backends) {
        requestSetFiltering(player, backend, enabled, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            backendFilteringStates.put(backend.toLowerCase(Locale.ROOT), enabled);
            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("set-filtering " + backend + "=" + enabled);
            openBackends(player, page);
        });
    }

    private void setBackendFilteringInCategories(Player player,
                                                 String backend,
                                                 boolean enabled,
                                                 int page,
                                                 String searchQuery) {
        requestSetFiltering(player, backend, enabled, response -> {
            if (!response.success()) {
                player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.RED));
                return;
            }

            backendFilteringStates.put(backend.toLowerCase(Locale.ROOT), enabled);
            player.sendMessage(Component.text("[HideCommands] " + response.message(), NamedTextColor.GREEN));
            refreshBackendCommands("set-filtering " + backend + "=" + enabled);
            openCategories(player, backend, page, searchQuery);
        });
    }

    private void fillBackground(Inventory inventory) {
        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 45; slot < 54; slot++) {
            inventory.setItem(slot, pane);
        }
    }

    private void placeBackends(Inventory inventory, GuiView view) {
        List<String> entries = paginate(view.backends(), view.page());
        for (int index = 0; index < entries.size(); index++) {
            String backend = entries.get(index);
            String normalized = backend.toLowerCase(Locale.ROOT);
            boolean filteringEnabled = backendFilteringStates.getOrDefault(normalized, false);
            boolean companionDetected = backendCompanionStates.getOrDefault(normalized, false);
            String filteringLabel = filteringEnabled ? "ON" : "OFF";
            String companionLabel = companionDetected ? "detected" : "not detected";
            String cycleTarget = normalizeGroup(backendCycleTargets.get(normalized));
            String currentBaseline = previousDefaultCycleGroup(cycleTarget);
            Material backendIcon = iconForBackend(backend);
            String backendIconPosition = iconPositionLabel(backendIcon, ICON_PICKER_OPTIONS);
            inventory.setItem(index, item(
                backendIcon,
                "Backend: " + backend,
                List.of(
                    "Click to open plugins",
                    "Right click: change backend icon (" + backendIconPosition + ")",
                    "Filtering: " + filteringLabel,
                    "Companion: " + companionLabel,
                    "Current: " + currentBaseline,
                    "Shift+Left-click: set all to \"" + cycleTarget + "\"",
                    "Shift+Right-click: " + (filteringEnabled ? "disable" : "enable") + " filtering"
                )
            ));
        }
    }

    private void placeBackendsNav(Inventory inventory, GuiView view) {
        if (view.page() > 0) {
            inventory.setItem(SLOT_PREVIOUS_PAGE, item(NAV_PREVIOUS_PAGE_ICON, "Previous page", List.of()));
        }
        if (hasNextPage(view.backends(), view.page())) {
            inventory.setItem(SLOT_NEXT_PAGE, item(NAV_NEXT_PAGE_ICON, "Next page", List.of()));
        }
        inventory.setItem(SLOT_SEARCH, item(Material.COMPASS, "Search commands (all backends)", List.of(
            "Use private command input:",
            "/hcgui input <text>",
            "Shows backend + plugin for each result"
        )));
        // Reconnect rebounce toggle intentionally hidden in GUI.
        inventory.setItem(SLOT_PAGE_LABEL, item(Material.PAPER, pageLabel(view.page(), totalPages(view.backends())), List.of()));
    }

    private void placeBackendIconPicker(Inventory inventory, GuiView view) {
        Material current = iconForBackend(view.backend());
        Set<Material> usedByOthers = backendIconsUsedByOthers(view.backends(), view.backend());
        List<Material> entries = paginate(ICON_PICKER_OPTIONS, view.page());
        int offset = view.page() * PAGE_SIZE;
        for (int index = 0; index < entries.size(); index++) {
            Material candidate = entries.get(index);
            boolean currentIcon = candidate == current;
            boolean usedByAnother = !currentIcon && usedByOthers.contains(candidate);
            int iconPosition = offset + index + 1;

            List<String> lore = new ArrayList<>();
            lore.add("Click: set backend icon");
            lore.add("Position: " + iconPosition + "/" + ICON_PICKER_OPTIONS.size());
            if (currentIcon) {
                lore.add("Current icon");
            } else if (usedByAnother) {
                lore.add("In use by another backend");
            } else {
                lore.add("Available");
            }

            inventory.setItem(index, item(candidate, "Icon: " + prettyMaterial(candidate), lore));
        }
    }

    private void placeCategoryIconPicker(Inventory inventory, GuiView view) {
        String normalizedCategory = normalizeCategory(view.category());
        int fallbackIndex = Math.floorMod(normalizedCategory.hashCode(), CATEGORY_ICONS.size());
        Material current = iconForCategory(normalizedCategory, fallbackIndex);
        Set<Material> usedByOthers = categoryIconsUsedByOthers(normalizedCategory, current);
        List<Material> entries = paginate(ICON_PICKER_OPTIONS, view.page());
        int offset = view.page() * PAGE_SIZE;
        for (int index = 0; index < entries.size(); index++) {
            Material candidate = entries.get(index);
            boolean currentIcon = candidate == current;
            boolean usedByAnother = !currentIcon && usedByOthers.contains(candidate);
            int iconPosition = offset + index + 1;

            List<String> lore = new ArrayList<>();
            lore.add("Click: set plugin icon");
            lore.add("Position: " + iconPosition + "/" + ICON_PICKER_OPTIONS.size());
            if (currentIcon) {
                lore.add("Current icon");
            } else if (usedByAnother) {
                lore.add("In use by another plugin");
            } else {
                lore.add("Available");
            }

            inventory.setItem(index, item(candidate, "Icon: " + prettyMaterial(candidate), lore));
        }
    }

    private void placeIconPickerNav(Inventory inventory, int page, int totalPages, String backLabel) {
        inventory.setItem(SLOT_BACK, item(NAV_BACK_ICON, backLabel, List.of()));
        if (page > 0) {
            inventory.setItem(SLOT_PREVIOUS_PAGE, item(NAV_PREVIOUS_PAGE_ICON, "Previous page", List.of()));
        }
        if (hasNextPage(ICON_PICKER_OPTIONS, page)) {
            inventory.setItem(SLOT_NEXT_PAGE, item(NAV_NEXT_PAGE_ICON, "Next page", List.of()));
        }
        inventory.setItem(SLOT_PAGE_LABEL, item(Material.PAPER, pageLabel(page, totalPages), List.of("Select one icon")));
    }

    private void placeGlobalSearchResults(Player player, Inventory inventory, GuiView view) {
        List<GlobalSearchResult> allResults = globalSearchResultsByPlayer.getOrDefault(player.getUniqueId(), List.of());
        List<GlobalSearchResult> pageEntries = paginate(allResults, view.page());
        if (pageEntries.isEmpty()) {
            inventory.setItem(22, item(Material.BARRIER, "No results found", List.of(
                "Query: " + view.searchQuery(),
                "Try a shorter keyword"
            )));
            return;
        }

        for (int index = 0; index < pageEntries.size(); index++) {
            GlobalSearchResult result = pageEntries.get(index);
            List<String> lore = new ArrayList<>();
            lore.add("Backend: " + result.backend());
            lore.add("Plugin: " + result.plugin());
            lore.add("Current: " + result.group());
            lore.add("Has subcommands: " + (result.hasChildren() ? "yes" : "no"));
            lore.add("Path: /" + result.path());
            lore.add("Click: open command menu");

            String title = "/" + result.path();
            int fallbackIndex = Math.floorMod(normalizeCategory(result.plugin()).hashCode(), CATEGORY_ICONS.size());
            inventory.setItem(index, item(iconForCategory(result.plugin(), fallbackIndex), title, lore));
        }
    }

    private void placeGlobalSearchNav(Player player, Inventory inventory, GuiView view) {
        List<GlobalSearchResult> allResults = globalSearchResultsByPlayer.getOrDefault(player.getUniqueId(), List.of());
        inventory.setItem(SLOT_BACK, item(NAV_BACK_ICON, "Back to backends", List.of()));
        if (view.page() > 0) {
            inventory.setItem(SLOT_PREVIOUS_PAGE, item(NAV_PREVIOUS_PAGE_ICON, "Previous page", List.of()));
        }
        inventory.setItem(SLOT_SEARCH, searchItem(view.searchQuery(), "all backend commands"));
        inventory.setItem(SLOT_CLEAR_SEARCH, item(Material.MILK_BUCKET, "Clear search", List.of(
            "Return to backends menu"
        )));
        if (hasNextPage(allResults, view.page())) {
            inventory.setItem(SLOT_NEXT_PAGE, item(NAV_NEXT_PAGE_ICON, "Next page", List.of()));
        }
        inventory.setItem(SLOT_PAGE_LABEL, item(Material.PAPER, pageLabel(view.page(), totalPages(allResults)), List.of()));
    }

    private void placeCategories(Inventory inventory, GuiView view) {
        Map<String, String> categoryMap = buildResolvedCategoryMap(view.nodes(), getRuntimeMode());
        List<String> entries = paginate(displayedCategories(view), view.page());
        boolean filteringEnabled = backendFilteringStates.getOrDefault(view.backend().toLowerCase(Locale.ROOT), false);
        for (int index = 0; index < entries.size(); index++) {
            String category = entries.get(index);
            String preview = categoryPreviewGroup(view, category, categoryMap);
            Material pluginIcon = iconForCategory(category, index);
            String pluginIconPosition = iconPositionLabel(pluginIcon, ICON_PICKER_OPTIONS);
            inventory.setItem(index, item(
                pluginIcon,
                "Plugin: " + category,
                List.of(
                    "Click to open commands",
                    "Right click: change plugin icon (" + pluginIconPosition + ")",
                    "Shift+Left-click: set all to \"" + preview + "\"",
                    "Shift+Right-click: " + (filteringEnabled ? "disable" : "enable") + " filtering"
                )
            ));
        }
    }

    private void placeCategoriesNav(Inventory inventory, GuiView view) {
        List<String> displayedCategories = displayedCategories(view);
        inventory.setItem(SLOT_BACK, item(NAV_BACK_ICON, "Back", List.of()));
        if (view.page() > 0) {
            inventory.setItem(SLOT_PREVIOUS_PAGE, item(NAV_PREVIOUS_PAGE_ICON, "Previous page", List.of()));
        }
        inventory.setItem(SLOT_SEARCH, searchItem(view.searchQuery(), "commands"));
        if (!view.searchQuery().isBlank()) {
            inventory.setItem(SLOT_CLEAR_SEARCH, item(Material.MILK_BUCKET, "Clear search", List.of()));
        }
        if (hasNextPage(displayedCategories, view.page())) {
            inventory.setItem(SLOT_NEXT_PAGE, item(NAV_NEXT_PAGE_ICON, "Next page", List.of()));
        }
        inventory.setItem(SLOT_PAGE_LABEL, item(Material.PAPER, pageLabel(view.page(), totalPages(displayedCategories)), List.of()));
    }

    private void placeCommands(Inventory inventory, GuiView view) {
        RuntimeMode modeForCategories = getRuntimeMode();
        Map<String, String> categoryMap = buildResolvedCategoryMap(view.nodes(), modeForCategories);
        List<CommandNodeView> entries = paginate(displayedNodes(view, categoryMap), view.page());
        for (int index = 0; index < entries.size(); index++) {
            CommandNodeView node = entries.get(index);
            String plugin = pluginForNode(view, node, categoryMap);
            String currentGroup = normalizeGroup(node.group());
            String nextGroup = nextGroupFromCycle(view.groups(), node.group());
            List<String> lore = new ArrayList<>();
            lore.add("Backend: " + view.backend());
            lore.add("Plugin: " + plugin);
            lore.add("Current: " + currentGroup);
            if (node.hasChildren()) {
                lore.add("Left click: open subcommands");
                lore.add("Shift+Left-click: set subcommands to \"" + nextGroup + "\"");
                lore.add("Right click: open subcommands");
            } else {
                lore.add("Left click: set to \"" + nextGroup + "\"");
            }
            lore.add("Path: /" + node.path());

            String display = node.hasChildren() ? "[+] /" + node.path() : "/" + node.path();
            int fallbackIndex = Math.floorMod(normalizeCategory(plugin).hashCode(), CATEGORY_ICONS.size());
            inventory.setItem(index, item(iconForCategory(plugin, fallbackIndex), display, lore));
        }
    }

    private void placeCommandNav(Inventory inventory, GuiView view) {
        List<CommandNodeView> displayedNodes = displayedNodes(view);
        inventory.setItem(SLOT_BACK, item(NAV_BACK_ICON, view.parentPath().isBlank() ? "Back to plugins" : "Back", List.of()));

        if (view.page() > 0) {
            inventory.setItem(SLOT_PREVIOUS_PAGE, item(NAV_PREVIOUS_PAGE_ICON, "Previous page", List.of()));
        }
        inventory.setItem(SLOT_SEARCH, searchItem(view.searchQuery(), "commands"));
        if (!view.searchQuery().isBlank()) {
            inventory.setItem(SLOT_CLEAR_SEARCH, item(Material.MILK_BUCKET, "Clear search", List.of()));
        }

        if (hasNextPage(displayedNodes, view.page())) {
            inventory.setItem(SLOT_NEXT_PAGE, item(NAV_NEXT_PAGE_ICON, "Next page", List.of()));
        }
        inventory.setItem(SLOT_PAGE_LABEL, item(Material.PAPER, pageLabel(view.page(), totalPages(displayedNodes)), List.of()));
    }

    private ItemStack searchItem(String searchQuery, String subject) {
        if (searchQuery == null || searchQuery.isBlank()) {
            return item(Material.COMPASS, "Search " + subject, List.of(
                "Use private command input:",
                "/hcgui input <text>"
            ));
        }

        return item(Material.COMPASS, "Search " + subject, List.of(
            "Current: " + searchQuery,
            "Click to change (command input)",
            "Use the milk bucket to clear"
        ));
    }

    private List<String> displayedCategories(GuiView view) {
        if (view.searchQuery() == null || view.searchQuery().isBlank()) {
            return view.categories();
        }

        List<String> filtered = new ArrayList<>();
        String query = view.searchQuery().toLowerCase(Locale.ROOT);
        for (String category : view.categories()) {
            if (category.toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(category);
            }
        }
        return filtered;
    }

    private List<String> extractCategories(List<CommandNodeView> rootNodes) {
        return extractCategories(rootNodes, getRuntimeMode());
    }

    private List<String> extractCategories(List<CommandNodeView> rootNodes, RuntimeMode modeForCategories) {
        Map<String, String> categoryMap = buildResolvedCategoryMap(rootNodes, modeForCategories);
        Set<String> categories = new LinkedHashSet<>();
        for (CommandNodeView node : rootNodes) {
            categories.add(resolvedCategory(node.path(), categoryMap));
        }

        List<String> values = new ArrayList<>(categories);
        values.sort(String.CASE_INSENSITIVE_ORDER);
        if (values.remove("general")) {
            values.add(0, "general");
        }
        return values;
    }

    private String categoryPreviewGroup(GuiView view, String category, Map<String, String> categoryMap) {
        if (view.nodes() == null || view.nodes().isEmpty()) {
            return nextGroupFromCycle(view.groups(), "admin+");
        }

        String normalizedCategory = normalizeCategory(category);
        List<CommandNodeView> roots = new ArrayList<>();
        for (CommandNodeView node : view.nodes()) {
            if (resolvedCategory(node.path(), categoryMap).equals(normalizedCategory)) {
                roots.add(node);
            }
        }
        if (roots.isEmpty()) {
            return nextGroupFromCycle(view.groups(), "admin+");
        }

        roots.sort(Comparator.comparing(CommandNodeView::path, String.CASE_INSENSITIVE_ORDER));
        return nextGroupFromCycle(view.groups(), roots.get(0).group());
    }

    private String nextGroupFromCycle(List<String> groups, String currentGroup) {
        List<String> order = normalizedCycleOrder(groups);
        if (order.isEmpty()) {
            return "admin+";
        }

        String normalizedCurrent = normalizeGroup(currentGroup);
        int index = order.indexOf(normalizedCurrent);
        if (index < 0 || index + 1 >= order.size()) {
            return order.get(0);
        }
        return order.get(index + 1);
    }

    private List<String> normalizedCycleOrder(List<String> groups) {
        List<String> values = new ArrayList<>();
        if (groups != null) {
            for (String group : groups) {
                String normalized = normalizeGroup(group);
                if (!values.contains(normalized)) {
                    values.add(normalized);
                }
            }
        }

        if (!values.contains("none")) {
            values.add("none");
        }
        if (!values.contains("all")) {
            values.add("all");
        }
        if (!values.contains("admin+")) {
            values.add("admin+");
        }
        return values;
    }

    private List<CommandNodeView> displayedNodes(GuiView view) {
        Map<String, String> categoryMap = buildResolvedCategoryMap(view.nodes(), getRuntimeMode());
        return displayedNodes(view, categoryMap);
    }

    private List<CommandNodeView> displayedNodes(GuiView view, Map<String, String> categoryMap) {
        boolean searchActive = view.searchQuery() != null && !view.searchQuery().isBlank();
        List<CommandNodeView> filtered;
        if (!view.parentPath().isBlank()) {
            filtered = new ArrayList<>(view.nodes());
        } else if (searchActive) {
            // When searching from the root level, search across all root commands in the backend,
            // not only the current category, so short prefixes (e.g. "b") behave as expected.
            filtered = new ArrayList<>(view.nodes());
        } else if (view.category().isBlank() || "general".equals(view.category())) {
            filtered = new ArrayList<>();
            for (CommandNodeView node : view.nodes()) {
                if ("general".equals(resolvedCategory(node.path(), categoryMap))) {
                    filtered.add(node);
                }
            }
        } else {
            filtered = new ArrayList<>();
            for (CommandNodeView node : view.nodes()) {
                if (resolvedCategory(node.path(), categoryMap).equals(view.category())) {
                    filtered.add(node);
                }
            }
        }

        if (view.searchQuery() == null || view.searchQuery().isBlank()) {
            return filtered;
        }

        List<CommandNodeView> searched = new ArrayList<>();
        String query = normalizeSearch(view.searchQuery());
        for (CommandNodeView node : filtered) {
            if (matchesPathQuery(node.path(), query)) {
                searched.add(node);
            }
        }
        return searched;
    }

    private boolean matchesPathQuery(String path, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        if (path == null || path.isBlank()) {
            return false;
        }

        String normalizedPath = path.toLowerCase(Locale.ROOT).trim();
        while (normalizedPath.startsWith("/")) {
            normalizedPath = normalizedPath.substring(1);
        }
        if (normalizedPath.startsWith(query)) {
            return true;
        }

        String[] tokens = normalizedPath.split(" ");
        for (String token : tokens) {
            String candidate = token;
            int namespaceIndex = candidate.indexOf(':');
            if (namespaceIndex >= 0 && namespaceIndex + 1 < candidate.length()) {
                candidate = candidate.substring(namespaceIndex + 1);
            }
            while (candidate.startsWith("/")) {
                candidate = candidate.substring(1);
            }
            if (candidate.startsWith(query)) {
                return true;
            }
        }

        return normalizedPath.contains(query);
    }

    private String extractCategory(String path) {
        if (path == null || path.isBlank()) {
            return "general";
        }

        String root = path.split(" ")[0].toLowerCase(Locale.ROOT);
        int namespaceSeparator = root.indexOf(':');
        if (namespaceSeparator > 0) {
            return root.substring(0, namespaceSeparator);
        }
        return "general";
    }

    private Map<String, String> buildResolvedCategoryMap(List<CommandNodeView> nodes, RuntimeMode modeForCategories) {
        Map<String, String> categoriesByPath = new HashMap<>();
        if (nodes == null || nodes.isEmpty()) {
            return categoriesByPath;
        }

        Map<String, Set<String>> directCategoriesByRoot = new HashMap<>();
        Set<String> unresolvedRoots = new LinkedHashSet<>();
        for (CommandNodeView node : nodes) {
            String normalizedPath = normalizePath(node.path());
            if (normalizedPath.isBlank()) {
                continue;
            }

            String directCategory = normalizeCategory(node.category());
            if ("general".equals(directCategory)) {
                directCategory = extractCategory(normalizedPath);
            }
            String root = rootLabel(normalizedPath);
            if (!"general".equals(directCategory)) {
                directCategoriesByRoot
                    .computeIfAbsent(root, unused -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER))
                    .add(directCategory);
                continue;
            }
            if (!root.isBlank()) {
                unresolvedRoots.add(root);
            }
        }

        Map<String, String> resolvedByRoot = new HashMap<>();
        for (String root : unresolvedRoots) {
            Set<String> candidates = directCategoriesByRoot.get(root);
            if (candidates != null && !candidates.isEmpty()) {
                resolvedByRoot.put(root, candidates.iterator().next());
                continue;
            }
            resolvedByRoot.put(root, "general");
        }

        for (CommandNodeView node : nodes) {
            String normalizedPath = normalizePath(node.path());
            if (normalizedPath.isBlank()) {
                continue;
            }

            String directCategory = normalizeCategory(node.category());
            if ("general".equals(directCategory)) {
                directCategory = extractCategory(normalizedPath);
            }
            if (!"general".equals(directCategory)) {
                categoriesByPath.put(normalizedPath, directCategory);
                continue;
            }

            String root = rootLabel(normalizedPath);
            categoriesByPath.put(normalizedPath, resolvedByRoot.getOrDefault(root, "general"));
        }

        return categoriesByPath;
    }

    private String resolvedCategory(String path, Map<String, String> categoryMap) {
        String normalizedPath = normalizePath(path);
        if (normalizedPath.isBlank() || categoryMap == null || categoryMap.isEmpty()) {
            return "general";
        }
        String category = categoryMap.get(normalizedPath);
        if (category == null || category.isBlank()) {
            return "general";
        }
        return category;
    }

    private String rootLabel(String path) {
        String root = rootToken(path);
        if (root.isBlank()) {
            return "";
        }
        int namespaceSeparator = root.indexOf(':');
        String label;
        if (namespaceSeparator >= 0) {
            if (namespaceSeparator + 1 < root.length()) {
                label = root.substring(namespaceSeparator + 1);
            } else if (namespaceSeparator > 0) {
                label = root.substring(0, namespaceSeparator);
            } else {
                label = root;
            }
        } else {
            label = root;
        }
        while (label.startsWith("/")) {
            label = label.substring(1);
        }
        while (label.endsWith(":")) {
            label = label.substring(0, label.length() - 1);
        }
        return label;
    }

    private String rootToken(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String root = path.split(" ")[0].toLowerCase(Locale.ROOT);
        while (root.startsWith("/")) {
            root = root.substring(1);
        }
        return root;
    }

    private String pluginForNode(GuiView view, CommandNodeView node, Map<String, String> categoryMap) {
        if (view == null || node == null) {
            return "general";
        }
        if (view.category() != null && !view.category().isBlank() && !"general".equals(view.category())) {
            return view.category();
        }
        return resolvedCategory(node.path(), categoryMap);
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "general";
        }
        return category.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeGroup(String group) {
        if (group == null || group.isBlank()) {
            return "admin+";
        }

        String normalized = group.toLowerCase(Locale.ROOT);
        if ("admin".equals(normalized)) {
            return "admin+";
        }
        if ("none".equals(normalized) || "all".equals(normalized) || "admin+".equals(normalized)) {
            return normalized;
        }
        return "admin+";
    }

    private String normalizeSearch(String searchQuery) {
        if (searchQuery == null || searchQuery.isBlank()) {
            return "";
        }
        return searchQuery.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        String normalized = path.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private String normalizeBackendKey(String backend) {
        if (backend == null || backend.isBlank()) {
            return "local";
        }
        return backend.trim().toLowerCase(Locale.ROOT);
    }

    private String nextDefaultCycleGroup(String currentGroup) {
        String normalized = normalizeGroup(currentGroup);
        return switch (normalized) {
            case "none" -> "all";
            case "all" -> "admin+";
            default -> "none";
        };
    }

    private String previousDefaultCycleGroup(String nextGroup) {
        String normalized = normalizeGroup(nextGroup);
        return switch (normalized) {
            case "all" -> "none";
            case "admin+" -> "all";
            default -> "admin+";
        };
    }

    private Material iconForIndex(List<Material> icons, int index) {
        return icons.get(Math.floorMod(index, icons.size()));
    }

    private Set<Material> backendIconsUsedByOthers(List<String> backends, String selectedBackend) {
        Set<Material> usedByOthers = new LinkedHashSet<>();
        if (backends == null || backends.isEmpty()) {
            return usedByOthers;
        }
        for (String backend : backends) {
            if (backend == null || backend.isBlank() || backend.equalsIgnoreCase(selectedBackend)) {
                continue;
            }
            usedByOthers.add(iconForBackend(backend));
        }
        return usedByOthers;
    }

    private Set<Material> categoryIconsUsedByOthers(String normalizedCategory, Material current) {
        Set<Material> usedByOthers = new LinkedHashSet<>();
        for (Map.Entry<String, Material> entry : categoryIconAssignments.entrySet()) {
            if (entry.getKey() == null || entry.getKey().equalsIgnoreCase(normalizedCategory)) {
                continue;
            }
            Material material = entry.getValue();
            if (material != null) {
                usedByOthers.add(material);
            }
        }
        usedByOthers.remove(current);
        return usedByOthers;
    }

    private Material nextIcon(List<Material> icons, Material current, int fallbackIndex) {
        if (icons == null || icons.isEmpty()) {
            return Material.PAPER;
        }
        int currentIndex = icons.indexOf(current);
        if (currentIndex < 0) {
            return iconForIndex(icons, fallbackIndex);
        }
        return icons.get((currentIndex + 1) % icons.size());
    }

    private Material nextUniqueIcon(List<Material> icons,
                                    Material current,
                                    int fallbackIndex,
                                    Set<Material> usedByOthers) {
        if (icons == null || icons.isEmpty()) {
            return Material.PAPER;
        }

        int startIndex = icons.indexOf(current);
        if (startIndex < 0) {
            startIndex = Math.floorMod(fallbackIndex, icons.size()) - 1;
        }

        for (int offset = 1; offset <= icons.size(); offset++) {
            Material candidate = icons.get(Math.floorMod(startIndex + offset, icons.size()));
            if (usedByOthers == null || !usedByOthers.contains(candidate)) {
                return candidate;
            }
        }
        return nextIcon(icons, current, fallbackIndex);
    }

    private String iconPositionLabel(Material material, List<Material> options) {
        if (options == null || options.isEmpty()) {
            return "0/0";
        }
        int index = options.indexOf(material);
        if (index < 0) {
            return "?/" + options.size();
        }
        return (index + 1) + "/" + options.size();
    }

    private int parseStoredPage(String rawValue, int fallback) {
        if (rawValue == null || rawValue.isBlank()) {
            return fallback;
        }
        try {
            return Math.max(0, Integer.parseInt(rawValue.trim()));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    private String prettyMaterial(Material material) {
        if (material == null) {
            return "unknown";
        }
        return material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private Material iconForCategory(String category, int fallbackIndex) {
        String normalizedCategory = normalizeCategory(category);
        Material cached = categoryIconAssignments.get(normalizedCategory);
        if (cached != null) {
            return cached;
        }

        Material selected;
        if ("general".equals(normalizedCategory)) {
            selected = Material.BOOK;
        } else {
            selected = chooseUniqueCategoryIcon();
        }

        if (selected == null || selected == Material.AIR || !selected.isItem()) {
            selected = iconForIndex(CATEGORY_ICONS, fallbackIndex);
        }

        categoryIconAssignments.put(normalizedCategory, selected);
        persistCategoryIcon(normalizedCategory, selected);
        return selected;
    }

    private Material chooseUniqueCategoryIcon() {
        Set<Material> used = new LinkedHashSet<>(categoryIconAssignments.values());
        List<Material> candidates = new ArrayList<>();
        for (Material material : CATEGORY_ICONS) {
            if (material == null || material == Material.AIR || !material.isItem()) {
                continue;
            }
            if (!used.contains(material)) {
                candidates.add(material);
            }
        }

        if (candidates.isEmpty()) {
            for (Material material : CATEGORY_ICONS) {
                if (material == null || material == Material.AIR || !material.isItem()) {
                    continue;
                }
                candidates.add(material);
            }
        }

        if (candidates.isEmpty()) {
            return Material.BOOK;
        }

        int randomIndex = ThreadLocalRandom.current().nextInt(candidates.size());
        return candidates.get(randomIndex);
    }

    private void loadPersistedBackendIcons() {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("backend-icons");
        if (section == null) {
            return;
        }

        for (String key : section.getKeys(false)) {
            String normalizedKey = normalizeBackendKey(key);
            if (normalizedKey.isBlank()) {
                continue;
            }

            String materialName = section.getString(key, "");
            if (materialName == null || materialName.isBlank()) {
                continue;
            }

            Material material = Material.matchMaterial(materialName.trim().toUpperCase(Locale.ROOT));
            if (material == null || material == Material.AIR || !material.isItem()) {
                continue;
            }

            backendIconAssignments.put(normalizedKey, material);
        }
    }

    private void loadPersistedCategoryIcons() {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("plugin-icons");
        if (section == null) {
            return;
        }

        int loaded = 0;
        for (String key : section.getKeys(false)) {
            String normalizedKey = normalizeCategory(key);
            if (normalizedKey.isBlank()) {
                continue;
            }

            String materialName = section.getString(key, "");
            if (materialName == null || materialName.isBlank()) {
                continue;
            }

            Material material = Material.matchMaterial(materialName.trim().toUpperCase(Locale.ROOT));
            if (material == null || material == Material.AIR || !material.isItem()) {
                continue;
            }

            categoryIconAssignments.put(normalizedKey, material);
            loaded++;
        }

    }

    private void persistCategoryIcon(String normalizedCategory, Material material) {
        if (normalizedCategory == null || normalizedCategory.isBlank() || material == null) {
            return;
        }

        String path = "plugin-icons." + normalizedCategory;
        String current = plugin.getConfig().getString(path, "");
        String target = material.name();
        if (target.equalsIgnoreCase(current)) {
            return;
        }

        plugin.getConfig().set(path, target);
        plugin.saveConfig();
    }

    private void persistBackendIcon(String normalizedBackend, Material material) {
        if (normalizedBackend == null || normalizedBackend.isBlank() || material == null) {
            return;
        }

        String path = "backend-icons." + normalizedBackend;
        String current = plugin.getConfig().getString(path, "");
        String target = material.name();
        if (target.equalsIgnoreCase(current)) {
            return;
        }

        plugin.getConfig().set(path, target);
        plugin.saveConfig();
    }

    private Material iconForBackend(String backend) {
        String normalized = normalizeBackendKey(backend);
        Material persisted = backendIconAssignments.get(normalized);
        if (persisted != null && persisted != Material.AIR && persisted.isItem()) {
            return persisted;
        }

        Integer index = "lobby".equals(normalized) ? null : backendIconIndices.get(normalized);
        if (index == null) {
            index = Math.floorMod(normalized.hashCode(), BACKEND_ICONS.size());
        }
        return iconForIndex(BACKEND_ICONS, index);
    }

    private <T> List<T> paginate(List<T> values, int page) {
        if (values == null || values.isEmpty()) {
            return Collections.emptyList();
        }

        int from = page * PAGE_SIZE;
        if (from >= values.size()) {
            return Collections.emptyList();
        }

        int to = Math.min(values.size(), from + PAGE_SIZE);
        return values.subList(from, to);
    }

    private <T> boolean hasNextPage(List<T> values, int page) {
        int nextFrom = (page + 1) * PAGE_SIZE;
        return values != null && nextFrom < values.size();
    }

    private <T> int totalPages(List<T> values) {
        if (values == null || values.isEmpty()) {
            return 1;
        }
        return (values.size() + PAGE_SIZE - 1) / PAGE_SIZE;
    }

    private String pageLabel(int page, int totalPages) {
        return "Page " + (page + 1) + "/" + Math.max(1, totalPages);
    }

    private String buildCommandTitle(String backend, String category, String parentPath, String searchQuery) {
        String path = parentPath == null || parentPath.isBlank() ? "/" : "/" + parentPath;
        String normalizedCategory = normalizeCategory(category);
        String raw = "HC " + backend + " [" + normalizedCategory + "] " + path;
        if (searchQuery != null && !searchQuery.isBlank()) {
            raw += " {" + searchQuery + "}";
        }
        if (raw.length() <= 32) {
            return raw;
        }
        return raw.substring(0, 32);
    }

    private void requestSearchInputCommand(Player player, GuiView view) {
        pendingSearchByPlayer.put(player.getUniqueId(), new PendingInputContext(MenuType.COMMANDS, view.backend(), view.category(), view.parentPath(), view.page(), view.searchQuery()));
        player.closeInventory();

        player.sendMessage(Component.text("[HideCommands] Run /hcgui input <text> to apply a private search filter.", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("[HideCommands] Run /hcgui input cancel to go back without changes.", NamedTextColor.GRAY));
    }

    private void requestBackendSearchInputCommand(Player player, GuiView view) {
        pendingSearchByPlayer.put(player.getUniqueId(), new PendingInputContext(MenuType.BACKENDS, "", "", "", view.page(), view.searchQuery()));
        player.closeInventory();

        player.sendMessage(Component.text("[HideCommands] Run /hcgui input <text> to search commands across all backends.", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("[HideCommands] Run /hcgui input cancel to go back without changes.", NamedTextColor.GRAY));
    }

    private void requestCategorySearchInputCommand(Player player, GuiView view) {
        pendingSearchByPlayer.put(player.getUniqueId(), new PendingInputContext(MenuType.CATEGORIES, view.backend(), "", "", view.page(), view.searchQuery()));
        player.closeInventory();

        player.sendMessage(Component.text("[HideCommands] Run /hcgui input <text> to search commands in this backend.", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("[HideCommands] Run /hcgui input cancel to go back without changes.", NamedTextColor.GRAY));
    }

    public void applySearchInput(Player player, String rawInput) {
        PendingInputContext context = pendingSearchByPlayer.remove(player.getUniqueId());
        if (context == null) {
            if (commandContextByPlayer.containsKey(player.getUniqueId())) {
                applyCommandSearch(player, rawInput);
            } else {
                player.sendMessage(Component.text("[HideCommands] Open backends/plugins/commands menu first to use search.", NamedTextColor.RED));
            }
            return;
        }

        if (!player.isOnline()) {
            return;
        }

        String message = rawInput == null ? "" : rawInput.trim();
        if (message.equalsIgnoreCase("cancel")) {
            player.sendMessage(Component.text("[HideCommands] Search canceled.", NamedTextColor.YELLOW));
            if (context.menuType() == MenuType.BACKENDS) {
                openBackends(player, context.page());
            } else if (context.menuType() == MenuType.CATEGORIES) {
                openCategories(player, context.backend(), context.page(), context.searchQuery());
            } else {
                openCommands(player, context.backend(), context.category(), context.parentPath(), context.page(), context.searchQuery());
            }
            return;
        }

        String normalized = normalizeSearch(message);
        if (context.menuType() == MenuType.BACKENDS) {
            openGlobalSearch(player, normalized, 0);
        } else if (context.menuType() == MenuType.CATEGORIES) {
            // From the plugins menu, input search should jump to a backend-wide command search.
            openCommands(player, context.backend(), "", "", 0, normalized);
        } else {
            openCommands(player, context.backend(), context.category(), context.parentPath(), 0, normalized);
        }
    }

    public void onRuntimeModeChanged(RuntimeMode previous, RuntimeMode current) {
        if (previous == current) {
            return;
        }
        refreshBackendCommands("companion-state-change " + previous + "->" + current);
    }

    public void sendCompanionProbe(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        if (bridgeClient.pendingRequestCount() > 0) {
            return;
        }

        long now = System.currentTimeMillis();
        long minInterval = getRuntimeMode() == RuntimeMode.COMPANION
            ? PROBE_INTERVAL_CONNECTED_MILLIS
            : PROBE_INTERVAL_DISCONNECTED_MILLIS;
        if (lastCompanionProbeSentAtMillis > 0L && (now - lastCompanionProbeSentAtMillis) < minInterval) {
            return;
        }

        long requestId = bridgeClient.nextRequestId();
        BackendsRequestPacket request = new BackendsRequestPacket(requestId, player.getUniqueId());
        bridgeClient.send(player, request, packet -> {
            // Probe only.
        }, () -> {
            // Ignore probe timeout.
        });
        lastCompanionProbeSentAtMillis = now;
    }

    private void refreshBackendCommands() {
        refreshBackendCommands("unspecified");
    }

    private void refreshBackendCommands(String reason) {
        scheduleCommandRefresh(reason + " immediate", 0L);
        scheduleCommandRefresh(reason + " delayed-short", COMMAND_REFRESH_DELAY_SHORT_TICKS);
        scheduleCommandRefresh(reason + " delayed-long", COMMAND_REFRESH_DELAY_LONG_TICKS);
    }

    private void scheduleCommandRefresh(String reason, long delayTicks) {
        Runnable task = () -> refreshBackendCommandsNow(reason);
        if (delayTicks <= 0L) {
            if (Bukkit.isPrimaryThread()) {
                task.run();
            } else {
                Bukkit.getScheduler().runTask(plugin, task);
            }
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, task, delayTicks);
    }

    private void refreshBackendCommandsNow(String reason) {
        int refreshed = 0;
        for (Player online : Bukkit.getOnlinePlayers()) {
            try {
                online.updateCommands();
                refreshed++;
            } catch (Exception exception) {
                // Ignore player-specific refresh failures and continue with the rest.
            }
        }
    }

    private Player relayPlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("hidecommands.admin")) {
                return player;
            }
        }
        return null;
    }

    private void sendSenderMessage(CommandSender sender, String text, NamedTextColor color) {
        if (sender instanceof Player player) {
            player.sendMessage(Component.text("[HideCommands] " + text, color));
            return;
        }
        sender.sendMessage("[HideCommands] " + text);
    }

    private String getParentPath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }

        int index = path.lastIndexOf(' ');
        if (index < 0) {
            return "";
        }
        return path.substring(0, index);
    }

    private ItemStack item(Material material, String name, List<String> loreLines) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.YELLOW));

        List<Component> lore = new ArrayList<>();
        for (String line : loreLines) {
            lore.add(Component.text(line, NamedTextColor.GRAY));
        }
        meta.lore(lore);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        item.setItemMeta(meta);
        return item;
    }

    private Map<String, Integer> parseBackendIconAssignments(List<String> assignments) {
        Map<String, Integer> parsed = new HashMap<>();
        for (String assignment : assignments) {
            if (assignment == null || assignment.isBlank()) {
                continue;
            }
            int separator = assignment.lastIndexOf(':');
            if (separator <= 0 || separator + 1 >= assignment.length()) {
                continue;
            }

            String backend = assignment.substring(0, separator).trim().toLowerCase(Locale.ROOT);
            if (backend.isEmpty()) {
                continue;
            }

            int index;
            try {
                index = Integer.parseInt(assignment.substring(separator + 1).trim());
            } catch (NumberFormatException exception) {
                continue;
            }
            if (index < 0) {
                continue;
            }

            parsed.put(backend, index);
        }
        return parsed;
    }

    private void parseBackendStates(List<String> assignments,
                                    Map<String, Boolean> filteringStates,
                                    Map<String, Boolean> companionStates,
                                    Map<String, String> cycleTargets) {
        if (assignments == null || assignments.isEmpty()) {
            return;
        }

        for (String assignment : assignments) {
            if (assignment == null || assignment.isBlank()) {
                continue;
            }

            String[] parts = assignment.split(":");
            if (parts.length < 3) {
                continue;
            }

            String backend = parts[0].trim().toLowerCase(Locale.ROOT);
            if (backend.isEmpty()) {
                continue;
            }

            boolean filtering = "true".equalsIgnoreCase(parts[1].trim());
            boolean companionDetected = "true".equalsIgnoreCase(parts[2].trim());
            filteringStates.put(backend, filtering);
            companionStates.put(backend, companionDetected);
            if (parts.length >= 4) {
                cycleTargets.put(backend, normalizeGroup(parts[3].trim()));
            }
        }
    }

    private record CommandContext(String backend, String category, String parentPath, int page, String searchQuery) {
    }

    private record PendingInputContext(MenuType menuType,
                                       String backend,
                                       String category,
                                       String parentPath,
                                       int page,
                                       String searchQuery) {
    }

    private record GlobalSearchResult(String backend,
                                      String plugin,
                                      String path,
                                      String group,
                                      boolean hasChildren) {
    }

}







