package com.hidecommands.velocity.command;

import com.hidecommands.velocity.HideCommandsVelocityPlugin;
import com.hidecommands.velocity.config.BackendConfig;
import com.hidecommands.velocity.config.ConfigService;
import com.hidecommands.velocity.gui.ChatGuiService;
import com.hidecommands.velocity.util.PathCodec;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class HideCommandsCommand implements SimpleCommand {

    private final HideCommandsVelocityPlugin plugin;
    private final ConfigService configService;
    private final CommandRegistry commandRegistry;
    private final ChatGuiService chatGuiService;

    public HideCommandsCommand(HideCommandsVelocityPlugin plugin,
                               ConfigService configService,
                               CommandRegistry commandRegistry,
                               ChatGuiService chatGuiService) {
        this.plugin = plugin;
        this.configService = configService;
        this.commandRegistry = commandRegistry;
        this.chatGuiService = chatGuiService;
    }

    @Override
    public void execute(Invocation invocation) {
        CommandSource source = invocation.source();
        String[] args = invocation.arguments();

        if (!hasAdminPermission(source)) {
            source.sendMessage(message("You do not have permission.", NamedTextColor.RED));
            return;
        }

        if (args.length == 0) {
            sendHelp(source);
            return;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "reload" -> executeReload(source);
            case "status" -> executeStatus(source);
            case "gui" -> executeGui(source, args);
            default -> sendHelp(source);
        }
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        if (!hasAdminPermission(invocation.source())) {
            return List.of();
        }

        String[] args = invocation.arguments();
        if (args.length <= 1) {
            return filterByPrefix(args, List.of("reload", "status", "gui"));
        }

        if (!"gui".equalsIgnoreCase(args[0])) {
            return List.of();
        }

        if (args.length == 2) {
            return filterByPrefix(args, List.of("main", "backend", "category", "command", "set", "cycle", "cyclecategory", "cyclebackend", "filter"));
        }

        String guiAction = args[1].toLowerCase(Locale.ROOT);
        return switch (guiAction) {
            case "main" -> filterByPrefix(args, List.of("0", "1", "2"));
            case "backend", "category", "command", "set", "cycle", "filter", "cyclebackend", "cyclecategory" -> suggestGuiAction(guiAction, args);
            default -> List.of();
        };
    }

    private List<String> suggestGuiAction(String guiAction, String[] args) {
        if (args.length == 3) {
            return filterByPrefix(args, backendSuggestions());
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            return List.of();
        }

        if ("backend".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, List.of("0", "1", "2"));
        }

        if ("category".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, categorySuggestions(backendName));
        }

        if ("category".equals(guiAction) && args.length == 5) {
            return filterByPrefix(args, List.of("0", "1", "2"));
        }

        if ("command".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, encodedPathSuggestions(backendName));
        }

        if ("command".equals(guiAction) && args.length == 5) {
            return filterByPrefix(args, List.of("0", "1", "2"));
        }

        if ("set".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, encodedPathSuggestions(backendName));
        }

        if ("set".equals(guiAction) && args.length == 5) {
            return filterByPrefix(args, commandRegistry.getGroupsForBackend(backendName));
        }

        if ("cycle".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, encodedPathSuggestions(backendName));
        }

        if ("filter".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, List.of("on", "off", "toggle"));
        }

        if ("cyclecategory".equals(guiAction) && args.length == 4) {
            return filterByPrefix(args, categorySuggestions(backendName));
        }

        return List.of();
    }

    @Override
    public boolean hasPermission(Invocation invocation) {
        return hasAdminPermission(invocation.source());
    }

    private void executeReload(CommandSource source) {
        try {
            plugin.reloadPlugin();
            for (String backend : configService.getBackendNames()) {
                commandRegistry.refreshCommandTreeForBackend(backend);
            }
            source.sendMessage(message("Reload completed.", NamedTextColor.GREEN));
        } catch (Exception exception) {
            source.sendMessage(message("Reload failed: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    private void executeStatus(CommandSource source) {
        for (String line : plugin.buildStatusLines()) {
            source.sendMessage(message(line, NamedTextColor.YELLOW));
        }
    }

    private void executeGui(CommandSource source, String[] args) {
        if (!(source instanceof Player player)) {
            source.sendMessage(message("Only players can open the GUI.", NamedTextColor.RED));
            return;
        }

        if (args.length == 1) {
            chatGuiService.sendMainMenu(player);
            return;
        }

        String guiAction = args[1].toLowerCase(Locale.ROOT);
        switch (guiAction) {
            case "main" -> openMainMenu(player, args);
            case "backend" -> openBackendMenu(player, args);
            case "category" -> openCategoryMenu(player, args);
            case "command" -> openCommandMenu(player, args);
            case "set" -> setCommandGroup(player, args);
            case "cycle" -> cycleCommandGroup(player, args);
            case "cyclecategory" -> cycleCategoryGroup(player, args);
            case "cyclebackend" -> cycleBackendGroup(player, args);
            case "filter" -> setBackendFiltering(player, args);
            default -> chatGuiService.sendMainMenu(player);
        }
    }

    private void openMainMenu(Player player, String[] args) {
        int page = args.length >= 3 ? parsePage(args[2]) : 0;
        chatGuiService.sendMainMenu(player, page);
    }

    private void openCategoryMenu(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage(message("Usage: /hc gui category <backend> <category> [page]", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        String category = args[3].toLowerCase(Locale.ROOT);
        int page = args.length >= 5 ? parsePage(args[4]) : 0;
        chatGuiService.sendCategoryMenu(player, backendName, category, page);
    }

    private void openBackendMenu(Player player, String[] args) {
        if (args.length < 3) {
            player.sendMessage(message("Usage: /hc gui backend <backend> [page]", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        int page = args.length >= 4 ? parsePage(args[3]) : 0;
        chatGuiService.sendBackendMenu(player, backendName, page);
    }

    private void openCommandMenu(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage(message("Usage: /hc gui command <backend> <encoded-path> [page]", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        String commandPath = PathCodec.decode(args[3]).toLowerCase(Locale.ROOT);
        if (commandPath.isBlank()) {
            player.sendMessage(message("Invalid command path.", NamedTextColor.RED));
            return;
        }

        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        if (!backendConfig.containsPath(commandPath)) {
            try {
                configService.setCommandGroup(backendName, commandPath, "admin+");
            } catch (IOException exception) {
                player.sendMessage(message("Could not create command entry in config.", NamedTextColor.RED));
                return;
            }
        }

        int page = args.length >= 5 ? parsePage(args[4]) : 0;
        chatGuiService.sendCommandMenu(player, backendName, commandPath, page);
    }

    private void setCommandGroup(Player player, String[] args) {
        if (args.length < 5) {
            player.sendMessage(message("Usage: /hc gui set <backend> <encoded-path> <group>", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        String commandPath = PathCodec.decode(args[3]).toLowerCase(Locale.ROOT);
        String group = commandRegistry.normalizeGroup(args[4]);
        if (commandPath.isBlank()) {
            player.sendMessage(message("Invalid command path.", NamedTextColor.RED));
            return;
        }

        List<String> validGroups = commandRegistry.getGroupsForBackend(backendName);
        if (!validGroups.contains(group)) {
            player.sendMessage(message("Invalid group: " + group, NamedTextColor.RED));
            return;
        }

        try {
            configService.setCommandGroup(backendName, commandPath, group);
            commandRegistry.refreshCommandTreeForBackend(backendName);
            player.sendMessage(message("Assigned '/" + commandPath + "' -> " + group, NamedTextColor.GREEN));
            chatGuiService.sendCommandMenu(player, backendName, commandPath, 0);
        } catch (IOException exception) {
            player.sendMessage(message("Could not save: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    private void cycleCommandGroup(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage(message("Usage: /hc gui cycle <backend> <encoded-path>", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        String commandPath = PathCodec.decode(args[3]).toLowerCase(Locale.ROOT);
        if (commandPath.isBlank()) {
            player.sendMessage(message("Invalid command path.", NamedTextColor.RED));
            return;
        }

        String currentGroup = configService.getBackendConfig(backendName).getGroupForPath(commandPath);
        String nextGroup = commandRegistry.nextGroup(backendName, currentGroup);
        try {
            configService.setCommandGroup(backendName, commandPath, nextGroup);
            commandRegistry.refreshCommandTreeForBackend(backendName);
            player.sendMessage(message("Next group for '/" + commandPath + "': " + nextGroup, NamedTextColor.GREEN));
            chatGuiService.sendCommandMenu(player, backendName, commandPath, 0);
        } catch (IOException exception) {
            player.sendMessage(message("Could not save: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    private void cycleCategoryGroup(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage(message("Usage: /hc gui cyclecategory <backend> <category>", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        String category = normalizeCategory(args[3]);
        List<String> paths = categoryPaths(backendName, category);
        if (paths.isEmpty()) {
            player.sendMessage(message("No commands found in category: " + category, NamedTextColor.RED));
            return;
        }

        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        // Use a deterministic seed path so bulk cycle always resolves the same target group.
        String seedPath = paths.get(0);
        String seedGroup = backendConfig.getGroupForPath(seedPath);
        String targetGroup = commandRegistry.nextGroup(backendName, seedGroup);

        try {
            for (String path : paths) {
                configService.setCommandGroup(backendName, path, targetGroup);
            }
            commandRegistry.refreshCommandTreeForBackend(backendName);
            player.sendMessage(message("Updated " + paths.size() + " commands in category '" + category + "' to " + targetGroup + ".", NamedTextColor.GREEN));
            chatGuiService.sendCategoryMenu(player, backendName, category, 0);
        } catch (IOException exception) {
            player.sendMessage(message("Could not save: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    private void cycleBackendGroup(Player player, String[] args) {
        if (args.length < 3) {
            player.sendMessage(message("Usage: /hc gui cyclebackend <backend>", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        List<String> paths = new ArrayList<>(configService.getBackendConfig(backendName).getCommandPaths());
        if (paths.isEmpty()) {
            player.sendMessage(message("No commands found in backend: " + backendName, NamedTextColor.RED));
            return;
        }

        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        // Use a deterministic seed path so bulk cycle always resolves the same target group.
        String seedPath = paths.get(0);
        String seedGroup = backendConfig.getGroupForPath(seedPath);
        String targetGroup = commandRegistry.nextGroup(backendName, seedGroup);

        try {
            for (String path : paths) {
                configService.setCommandGroup(backendName, path, targetGroup);
            }
            commandRegistry.refreshCommandTreeForBackend(backendName);
            player.sendMessage(message("Updated " + paths.size() + " commands in backend '" + backendName + "' to " + targetGroup + ".", NamedTextColor.GREEN));
            chatGuiService.sendBackendMenu(player, backendName, 0);
        } catch (IOException exception) {
            player.sendMessage(message("Could not save: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    private void setBackendFiltering(Player player, String[] args) {
        if (args.length < 4) {
            player.sendMessage(message("Usage: /hc gui filter <backend> <on|off|toggle>", NamedTextColor.RED));
            return;
        }

        String backendName = args[2];
        if (!isKnownBackend(backendName)) {
            player.sendMessage(message("Backend not found: " + backendName, NamedTextColor.RED));
            return;
        }

        boolean current = configService.isFilteringEnabled(backendName);
        boolean target;
        String action = args[3].toLowerCase(Locale.ROOT);
        switch (action) {
            case "on", "enable", "true" -> target = true;
            case "off", "disable", "false" -> target = false;
            case "toggle" -> target = !current;
            default -> {
                player.sendMessage(message("Invalid value: " + args[3] + ". Use on/off/toggle.", NamedTextColor.RED));
                return;
            }
        }

        try {
            configService.setFilteringEnabled(backendName, target);
            commandRegistry.refreshCommandTreeForBackend(backendName);
            player.sendMessage(message("Filtering " + (target ? "enabled" : "disabled") + " for " + backendName + ".", NamedTextColor.GREEN));
            chatGuiService.sendBackendMenu(player, backendName, 0);
        } catch (IOException exception) {
            player.sendMessage(message("Could not save: " + exception.getMessage(), NamedTextColor.RED));
        }
    }

    // Reconnect rebounce command path intentionally disabled.
    // Kept as comment marker because the fallback code still exists in proxy internals.

    private boolean hasAdminPermission(CommandSource source) {
        return source.hasPermission("hidecommands.admin");
    }

    private boolean isKnownBackend(String backendName) {
        return configService.getBackendNames().contains(backendName);
    }

    private int parsePage(String rawValue) {
        try {
            int value = Integer.parseInt(rawValue);
            return Math.max(0, value);
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private void sendHelp(CommandSource source) {
        source.sendMessage(message("/hc reload", NamedTextColor.YELLOW));
        source.sendMessage(message("/hc status", NamedTextColor.YELLOW));
        source.sendMessage(message("/hc gui", NamedTextColor.YELLOW));
        source.sendMessage(message("/hc gui cyclebackend <backend>", NamedTextColor.YELLOW));
        source.sendMessage(message("/hc gui cyclecategory <backend> <category>", NamedTextColor.YELLOW));
        source.sendMessage(message("/hc gui filter <backend> <on|off|toggle>", NamedTextColor.YELLOW));
    }

    private Component message(String text, NamedTextColor color) {
        return Component.text("[HideCommands] ", NamedTextColor.GOLD)
            .append(Component.text(text, color));
    }

    private List<String> backendSuggestions() {
        List<String> backends = new ArrayList<>(configService.getBackendNames());
        backends.sort(String.CASE_INSENSITIVE_ORDER);
        return backends;
    }

    private List<String> categorySuggestions(String backendName) {
        List<String> categories = new ArrayList<>();
        List<String> backendPaths = new ArrayList<>(configService.getBackendConfig(backendName).getCommandPaths());
        for (String path : configService.getDirectChildren(backendName, "")) {
            String category = configService.resolveCategory(backendName, path, backendPaths);
            if (!categories.contains(category)) {
                categories.add(category);
            }
        }
        categories.sort(String.CASE_INSENSITIVE_ORDER);
        return categories;
    }

    private List<String> encodedPathSuggestions(String backendName) {
        List<String> encoded = new ArrayList<>();
        List<String> paths = new ArrayList<>(configService.getBackendConfig(backendName).getCommandPaths());
        paths.sort(Comparator.naturalOrder());
        for (String path : paths) {
            encoded.add(PathCodec.encode(path));
        }
        return encoded;
    }

    private List<String> categoryPaths(String backendName, String category) {
        List<String> paths = new ArrayList<>();
        List<String> backendPaths = new ArrayList<>(configService.getBackendConfig(backendName).getCommandPaths());
        for (String path : backendPaths) {
            if (configService.resolveCategory(backendName, path, backendPaths).equals(category)) {
                paths.add(path);
            }
        }
        return paths;
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "general";
        }
        return category.trim().toLowerCase(Locale.ROOT);
    }

    private List<String> filterByPrefix(String[] args, List<String> values) {
        if (values.isEmpty()) {
            return values;
        }

        String token = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        if (token.isBlank()) {
            return values;
        }

        List<String> filtered = new ArrayList<>();
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).startsWith(token)) {
                filtered.add(value);
            }
        }
        return filtered;
    }
}
