package me.shamgar;

import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.Bukkit;

/**
 * Utility class for enchantment operations.
 */
public class EnchantmentUtil {

    private static boolean hasLoggedEnchantments = false;

    /**
     * Helper method to get an enchantment by name, trying multiple approaches.
     * This handles differences in how enchantments are named across different Bukkit versions.
     */
    public static Enchantment getEnchantment(String name) {
        // Log all available enchantments once on first call
        if (!hasLoggedEnchantments) {
            hasLoggedEnchantments = true;
            Bukkit.getLogger().info("====== AVAILABLE ENCHANTMENTS ======");
            for (Enchantment ench : Enchantment.values()) {
                String key = ench.getKey() != null ? ench.getKey().toString() : "UNKNOWN";
                Bukkit.getLogger().info("  " + ench.getName() + " -> " + key);
            }
            Bukkit.getLogger().info("====== END ENCHANTMENTS ======");
        }

        // Try getByName first with original case
        Enchantment result = Enchantment.getByName(name);
        if (result != null) {
            Bukkit.getLogger().info("✓ Found enchantment by name: " + name);
            return result;
        }

        // Try getByName with lowercase
        result = Enchantment.getByName(name.toLowerCase());
        if (result != null) {
            Bukkit.getLogger().info("✓ Found enchantment by lowercase: " + name);
            return result;
        }

        // Try with minecraft: namespace
        try {
            NamespacedKey key = NamespacedKey.minecraft(name.toLowerCase());
            result = Enchantment.getByKey(key);
            if (result != null) {
                Bukkit.getLogger().info("✓ Found enchantment by minecraft namespace: " + name);
                return result;
            }
        } catch (Exception e) {
            Bukkit.getLogger().warning("Failed to lookup " + name + " with minecraft namespace: " + e.getMessage());
        }

        // Try matching by enchantment name substring
        for (Enchantment ench : Enchantment.values()) {
            if (ench.getName() != null && ench.getName().equalsIgnoreCase(name)) {
                Bukkit.getLogger().info("✓ Found enchantment by name match: " + name);
                return ench;
            }
            // Try matching key name
            if (ench.getKey() != null && ench.getKey().getKey().equalsIgnoreCase(name)) {
                Bukkit.getLogger().info("✓ Found enchantment by key match: " + name);
                return ench;
            }
        }

        Bukkit.getLogger().warning("✗ Could not find enchantment: " + name);
        return null;
    }
}

