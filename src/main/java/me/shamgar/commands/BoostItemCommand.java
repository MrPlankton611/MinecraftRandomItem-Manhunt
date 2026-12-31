package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.menu.BoostMenu;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /boostitem opens the boost menu, /boostitem <MATERIAL> boosts an item right away. */
public class BoostItemCommand implements CommandExecutor {

    private final McManhunt plugin;

    public BoostItemCommand(McManhunt plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        if (args.length == 0) {
            new BoostMenu(plugin, player).open(player);
            return true;
        }

        String input = String.join(" ", args);
        Material mat = Material.matchMaterial(input); // also takes "diamond sword" and "minecraft:diamond_sword"
        if (mat == null) {
            player.sendMessage("§cUnknown item: " + input + "§c. Use §e/boostitem §cto pick one from the menu.");
        } else if (!mat.isItem() || !plugin.getAllowedItems().contains(mat)) {
            // Only items that can be rolled can be boosted
            player.sendMessage("§c" + mat.name() + " is not in the random item list.");
        } else {
            BoostMenu.boost(plugin, player, mat);
        }
        return true;
    }
}
