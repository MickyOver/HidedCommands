package com.hidecommands.velocity.gui;

import com.hidecommands.velocity.command.CommandRegistry;
import com.hidecommands.velocity.config.BackendConfig;
import com.hidecommands.velocity.config.ConfigService;
import com.hidecommands.velocity.util.PathCodec;
import com.velocitypowered.api.proxy.Player;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ChatGuiService {

    private static final int BACKEND_PAGE_SIZE = 12;
    private static final int CATEGORY_PAGE_SIZE = 12;
    private static final int COMMAND_CHILD_PAGE_SIZE = 12;

    private final ConfigService configService;
    private final CommandRegistry commandRegistry;

    public ChatGuiService(ConfigService configService, CommandRegistry commandRegistry) {
        this.configService = configService;
        this.commandRegistry = commandRegistry;
    }

    public void sendMainMenu(Player player) {
        sendMainMenu(player, 0);
    }

    public void sendMainMenu(Player player, int page) {
        player.sendMessage(title("HideCommands Chat GUI"));
        player.sendMessage(text("Mode: 🛰 Companion", NamedTextColor.AQUA));
        player.sendMessage(text("Reconnect rebounce fallback: disabled (kept in code for future use)", NamedTextColor.DARK_GRAY));
        player.sendMessage(text("Select a backend:", NamedTextColor.GRAY));

        List<String> backends = new ArrayList<>(configService.getBackendNames());
        backends.sort(String.CASE_INSENSITIVE_ORDER);
        if (backends.isEmpty()) {
            player.sendMessage(text("No backends were detected.", NamedTextColor.RED));
            return;
        }

        int safePage = normalizePage(page, backends.size(), BACKEND_PAGE_SIZE);
        List<String> pageEntries = paginate(backends, safePage, BACKEND_PAGE_SIZE);
        for (String backend : pageEntries) {
            player.sendMessage(clickable(
                "- " + backend,
                "/hc gui backend " + backend + " 0",
                "Open commands for " + backend,
                NamedTextColor.AQUA
            ));
        }
        sendPageNavigator(
            player,
            safePage,
            totalPages(backends.size(), BACKEND_PAGE_SIZE),
            "/hc gui main " + (safePage - 1),
            "/hc gui main " + (safePage + 1)
        );
    }

    public void sendBackendMenu(Player player, String backendName) {
        sendBackendMenu(player, backendName, 0);
    }

    public void sendBackendMenu(Player player, String backendName, int page) {
        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        player.sendMessage(title("Backend: " + backendName));
        player.sendMessage(clickable("[Back]", "/hc gui main 0", "Back", NamedTextColor.YELLOW));

        boolean filteringEnabled = configService.isFilteringEnabled(backendName);
        String filteringLabel = filteringEnabled ? "ON" : "OFF";
        String companionDetectedLabel = backendConfig.isCompanionDetected() ? "detected" : "not detected";
        player.sendMessage(text("Mode: 🛰 Companion", NamedTextColor.AQUA));
        player.sendMessage(text("Filtering: " + filteringLabel + " | Companion: " + companionDetectedLabel, filteringEnabled ? NamedTextColor.GREEN : NamedTextColor.RED));
        player.sendMessage(clickable(
            filteringEnabled ? "[Disable filtering]" : "[Enable filtering]",
            "/hc gui filter " + backendName + " " + (filteringEnabled ? "off" : "on"),
            "Toggle filtering state",
            NamedTextColor.AQUA
        ));
        player.sendMessage(text("Reconnect rebounce fallback: disabled", NamedTextColor.DARK_GRAY));

        String backendBulkTarget = nextGroupForPaths(backendName, new ArrayList<>(backendConfig.getCommandPaths()));
        player.sendMessage(text("Bulk target group: " + backendBulkTarget, NamedTextColor.GRAY));
        player.sendMessage(clickable(
            "[Cycle Entire Backend]",
            "/hc gui cyclebackend " + backendName,
            "Apply next cycle group to every command in this backend",
            NamedTextColor.GOLD
        ));

        List<String> roots = configService.getDirectChildren(backendName, "");
        List<String> categories = extractCategories(backendName, roots, new ArrayList<>(backendConfig.getCommandPaths()));
        if (categories.isEmpty()) {
            player.sendMessage(text("No commands detected yet.", NamedTextColor.RED));
            return;
        }

        int safePage = normalizePage(page, categories.size(), BACKEND_PAGE_SIZE);
        List<String> pageEntries = paginate(categories, safePage, BACKEND_PAGE_SIZE);

        player.sendMessage(text("Detected commands: " + backendConfig.getCommandPaths().size(), NamedTextColor.GRAY));
        List<String> backendPaths = new ArrayList<>(backendConfig.getCommandPaths());
        for (String category : pageEntries) {
            int count = 0;
            for (String root : roots) {
                if (configService.resolveCategory(backendName, root, backendPaths).equals(category)) {
                    count++;
                }
            }
            player.sendMessage(clickable(
                "- " + category + " (" + count + ")",
                "/hc gui category " + backendName + " " + category + " 0",
                "Open plugin/category",
                NamedTextColor.AQUA
            ));
        }

        sendPageNavigator(
            player,
            safePage,
            totalPages(categories.size(), BACKEND_PAGE_SIZE),
            "/hc gui backend " + backendName + " " + (safePage - 1),
            "/hc gui backend " + backendName + " " + (safePage + 1)
        );
    }

    public void sendCategoryMenu(Player player, String backendName, String category) {
        sendCategoryMenu(player, backendName, category, 0);
    }

    public void sendCategoryMenu(Player player, String backendName, String category, int page) {
        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        String normalizedCategory = normalizeCategory(category);
        player.sendMessage(title("Plugin: " + normalizedCategory));
        player.sendMessage(text("Mode: 🛰 Companion", NamedTextColor.AQUA));
        player.sendMessage(clickable("[Back to backend]", "/hc gui backend " + backendName + " 0", "Back", NamedTextColor.YELLOW));

        String categoryBulkTarget = nextGroupForPaths(backendName, categoryPaths(backendName, normalizedCategory));
        player.sendMessage(text("Bulk target group: " + categoryBulkTarget, NamedTextColor.GRAY));
        player.sendMessage(clickable(
            "[Cycle This Category]",
            "/hc gui cyclecategory " + backendName + " " + normalizedCategory,
            "Apply next cycle group to every command in this category",
            NamedTextColor.GOLD
        ));

        List<String> roots = configService.getDirectChildren(backendName, "");
        List<String> entries = new ArrayList<>();
        List<String> backendPaths = new ArrayList<>(backendConfig.getCommandPaths());
        for (String root : roots) {
            if (configService.resolveCategory(backendName, root, backendPaths).equals(normalizedCategory)) {
                entries.add(root);
            }
        }
        entries.sort(String.CASE_INSENSITIVE_ORDER);

        if (entries.isEmpty()) {
            player.sendMessage(text("No commands in this category.", NamedTextColor.RED));
            return;
        }

        int safePage = normalizePage(page, entries.size(), CATEGORY_PAGE_SIZE);
        List<String> pageEntries = paginate(entries, safePage, CATEGORY_PAGE_SIZE);
        for (String path : pageEntries) {
            String group = normalizeGroup(backendConfig.getGroupForPath(path));
            player.sendMessage(clickable(
                "- /" + path + " [" + group + "]",
                "/hc gui command " + backendName + " " + PathCodec.encode(path),
                "Open command",
                NamedTextColor.GREEN
            ));
        }

        sendPageNavigator(
            player,
            safePage,
            totalPages(entries.size(), CATEGORY_PAGE_SIZE),
            "/hc gui category " + backendName + " " + normalizedCategory + " " + (safePage - 1),
            "/hc gui category " + backendName + " " + normalizedCategory + " " + (safePage + 1)
        );
    }

    public void sendCommandMenu(Player player, String backendName, String commandPath) {
        sendCommandMenu(player, backendName, commandPath, 0);
    }

    public void sendCommandMenu(Player player, String backendName, String commandPath, int page) {
        BackendConfig backendConfig = configService.getBackendConfig(backendName);
        String currentGroup = normalizeGroup(backendConfig.getGroupForPath(commandPath));
        String encoded = PathCodec.encode(commandPath);

        player.sendMessage(title("Command: /" + commandPath));
        player.sendMessage(text("Mode: 🛰 Companion", NamedTextColor.AQUA));
        player.sendMessage(clickable("[Back to backend]", "/hc gui backend " + backendName + " 0", "Back", NamedTextColor.YELLOW));
        player.sendMessage(text("Current: " + currentGroup, NamedTextColor.WHITE));
        player.sendMessage(clickable(
            "[Quick toggle]",
            "/hc gui cycle " + backendName + " " + encoded,
            "Move to the next group",
            NamedTextColor.AQUA
        ));

        player.sendMessage(text("Assign group:", NamedTextColor.GRAY));
        for (String group : commandRegistry.getGroupsForBackend(backendName)) {
            String normalized = group.toLowerCase(Locale.ROOT);
            player.sendMessage(clickable(
                "- " + normalized,
                "/hc gui set " + backendName + " " + encoded + " " + normalized,
                "Assign group",
                normalized.equals(currentGroup) ? NamedTextColor.GOLD : NamedTextColor.GREEN
            ));
        }

        List<String> children = configService.getDirectChildren(backendName, commandPath);
        if (children.isEmpty()) {
            player.sendMessage(text("No subcommands.", NamedTextColor.DARK_GRAY));
            return;
        }

        int safePage = normalizePage(page, children.size(), COMMAND_CHILD_PAGE_SIZE);
        List<String> pageEntries = paginate(children, safePage, COMMAND_CHILD_PAGE_SIZE);

        player.sendMessage(text("Subcommands:", NamedTextColor.GRAY));
        for (String child : pageEntries) {
            String group = normalizeGroup(backendConfig.getGroupForPath(child));
            player.sendMessage(clickable(
                "- /" + child + " [" + group + "]",
                "/hc gui command " + backendName + " " + PathCodec.encode(child),
                "Open subcommand",
                NamedTextColor.GREEN
            ));
        }

        sendPageNavigator(
            player,
            safePage,
            totalPages(children.size(), COMMAND_CHILD_PAGE_SIZE),
            "/hc gui command " + backendName + " " + encoded + " " + (safePage - 1),
            "/hc gui command " + backendName + " " + encoded + " " + (safePage + 1)
        );
    }

    private Component title(String text) {
        return Component.text(text, NamedTextColor.GOLD).decorate(TextDecoration.BOLD);
    }

    private Component text(String text, NamedTextColor color) {
        return Component.text(text, color);
    }

    private Component clickable(String text, String command, String hover, NamedTextColor color) {
        return Component.text(text, color)
            .clickEvent(ClickEvent.runCommand(command))
            .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
    }

    private void sendPageNavigator(Player player,
                                   int page,
                                   int totalPages,
                                   String previousCommand,
                                   String nextCommand) {
        player.sendMessage(text("Page " + (page + 1) + "/" + totalPages, NamedTextColor.GRAY));
        if (page > 0) {
            player.sendMessage(clickable("[Previous]", previousCommand, "Go to previous page", NamedTextColor.YELLOW));
        }
        if (page + 1 < totalPages) {
            player.sendMessage(clickable("[Next]", nextCommand, "Go to next page", NamedTextColor.YELLOW));
        }
    }

    private int normalizePage(int requestedPage, int totalEntries, int pageSize) {
        int pages = totalPages(totalEntries, pageSize);
        if (requestedPage < 0) {
            return 0;
        }
        if (requestedPage >= pages) {
            return pages - 1;
        }
        return requestedPage;
    }

    private int totalPages(int totalEntries, int pageSize) {
        if (totalEntries <= 0) {
            return 1;
        }
        return (totalEntries + pageSize - 1) / pageSize;
    }

    private <T> List<T> paginate(List<T> values, int page, int pageSize) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        int from = page * pageSize;
        if (from >= values.size()) {
            return List.of();
        }
        int to = Math.min(values.size(), from + pageSize);
        return values.subList(from, to);
    }

    private String normalizeGroup(String group) {
        if (group == null || group.isBlank()) {
            return "admin+";
        }

        String normalized = group.toLowerCase(Locale.ROOT);
        if ("admin".equals(normalized)) {
            return "admin+";
        }
        return normalized;
    }

    private List<String> extractCategories(String backendName, List<String> roots, List<String> backendPaths) {
        List<String> categories = new ArrayList<>();
        for (String root : roots) {
            String category = configService.resolveCategory(backendName, root, backendPaths);
            if (!categories.contains(category)) {
                categories.add(category);
            }
        }
        categories.sort(String.CASE_INSENSITIVE_ORDER);
        if (categories.remove("general")) {
            categories.add(0, "general");
        }
        return categories;
    }

    private String normalizeCategory(String category) {
        if (category == null || category.isBlank()) {
            return "general";
        }
        return category.trim().toLowerCase(Locale.ROOT);
    }

    private List<String> categoryPaths(String backendName, String category) {
        List<String> paths = new ArrayList<>();
        List<String> backendPaths = new ArrayList<>(configService.getBackendConfig(backendName).getCommandPaths());
        for (String path : backendPaths) {
            if (configService.resolveCategory(backendName, path, backendPaths).equals(category)) {
                paths.add(path);
            }
        }
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        return paths;
    }

    private String nextGroupForPaths(String backendName, List<String> paths) {
        if (paths == null || paths.isEmpty()) {
            return "admin+";
        }
        paths.sort(String.CASE_INSENSITIVE_ORDER);
        String seedPath = paths.get(0);
        String current = configService.getBackendConfig(backendName).getGroupForPath(seedPath);
        return commandRegistry.nextGroup(backendName, current);
    }
}
