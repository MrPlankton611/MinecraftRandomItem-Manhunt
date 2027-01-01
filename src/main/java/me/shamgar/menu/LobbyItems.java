package me.shamgar.menu;

import me.shamgar.McManhunt;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

/** The hotbar items that open the boost, teammate and admin menus. They only exist in the lobby and can't be moved. */
public class LobbyItems implements Listener {

    private static final int TEAMMATE_SLOT = 0; // only for players who can have one
    private static final int BOOST_SLOT = 4;
    private static final int ADMIN_SLOT = 8;

    private final McManhunt plugin;
    private final NamespacedKey key;
    private final ItemStack teammate;
    private final ItemStack boost;
    private final ItemStack admin;

    public LobbyItems(McManhunt plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "lobby_item");
        teammate = tagged("teammate", Menu.icon(Material.COMPASS, Component.text("§b§lYour Teammate §7(click)"),
                Component.text("§7Let your bot fight, make it"),
                Component.text("§7peaceful, or turn it off.")));
        boost = tagged("boost", Menu.icon(Material.NETHER_STAR, Component.text("§b§lBoost Menu §7(click)"),
                Component.text("§7Choose the item you want to get"),
                Component.text("§7more often in the next round.")));
        admin = tagged("admin", Menu.icon(Material.COMMAND_BLOCK, Component.text("§c§lAdmin Menu §7(click)"),
                Component.text("§7Start or stop a round"), Component.text("§7and set the item timer.")));
        // Puts back what is missing: after /clear or a respawn, and when someone becomes operator (or no longer is)
        Bukkit.getScheduler().runTaskTimer(plugin, () -> Bukkit.getOnlinePlayers().forEach(this::check), 40L, 40L);
    }

    private ItemStack tagged(String name, ItemStack item) {
        item.editMeta(meta -> meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, name));
        return item;
    }

    /** "teammate", "boost", "admin", or null for every other item. */
    private String nameOf(ItemStack item) {
        return item == null || item.isEmpty() ? null : item.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private boolean isOurs(ItemStack item) {
        return nameOf(item) != null;
    }

    private void check(Player player) {
        PlayerInventory inventory = player.getInventory();
        if (plugin.getLobbyManager().isInLobby(player)) {
            boolean hasAdmin = "admin".equals(nameOf(inventory.getItem(ADMIN_SLOT)));
            boolean hasTeammate = "teammate".equals(nameOf(inventory.getItem(TEAMMATE_SLOT)));
            if (!"boost".equals(nameOf(inventory.getItem(BOOST_SLOT))) || hasAdmin != player.isOp() || hasTeammate != mayHaveTeammate(player)) give(player);
        } else if (!player.getWorld().equals(Bukkit.getWorlds().get(0))) {
            // Operators building in the lobby in creative keep theirs, but none may get into a round
            remove(player);
        }
    }

    private boolean mayHaveTeammate(Player player) {
        return plugin.getTeams().getMode(player.getUniqueId()) != null;
    }

    private void remove(Player player) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (isOurs(inventory.getItem(slot))) inventory.setItem(slot, null);
        }
        if (isOurs(player.getItemOnCursor())) player.setItemOnCursor(null);
    }

    /** Puts the lobby items into their slots. Other items in there move to a free slot. */
    public void give(Player player) {
        remove(player);
        if (mayHaveTeammate(player)) place(player, TEAMMATE_SLOT, teammate);
        place(player, BOOST_SLOT, boost);
        if (player.isOp()) place(player, ADMIN_SLOT, admin);
    }

    private void place(Player player, int slot, ItemStack item) {
        PlayerInventory inventory = player.getInventory();
        ItemStack old = inventory.getItem(slot);
        inventory.setItem(slot, item.clone());
        if (old == null) return;
        for (ItemStack left : inventory.addItem(old).values()) player.getWorld().dropItem(player.getLocation(), left);
    }

    // Clicks into the air count as cancelled from the start, so this must not ignore cancelled events
    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        String name = nameOf(event.getItem());
        if (name == null || event.getAction() == Action.PHYSICAL) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!plugin.getLobbyManager().isInLobby(player)) return;
        // One click can fire this more than once
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu) return;
        if (name.equals("boost")) {
            new BoostMenu(plugin, player).open(player);
        } else if (name.equals("teammate")) {
            new TeammateMenu(plugin, player).open(player);
        } else {
            new AdminMenu(plugin).open(player);
        }
    }

    /** Not into item frames and the like. */
    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (isOurs(event.getPlayer().getInventory().getItem(event.getHand()))) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        Player player = (Player) event.getWhoClicked();
        if (!plugin.getLobbyManager().isInLobby(player)) return;
        // A number key swaps the clicked slot with that hotbar slot
        boolean swapsOurs = event.getClick() == ClickType.NUMBER_KEY
                && isOurs(player.getInventory().getItem(event.getHotbarButton()));
        if (swapsOurs || isOurs(event.getCurrentItem()) || isOurs(event.getCursor())) event.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (!isOurs(event.getItemDrop().getItemStack())) return;
        if (plugin.getLobbyManager().isInLobby(event.getPlayer())) {
            event.setCancelled(true);
        } else {
            event.getItemDrop().remove();
        }
    }

    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (isOurs(event.getMainHandItem()) || isOurs(event.getOffHandItem())) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isOurs);
    }
}
