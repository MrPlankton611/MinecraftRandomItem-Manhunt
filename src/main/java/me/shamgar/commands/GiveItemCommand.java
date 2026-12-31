package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.EnchantmentUtil;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/**
 * Command to give any item from the allowed items list.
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

        // Create the item stack with appropriate quantity
        int quantity = 1;
        if (mat == Material.ENCHANTED_GOLDEN_APPLE) {
            quantity = 1;
        } else if (mat == Material.GOLDEN_APPLE) {
            quantity = 16;
        } else if (mat == Material.ELYTRA) {
            quantity = 1;
        } else {
            int maxStack = new ItemStack(mat).getMaxStackSize();
            quantity = Math.max(1, maxStack);
        }

        ItemStack item = new ItemStack(mat, quantity);

        // Same random enchantments as a real drop
        EnchantmentUtil.applyRandomEnchantments(item, plugin.getRandom());

        player.getInventory().addItem(item);
        player.sendMessage("§a§l✓ §r§7Given §f" + materialName + "§7 (x" + quantity + ")");

        return true;
    }
}
