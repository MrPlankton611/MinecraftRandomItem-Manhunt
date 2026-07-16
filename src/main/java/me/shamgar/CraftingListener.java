package me.shamgar;

import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.HumanEntity;
import org.bukkit.Bukkit;

/**
 * Listens to crafting events and applies special enchantments to crafted spears and maces.
 */
public class CraftingListener implements Listener {

    private final McManhunt plugin;

    public CraftingListener(McManhunt plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onCraftItem(CraftItemEvent event) {
        try {
            ItemStack result = event.getRecipe().getResult();

            Bukkit.getLogger().info("[CraftListener] Craft event detected for: " + result.getType().name());

            // Check if the crafted item is a spear or mace
            if (result.getType().name().equals("SPEAR")) {
                Bukkit.getLogger().info("[CraftListener] Detected SPEAR crafting!");
                HumanEntity crafter = event.getWhoClicked();

                // Try immediate application first
                applySpearEnchantments(crafter);

                // Also schedule for next tick as backup
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    Bukkit.getLogger().info("[CraftListener] Running scheduled spear enchantment task");
                    applySpearEnchantments(crafter);
                }, 2L);

            } else if (result.getType() == Material.MACE) {
                Bukkit.getLogger().info("[CraftListener] Detected MACE crafting!");
                HumanEntity crafter = event.getWhoClicked();

                // Try immediate application first
                applyMaceEnchantments(crafter);

                // Also schedule for next tick as backup
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    Bukkit.getLogger().info("[CraftListener] Running scheduled mace enchantment task");
                    applyMaceEnchantments(crafter);
                }, 2L);
            }
        } catch (Exception e) {
            Bukkit.getLogger().warning("[CraftListener] Error in onCraftItem: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Finds and applies Lunge III to a spear in the given player.
     */
    private void applySpearEnchantments(HumanEntity player) {
        Bukkit.getLogger().info("[CraftListener] applySpearEnchantments called for " + player.getName());
        try {
            org.bukkit.inventory.Inventory inventory = player.getInventory();
            Bukkit.getLogger().info("[CraftListener] Inventory size: " + inventory.getSize());

            int foundCount = 0;
            for (int i = 0; i < inventory.getSize(); i++) {
                ItemStack item = inventory.getItem(i);
                if (item != null && item.getType().name().equals("SPEAR")) {
                    foundCount++;
                    Bukkit.getLogger().info("[CraftListener] Found spear #" + foundCount + " at slot " + i);

                    try {
                        ItemMeta meta = item.getItemMeta();
                        if (meta == null) {
                            Bukkit.getLogger().warning("[CraftListener] ItemMeta is null for spear!");
                            try {
                                meta = Bukkit.getItemFactory().getItemMeta(item.getType());
                            } catch (Exception e) {
                                Bukkit.getLogger().warning("[CraftListener] Could not create ItemMeta: " + e.getMessage());
                            }
                        }

                        if (meta != null) {
                            Enchantment lunge = EnchantmentUtil.getEnchantment("LUNGE");
                            Bukkit.getLogger().info("[CraftListener] Lunge enchantment lookup result: " + (lunge != null ? "FOUND" : "NULL"));

                            if (lunge != null) {
                                boolean hasLunge = meta.hasEnchant(lunge);
                                Bukkit.getLogger().info("[CraftListener] Spear already has lunge: " + hasLunge);

                                if (!hasLunge) {
                                    meta.addEnchant(lunge, 3, true);
                                    item.setItemMeta(meta);
                                    Bukkit.getLogger().info("[CraftListener] ✓✓✓ SUCCESS: Applied Lunge III to spear!");
                                    return;
                                }
                            } else {
                                Bukkit.getLogger().warning("[CraftListener] Lunge enchantment is NULL - enchantment not found on server!");
                            }
                        }
                    } catch (Exception e) {
                        Bukkit.getLogger().warning("[CraftListener] Error applying enchantment to spear: " + e.getMessage());
                        e.printStackTrace();
                    }
                }
            }

            if (foundCount == 0) {
                Bukkit.getLogger().warning("[CraftListener] No spears found in inventory!");
            }
        } catch (Exception e) {
            Bukkit.getLogger().warning("[CraftListener] Failed to apply spear enchantments: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Finds and applies Wind Burst I to a mace in the given player, with 1/100 chance for special enchantments.
     */
    private void applyMaceEnchantments(HumanEntity player) {
        Bukkit.getLogger().info("[CraftListener] applyMaceEnchantments called for " + player.getName());
        try {
            org.bukkit.inventory.Inventory inventory = player.getInventory();
            Bukkit.getLogger().info("[CraftListener] Inventory size: " + inventory.getSize());

            int foundCount = 0;
            for (int i = 0; i < inventory.getSize(); i++) {
                ItemStack item = inventory.getItem(i);
                if (item != null && item.getType() == Material.MACE) {
                    foundCount++;
                    Bukkit.getLogger().info("[CraftListener] Found mace #" + foundCount + " at slot " + i);

                    try {
                        ItemMeta meta = item.getItemMeta();
                        if (meta == null) {
                            Bukkit.getLogger().warning("[CraftListener] ItemMeta is null for mace!");
                            meta = Bukkit.getItemFactory().getItemMeta(Material.MACE);
                        }

                        if (meta != null) {
                            Enchantment windBurst = EnchantmentUtil.getEnchantment("WIND_BURST");
                            Bukkit.getLogger().info("[CraftListener] Wind Burst enchantment lookup result: " + (windBurst != null ? "FOUND" : "NULL"));

                            if (windBurst != null) {
                                boolean hasWindBurst = meta.hasEnchant(windBurst);
                                Bukkit.getLogger().info("[CraftListener] Mace already has wind burst: " + hasWindBurst);

                                if (!hasWindBurst) {
                                    Enchantment density = EnchantmentUtil.getEnchantment("DENSITY");
                                    Enchantment breach = EnchantmentUtil.getEnchantment("BREACH");

                                    // 1/100 chance for special enchantments
                                    if (plugin.getRandom().nextInt(100) == 0) {
                                        int specialChoice = plugin.getRandom().nextInt(2);
                                        if (specialChoice == 0 && density != null) {
                                            meta.addEnchant(windBurst, 1, true);
                                            meta.addEnchant(density, 5, true);
                                            Bukkit.getLogger().info("[CraftListener] ✓✓✓ SUCCESS: Applied Wind Burst I + Density V to mace!");
                                        } else if (specialChoice == 1 && breach != null) {
                                            meta.addEnchant(windBurst, 1, true);
                                            meta.addEnchant(breach, 4, true);
                                            Bukkit.getLogger().info("[CraftListener] ✓✓✓ SUCCESS: Applied Wind Burst I + Breach IV to mace!");
                                        } else {
                                            meta.addEnchant(windBurst, 1, true);
                                            Bukkit.getLogger().info("[CraftListener] ✓✓✓ SUCCESS: Applied Wind Burst I to mace (fallback)!");
                                        }
                                    } else {
                                        meta.addEnchant(windBurst, 1, true);
                                        Bukkit.getLogger().info("[CraftListener] ✓✓✓ SUCCESS: Applied Wind Burst I to mace!");
                                    }
                                    item.setItemMeta(meta);
                                    return;
                                }
                            } else {
                                Bukkit.getLogger().warning("[CraftListener] Wind Burst enchantment is NULL - enchantment not found on server!");
                            }
                        }
                    } catch (Exception e) {
                        Bukkit.getLogger().warning("[CraftListener] Error applying enchantment to mace: " + e.getMessage());
                        e.printStackTrace();
                    }
                }
            }

            if (foundCount == 0) {
                Bukkit.getLogger().warning("[CraftListener] No maces found in inventory!");
            }
        } catch (Exception e) {
            Bukkit.getLogger().warning("[CraftListener] Failed to apply mace enchantments: " + e.getMessage());
            e.printStackTrace();
        }
    }
}

