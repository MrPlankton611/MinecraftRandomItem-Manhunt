package me.shamgar.commands;

import me.shamgar.McManhunt;
import me.shamgar.EnchantmentUtil;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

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

        // Apply enchantments to spears and maces
        applySpecialEnchantments(item, mat);

        player.getInventory().addItem(item);
        player.sendMessage("§a§l✓ §r§7Given §f" + materialName + "§7 (x" + quantity + ")");

        return true;
    }

    /**
     * Applies enchantments to spears and maces:
     * - Spears: Always get Lunge III
     * - Maces: Always get Wind Burst I, with 1/100 chance of getting Wind Burst I + Density V or Breach IV instead
     */
    private void applySpecialEnchantments(ItemStack item, Material mat) {
        try {
            // Check if material is SPEAR (only in 1.21+)
            if (mat.name().equals("SPEAR")) {
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    Enchantment lunge = EnchantmentUtil.getEnchantment("LUNGE");
                    if (lunge != null) {
                        meta.addEnchant(lunge, 3, true);
                        item.setItemMeta(meta);
                        plugin.getLogger().info("Applied Lunge III to given spear");
                    }
                }
            } else if (mat == Material.MACE) {
                ItemMeta meta = item.getItemMeta();
                if (meta != null) {
                    Enchantment windBurst = EnchantmentUtil.getEnchantment("WIND_BURST");
                    Enchantment density = EnchantmentUtil.getEnchantment("DENSITY");
                    Enchantment breach = EnchantmentUtil.getEnchantment("BREACH");

                    if (windBurst != null) {
                        // 1/100 chance for special enchantments
                        if (plugin.getRandom().nextInt(100) == 0) {
                            int specialChoice = plugin.getRandom().nextInt(2); // 0 = Density, 1 = Breach
                            if (specialChoice == 0 && density != null) {
                                // Wind Burst I + Density V
                                meta.addEnchant(windBurst, 1, true);
                                meta.addEnchant(density, 5, true);
                                plugin.getLogger().info("Applied Wind Burst I + Density V to given mace");
                            } else if (specialChoice == 1 && breach != null) {
                                // Wind Burst I + Breach IV
                                meta.addEnchant(windBurst, 1, true);
                                meta.addEnchant(breach, 4, true);
                                plugin.getLogger().info("Applied Wind Burst I + Breach IV to given mace");
                            } else {
                                // Fallback: just wind burst
                                meta.addEnchant(windBurst, 1, true);
                                plugin.getLogger().info("Applied Wind Burst I to given mace (fallback)");
                            }
                        } else {
                            // Normal: Just Wind Burst I
                            meta.addEnchant(windBurst, 1, true);
                            plugin.getLogger().info("Applied Wind Burst I to given mace");
                        }
                        item.setItemMeta(meta);
                    }
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to apply enchantments: " + e.getMessage());
            e.printStackTrace();
        }
    }
}

