package me.shamgar.menu;

import com.destroystokyo.paper.profile.PlayerProfile;
import me.shamgar.McManhunt;
import me.shamgar.tasks.PlayerTrackerTask;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.block.Action;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** The heads of everyone else who is alive in the round. A click makes the compass point to that player. */
public class TrackMenu extends Menu {

    private static final int MAX_HEADS = 45; // ponytail: the nearest 45 players, add pages if rounds get bigger

    private final McManhunt plugin;
    private final List<UUID> targets = new ArrayList<>(); // by slot
    private final int stopSlot;

    public TrackMenu(McManhunt plugin, Player player) {
        List<Player> opponents = opponents(plugin, player);
        int headRows = Math.max(1, (opponents.size() + 8) / 9);
        super(headRows + 1, Component.text("Track a player"));
        this.plugin = plugin;
        stopSlot = headRows * 9 + 4;

        UUID tracked = plugin.getPlayerTrackerTask().getTarget(player);
        for (Player opponent : opponents) {
            inventory.setItem(targets.size(), head(player, opponent, opponent.getUniqueId().equals(tracked)));
            targets.add(opponent.getUniqueId());
        }
        if (opponents.isEmpty()) {
            inventory.setItem(4, icon(Material.STRUCTURE_VOID, Component.text("§cNobody to track"),
                    Component.text("§7No other player is alive in this round.")));
        }
        if (tracked != null) {
            inventory.setItem(stopSlot, icon(Material.BARRIER, Component.text("§c§lStop tracking"),
                    Component.text("§7Your compass points to a player."),
                    Component.text("§7Click to turn that off.")));
        }
        TeammateMenu.addButtons(plugin, player, inventory, stopSlot + 2);
    }

    private static List<Player> opponents(McManhunt plugin, Player player) {
        PlayerTrackerTask tracker = plugin.getPlayerTrackerTask();
        if (!tracker.isPlaying(player)) return List.of();
        return Bukkit.getOnlinePlayers().stream()
                .filter(p -> !p.equals(player) && tracker.isPlaying(p))
                .<Player>map(p -> p)
                .sorted(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(player.getLocation())))
                .limit(MAX_HEADS).toList();
    }

    private static ItemStack head(Player viewer, Player opponent, boolean tracked) {
        int distance = (int) viewer.getLocation().distance(opponent.getLocation());
        ItemStack head = icon(Material.PLAYER_HEAD,
                Component.text((tracked ? "§a§l" : "§e§l") + opponent.getName()),
                Component.text("§7Distance: §f" + distance + "m"),
                Component.text(tracked ? "§a✔ You are tracking this player" : "§bClick to track"));
        // The skin of an online player is already known. Bots have none, and asking Mojang for it would be pointless.
        PlayerProfile profile = opponent.getPlayerProfile();
        head.editMeta(SkullMeta.class, meta -> {
            if (profile.hasTextures()) meta.setPlayerProfile(profile);
            if (tracked) meta.setEnchantmentGlintOverride(true);
        });
        return head;
    }

    /** The compass everyone gets at the start of a round. */
    public static ItemStack compass() {
        return icon(Material.COMPASS, Component.text("§b§lPlayer Tracker"),
                Component.text("§7Right-click to choose a player to track."));
    }

    @Override
    public void open(Player player) {
        if (!plugin.getPlayerTrackerTask().isPlaying(player)) {
            player.sendMessage("§cYou can only track players while you are alive in a round.");
            return;
        }
        super.open(player);
    }

    @Override
    protected void click(Player player, int slot, ClickType click) {
        if (slot < targets.size()) {
            // May have left since the menu was opened, track() handles that
            track(plugin, player, Bukkit.getPlayer(targets.get(slot)));
        } else if (slot == stopSlot && inventory.getItem(slot) != null) {
            stop(plugin, player);
        } else if (slot >= stopSlot + 2 && inventory.getItem(slot) != null) {
            TeammateMenu.choose(plugin, player, slot - stopSlot - 2);
            return;
        } else {
            return;
        }
        // Inventories must not be closed while their click is still being handled
        Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
    }

    /** Starts tracking if both players are alive in the round, and hands out a compass if there is none. */
    public static void track(McManhunt plugin, Player player, Player target) {
        PlayerTrackerTask tracker = plugin.getPlayerTrackerTask();
        if (!tracker.isPlaying(player)) {
            player.sendMessage("§cYou can only track players while you are alive in a round.");
            return;
        }
        if (player.equals(target)) {
            player.sendMessage("§cYou can't track yourself!");
            return;
        }
        if (target == null || !tracker.isPlaying(target)) {
            player.sendMessage("§cThat player is not alive in this round.");
            return;
        }

        boolean hasCompass = Arrays.stream(player.getInventory().getContents())
                .anyMatch(item -> item != null && item.getType() == Material.COMPASS);
        if (!hasCompass) {
            // With a full inventory it lands at the player's feet, and only they can pick it up
            for (ItemStack left : player.getInventory().addItem(compass()).values()) {
                plugin.protectDroppedItem(player.getWorld().dropItem(player.getLocation(), left), player.getUniqueId(), 0L);
            }
        }

        tracker.startTracking(player, target);
        player.playSound(player.getLocation(), Sound.ITEM_LODESTONE_COMPASS_LOCK, 1.0f, 1.2f);
        player.sendMessage("§aNow tracking §f" + target.getName() + "§a! Your compass points to them.");
    }

    public static void stop(McManhunt plugin, Player player) {
        if (plugin.getPlayerTrackerTask().getTarget(player) == null) {
            player.sendMessage("§cYou are not tracking anyone.");
            return;
        }
        plugin.getPlayerTrackerTask().stopTracking(player);
        player.playSound(player.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.6f, 1.5f);
        player.sendMessage("§cStopped tracking.");
    }

    /** Opens the menu when a player in the round right-clicks with any compass. */
    public static class CompassListener implements Listener {

        private final McManhunt plugin;

        public CompassListener(McManhunt plugin) {
            this.plugin = plugin;
        }

        // Clicks into the air count as cancelled from the start, so this must not ignore cancelled events
        @EventHandler
        public void onInteract(PlayerInteractEvent event) {
            Player player = event.getPlayer();
            // One click can fire this several times (both hands, block and air): the rest of it does nothing
            if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof TrackMenu) {
                event.setCancelled(true);
                return;
            }
            if (!event.getAction().isRightClick() || event.getMaterial() != Material.COMPASS) return;
            if (!plugin.getPlayerTrackerTask().isPlaying(player)) return;
            // Doors, chests and so on still work with the compass in the hand
            if (event.getAction() == Action.RIGHT_CLICK_BLOCK && !player.isSneaking()
                    && event.getClickedBlock().getType().isInteractable()) return;
            event.setCancelled(true);
            new TrackMenu(plugin, player).open(player);
        }
    }
}
