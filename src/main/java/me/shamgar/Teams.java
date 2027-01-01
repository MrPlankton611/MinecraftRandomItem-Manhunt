package me.shamgar;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Players with a bot as a teammate. The two can't hurt each other, may pick up each other's items and win together.
 * The bots themselves come from another plugin, which registers them here and asks for the mode the player has chosen.
 */
public class Teams {

    /** What a player wants their bot to do. */
    public enum Mode { FIGHT, PEACEFUL, OFF }

    private final NamespacedKey key;
    private final Map<UUID, Mode> modes = new HashMap<>(); // of everyone who can have a teammate
    private final Map<UUID, UUID> partners = new HashMap<>(); // in both directions

    public Teams(McManhunt plugin) {
        key = new NamespacedKey(plugin, "teammate_mode");
    }

    /** Lets a player have a teammate. What they chose the last time is saved with the player. */
    public void offer(Player player) {
        if (modes.containsKey(player.getUniqueId())) return;
        String saved = player.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        Mode mode = Mode.FIGHT;
        for (Mode each : Mode.values()) if (each.name().equals(saved)) mode = each;
        modes.put(player.getUniqueId(), mode);
    }

    /** The mode of a player's teammate, or null if the player can't have one. */
    public Mode getMode(UUID player) {
        return modes.get(player);
    }

    public void setMode(Player player, Mode mode) {
        modes.put(player.getUniqueId(), mode);
        player.getPersistentDataContainer().set(key, PersistentDataType.STRING, mode.name());
    }

    /** Stays valid when the bot is gone, so its player can still pick up what it has left behind. */
    public void join(UUID player, UUID bot) {
        partners.put(player, bot);
        partners.put(bot, player);
    }

    public boolean areTeammates(UUID one, UUID other) {
        return other.equals(partners.get(one));
    }

    /** The teammate if there is one who is online, or null. */
    public Player getTeammate(Player player) {
        UUID partner = partners.get(player.getUniqueId());
        return partner == null ? null : Bukkit.getPlayer(partner);
    }
}
