package com.hidecommands.paper.bridge;

import com.hidecommands.core.protocol.BridgePacket.CommandRootHintsPacket;
import com.hidecommands.core.protocol.BridgePacket.BackendPluginsPacket;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class CommandRootHintsReporter {

    private static final long RESEND_INTERVAL_MILLIS = 60_000L;
    private static final long COLLECTION_INTERVAL_MILLIS = 15_000L;
    private static final List<String> GENERIC_PLUGINS = List.of("minecraft", "bukkit", "spigot", "paper");

    private final PaperBridgeClient bridgeClient;
    private int lastRootHintsFingerprint;
    private long lastRootHintsSentAtMillis;
    private long lastRootHintsCollectedAtMillis;
    private int lastPluginInventoryFingerprint;
    private long lastPluginInventorySentAtMillis;
    private long lastPluginInventoryCollectedAtMillis;

    public CommandRootHintsReporter(PaperBridgeClient bridgeClient) {
        this.bridgeClient = bridgeClient;
        this.lastRootHintsFingerprint = 0;
        this.lastRootHintsSentAtMillis = 0L;
        this.lastRootHintsCollectedAtMillis = 0L;
        this.lastPluginInventoryFingerprint = 0;
        this.lastPluginInventorySentAtMillis = 0L;
        this.lastPluginInventoryCollectedAtMillis = 0L;
    }

    public void sendIfDue(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }

        sendRootHintsIfDue(player);
        sendPluginInventoryIfDue(player);
    }

    private void sendRootHintsIfDue(Player player) {
        long now = System.currentTimeMillis();
        if (lastRootHintsCollectedAtMillis > 0L
            && (now - lastRootHintsCollectedAtMillis) < COLLECTION_INTERVAL_MILLIS
            && (now - lastRootHintsSentAtMillis) < RESEND_INTERVAL_MILLIS) {
            return;
        }

        List<String> assignments = buildAssignments();
        lastRootHintsCollectedAtMillis = now;
        if (assignments.isEmpty()) {
            return;
        }

        int fingerprint = assignments.hashCode();
        if (fingerprint == lastRootHintsFingerprint && (now - lastRootHintsSentAtMillis) < RESEND_INTERVAL_MILLIS) {
            return;
        }

        long requestId = bridgeClient.nextRequestId();
        bridgeClient.send(player, new CommandRootHintsPacket(requestId, assignments));
        lastRootHintsFingerprint = fingerprint;
        lastRootHintsSentAtMillis = now;
    }

    private void sendPluginInventoryIfDue(Player player) {
        long now = System.currentTimeMillis();
        if (lastPluginInventoryCollectedAtMillis > 0L
            && (now - lastPluginInventoryCollectedAtMillis) < COLLECTION_INTERVAL_MILLIS
            && (now - lastPluginInventorySentAtMillis) < RESEND_INTERVAL_MILLIS) {
            return;
        }

        List<String> plugins = buildLocalPluginInventory();
        lastPluginInventoryCollectedAtMillis = now;
        if (plugins.isEmpty()) {
            return;
        }

        int fingerprint = plugins.hashCode();
        if (fingerprint == lastPluginInventoryFingerprint && (now - lastPluginInventorySentAtMillis) < RESEND_INTERVAL_MILLIS) {
            return;
        }

        long requestId = bridgeClient.nextRequestId();
        bridgeClient.send(player, new BackendPluginsPacket(requestId, plugins));
        lastPluginInventoryFingerprint = fingerprint;
        lastPluginInventorySentAtMillis = now;
    }

    private List<String> buildAssignments() {
        Map<String, String> hints = collectRootPluginHints();
        if (hints.isEmpty()) {
            return List.of();
        }

        List<String> assignments = new ArrayList<>();
        hints.entrySet().stream()
            .sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER))
            .forEach(entry -> assignments.add(entry.getKey() + ":" + entry.getValue()));
        return assignments;
    }

    private List<String> buildLocalPluginInventory() {
        Set<String> plugins = new LinkedHashSet<>();
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (plugin == null) {
                continue;
            }
            String normalized = normalize(plugin.getName());
            if (!normalized.isBlank()) {
                plugins.add(normalized);
            }
        }
        List<String> sorted = new ArrayList<>(plugins);
        sorted.sort(String.CASE_INSENSITIVE_ORDER);
        return sorted;
    }

    private Map<String, String> collectRootPluginHints() {
        Map<String, String> hints = new LinkedHashMap<>();
        Map<String, Command> knownCommands = readKnownCommands();
        Map<String, String> pluginPackages = collectPluginPackageHints();
        int declaredHintsCount = 0;

        if (!knownCommands.isEmpty()) {
            for (Map.Entry<String, Command> entry : knownCommands.entrySet()) {
                String key = normalize(entry.getKey());
                String root = rootLabel(key);
                if (root.isBlank()) {
                    continue;
                }

                String pluginName = pluginNameFor(entry.getValue(), key, pluginPackages);
                if (pluginName.isBlank()) {
                    continue;
                }

                String current = hints.get(root);
                if (current == null || shouldReplace(current, pluginName)) {
                    hints.put(root, pluginName);
                }
            }
        }

        Map<String, String> declaredHints = collectDeclaredPluginCommandHints();
        declaredHintsCount = declaredHints.size();
        for (Map.Entry<String, String> entry : declaredHints.entrySet()) {
            String root = normalize(entry.getKey());
            String pluginName = normalize(entry.getValue());
            if (root.isBlank() || pluginName.isBlank()) {
                continue;
            }

            String current = hints.get(root);
            if (current == null || shouldReplace(current, pluginName)) {
                hints.put(root, pluginName);
            }
        }

        return hints;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Command> readKnownCommands() {
        try {
            Method getCommandMap = Bukkit.getServer().getClass().getMethod("getCommandMap");
            Object commandMap = getCommandMap.invoke(Bukkit.getServer());
            if (commandMap == null) {
                return Map.of();
            }

            Field knownCommandsField = findField(commandMap.getClass(), "knownCommands");
            if (knownCommandsField == null) {
                return Map.of();
            }

            knownCommandsField.setAccessible(true);
            Object value = knownCommandsField.get(commandMap);
            if (!(value instanceof Map<?, ?> rawMap)) {
                return Map.of();
            }

            Map<String, Command> knownCommands = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (!(entry.getKey() instanceof String key) || !(entry.getValue() instanceof Command command)) {
                    continue;
                }
                knownCommands.put(key, command);
            }
            return knownCommands;
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private String pluginNameFor(Command command, String key, Map<String, String> pluginPackages) {
        if (command instanceof PluginIdentifiableCommand pluginIdentifiableCommand) {
            Plugin owner = pluginIdentifiableCommand.getPlugin();
            if (owner != null) {
                return normalize(owner.getName());
            }
        }

        int separator = key.indexOf(':');
        if (separator > 0) {
            return normalize(key.substring(0, separator));
        }

        String commandName = command == null ? "" : normalize(command.getName());
        int commandSeparator = commandName.indexOf(':');
        if (commandSeparator > 0) {
            return commandName.substring(0, commandSeparator);
        }

        String byPackage = inferPluginFromCommandClass(command, pluginPackages);
        if (!byPackage.isBlank()) {
            return byPackage;
        }

        return "";
    }

    private Map<String, String> collectPluginPackageHints() {
        Map<String, String> pluginPackages = new LinkedHashMap<>();
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (plugin == null) {
                continue;
            }
            PluginDescriptionFile description = plugin.getDescription();
            if (description == null) {
                continue;
            }
            String mainClass = normalize(description.getMain());
            if (mainClass.isBlank()) {
                continue;
            }
            int separator = mainClass.lastIndexOf('.');
            if (separator <= 0) {
                continue;
            }
            String packageName = mainClass.substring(0, separator);
            if (packageName.isBlank()) {
                continue;
            }
            pluginPackages.put(packageName, normalize(plugin.getName()));
        }
        return pluginPackages;
    }

    private String inferPluginFromCommandClass(Command command, Map<String, String> pluginPackages) {
        if (command == null || pluginPackages.isEmpty()) {
            return "";
        }

        String className = normalize(command.getClass().getName());
        if (className.isBlank()) {
            return "";
        }

        return pluginPackages.entrySet().stream()
            .sorted(Comparator.comparingInt((Map.Entry<String, String> entry) -> entry.getKey().length()).reversed())
            .filter(entry -> className.equals(entry.getKey()) || className.startsWith(entry.getKey() + "."))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse("");
    }

    private Map<String, String> collectDeclaredPluginCommandHints() {
        Map<String, String> declared = new LinkedHashMap<>();
        for (Plugin plugin : Bukkit.getPluginManager().getPlugins()) {
            if (plugin == null) {
                continue;
            }
            String pluginName = normalize(plugin.getName());
            if (pluginName.isBlank()) {
                continue;
            }

            PluginDescriptionFile description = plugin.getDescription();
            if (description == null || description.getCommands() == null || description.getCommands().isEmpty()) {
                continue;
            }

            for (Map.Entry<String, Map<String, Object>> commandEntry : description.getCommands().entrySet()) {
                String root = rootLabel(commandEntry.getKey());
                registerDeclaredHint(declared, root, pluginName);

                Map<String, Object> commandData = commandEntry.getValue();
                if (commandData == null || commandData.isEmpty()) {
                    continue;
                }

                Object aliases = commandData.get("aliases");
                for (String alias : extractAliases(aliases)) {
                    registerDeclaredHint(declared, rootLabel(alias), pluginName);
                }
            }
        }
        return declared;
    }

    private List<String> extractAliases(Object aliasesObject) {
        if (aliasesObject == null) {
            return List.of();
        }

        Set<String> aliases = new LinkedHashSet<>();
        if (aliasesObject instanceof String aliasString) {
            for (String token : aliasString.split(",")) {
                String normalized = normalize(token);
                if (!normalized.isBlank()) {
                    aliases.add(normalized);
                }
            }
        } else if (aliasesObject instanceof Iterable<?> iterable) {
            for (Object value : iterable) {
                if (value == null) {
                    continue;
                }
                String normalized = normalize(String.valueOf(value));
                if (!normalized.isBlank()) {
                    aliases.add(normalized);
                }
            }
        }

        return new ArrayList<>(aliases);
    }

    private void registerDeclaredHint(Map<String, String> declared, String root, String pluginName) {
        if (root == null || root.isBlank() || pluginName == null || pluginName.isBlank()) {
            return;
        }

        String current = declared.get(root);
        if (current == null || shouldReplace(current, pluginName)) {
            declared.put(root, pluginName);
        }
    }

    private boolean shouldReplace(String current, String candidate) {
        if (current.equals(candidate)) {
            return false;
        }
        boolean currentGeneric = GENERIC_PLUGINS.contains(current);
        boolean candidateGeneric = GENERIC_PLUGINS.contains(candidate);
        if (currentGeneric && !candidateGeneric) {
            return true;
        }
        if (!currentGeneric && candidateGeneric) {
            return false;
        }
        return false;
    }

    private String rootLabel(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String token = key.split(" ")[0].toLowerCase(Locale.ROOT);
        while (token.startsWith("/")) {
            token = token.substring(1);
        }
        int separator = token.indexOf(':');
        if (separator >= 0) {
            if (separator + 1 < token.length()) {
                token = token.substring(separator + 1);
            } else if (separator > 0) {
                token = token.substring(0, separator);
            }
        }
        while (token.endsWith(":")) {
            token = token.substring(0, token.length() - 1);
        }
        return token;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

}
