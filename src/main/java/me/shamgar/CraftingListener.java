package me.shamgar;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;

/**
 * Applies special enchantments to crafted spears and maces.
 */
public class CraftingListener implements Listener {

    private final McManhunt plugin;

    public CraftingListener(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Enchants the result slot, so it works for normal clicks and shift-clicks alike. */
    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result == null) return;
        EnchantmentUtil.applyBase(result);
        event.getInventory().setResult(result);
    }

    /** Rolled only when the item is really taken, so the preview can't be used to re-roll. */
    @EventHandler(ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        ItemStack result = event.getCurrentItem();
        if (result == null) return;
        EnchantmentUtil.rollMaceBonus(result, plugin.getRandom());
        event.setCurrentItem(result);
    }
}
