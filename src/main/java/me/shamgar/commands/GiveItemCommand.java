package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.tasks.RandomItemTask;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/**
 * Command to give yourself a real drop of any item from the allowed items list.
 * Usage: /giveitem <material_name>
 * Example: /giveitem MACE
 */
public class GiveItemCommand implements CommandExecutor {

    private final McManhunt plugin;

    public GiveItemCommand(McManhunt plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {

        if (!(sender instanceof Player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        Player player = (Player) sender;

        if (!player.isOp()) {
            player.sendMessage("§cYou must be an operator to use this command.");
            return true;
        }

        if (args.length == 0) {
            player.sendMessage("§eUsage: §f/giveitem <material>");
            player.sendMessage("§eExample: §f/giveitem MACE");
            return true;
        }

        String materialName = args[0].toUpperCase();
        List<Material> allowedItems = plugin.getAllowedItems();

        // Check if the material is in the allowed items list
        Material mat = null;
        for (Material m : allowedItems) {
            if (m.name().equals(materialName)) {
                mat = m;
                break;
            }
        }

        if (mat == null) {
            player.sendMessage("§cMaterial §f" + materialName + " §cis not in the allowed items list or doesn't exist.");
            player.sendMessage("§eUse §f/giveitem help §eto see all allowed materials.");
            return true;
        }

        // Exactly what a real drop does, animation and effects included
        RandomItemTask.roll(plugin, player, mat);

        return true;
    }
}
