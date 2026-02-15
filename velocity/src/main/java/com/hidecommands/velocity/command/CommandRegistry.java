package com.hidecommands.velocity.command;

import com.hidecommands.core.protocol.CommandNodeView;
import com.hidecommands.velocity.config.BackendConfig;
import com.hidecommands.velocity.config.ConfigService;
import com.hidecommands.velocity.config.GlobalConfig;
import com.hidecommands.velocity.permissions.LuckPermsBridge;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CommandRegistry {
    private static final int REBOUNCE_RETURN_MAX_ATTEMPTS = 20;
    private static final long REBOUNCE_STAGE_SETTLE_DELAY_MS = 1800L;
    private static final long REBOUNCE_RETURN_DELAY_MS = 2000L;
    private static final long REBOUNCE_RETURN_DELAY_CAP_MS = 90000L;
    private static final Pattern WAIT_SECONDS_PATTERN = Pattern.compile("\\b(\\d{1,3})\\b");

    private final ProxyServer proxyServer;
    private final ConfigService configService;
    private final LuckPermsBridge luckPermsBridge;
    private final Map<String, Long> reconnectFallbackTimestamps;
    private final Set<String> reconnectBounceInProgress;

    public CommandRegistry(ProxyServer proxyServer, ConfigService configService, LuckPermsBridge luckPermsBridge) {
        this.proxyServer = proxyServer;
        this.configService = configService;
        this.luckPermsBridge = luckPermsBridge;
        this.reconnectFallbackTimestamps = new ConcurrentHashMap<>();
        this.reconnectBounceInProgress = ConcurrentHashMap.newKeySet();
    }

    public void handleAvailableCommands(Player player, String backendName, RootCommandNode<?> rootNode) {
        Set<String> discovered = new LinkedHashSet<>();
        collectLiteralPaths(rootNode, new ArrayList<>(), discovered, true);
        boolean changed = configService.registerDiscoveredCommands(backendName, discovered);
        boolean filteringEnabled = configService.isFilteringEnabled(backendName);
        FilterStats stats;
        if (filteringEnabled) {
            stats = filterLiteralPaths(rootNode, new ArrayList<>(), player, backendName, true);
        } else {
            stats = new FilterStats(discovered.size(), 0, List.of(), List.of());
        }

    }

    public boolean canUseCommand(Player player, String backendName, String commandPath) {
        return inspectAccess(player, backendName, commandPath).allowed();
    }

    public AccessDecision inspectAccess(Player player, String backendName, String commandPath) {
        if (!configService.isFilteringEnabled(backendName)) {
            return new AccessDecision("all", true, "filtering-disabled");
        }

        String group = configService.getBackendConfig(backendName).getGroupForPath(commandPath);
        String normalizedGroup = normalizeGroup(group);
        return evaluateGroupAccess(player, normalizedGroup);
    }

    public String resolveBestPath(String backendName, String rawCommand) {
        String normalized = rawCommand == null ? "" : rawCommand.trim();
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isEmpty()) {
            return null;
        }

        String[] parts = normalized.split("\\s+");
        if (parts.length == 0) {
            return null;
        }

        if (proxyServer.getCommandManager().hasCommand(parts[0])) {
            return null;
        }

        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        for (int depth = parts.length; depth >= 1; depth--) {
            String path = String.join(" ", Arrays.copyOf(parts, depth)).toLowerCase(Locale.ROOT);
            if (backendConfig.containsPath(path)) {
                return path;
            }
        }
        return null;
    }

    public List<String> getGroupsForBackend(String backendName) {
        List<String> groups = new ArrayList<>();
        for (String group : configService.getGlobalConfig().getCycleOrder()) {
            String normalized = normalizeGroup(group);
            if (!groups.contains(normalized)) {
                groups.add(normalized);
            }
        }
        if (!groups.contains("none")) {
            groups.add("none");
        }
        if (!groups.contains("all")) {
            groups.add("all");
        }
        if (!groups.contains("admin+")) {
            groups.add("admin+");
        }
        return groups;
    }

    public String nextGroup(String backendName, String currentGroup) {
        List<String> order = getGroupsForBackend(backendName);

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

    public List<CommandNodeView> getChildrenForGui(String backendName, String parentPath) {
        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        List<String> backendPaths = new ArrayList<>(backendConfig.getCommandPaths());
        List<CommandNodeView> nodes = new ArrayList<>();
        for (String path : configService.getDirectChildren(backendName, parentPath)) {
            String group = backendConfig.getGroupForPath(path);
            boolean hasChildren = configService.hasChildren(backendName, path);
            String category = configService.resolveCategory(backendName, path, backendPaths);
            nodes.add(new CommandNodeView(path, normalizeGroup(group), hasChildren, category));
        }
        return nodes;
    }

    public boolean isValidGroup(String group) {
        String normalized = normalizeGroup(group);
        return "none".equals(normalized) || "all".equals(normalized) || "admin+".equals(normalized);
    }

    public String normalizeGroup(String group) {
        if (group == null || group.isBlank()) {
            return "admin+";
        }
        String normalized = group.trim().toLowerCase(Locale.ROOT);
        if ("admin".equals(normalized)) {
            return "admin+";
        }
        if ("none".equals(normalized) || "all".equals(normalized) || "admin+".equals(normalized)) {
            return normalized;
        }
        return "admin+";
    }

    public boolean isAdmin(Player player) {
        return isAdminByPermission(player, configService.getGlobalConfig());
    }

    public int refreshCommandTreeForBackend(String backendName) {
        int attempted = 0;
        int refreshed = 0;

        for (Player player : proxyServer.getAllPlayers()) {
            String currentBackend = player.getCurrentServer()
                .map(connection -> connection.getServerInfo().getName())
                .orElse("");
            if (!currentBackend.equalsIgnoreCase(backendName)) {
                continue;
            }

            attempted++;
            boolean refreshedPlayer = forceRefreshCommands(player);
            if (!refreshedPlayer) {
                refreshedPlayer = forceRefreshCommands(player);
            }
            if (refreshedPlayer) {
                refreshed++;
            } else {
                scheduleRefreshRetry(player.getUniqueId(), backendName, 3, 350L);
            }
        }

        return refreshed;
    }

    private void scheduleRefreshRetry(java.util.UUID playerId, String backendName, int attemptsRemaining, long delayMs) {
        if (attemptsRemaining <= 0 || playerId == null || backendName == null || backendName.isBlank()) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            Player player = proxyServer.getPlayer(playerId).orElse(null);
            if (player == null || !isPlayerOnBackend(player, backendName)) {
                return;
            }

            boolean refreshed = forceRefreshCommands(player);
            if (refreshed) {
                return;
            }

            if (attemptsRemaining > 1) {
                scheduleRefreshRetry(playerId, backendName, attemptsRemaining - 1, Math.min(2000L, delayMs * 2L));
                return;
            }

            // Reconnect rebounce fallback intentionally disabled.
            // Command-tree hot refresh is stable and this path is kept in code only for potential future rollback.
        }, CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS));
    }

    private void triggerReconnectBounceFallback(Player player, String backendName) {
        if (player == null || backendName == null || backendName.isBlank()) {
            return;
        }

        String throttleKey = player.getUniqueId() + ":" + backendName.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        Long lastAttempt = reconnectFallbackTimestamps.get(throttleKey);
        if (lastAttempt != null && (now - lastAttempt) < 4000L) {
            return;
        }
        reconnectFallbackTimestamps.put(throttleKey, now);

        if (!isPlayerOnBackend(player, backendName)) {
            return;
        }

        triggerReconnectBounce(player, backendName);
    }

    private void triggerReconnectBounce(Player player, String targetBackend) {
        if (player == null || targetBackend == null || targetBackend.isBlank()) {
            return;
        }

        String key = player.getUniqueId() + ":" + targetBackend.toLowerCase(Locale.ROOT);
        if (!reconnectBounceInProgress.add(key)) {
            return;
        }

        Optional<RegisteredServer> stageServer = selectReconnectStageServer(targetBackend);
        Optional<RegisteredServer> targetServer = findServerIgnoreCase(targetBackend);
        if (stageServer.isEmpty() || targetServer.isEmpty()) {
            reconnectBounceInProgress.remove(key);
            return;
        }

        String stageName = stageServer.get().getServerInfo().getName();

        player.createConnectionRequest(stageServer.get())
            .connect()
            .orTimeout(3, TimeUnit.SECONDS)
            .whenComplete((stageResult, stageThrowable) -> {
                if (stageThrowable != null) {
                    reconnectBounceInProgress.remove(key);
                    return;
                }

                ConnectionRequestBuilder.Status stageStatus = stageResult == null ? null : stageResult.getStatus();
                if (!isConnectionStatusSuccess(stageStatus)) {
                    reconnectBounceInProgress.remove(key);
                    return;
                }

                CompletableFuture.runAsync(
                    () -> attemptRebounceReturn(player, targetServer.get(), targetBackend, stageName, stageStatus, key, 1),
                    CompletableFuture.delayedExecutor(REBOUNCE_STAGE_SETTLE_DELAY_MS, TimeUnit.MILLISECONDS)
                );
            });
    }

    private void attemptRebounceReturn(Player player,
                                       RegisteredServer targetServer,
                                       String targetBackend,
                                       String stageName,
                                       ConnectionRequestBuilder.Status stageStatus,
                                       String lockKey,
                                       int attempt) {
        if (isPlayerOnBackend(player, targetBackend)) {
            reconnectBounceInProgress.remove(lockKey);
            return;
        }

        player.createConnectionRequest(targetServer)
            .connect()
            .orTimeout(3, TimeUnit.SECONDS)
            .whenComplete((targetResult, targetThrowable) -> {
                ConnectionRequestBuilder.Status targetStatus = targetResult == null ? null : targetResult.getStatus();
                String targetReason = extractReasonText(targetResult);

                long retryDelayMs = computeRebounceRetryDelayMs(targetStatus, targetReason, attempt);
                CompletableFuture.runAsync(
                    () -> {
                        if (isPlayerOnBackend(player, targetBackend)) {
                            reconnectBounceInProgress.remove(lockKey);
                            return;
                        }

                        if (attempt >= REBOUNCE_RETURN_MAX_ATTEMPTS) {
                            reconnectBounceInProgress.remove(lockKey);
                            return;
                        }

                        attemptRebounceReturn(player, targetServer, targetBackend, stageName, stageStatus, lockKey, attempt + 1);
                    },
                    CompletableFuture.delayedExecutor(retryDelayMs, TimeUnit.MILLISECONDS)
                );
            });
    }

    private long computeRebounceRetryDelayMs(ConnectionRequestBuilder.Status status, String reasonText, int attempt) {
        long delay = REBOUNCE_RETURN_DELAY_MS;
        if (status != ConnectionRequestBuilder.Status.SERVER_DISCONNECTED || reasonText == null || reasonText.isBlank()) {
            return delay;
        }

        long parsedWaitSeconds = parseWaitSeconds(reasonText);
        if (parsedWaitSeconds > 0L) {
            long parsedDelay = (parsedWaitSeconds + 1L) * 1000L;
            return Math.max(delay, Math.min(REBOUNCE_RETURN_DELAY_CAP_MS, parsedDelay));
        }

        // Progressive backoff for unknown disconnect causes.
        long scaled = REBOUNCE_RETURN_DELAY_MS * Math.min(10L, Math.max(1L, attempt));
        return Math.max(delay, Math.min(REBOUNCE_RETURN_DELAY_CAP_MS, scaled));
    }

    private long parseWaitSeconds(String reasonText) {
        String normalized = reasonText.toLowerCase(Locale.ROOT);
        if (!normalized.contains("wait") && !normalized.contains("second") && !normalized.contains("segundo")) {
            return -1L;
        }

        Matcher matcher = WAIT_SECONDS_PATTERN.matcher(normalized);
        while (matcher.find()) {
            try {
                long seconds = Long.parseLong(matcher.group(1));
                if (seconds > 0L && seconds <= 600L) {
                    return seconds;
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed numeric fragments and continue.
            }
        }
        return -1L;
    }

    private String extractReasonText(ConnectionRequestBuilder.Result result) {
        if (result == null) {
            return "";
        }
        return result.getReasonComponent()
            .map(component -> {
                String rendered = String.valueOf(component);
                return rendered == null ? "" : rendered.trim();
            })
            .orElse("");
    }

    private String summarizeReason(String reason) {
        if (reason == null || reason.isBlank()) {
            return "none";
        }
        String normalized = reason.replace('\n', ' ').replace('\r', ' ').trim();
        if (normalized.length() <= 160) {
            return normalized;
        }
        return normalized.substring(0, 157) + "...";
    }

    private Optional<RegisteredServer> selectReconnectStageServer(String targetBackend) {
        String configuredStage = configService.getGlobalConfig().getReconnectBounceStageServer();
        if (configuredStage != null && !configuredStage.isBlank()) {
            Optional<RegisteredServer> configured = findServerIgnoreCase(configuredStage);
            if (configured.isPresent()) {
                String configuredName = configured.get().getServerInfo().getName();
                if (!configuredName.equalsIgnoreCase(targetBackend) && !configuredName.equalsIgnoreCase("auth")) {
                    return configured;
                }
            }
        }

        Optional<RegisteredServer> lobby = findServerIgnoreCase("lobby");
        if (lobby.isPresent()) {
            String lobbyName = lobby.get().getServerInfo().getName();
            if (!lobbyName.equalsIgnoreCase(targetBackend) && !lobbyName.equalsIgnoreCase("auth")) {
                return lobby;
            }
        }

        for (String backendName : configService.getBackendNames()) {
            if (backendName.equalsIgnoreCase(targetBackend) || backendName.equalsIgnoreCase("auth")) {
                continue;
            }
            if (!configService.isCompanionDetected(backendName)) {
                continue;
            }
            Optional<RegisteredServer> candidate = proxyServer.getServer(backendName);
            if (candidate.isPresent()) {
                return candidate;
            }
        }

        for (var server : proxyServer.getAllServers()) {
            String name = server.getServerInfo().getName();
            if (name.equalsIgnoreCase(targetBackend) || name.equalsIgnoreCase("auth")) {
                continue;
            }
            return Optional.of(server);
        }

        return Optional.empty();
    }

    private Optional<RegisteredServer> findServerIgnoreCase(String backendName) {
        if (backendName == null || backendName.isBlank()) {
            return Optional.empty();
        }

        Optional<RegisteredServer> direct = proxyServer.getServer(backendName);
        if (direct.isPresent()) {
            return direct;
        }

        for (RegisteredServer server : proxyServer.getAllServers()) {
            if (server.getServerInfo().getName().equalsIgnoreCase(backendName)) {
                return Optional.of(server);
            }
        }

        return Optional.empty();
    }

    private boolean isConnectionStatusSuccess(ConnectionRequestBuilder.Status status) {
        return status == ConnectionRequestBuilder.Status.SUCCESS
            || status == ConnectionRequestBuilder.Status.ALREADY_CONNECTED;
    }

    private boolean isPlayerOnBackend(Player player, String backendName) {
        if (player == null || backendName == null || backendName.isBlank()) {
            return false;
        }
        return player.getCurrentServer()
            .map(connection -> connection.getServerInfo().getName().equalsIgnoreCase(backendName))
            .orElse(false);
    }

    private String currentBackendName(Player player) {
        if (player == null) {
            return "none";
        }
        return player.getCurrentServer()
            .map(connection -> connection.getServerInfo().getName())
            .orElse("none");
    }

    private void collectLiteralPaths(CommandNode<?> node,
                                     List<String> parentPath,
                                     Set<String> discovered,
                                     boolean rootLevel) {
        Collection<? extends CommandNode<?>> children = node.getChildren();
        for (CommandNode<?> child : children) {
            if (!(child instanceof LiteralCommandNode<?> literalChild)) {
                continue;
            }

            String literal = literalChild.getLiteral().toLowerCase(Locale.ROOT);
            if (rootLevel && shouldSkipRootLiteral(literal)) {
                continue;
            }

            parentPath.add(literal);
            discovered.add(String.join(" ", parentPath));
            collectLiteralPaths(literalChild, parentPath, discovered, false);
            parentPath.remove(parentPath.size() - 1);
        }
    }

    private FilterStats filterLiteralPaths(CommandNode<?> node,
                                           List<String> parentPath,
                                           Player player,
                                           String backendName,
                                           boolean rootLevel) {
        List<LiteralCommandNode<?>> literalChildren = new ArrayList<>();
        for (CommandNode<?> child : node.getChildren()) {
            if (child instanceof LiteralCommandNode<?> literalNode) {
                literalChildren.add(literalNode);
            }
        }

        int allowed = 0;
        int removed = 0;
        List<String> removedPaths = new ArrayList<>();
        List<String> removeFailures = new ArrayList<>();

        for (LiteralCommandNode<?> literalChild : literalChildren) {
            String literal = literalChild.getLiteral().toLowerCase(Locale.ROOT);
            if (rootLevel && shouldSkipRootLiteral(literal)) {
                continue;
            }

            parentPath.add(literal);
            String path = String.join(" ", parentPath);
            if (!canUseCommand(player, backendName, path)) {
                if (!removeCommandNode(node, literalChild.getLiteral())) {
                    removeFailures.add(path);
                    parentPath.remove(parentPath.size() - 1);
                    continue;
                }
                removed++;
                removedPaths.add(path);
                parentPath.remove(parentPath.size() - 1);
                continue;
            }

            FilterStats childStats = filterLiteralPaths(literalChild, parentPath, player, backendName, false);
            allowed += 1 + childStats.allowed();
            removed += childStats.removed();
            removedPaths.addAll(childStats.removedPaths());
            removeFailures.addAll(childStats.removeFailures());
            parentPath.remove(parentPath.size() - 1);
        }

        return new FilterStats(allowed, removed, removedPaths, removeFailures);
    }

    @SuppressWarnings("unchecked")
    private boolean removeCommandNode(CommandNode<?> node, String literal) {
        String key = literal == null ? "" : literal;
        String lowered = key.toLowerCase(Locale.ROOT);

        try {
            Method removeCommandMethod = CommandNode.class.getMethod("removeCommand", String.class);
            removeCommandMethod.invoke(node, key);
            return node.getChild(key) == null && node.getChild(lowered) == null;
        } catch (Exception exception) {
        }

        try {
            removeFromMapField(node, "children", key, lowered);
            removeFromMapField(node, "literals", key, lowered);
            removeFromMapField(node, "arguments", key, lowered);
            return node.getChild(key) == null && node.getChild(lowered) == null;
        } catch (Exception exception) {
        }
        return false;
    }

    private AccessDecision evaluateGroupAccess(Player player, String group) {
        String normalized = normalizeGroup(group);

        if ("all".equals(normalized)) {
            return new AccessDecision(normalized, true, "group=all");
        }
        if ("none".equals(normalized)) {
            return new AccessDecision(normalized, false, "group=none");
        }
        if (!"admin+".equals(normalized)) {
            return new AccessDecision(normalized, false, "unknown-group");
        }

        GlobalConfig config = configService.getGlobalConfig();
        String matchedPermission = matchingAdminPermission(player, config);
        if (matchedPermission != null) {
            return new AccessDecision(normalized, true, "admin-permission=" + matchedPermission);
        }

        String lpGroup = config.getGroupSource();
        if (lpGroup == null || lpGroup.isBlank()) {
            return new AccessDecision(normalized, false, "group-source-empty");
        }
        if (!luckPermsBridge.isAvailable()) {
            return new AccessDecision(normalized, false, "luckperms-unavailable(" + luckPermsBridge.getAvailabilityReason() + ")");
        }

        LuckPermsBridge.GroupCheckResult lpCheck = luckPermsBridge.checkPlayerInGroup(player, lpGroup);
        if (lpCheck.matches()) {
            return new AccessDecision(normalized, true, "luckperms-group-match(" + lpGroup.toLowerCase(Locale.ROOT) + ")");
        }
        return new AccessDecision(
            normalized,
            false,
            "luckperms-no-match(" + lpGroup.toLowerCase(Locale.ROOT) + ") player-groups=" + summarizeSample(lpCheck.groups(), 8)
        );
    }

    private boolean isAdminByPermission(Player player, GlobalConfig globalConfig) {
        return matchingAdminPermission(player, globalConfig) != null;
    }

    private String matchingAdminPermission(Player player, GlobalConfig globalConfig) {
        for (String permission : globalConfig.getMinecraftAdminPermissions()) {
            if (player.hasPermission(permission)) {
                return permission;
            }
        }
        return null;
    }

    private String summarizeSample(Collection<String> values, int maxEntries) {
        if (values == null || values.isEmpty()) {
            return "[]";
        }
        List<String> sorted = new ArrayList<>(values);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        if (sorted.size() <= maxEntries) {
            return sorted.toString();
        }
        List<String> sample = sorted.subList(0, maxEntries);
        return sample + " ... (" + sorted.size() + " total)";
    }

    private boolean shouldSkipRootLiteral(String literal) {
        if (literal == null || literal.isBlank()) {
            return true;
        }
        if (!literal.startsWith("velocity:")) {
            return false;
        }
        // Keep processing callback so it can also be hidden like regular commands.
        return !"velocity:callback".equals(literal);
    }

    private boolean forceRefreshCommands(Player player) {
        List<Object> candidateArgs = buildRefreshCandidates(player);

        if (tryCommandManagerRefresh(player, candidateArgs)) {
            return true;
        }

        if (tryCommandRefreshFlexible(player, candidateArgs)) {
            return true;
        }

        Object connection = player.getCurrentServer().orElse(null);
        if (connection != null && tryCommandRefreshFlexible(connection, candidateArgs)) {
            return true;
        }

        Object lowLevelConnection = invokeAccessor(player, "getConnection");
        if (lowLevelConnection != null && tryCommandRefreshFlexible(lowLevelConnection, candidateArgs)) {
            return true;
        }

        if (tryCommandRefreshFlexible(proxyServer, candidateArgs)) {
            return true;
        }

        return false;
    }

    private List<Object> buildRefreshCandidates(Player player) {
        List<Object> candidates = new ArrayList<>();
        if (player == null) {
            return candidates;
        }

        addCandidate(candidates, player);

        Object currentConnection = player.getCurrentServer().orElse(null);
        addCandidate(candidates, currentConnection);

        if (currentConnection != null) {
            addCandidate(candidates, invokeAccessor(currentConnection, "getServer"));
            addCandidate(candidates, invokeAccessor(currentConnection, "getServerInfo"));
            addCandidate(candidates, invokeAccessor(currentConnection, "getConnection"));
            addCandidate(candidates, readField(currentConnection, "server"));
            addCandidate(candidates, readField(currentConnection, "connection"));
        }

        addCandidate(candidates, invokeAccessor(player, "getConnection"));
        addCandidate(candidates, readField(player, "connection"));
        addCandidate(candidates, invokeAccessor(player, "getCurrentServer"));

        return candidates;
    }

    private void addCandidate(List<Object> candidates, Object candidate) {
        if (candidate == null) {
            return;
        }
        for (Object existing : candidates) {
            if (existing == candidate) {
                return;
            }
        }
        candidates.add(candidate);
    }

    private boolean tryCommandManagerRefresh(Player player, List<Object> candidateArgs) {
        Object manager = proxyServer.getCommandManager();
        if (manager == null) {
            return false;
        }

        List<String> preferred = List.of(
            "sendCommands",
            "sendCommandTree",
            "refreshCommands",
            "refreshCommandTree",
            "updateCommands",
            "resendCommands"
        );
        for (String methodName : preferred) {
            for (Object candidate : candidateArgs) {
                boolean success = invokeSingleArg(manager, methodName, candidate);
                if (success) {
                    return true;
                }
            }
        }

        for (Method method : collectMethods(manager.getClass())) {
            String lowered = method.getName().toLowerCase(Locale.ROOT);
            if (!isPotentialRefreshMethodName(lowered)) {
                continue;
            }

            boolean success = false;
            int parameterCount = method.getParameterCount();
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterCount == 0) {
                success = invokeNoArg(manager, method.getName());
            } else if (parameterCount == 1) {
                Object firstArg = findCompatibleArg(parameterTypes[0], candidateArgs);
                if (firstArg != null) {
                    success = invokeWithArgs(manager, method.getName(), firstArg);
                }
            } else if (parameterCount == 2) {
                Object firstArg = findCompatibleArg(parameterTypes[0], candidateArgs);
                if (firstArg != null && isBooleanType(parameterTypes[1])) {
                    success = invokeWithArgs(manager, method.getName(), firstArg, true);
                    if (!success) {
                        success = invokeWithArgs(manager, method.getName(), firstArg, false);
                    }
                }
            }

            if (success) {
                return true;
            }
        }

        dumpRefreshCandidates(manager);
        return false;
    }

    private boolean tryCommandRefreshFlexible(Object target, List<Object> candidateArgs) {
        if (target == null) {
            return false;
        }

        if (tryCommandRefreshNoArg(target)) {
            return true;
        }

        List<String> preferred = List.of(
            "sendCommands",
            "sendCommandTree",
            "refreshCommandTree",
            "refreshCommands",
            "updateCommands",
            "resendCommands"
        );

        for (String methodName : preferred) {
            for (Object candidate : candidateArgs) {
                if (invokeWithArgs(target, methodName, candidate)) {
                    return true;
                }
                if (invokeWithArgs(target, methodName, candidate, true)) {
                    return true;
                }
                if (invokeWithArgs(target, methodName, candidate, false)) {
                    return true;
                }
            }
        }

        for (Method method : collectMethods(target.getClass())) {
            String lowered = method.getName().toLowerCase(Locale.ROOT);
            if (!isPotentialRefreshMethodName(lowered)) {
                continue;
            }
            if (method.getParameterCount() == 0) {
                continue;
            }

            Object[] argsTrue = buildMethodArguments(method.getParameterTypes(), candidateArgs, true);
            if (argsTrue != null && invokeMethod(target, method, method.getName(), argsTrue)) {
                return true;
            }

            Object[] argsFalse = buildMethodArguments(method.getParameterTypes(), candidateArgs, false);
            if (argsFalse != null && invokeMethod(target, method, method.getName(), argsFalse)) {
                return true;
            }
        }

        return false;
    }

    private Object[] buildMethodArguments(Class<?>[] parameterTypes, List<Object> candidates, boolean booleanValue) {
        if (parameterTypes == null) {
            return null;
        }

        Object[] args = new Object[parameterTypes.length];
        for (int i = 0; i < parameterTypes.length; i++) {
            Class<?> type = parameterTypes[i];
            if (isBooleanType(type)) {
                args[i] = booleanValue;
                continue;
            }
            Object candidate = findCompatibleArg(type, candidates);
            if (candidate == null) {
                return null;
            }
            args[i] = candidate;
        }
        return args;
    }

    private boolean tryCommandRefreshNoArg(Object target) {
        List<String> preferred = List.of(
            "sendCommands",
            "sendCommandTree",
            "refreshCommandTree",
            "refreshCommands",
            "updateCommands",
            "resendCommands"
        );
        for (String methodName : preferred) {
            boolean success = invokeNoArg(target, methodName);
            if (success) {
                return true;
            }
        }

        for (Method method : collectNoArgMethods(target.getClass())) {
            String name = method.getName().toLowerCase(Locale.ROOT);
            if (name.startsWith("get") || name.startsWith("is") || name.startsWith("has")) {
                continue;
            }
            if (!(name.contains("command") && (name.contains("send") || name.contains("refresh") || name.contains("update")))) {
                continue;
            }
            boolean success = invokeNoArg(target, method.getName());
            if (success) {
                return true;
            }
        }

        dumpRefreshCandidates(target);
        return false;
    }

    private boolean invokeNoArg(Object target, String methodName) {
        Method method = findNoArgMethod(target.getClass(), methodName);
        if (method == null) {
            return false;
        }
        try {
            method.setAccessible(true);
            method.invoke(target);
            return true;
        } catch (IllegalAccessException | RuntimeException exception) {
            logRefreshFailure(target, methodName, exception);
            return false;
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            if (isEventLoopRelated(cause) && invokeNoArgOnEventLoop(target, method)) {
                return true;
            }
            logRefreshFailure(target, methodName, cause);
            return false;
        }
    }

    private boolean invokeNoArgOnEventLoop(Object target, Method method) {
        Object eventLoop = findEventLoop(target);
        if (!(eventLoop instanceof java.util.concurrent.Executor executor)) {
            return false;
        }

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean(false);
        executor.execute(() -> {
            try {
                method.setAccessible(true);
                method.invoke(target);
                success.set(true);
            } catch (Exception exception) {
                logRefreshFailure(target, method.getName(), exception);
            } finally {
                latch.countDown();
            }
        });

        try {
            latch.await(400, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        return success.get();
    }

    private Object findEventLoop(Object target) {
        Object connection = invokeAccessor(target, "getConnection");
        if (connection == null) {
            connection = readField(target, "connection");
        }
        if (connection == null) {
            return null;
        }

        Object eventLoop = invokeAccessor(connection, "eventLoop");
        if (eventLoop != null) {
            return eventLoop;
        }

        Object channel = invokeAccessor(connection, "getChannel");
        if (channel == null) {
            channel = readField(connection, "channel");
        }
        if (channel != null) {
            return invokeAccessor(channel, "eventLoop");
        }

        return null;
    }

    private Object invokeAccessor(Object target, String methodName) {
        if (target == null || methodName == null || methodName.isBlank()) {
            return null;
        }
        try {
            Method method = target.getClass().getMethod(methodName);
            method.setAccessible(true);
            return method.invoke(target);
        } catch (Exception ignored) {
            return null;
        }
    }

    private Object readField(Object target, String fieldName) {
        if (target == null || fieldName == null || fieldName.isBlank()) {
            return null;
        }

        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            try {
                Field field = current.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (IllegalAccessException ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean isEventLoopRelated(Throwable throwable) {
        if (throwable == null) {
            return false;
        }

        String message = throwable.getMessage();
        if (message == null || message.isBlank()) {
            return false;
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        return normalized.contains("event loop")
            || normalized.contains("eventloop")
            || normalized.contains("must be called on");
    }

    private void dumpRefreshCandidates(Object target) {
    }

    private void logRefreshFailure(Object target, String methodName, Throwable throwable) {
    }

    private Method findNoArgMethod(Class<?> type, String methodName) {
        for (Method method : collectNoArgMethods(type)) {
            if (method.getName().equals(methodName)) {
                return method;
            }
        }
        return null;
    }

    private boolean invokeSingleArg(Object target, String methodName, Object argument) {
        Method method = findSingleArgMethod(target.getClass(), methodName, argument);
        if (method == null) {
            return false;
        }
        return invokeMethod(target, method, methodName, argument);
    }

    private boolean invokeWithArgs(Object target, String methodName, Object... arguments) {
        Method method = findMethod(target.getClass(), methodName, arguments);
        if (method == null) {
            return false;
        }
        return invokeMethod(target, method, methodName, arguments);
    }

    private boolean invokeMethod(Object target, Method method, String methodName, Object... arguments) {
        try {
            method.setAccessible(true);
            method.invoke(target, arguments);
            return true;
        } catch (IllegalAccessException | RuntimeException exception) {
            logRefreshFailure(target, methodName, exception);
            return false;
        } catch (InvocationTargetException exception) {
            Throwable cause = exception.getCause() == null ? exception : exception.getCause();
            if (isEventLoopRelated(cause) && invokeMethodOnEventLoop(target, method, arguments)) {
                return true;
            }
            logRefreshFailure(target, methodName, cause);
            return false;
        }
    }

    private boolean invokeMethodOnEventLoop(Object target, Method method, Object... arguments) {
        Object eventLoop = findEventLoop(target);
        if (!(eventLoop instanceof java.util.concurrent.Executor executor)) {
            return false;
        }

        CountDownLatch latch = new CountDownLatch(1);
        AtomicBoolean success = new AtomicBoolean(false);
        executor.execute(() -> {
            try {
                method.setAccessible(true);
                method.invoke(target, arguments);
                success.set(true);
            } catch (Exception exception) {
                logRefreshFailure(target, method.getName(), exception);
            } finally {
                latch.countDown();
            }
        });

        try {
            latch.await(500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        return success.get();
    }

    private Method findSingleArgMethod(Class<?> type, String methodName, Object argument) {
        if (argument == null) {
            return null;
        }
        return findMethod(type, methodName, argument);
    }

    private Method findMethod(Class<?> type, String methodName, Object... arguments) {
        for (Method method : collectMethods(type)) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            if (method.getParameterCount() != arguments.length) {
                continue;
            }
            if (areArgumentsCompatible(method.getParameterTypes(), arguments)) {
                return method;
            }
        }
        return null;
    }

    private boolean areArgumentsCompatible(Class<?>[] parameterTypes, Object[] arguments) {
        if (parameterTypes.length != arguments.length) {
            return false;
        }
        for (int index = 0; index < parameterTypes.length; index++) {
            Class<?> parameterType = parameterTypes[index];
            Object argument = arguments[index];
            if (argument == null) {
                if (parameterType.isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (!wrapPrimitive(parameterType).isAssignableFrom(argument.getClass())) {
                return false;
            }
        }
        return true;
    }

    private List<Method> collectNoArgMethods(Class<?> type) {
        List<Method> methods = collectMethods(type);
        methods.removeIf(method -> method.getParameterCount() != 0);
        return methods;
    }

    private List<Method> collectMethods(Class<?> type) {
        List<Method> methods = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            for (Method method : current.getDeclaredMethods()) {
                methods.add(method);
            }
            current = current.getSuperclass();
        }

        for (Method method : type.getMethods()) {
            if (methods.stream().noneMatch(existing -> signaturesMatch(existing, method))) {
                methods.add(method);
            }
        }
        return methods;
    }

    private boolean signaturesMatch(Method left, Method right) {
        return left.getName().equals(right.getName())
            && left.getDeclaringClass().equals(right.getDeclaringClass())
            && Arrays.equals(left.getParameterTypes(), right.getParameterTypes());
    }

    private boolean isPotentialRefreshMethodName(String loweredMethodName) {
        if (loweredMethodName == null || loweredMethodName.isBlank()) {
            return false;
        }
        boolean actionHint = loweredMethodName.contains("send")
            || loweredMethodName.contains("refresh")
            || loweredMethodName.contains("update")
            || loweredMethodName.contains("resend")
            || loweredMethodName.contains("rebuild")
            || loweredMethodName.contains("sync")
            || loweredMethodName.contains("push");
        boolean targetHint = loweredMethodName.contains("command")
            || loweredMethodName.contains("tree")
            || loweredMethodName.contains("brigadier")
            || loweredMethodName.contains("suggest")
            || loweredMethodName.contains("complete");
        return actionHint && targetHint;
    }

    private Object findCompatibleArg(Class<?> parameterType, List<Object> candidates) {
        Class<?> wrapped = wrapPrimitive(parameterType);
        for (Object candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            if (wrapped.isAssignableFrom(candidate.getClass())) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isBooleanType(Class<?> type) {
        Class<?> wrapped = wrapPrimitive(type);
        return Boolean.class.equals(wrapped);
    }

    private Class<?> wrapPrimitive(Class<?> type) {
        if (type == null || !type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return type;
    }

    private String formatParameterTypes(Method method) {
        if (method == null || method.getParameterCount() == 0) {
            return "";
        }
        List<String> names = new ArrayList<>();
        for (Class<?> parameterType : method.getParameterTypes()) {
            names.add(parameterType.getSimpleName());
        }
        return String.join(",", names);
    }

    private String safeClassNameOfChildren(CommandNode<?> node) {
        try {
            Field childrenField = CommandNode.class.getDeclaredField("children");
            childrenField.setAccessible(true);
            Object children = childrenField.get(node);
            return children == null ? "null" : children.getClass().getName();
        } catch (Exception exception) {
            return "unknown(" + exception.getClass().getSimpleName() + ")";
        }
    }

    @SuppressWarnings("unchecked")
    private void removeFromMapField(CommandNode<?> node, String fieldName, String key, String lowered) throws Exception {
        Field field;
        try {
            field = CommandNode.class.getDeclaredField(fieldName);
        } catch (NoSuchFieldException exception) {
            return;
        }

        field.setAccessible(true);
        Object value = field.get(node);
        if (!(value instanceof java.util.Map<?, ?> mapRaw)) {
            return;
        }

        java.util.Map<String, ?> map = (java.util.Map<String, ?>) mapRaw;
        map.remove(key);
        map.remove(lowered);
    }

    public record AccessDecision(String group, boolean allowed, String reason) {
    }

    private record FilterStats(int allowed, int removed, List<String> removedPaths, List<String> removeFailures) {
    }
}
