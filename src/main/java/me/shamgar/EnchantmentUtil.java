package me.shamgar;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Enchantments for gear: guaranteed ones for spears and maces, random ones for everything handed out.
 */
public class EnchantmentUtil {

    /** Every kind of spear gets Lunge III, maces get Wind Burst I. Other items are left alone. */
    public static void applyBase(ItemStack item) {
        if (Tag.ITEMS_SPEARS.isTagged(item.getType())) {
            item.addUnsafeEnchantment(Enchantment.LUNGE, 3);
        } else if (item.getType() == Material.MACE) {
            item.addUnsafeEnchantment(Enchantment.WIND_BURST, 1);
        }
    }

    /** 1/100 chance for a crafted mace to also get Density V or Breach IV. */
    public static void rollMaceBonus(ItemStack item, Random random) {
        if (item.getType() != Material.MACE || random.nextInt(100) != 0) return;
        if (random.nextBoolean()) {
            item.addUnsafeEnchantment(Enchantment.DENSITY, 5);
        } else {
            item.addUnsafeEnchantment(Enchantment.BREACH, 4);
        }
    }

    /**
     * For gear handed out by the game: the guaranteed enchantments plus 1 to 3 random ones that fit
     * the item and each other, at random levels. No curses. Items that can't be enchanted are left alone.
     */
    public static void applyRandomEnchantments(ItemStack item, Random random) {
        applyBase(item);
        // Elytra are deliberately handed out half broken, so no Unbreaking or Mending on those
        if (item.getType() == Material.ELYTRA) return;

        List<Enchantment> options = new ArrayList<>();
        for (Enchantment enchantment : RegistryAccess.registryAccess().getRegistry(RegistryKey.ENCHANTMENT)) {
            if (!enchantment.isCursed() && enchantment.canEnchantItem(item)) options.add(enchantment);
        }
        Collections.shuffle(options, random);

        int remaining = 1 + random.nextInt(3);
        for (Enchantment enchantment : options) {
            if (remaining == 0) break;
            if (item.containsEnchantment(enchantment)
                    || item.getEnchantments().keySet().stream().anyMatch(enchantment::conflictsWith)) continue;
            item.addUnsafeEnchantment(enchantment, 1 + random.nextInt(enchantment.getMaxLevel()));
            remaining--;
        }
    }
}
