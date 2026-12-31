package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.menu.AdminMenu;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Opens the admin menu. */
public class ManhuntCommand implements CommandExecutor {

    private final McManhunt plugin;

    public ManhuntCommand(McManhunt plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) {
            new AdminMenu(plugin).open(player); // checks for operator itself
        } else {
            sender.sendMessage("§eThe admin menu only opens for players. From here use §f/randomitem§e, "
                    + "§f/randomitem stop §eand §f/randomitemtimer <seconds>§e.");
        }
        return true;
    }
}
