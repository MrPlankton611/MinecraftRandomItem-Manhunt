package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.menu.TrackMenu;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** /track opens the menu, /track <player> and /track stop do the same as clicking in it. */
public class TrackCommand implements CommandExecutor {

    private final McManhunt plugin;

    public TrackCommand(McManhunt plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use this command.");
            return true;
        }

        if (args.length == 0) {
            new TrackMenu(plugin, player).open(player);
        } else if (args[0].equalsIgnoreCase("stop")) {
            TrackMenu.stop(plugin, player);
        } else {
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                player.sendMessage("§cPlayer not found: §f" + args[0]);
            } else {
                TrackMenu.track(plugin, player, target);
            }
        }
        return true;
    }
}
