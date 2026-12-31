package me.shamgar.menu;

import me.shamgar.McManhunt;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;

/** Starts and stops rounds and sets the item timer. The buttons run the commands, so the rules are only there. */
public class AdminMenu extends Menu {

    private static final int START = 3;
    private static final int STOP = 5;
    private static final int CLOCK = 22;
    private static final int MAX_SECONDS = 3600;
    // Slot -> seconds
    private static final Map<Integer, Integer> STEPS = Map.of(18, -30, 19, -10, 20, -5, 21, -1, 23, 1, 24, 5, 25, 10, 26, 30);
    private static final Map<Integer, Integer> PRESETS = Map.of(29, 15, 30, 30, 32, 60, 33, 120);

    // The interval that was clicked together but not set yet. Shared by all admins, and independent of
    // the menu being open, so closing it doesn't lose the change.
    private static Integer pending;
    private static BukkitTask applyTask;

    private final McManhunt plugin;

    public AdminMenu(McManhunt plugin) {
        super(4, Component.text("Manhunt Admin"));
        this.plugin = plugin;
        STEPS.forEach((slot, step) -> inventory.setItem(slot, icon(
                step < 0 ? Material.RED_STAINED_GLASS_PANE : Material.LIME_STAINED_GLASS_PANE,
                Component.text(step < 0 ? "§c§l" + step + "s" : "§a§l+" + step + "s"),
                Component.text("§7Change the item timer"))));
        PRESETS.forEach((slot, seconds) -> inventory.setItem(slot, icon(Material.PAPER,
                Component.text("§b§l" + seconds + " seconds"), Component.text("§7Set the item timer to this"))));
        refresh();
    }

    @Override
    public void open(Player player) {
        if (!player.isOp()) {
            player.sendMessage("§cYou must be an operator to use this.");
            return;
        }
        super.open(player);
        // Keep it up to date until nobody looks at it anymore
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (inventory.getViewers().isEmpty()) {
                task.cancel();
            } else {
                refresh();
            }
        }, 20L, 20L);
    }

    private int seconds() {
        return pending != null ? pending : (int) (plugin.getItemIntervalTicks() / 20L);
    }

    private void refresh() {
        boolean running = plugin.getLobbyManager().isGameRunning();
        int percent = plugin.getArenaManager().percentGenerated();
        if (running) {
            inventory.setItem(START, icon(Material.GRAY_CONCRETE, Component.text("§7§lStart round"),
                    Component.text("§eA round is already running.")));
            inventory.setItem(STOP, icon(Material.RED_CONCRETE, Component.text("§c§lStop round"),
                    Component.text("§7Ends the round for everyone"), Component.text("§7and returns them to the lobby.")));
        } else {
            int filled = percent / 10;
            inventory.setItem(START, icon(Material.LIME_CONCRETE, Component.text("§a§lStart round"),
                    Component.text("§7Next world: §a" + "■".repeat(filled) + "§8" + "■".repeat(10 - filled) + " §f" + percent + "%"),
                    Component.text(percent < 100 ? "§eStarting now may lag a little." : "§aThe map is ready!")));
            inventory.setItem(STOP, icon(Material.GRAY_CONCRETE, Component.text("§7§lStop round"),
                    Component.text("§eNo round is running.")));
        }
        inventory.setItem(CLOCK, icon(Material.CLOCK, Component.text("§6§lItem timer: §f" + seconds() + "s"),
                Component.text("§7Everyone gets a random item"), Component.text("§7every §f" + seconds() + " §7seconds."),
                Component.text(pending != null ? "§eSaving..." : "§aSaved")));
    }

    @Override
    protected void click(Player player, int slot, ClickType click) {
        // Two fast clicks arrive as two normal ones plus a double click, which must not count again
        if (!click.isMouseClick() || click == ClickType.DOUBLE_CLICK) return;
        if (!player.isOp()) {
            player.sendMessage("§cYou must be an operator to use this.");
            Bukkit.getScheduler().runTask(plugin, () -> player.closeInventory());
            return;
        }

        if (slot == START) {
            command(player, "randomitem");
        } else if (slot == STOP) {
            command(player, "randomitem stop");
        } else if (STEPS.containsKey(slot)) {
            change(player, seconds() + STEPS.get(slot));
        } else if (PRESETS.containsKey(slot)) {
            change(player, PRESETS.get(slot));
        } else {
            return;
        }
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.0f);
    }

    /** Runs it right after this click: a command can teleport players, which closes their menus. */
    private void command(Player player, String command) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            player.performCommand(command);
            refresh();
        });
    }

    /** Sets the timer a second after the last click, because every change restarts the wait for the next item. */
    private void change(Player player, int seconds) {
        pending = Math.clamp(seconds, 1, MAX_SECONDS);
        refresh();
        if (applyTask != null) applyTask.cancel();
        applyTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            int chosen = pending;
            pending = null;
            applyTask = null;
            if (chosen * 20L != plugin.getItemIntervalTicks()) {
                // The console takes over if the admin has just left
                Bukkit.dispatchCommand(player.isOnline() ? player : Bukkit.getConsoleSender(), "randomitemtimer " + chosen);
            }
            refresh();
        }, 20L);
    }
}
