package com.hidecommands.velocity.config;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class BackendConfig {

    private final String backendName;
    private final Map<String, String> commandGroups;
    private final Map<String, String> rootPlugins;
    private final Set<String> localPlugins;
    private boolean companionDetected;
    private boolean filteringEnabled;
    private boolean filteringConfigured;

    public BackendConfig(String backendName) {
        this.backendName = backendName;
        this.commandGroups = new LinkedHashMap<>();
        this.rootPlugins = new LinkedHashMap<>();
        this.localPlugins = new LinkedHashSet<>();
        this.companionDetected = false;
        this.filteringEnabled = false;
        this.filteringConfigured = false;
    }

    public String getBackendName() {
        return backendName;
    }

    public Map<String, String> getCommandGroups() {
        return Collections.unmodifiableMap(commandGroups);
    }

    public Set<String> getCommandPaths() {
        return commandGroups.keySet();
    }

    public Map<String, String> getRootPlugins() {
        return Collections.unmodifiableMap(rootPlugins);
    }

    public Set<String> getLocalPlugins() {
        return Collections.unmodifiableSet(localPlugins);
    }

    public String getRootPlugin(String rootLabel) {
        return rootPlugins.get(normalizeRootLabel(rootLabel));
    }

    public String getGroupForPath(String commandPath) {
        return commandGroups.get(normalizePath(commandPath));
    }

    public boolean containsPath(String commandPath) {
        return commandGroups.containsKey(normalizePath(commandPath));
    }

    public boolean putIfMissing(String commandPath, String group) {
        String normalizedPath = normalizePath(commandPath);
        if (commandGroups.containsKey(normalizedPath)) {
            return false;
        }
        commandGroups.put(normalizedPath, normalizeGroup(group));
        return true;
    }

    public void setGroup(String commandPath, String group) {
        commandGroups.put(normalizePath(commandPath), normalizeGroup(group));
    }

    public boolean putRootPlugin(String rootLabel, String pluginName) {
        String normalizedRoot = normalizeRootLabel(rootLabel);
        String normalizedPlugin = normalizePluginName(pluginName);
        if (normalizedRoot.isEmpty() || normalizedPlugin.isEmpty()) {
            return false;
        }
        String current = rootPlugins.get(normalizedRoot);
        if (normalizedPlugin.equals(current)) {
            return false;
        }
        rootPlugins.put(normalizedRoot, normalizedPlugin);
        return true;
    }

    public boolean replaceLocalPlugins(Collection<String> plugins) {
        Set<String> normalized = new LinkedHashSet<>();
        if (plugins != null) {
            for (String plugin : plugins) {
                String normalizedPlugin = normalizePluginName(plugin);
                if (!normalizedPlugin.isBlank()) {
                    normalized.add(normalizedPlugin);
                }
            }
        }

        if (normalized.equals(localPlugins)) {
            return false;
        }

        localPlugins.clear();
        localPlugins.addAll(normalized);
        return true;
    }

    @Deprecated
    public boolean isPaperDetected() {
        return companionDetected;
    }

    @Deprecated
    public void setPaperDetected(boolean companionDetected) {
        this.companionDetected = companionDetected;
    }

    public boolean isCompanionDetected() {
        return companionDetected;
    }

    public void setCompanionDetected(boolean companionDetected) {
        this.companionDetected = companionDetected;
    }

    public boolean isFilteringConfigured() {
        return filteringConfigured;
    }

    public boolean isFilteringEnabled() {
        return filteringEnabled;
    }

    public void setFilteringEnabled(boolean filteringEnabled) {
        this.filteringEnabled = filteringEnabled;
        this.filteringConfigured = true;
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

    private String normalizePath(String commandPath) {
        if (commandPath == null || commandPath.isBlank()) {
            return "";
        }
        return commandPath.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeRootLabel(String rootLabel) {
        if (rootLabel == null || rootLabel.isBlank()) {
            return "";
        }
        String normalized = rootLabel.trim().toLowerCase(Locale.ROOT);
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        int separator = normalized.indexOf(':');
        if (separator >= 0) {
            if (separator + 1 < normalized.length()) {
                normalized = normalized.substring(separator + 1);
            } else if (separator > 0) {
                normalized = normalized.substring(0, separator);
            }
        }
        while (normalized.endsWith(":")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private String normalizePluginName(String pluginName) {
        if (pluginName == null || pluginName.isBlank()) {
            return "";
        }
        return pluginName.trim().toLowerCase(Locale.ROOT);
    }
}
