package com.hidecommands.paper.command;

import com.hidecommands.paper.gui.InventoryGuiService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;

public final class HideCommandsBackendCommand implements CommandExecutor, TabCompleter {

    private final InventoryGuiService inventoryGuiService;

    public HideCommandsBackendCommand(InventoryGuiService inventoryGuiService) {
        this.inventoryGuiService = inventoryGuiService;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("hidecommands.admin")) {
            sender.sendMessage(Component.text("[HideCommands] You do not have permission.", NamedTextColor.RED));
            return true;
        }

        if (command.getName().equalsIgnoreCase("hcstatus")) {
            inventoryGuiService.requestStatus(sender);
            return true;
        }

        boolean isPlayer = sender instanceof Player;
        Player player = isPlayer ? (Player) sender : null;

        if (args.length == 0 || args[0].equalsIgnoreCase("gui")) {
            if (!isPlayer) {
                sender.sendMessage(Component.text("[HideCommands] GUI can only be opened by a player.", NamedTextColor.RED));
                return true;
            }
            inventoryGuiService.openBackends(player);
            return true;
        }

        if (args[0].equalsIgnoreCase("status")) {
            inventoryGuiService.requestStatus(sender);
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            inventoryGuiService.requestReload(sender);
            return true;
        }

        if (!isPlayer) {
            sender.sendMessage(Component.text("[HideCommands] This subcommand requires a player.", NamedTextColor.RED));
            return true;
        }

        if (args[0].equalsIgnoreCase("chat")) {
            String[] chatArgs = args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new String[0];
            inventoryGuiService.handleChatCommand(player, chatArgs);
            return true;
        }

        if (args[0].equalsIgnoreCase("search")) {
            String query = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "";
            inventoryGuiService.applyCommandSearch(player, query);
            return true;
        }

        if (args[0].equalsIgnoreCase("input")) {
            String query = args.length > 1 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "";
            inventoryGuiService.applySearchInput(player, query);
            return true;
        }

        player.sendMessage(Component.text("[HideCommands] Usage: /hcgui [gui|status|reload|chat|search|input]", NamedTextColor.YELLOW));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("gui", "status", "reload", "chat", "search", "input");
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("chat")) {
            return List.of("main", "gui", "status", "reload", "search");
        }
        return List.of();
    }
}
