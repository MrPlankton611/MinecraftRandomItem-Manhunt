package me.shamgar.menu;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Arrays;

/** A chest menu made of buttons. MenuListener makes sure nothing can be taken out of it or put into it. */
public abstract class Menu implements InventoryHolder {

    protected final Inventory inventory;

    protected Menu(int rows, Component title) {
        inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    /** Called when a player clicks a slot of this menu (not of their own inventory below it). */
    protected abstract void click(Player player, int slot, ClickType click);

    public void open(Player player) {
        player.openInventory(inventory);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    /** A button with a name and lore lines, shown without the usual italics and item details. */
    public static ItemStack icon(Material material, Component name, Component... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(plain(name));
        meta.lore(Arrays.stream(lore).map(Menu::plain).toList());
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    protected static Component plain(Component text) {
        return text.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
