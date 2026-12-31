package me.shamgar.tasks;

import me.shamgar.McManhunt;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.WorldBorder;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerTrackerTask extends BukkitRunnable {

    private record Track(UUID target, String name, BossBar bar) {}

    private final McManhunt plugin;

    // tracker UUID -> who they track
    private final Map<UUID, Track> tracks = new HashMap<>();

    private static final double MAX_TRACK_DISTANCE = 1500.0; // matches world border

    public PlayerTrackerTask(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Whether the player is alive in the current round. Only such players can track and be tracked. */
    public boolean isPlaying(Player player) {
        Location round = plugin.getLobbyManager().getGameSpawn();
        // During the countdown before a round everyone is still in the lobby world
        return plugin.getLobbyManager().isGameRunning() && round != null
                && player.getWorld().equals(round.getWorld())
                && player.getGameMode() == GameMode.SURVIVAL && !player.isDead();
    }

    /** Who this player is tracking, or null. */
    public UUID getTarget(Player tracker) {
        Track track = tracks.get(tracker.getUniqueId());
        return track == null ? null : track.target();
    }

    public void startTracking(Player tracker, Player target) {
        // Remove old bossbar if re-tracking
        stopTracking(tracker);

        BossBar bar = Bukkit.createBossBar("§bTracking: §f" + target.getName(), BarColor.BLUE, BarStyle.SOLID);
        bar.addPlayer(tracker);
        Track track = new Track(target.getUniqueId(), target.getName(), bar);
        tracks.put(tracker.getUniqueId(), track);
        update(tracker, track);
    }

    public void stopTracking(Player tracker) {
        Track track = tracks.remove(tracker.getUniqueId());
        if (track == null) return;
        track.bar().removeAll();
        // Compasses point to the world spawn again
        tracker.setCompassTarget(tracker.getWorld().getSpawnLocation());
    }

    public void stopAll() {
        for (Track track : tracks.values()) track.bar().removeAll();
        tracks.clear();
    }

    @Override
    public void run() {
        // Iterate over a copy, because lost targets are removed on the way
        for (Map.Entry<UUID, Track> entry : Map.copyOf(tracks).entrySet()) {
            Player tracker = Bukkit.getPlayer(entry.getKey());
            if (tracker == null) {
                // Tracker went offline, clean up
                entry.getValue().bar().removeAll();
                tracks.remove(entry.getKey());
            } else {
                update(tracker, entry.getValue());
            }
        }
    }

    private void update(Player tracker, Track track) {
        if (!isPlaying(tracker)) {
            stopTracking(tracker);
            return;
        }
        Player target = Bukkit.getPlayer(track.target());
        if (target == null || !isPlaying(target)) {
            stopTracking(tracker);
            tracker.sendMessage("§c" + track.name() + " is no longer in the round. §7Your compass stopped tracking.");
            return;
        }

        // Moves the point that all normal compasses of this player show. Nothing is written to the
        // items, so a held compass doesn't bob. Repeated, because a respawn resets it.
        tracker.setCompassTarget(aim(tracker.getLocation(), target.getLocation()));

        double distance = tracker.getLocation().distance(target.getLocation());
        BossBar bar = track.bar();
        bar.setTitle("§bTracking: §f" + track.name() + " §7| §e" + (int) distance + "m away");
        // Color based on distance
        bar.setColor(distance < 50 ? BarColor.RED : distance < 150 ? BarColor.YELLOW : BarColor.BLUE);
        // Progress bar: full when close, empty when far
        bar.setProgress(Math.clamp(1.0 - distance / MAX_TRACK_DISTANCE, 0.0, 1.0));
    }

    /**
     * Where the compass has to point. Clients replace a point outside the world border with the center
     * of the border, so for a target out there this takes a nearer point in the same direction.
     */
    private static Location aim(Location from, Location target) {
        WorldBorder border = target.getWorld().getWorldBorder();
        Location aim = target.clone();
        for (int i = 0; i < 6 && !border.isInside(aim); i++) {
            aim.add(from).multiply(0.5);
        }
        return aim;
    }
}
