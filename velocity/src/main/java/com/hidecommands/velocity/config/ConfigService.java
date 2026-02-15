package com.hidecommands.velocity.config;

import org.slf4j.Logger;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ConfigService {

    private final Logger logger;
    private final Path dataDirectory;
    private final Yaml yaml;

    private GlobalConfig globalConfig;
    private final Map<String, BackendConfig> backendConfigs;
    private final Map<String, Integer> backendIconIndices;

    public ConfigService(Logger logger, Path dataDirectory) {
        this.logger = logger;
        this.dataDirectory = dataDirectory;
        this.yaml = createYaml();
        this.globalConfig = new GlobalConfig();
        this.backendConfigs = new LinkedHashMap<>();
        this.backendIconIndices = new LinkedHashMap<>();
    }

    public synchronized void reload(Collection<String> backendNames) throws IOException {
        backendConfigs.clear();
        Files.createDirectories(dataDirectory);
        Files.createDirectories(getBackendsDirectory());
        loadBackendIcons();
        this.globalConfig = loadGlobal();
        saveGlobal(this.globalConfig);

        Set<String> normalizedBackends = normalizeBackendNames(backendNames);
        syncBackendIcons(normalizedBackends);
        for (String backendName : normalizedBackends) {
            backendConfigs.put(backendName, loadBackend(backendName));
            saveBackend(backendName);
        }
        saveBackendIcons();
    }

    public synchronized GlobalConfig getGlobalConfig() {
        return globalConfig;
    }

    public synchronized Set<String> getBackendNames() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(backendConfigs.keySet()));
    }

    public synchronized BackendConfig getBackendConfig(String backendName) {
        BackendConfig backendConfig = backendConfigs.get(backendName);
        if (backendConfig != null) {
            return backendConfig;
        }

        BackendConfig created = new BackendConfig(backendName);
        backendConfigs.put(backendName, created);
        try {
            saveBackend(backendName);
        } catch (IOException exception) {
            logger.error("Could not create backend config {}", backendName, exception);
        }
        return created;
    }

    public synchronized boolean registerDiscoveredCommands(String backendName, Collection<String> commandPaths) {
        BackendConfig backendConfig = getBackendConfig(backendName);
        String defaultGroup = backendConfig.isCompanionDetected()
            ? "admin+"
            : globalConfig.getNonCompanionDefaultGroup();
        boolean changed = false;
        for (String commandPath : commandPaths) {
            if (backendConfig.putIfMissing(commandPath, defaultGroup)) {
                changed = true;
            }
        }

        if (changed) {
            try {
                saveBackend(backendName);
            } catch (IOException exception) {
                logger.error("Could not save backend {} after discovery", backendName, exception);
            }
        }

        return changed;
    }

    public synchronized int mergeRootPlugins(String backendName, Map<String, String> rootPlugins) throws IOException {
        if (rootPlugins == null || rootPlugins.isEmpty()) {
            return 0;
        }

        BackendConfig backendConfig = getBackendConfig(backendName);
        int changed = 0;
        for (Map.Entry<String, String> entry : rootPlugins.entrySet()) {
            if (backendConfig.putRootPlugin(entry.getKey(), entry.getValue())) {
                changed++;
            }
        }

        if (changed > 0) {
            saveBackend(backendName);
        }
        return changed;
    }

    public synchronized int mergeLocalPlugins(String backendName, Collection<String> plugins) throws IOException {
        BackendConfig backendConfig = getBackendConfig(backendName);
        boolean changed = backendConfig.replaceLocalPlugins(plugins);
        if (changed) {
            saveBackend(backendName);
            return backendConfig.getLocalPlugins().size();
        }
        return 0;
    }

    public synchronized void setCommandGroup(String backendName, String commandPath, String group) throws IOException {
        BackendConfig backendConfig = getBackendConfig(backendName);
        backendConfig.setGroup(commandPath, group);
        saveBackend(backendName);
    }

    public synchronized int setCommandGroups(String backendName, Collection<String> commandPaths, String group) throws IOException {
        BackendConfig backendConfig = getBackendConfig(backendName);
        if (commandPaths == null || commandPaths.isEmpty()) {
            return 0;
        }

        int changed = 0;
        for (String commandPath : commandPaths) {
            String current = backendConfig.getGroupForPath(commandPath);
            backendConfig.setGroup(commandPath, group);
            String after = backendConfig.getGroupForPath(commandPath);
            if (current == null || !current.equalsIgnoreCase(after)) {
                changed++;
            }
        }

        if (changed > 0) {
            saveBackend(backendName);
        }
        return changed;
    }

    public synchronized void setFilteringEnabled(String backendName, boolean enabled) throws IOException {
        BackendConfig backendConfig = getBackendConfig(backendName);
        backendConfig.setFilteringEnabled(enabled);
        saveBackend(backendName);
    }

    public synchronized void setReconnectBounceEnabled(boolean enabled) throws IOException {
        globalConfig.setReconnectBounceEnabled(enabled);
        saveGlobal(globalConfig);
    }

    public synchronized void setReconnectBounceStageServer(String stageServer) throws IOException {
        globalConfig.setReconnectBounceStageServer(stageServer);
        saveGlobal(globalConfig);
    }

    public synchronized boolean isFilteringEnabled(String backendName) {
        return effectiveFilteringEnabled(getBackendConfig(backendName));
    }

    public synchronized boolean isPaperDetected(String backendName) {
        return isCompanionDetected(backendName);
    }

    public synchronized boolean isCompanionDetected(String backendName) {
        return getBackendConfig(backendName).isCompanionDetected();
    }

    public synchronized boolean markPaperDetected(String backendName) {
        return markCompanionDetected(backendName);
    }

    public synchronized boolean markCompanionDetected(String backendName) {
        BackendConfig backendConfig = getBackendConfig(backendName);
        if (backendConfig.isCompanionDetected()) {
            return false;
        }

        backendConfig.setCompanionDetected(true);
        try {
            saveBackend(backendName);
        } catch (IOException exception) {
            logger.warn("Could not persist companion-detected for backend {}", backendName, exception);
        }
        return true;
    }

    public synchronized List<String> getDirectChildren(String backendName, String parentPath) {
        BackendConfig backendConfig = getBackendConfig(backendName);
        String normalizedParent = normalizePath(parentPath);
        String parentPrefix = normalizedParent.isEmpty() ? "" : normalizedParent + " ";
        int expectedDepth = normalizedParent.isEmpty() ? 1 : normalizedParent.split(" ").length + 1;

        List<String> children = new ArrayList<>();
        for (String path : backendConfig.getCommandPaths()) {
            if (!path.startsWith(parentPrefix)) {
                continue;
            }
            String[] parts = path.split(" ");
            if (parts.length == expectedDepth) {
                children.add(path);
            }
        }

        children.sort(String.CASE_INSENSITIVE_ORDER);
        return children;
    }

    public synchronized boolean hasChildren(String backendName, String parentPath) {
        String normalizedParent = normalizePath(parentPath);
        String prefix = normalizedParent + " ";
        for (String path : getBackendConfig(backendName).getCommandPaths()) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public synchronized long countByGroup(String backendName, String group) {
        String normalizedGroup = group == null ? "" : group.toLowerCase(Locale.ROOT);
        return getBackendConfig(backendName).getCommandGroups().values().stream()
            .filter(value -> value.equalsIgnoreCase(normalizedGroup))
            .count();
    }

    public synchronized int countCommands(String backendName) {
        return getBackendConfig(backendName).getCommandPaths().size();
    }

    public synchronized List<String> getBackendIconAssignments(Collection<String> backendNames) {
        List<String> assignments = new ArrayList<>();
        for (String backendName : backendNames) {
            String normalized = backendName == null ? "" : backendName.trim().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) {
                continue;
            }
            Integer index = backendIconIndices.get(normalized);
            if (index == null) {
                index = 0;
            }
            assignments.add(normalized + ":" + index);
        }
        assignments.sort(String.CASE_INSENSITIVE_ORDER);
        return assignments;
    }

    public synchronized List<String> getBackendStateAssignments(Collection<String> backendNames) {
        List<String> assignments = new ArrayList<>();
        for (String backendName : backendNames) {
            String normalized = backendName == null ? "" : backendName.trim().toLowerCase(Locale.ROOT);
            if (normalized.isEmpty()) {
                continue;
            }

            BackendConfig backendConfig = getBackendConfig(backendName);
            assignments.add(normalized
                + ":" + effectiveFilteringEnabled(backendConfig)
                + ":" + backendConfig.isCompanionDetected()
                + ":" + getBackendBulkTargetGroup(backendName));
        }
        assignments.sort(String.CASE_INSENSITIVE_ORDER);
        return assignments;
    }

    public synchronized String getBackendBulkTargetGroup(String backendName) {
        BackendConfig backendConfig = getBackendConfig(backendName);
        List<String> order = new ArrayList<>();
        for (String value : globalConfig.getCycleOrder()) {
            String normalized = normalizeGroup(value);
            if (!order.contains(normalized)) {
                order.add(normalized);
            }
        }
        if (order.isEmpty()) {
            order = List.of("none", "all", "admin+");
        }

        List<String> paths = new ArrayList<>(backendConfig.getCommandPaths());
        String seedGroup;
        if (paths.isEmpty()) {
            seedGroup = backendConfig.isCompanionDetected() ? "admin+" : globalConfig.getNonCompanionDefaultGroup();
        } else {
            paths.sort(String.CASE_INSENSITIVE_ORDER);
            seedGroup = normalizeGroup(backendConfig.getGroupForPath(paths.get(0)));
        }

        int index = order.indexOf(seedGroup);
        if (index < 0 || index + 1 >= order.size()) {
            return order.get(0);
        }
        return order.get(index + 1);
    }

    public synchronized String resolveCategory(String backendName, String path, List<String> backendPaths) {
        String direct = extractCategory(path);
        if (!"general".equals(direct)) {
            return direct;
        }

        String root = rootLabel(path);
        if (root.isBlank()) {
            return "general";
        }

        String hinted = getBackendConfig(backendName).getRootPlugin(root);
        if (hinted != null && !hinted.isBlank()) {
            return hinted;
        }

        String byLocalPlugin = inferFromLocalPlugins(root, getBackendConfig(backendName).getLocalPlugins());
        if (!byLocalPlugin.isBlank()) {
            return byLocalPlugin;
        }

        List<String> inferred = new ArrayList<>();
        for (String candidatePath : backendPaths) {
            String category = extractCategory(candidatePath);
            if ("general".equals(category)) {
                continue;
            }
            if (rootLabel(candidatePath).equals(root) && !inferred.contains(category)) {
                inferred.add(category);
            }
        }
        if (inferred.isEmpty()) {
            return "general";
        }
        inferred.sort(String.CASE_INSENSITIVE_ORDER);
        return inferred.get(0);
    }

    private GlobalConfig loadGlobal() throws IOException {
        Path globalPath = dataDirectory.resolve("global.yml");
        if (!Files.exists(globalPath)) {
            GlobalConfig defaults = new GlobalConfig();
            saveGlobal(defaults);
            return defaults;
        }

        Object loaded = loadYaml(globalPath);
        if (!(loaded instanceof Map<?, ?> map)) {
            GlobalConfig defaults = new GlobalConfig();
            saveGlobal(defaults);
            return defaults;
        }

        GlobalConfig config = new GlobalConfig();
        config.setGroupSource(asString(map.get("group-source"), "admin"));

        List<String> adminPermissions = asStringList(map.get("admin-permissions"));
        if (adminPermissions.isEmpty()) {
            adminPermissions = asStringList(map.get("minecraft-admin-permissions"));
        }
        if (!adminPermissions.isEmpty()) {
            config.setMinecraftAdminPermissions(adminPermissions);
        }

        List<String> cycleOrder = asStringList(map.get("cycle-order"));
        if (!cycleOrder.isEmpty()) {
            config.setCycleOrder(cycleOrder);
        }

        String nonCompanionDefaultGroup = asString(map.get("non-companion-default-group"), "");
        if (nonCompanionDefaultGroup.isEmpty()) {
            nonCompanionDefaultGroup = asString(map.get("non-paper-default-group"), "");
        }
        if (nonCompanionDefaultGroup.isEmpty()) {
            nonCompanionDefaultGroup = asString(map.get("missing-paper-default-group"), "all");
        }
        config.setNonCompanionDefaultGroup(nonCompanionDefaultGroup);
        config.setReconnectBounceEnabled(asBoolean(map.get("reconnect-bounce-enabled"), false));
        String reconnectBounceStageServer = asString(map.get("reconnect-bounce-stage-server"), "");
        if (reconnectBounceStageServer.isEmpty()) {
            reconnectBounceStageServer = asString(map.get("reconnect-stage-server"), "lobby");
        }
        config.setReconnectBounceStageServer(reconnectBounceStageServer);

        return config;
    }

    private BackendConfig loadBackend(String backendName) throws IOException {
        Path backendPath = getBackendPath(backendName);
        BackendConfig backendConfig = new BackendConfig(backendName);
        if (!Files.exists(backendPath)) {
            return backendConfig;
        }

        Object loaded = loadYaml(backendPath);
        if (!(loaded instanceof Map<?, ?> root)) {
            return backendConfig;
        }

        Object companionDetected = root.get("companion-detected");
        if (companionDetected == null) {
            companionDetected = root.get("paper-detected");
        }
        if (companionDetected != null) {
            backendConfig.setCompanionDetected(asBoolean(companionDetected, false));
        }

        if (root.containsKey("filtering-enabled")) {
            backendConfig.setFilteringEnabled(asBoolean(root.get("filtering-enabled"), false));
        }

        if (root.get("root-plugins") instanceof Map<?, ?> rootPlugins) {
            rootPlugins.entrySet().stream()
                .sorted(Map.Entry.comparingByKey((left, right) -> String.valueOf(left).compareToIgnoreCase(String.valueOf(right))))
                .forEach(entry -> backendConfig.putRootPlugin(
                    Objects.toString(entry.getKey(), "").trim(),
                    asString(entry.getValue(), "")
                ));
        }

        Object localPlugins = root.get("local-plugins");
        if (localPlugins instanceof List<?> list) {
            List<String> plugins = new ArrayList<>();
            for (Object plugin : list) {
                String normalized = asString(plugin, "");
                if (!normalized.isBlank()) {
                    plugins.add(normalized);
                }
            }
            backendConfig.replaceLocalPlugins(plugins);
        }

        if (!(root.get("commands") instanceof Map<?, ?> commandMap)) {
            return backendConfig;
        }

        commandMap.entrySet().stream()
            .sorted(Map.Entry.comparingByKey((left, right) -> String.valueOf(left).compareToIgnoreCase(String.valueOf(right))))
            .forEach(entry -> {
                String commandPath = Objects.toString(entry.getKey(), "").trim();
                if (!commandPath.isEmpty()) {
                    backendConfig.setGroup(commandPath, asString(entry.getValue(), "admin+"));
                }
            });

        return backendConfig;
    }

    private void saveGlobal(GlobalConfig config) throws IOException {
        Path globalPath = dataDirectory.resolve("global.yml");

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("group-source", config.getGroupSource());
        root.put("admin-permissions", new ArrayList<>(config.getMinecraftAdminPermissions()));
        root.put("cycle-order", new ArrayList<>(config.getCycleOrder()));
        root.put("non-companion-default-group", config.getNonCompanionDefaultGroup());
        root.put("reconnect-bounce-enabled", config.isReconnectBounceEnabled());
        root.put("reconnect-bounce-stage-server", config.getReconnectBounceStageServer());

        Files.createDirectories(globalPath.getParent());
        try (Writer writer = Files.newBufferedWriter(globalPath)) {
            writer.write("# HideCommands global configuration\n");
            writer.write("# group-source: LuckPerms group used for admin+ checks.\n");
            writer.write("# admin-permissions: Permission nodes that also grant admin+.\n");
            writer.write("# cycle-order: Group order used by cycle actions in GUI/chat.\n");
            writer.write("# non-companion-default-group: Default group assigned to newly discovered commands\n");
            writer.write("#   on backends where the companion plugin was not detected.\n");
            writer.write("#   Allowed values: none, all, admin+\n");
            writer.write("#   Filtering fallback: when backend filtering is not explicitly configured,\n");
            writer.write("#   non-companion backends default to filtering ON for none/admin+, OFF for all.\n\n");
            writer.write("# reconnect-bounce-enabled: If direct command refresh fails, force a short\n");
            writer.write("#   backend bounce to refresh the client command tree immediately.\n");
            writer.write("# reconnect-bounce-stage-server: Intermediate backend used for bounce before\n");
            writer.write("#   returning player to target backend.\n");
            writer.write("#   Recommended: a lightweight hub/lobby backend.\n");
            writer.write("#   Empty value = auto-select fallback.\n\n");
            yaml.dump(root, writer);
        }
    }

    private boolean effectiveFilteringEnabled(BackendConfig backendConfig) {
        if (backendConfig.isFilteringConfigured()) {
            return backendConfig.isFilteringEnabled();
        }
        // Default behavior when backend does not define filtering explicitly:
        // Companion backends start filtered, non-companion backends follow global fallback policy.
        if (backendConfig.isCompanionDetected()) {
            return true;
        }
        return shouldFilterWhenCompanionMissing(globalConfig.getNonCompanionDefaultGroup());
    }

    private boolean shouldFilterWhenCompanionMissing(String group) {
        String normalized = group == null ? "" : group.trim().toLowerCase(Locale.ROOT);
        return !"all".equals(normalized);
    }

    private void saveBackend(String backendName) throws IOException {
        BackendConfig backendConfig = getBackendConfig(backendName);
        Path backendPath = getBackendPath(backendName);

        Map<String, String> ordered = new LinkedHashMap<>();
        backendConfig.getCommandGroups().entrySet().stream()
            .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
            .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("companion-detected", backendConfig.isCompanionDetected());
        root.put("filtering-enabled", effectiveFilteringEnabled(backendConfig));
        root.put("root-plugins", orderedMap(backendConfig.getRootPlugins()));
        root.put("local-plugins", orderedList(backendConfig.getLocalPlugins()));
        root.put("commands", ordered);

        saveYaml(backendPath, root);
    }

    private Map<String, String> orderedMap(Map<String, String> values) {
        Map<String, String> ordered = new LinkedHashMap<>();
        if (values == null || values.isEmpty()) {
            return ordered;
        }
        values.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
            .forEach(entry -> ordered.put(entry.getKey(), entry.getValue()));
        return ordered;
    }

    private List<String> orderedList(Collection<String> values) {
        List<String> ordered = new ArrayList<>();
        if (values == null || values.isEmpty()) {
            return ordered;
        }
        for (String value : values) {
            if (value == null || value.isBlank()) {
                continue;
            }
            ordered.add(value);
        }
        ordered.sort(String.CASE_INSENSITIVE_ORDER);
        return ordered;
    }

    private Object loadYaml(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            return yaml.load(input);
        }
    }

    private void saveYaml(Path path, Map<String, Object> root) throws IOException {
        Files.createDirectories(path.getParent());
        try (Writer writer = Files.newBufferedWriter(path)) {
            yaml.dump(root, writer);
        }
    }

    private Path getBackendPath(String backendName) {
        Path backendsDirectory = getBackendsDirectory();
        Path backendPath = backendsDirectory.resolve(backendName + ".yml");
        Path legacyPath = getLegacyBackendPath(backendName);

        if (!Files.exists(backendPath) && Files.exists(legacyPath)) {
            try {
                Files.createDirectories(backendsDirectory);
                Files.move(legacyPath, backendPath, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException exception) {
                logger.warn("Could not migrate backend config {} to backends/ folder", backendName, exception);
            }
        }
        return backendPath;
    }

    private Path getLegacyBackendPath(String backendName) {
        return dataDirectory.resolve(backendName + ".yml");
    }

    private Path getBackendsDirectory() {
        return dataDirectory.resolve("backends");
    }

    private Path getBackendIconsPath() {
        return dataDirectory.resolve("backend-icons.yml");
    }

    private Yaml createYaml() {
        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setIndent(2);

        LoaderOptions loaderOptions = new LoaderOptions();
        loaderOptions.setAllowDuplicateKeys(false);

        return new Yaml(new SafeConstructor(loaderOptions), new Representer(dumperOptions), dumperOptions);
    }

    private Set<String> normalizeBackendNames(Collection<String> backendNames) {
        List<String> names = new ArrayList<>();
        for (String backendName : backendNames) {
            String normalized = backendName == null ? "" : backendName.trim();
            if (!normalized.isEmpty()) {
                names.add(normalized);
            }
        }
        names.sort(Comparator.comparing(name -> name.toLowerCase(Locale.ROOT)));
        return new LinkedHashSet<>(names);
    }

    private String asString(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? fallback : text;
    }

    private List<String> asStringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return Collections.emptyList();
        }

        List<String> values = new ArrayList<>();
        for (Object entry : list) {
            String text = asString(entry, "");
            if (!text.isEmpty()) {
                values.add(text);
            }
        }
        return values;
    }

    private boolean asBoolean(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }

        if (value == null) {
            return fallback;
        }

        String text = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(text) || "yes".equals(text) || "on".equals(text) || "1".equals(text)) {
            return true;
        }
        if ("false".equals(text) || "no".equals(text) || "off".equals(text) || "0".equals(text)) {
            return false;
        }
        return fallback;
    }

    private String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "";
        }
        return path.trim().toLowerCase(Locale.ROOT);
    }

    private String extractCategory(String path) {
        if (path == null || path.isBlank()) {
            return "general";
        }

        String root = path.split(" ")[0].toLowerCase(Locale.ROOT);
        int separator = root.indexOf(':');
        if (separator > 0) {
            return root.substring(0, separator);
        }
        return "general";
    }

    private String rootLabel(String path) {
        String root = rootToken(path);
        int separator = root.indexOf(':');
        if (separator >= 0) {
            if (separator + 1 < root.length()) {
                root = root.substring(separator + 1);
            } else if (separator > 0) {
                root = root.substring(0, separator);
            }
        }
        while (root.endsWith(":")) {
            root = root.substring(0, root.length() - 1);
        }
        return root;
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

    private String normalizeGroup(String group) {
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

    private String inferFromLocalPlugins(String root, Collection<String> localPlugins) {
        if (root == null || root.isBlank() || localPlugins == null || localPlugins.isEmpty()) {
            return "";
        }

        String normalizedRoot = normalizePluginToken(root);
        for (String plugin : localPlugins) {
            String normalizedPlugin = normalizePluginToken(plugin);
            if (normalizedPlugin.isBlank()) {
                continue;
            }
            if (normalizedRoot.equals(normalizedPlugin)) {
                return plugin;
            }
            if (normalizedRoot.length() >= 4 && normalizedPlugin.startsWith(normalizedRoot)) {
                return plugin;
            }
            if (normalizedPlugin.length() >= 4 && normalizedRoot.startsWith(normalizedPlugin)) {
                return plugin;
            }
        }
        return "";
    }

    private String normalizePluginToken(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (char c : value.toLowerCase(Locale.ROOT).toCharArray()) {
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                builder.append(c);
            }
        }
        return builder.toString();
    }

    private void loadBackendIcons() {
        backendIconIndices.clear();
        Path path = getBackendIconsPath();
        if (!Files.exists(path)) {
            return;
        }

        try {
            Object loaded = loadYaml(path);
            if (!(loaded instanceof Map<?, ?> root)) {
                return;
            }
            for (Map.Entry<?, ?> entry : root.entrySet()) {
                String backend = Objects.toString(entry.getKey(), "").trim().toLowerCase(Locale.ROOT);
                if (backend.isEmpty()) {
                    continue;
                }
                int index;
                try {
                    index = Integer.parseInt(Objects.toString(entry.getValue(), "0"));
                } catch (NumberFormatException ignored) {
                    index = 0;
                }
                backendIconIndices.put(backend, Math.max(0, index));
            }
        } catch (IOException exception) {
            logger.warn("Could not load backend-icons.yml", exception);
        }
    }

    private void saveBackendIcons() {
        Path path = getBackendIconsPath();
        Map<String, Object> root = new LinkedHashMap<>();
        backendIconIndices.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
            .forEach(entry -> root.put(entry.getKey(), entry.getValue()));

        try {
            saveYaml(path, root);
        } catch (IOException exception) {
            logger.warn("Could not save backend-icons.yml", exception);
        }
    }

    private void syncBackendIcons(Set<String> normalizedBackends) {
        backendIconIndices.keySet().removeIf(existing -> !normalizedBackends.contains(existing));

        Set<Integer> used = new LinkedHashSet<>(backendIconIndices.values());
        List<String> sorted = new ArrayList<>(normalizedBackends);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);

        for (String backend : sorted) {
            if (backendIconIndices.containsKey(backend)) {
                continue;
            }
            int next = 0;
            while (used.contains(next)) {
                next++;
            }
            backendIconIndices.put(backend, next);
            used.add(next);
        }
    }
}
