package me.shamgar.menu;

import me.shamgar.McManhunt;
import me.shamgar.Teams.Mode;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Three buttons for what the own bot teammate does. In a round they are part of the compass menu. */
public class TeammateMenu extends Menu {

    private static final int FIRST = 3;

    private final McManhunt plugin;

    public TeammateMenu(McManhunt plugin, Player player) {
        super(1, Component.text("Your teammate"));
        this.plugin = plugin;
        addButtons(plugin, player, inventory, FIRST);
    }

    /** Puts the buttons into three slots, if the player can have a teammate. */
    static void addButtons(McManhunt plugin, Player player, Inventory inventory, int first) {
        Mode mode = plugin.getTeams().getMode(player.getUniqueId());
        if (mode == null) return;
        inventory.setItem(first, button(Material.IRON_SWORD, "§c§lTeammate: Fight", mode == Mode.FIGHT,
                "§7Fights whoever hits you", "§7and whoever you hit."));
        inventory.setItem(first + 1, button(Material.POPPY, "§a§lTeammate: Peaceful", mode == Mode.PEACEFUL,
                "§7Stays with you and helps,", "§7but never hits anyone."));
        inventory.setItem(first + 2, button(Material.RED_DYE, "§7§lTeammate: Off", mode == Mode.OFF,
                "§7Leaves the server. If you turn it on again,", "§7it plays from the next round on."));
    }

    private static ItemStack button(Material material, String name, boolean chosen, String... lines) {
        ItemStack item = icon(material, Component.text(name), Component.text(lines[0]), Component.text(lines[1]),
                Component.text(chosen ? "§a✔ Chosen" : "§bClick to choose"));
        if (chosen) item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    /** Handles a click on one of the buttons, 0 to 2. */
    static void choose(McManhunt plugin, Player player, int button) {
        if (plugin.getTeams().getMode(player.getUniqueId()) == null) return;
        Mode mode = Mode.values()[button];
        plugin.getTeams().setMode(player, mode);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        player.sendMessage(switch (mode) {
            case FIGHT -> "§aYour teammate now fights with you.";
            case PEACEFUL -> "§aYour teammate is now peaceful.";
            case OFF -> "§eYour teammate is off.";
        });
        // Inventories must not be closed while their click is still being handled
        Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
    }

    @Override
    protected void click(Player player, int slot, ClickType click) {
        if (slot >= FIRST && slot < FIRST + 3) choose(plugin, player, slot - FIRST);
    }
}
