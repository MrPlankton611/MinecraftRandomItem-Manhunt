package me.shamgar;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Counts the kills of a round and announces them from the second one on. The player with the most kills glows until
 * they die or someone overtakes them. Everyone has one life, so all kills of a round are one streak.
 */
public class KillStreaks implements Listener {

    private static final int FIRST = 2; // kills for the first announcement, and to glow
    private static final String[] NAMES = {"§e§lDOUBLE KILL", "§6§lTRIPLE KILL", "§c§lRAMPAGE", "§4§lUNSTOPPABLE"};

    private final McManhunt plugin;
    private final Map<UUID, Integer> kills = new HashMap<>();
    private UUID leader; // who glows, or null

    public KillStreaks(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** For the end of a round. */
    public void clear() {
        kills.clear();
        leader = null;
        Bukkit.getOnlinePlayers().forEach(player -> player.setGlowing(false));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.getLobbyManager().isGameRunning() || plugin.getLobbyManager().isDecided()) return;
        Player victim = event.getEntity(), killer = victim.getKiller();
        if (killer != null && killer != victim) {
            int count = kills.merge(killer.getUniqueId(), 1, Integer::sum);
            if (count >= FIRST) announce(killer, count);
        }
        updateLater();
    }

    private void announce(Player killer, int count) {
        String name = NAMES[Math.min(count - FIRST, NAMES.length - 1)];
        plugin.announce(name, "§f" + killer.getName() + " §7(" + count + " kills)", Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f + 0.1f * Math.min(count, 6));
        // Small, because the next one may already be attacking
        killer.showTitle(Title.title(Component.empty(), Component.text(name),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1200), Duration.ofMillis(300))));
    }

    /** The glow is saved with the player, so it must be off when they leave. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        event.getPlayer().setGlowing(false);
        updateLater();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        event.getPlayer().setGlowing(false); // the server may have crashed
        updateLater();
    }

    /** One tick later, when who died or left is really gone. */
    private void updateLater() {
        if (!kills.isEmpty()) Bukkit.getScheduler().runTask(plugin, this::update);
    }

    private void update() {
        Player best = leader == null ? null : Bukkit.getPlayer(leader);
        if (best != null && !isPlaying(best)) {
            best.setGlowing(false);
            best = null;
        }
        Player old = best;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isPlaying(player) && count(player) >= FIRST && (best == null || count(player) > count(best))) best = player;
        }
        leader = best == null ? null : best.getUniqueId();
        if (best == old) return;
        if (old != null) old.setGlowing(false);
        best.setGlowing(true);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(Component.text(player == best ? "§6You have the most kills. §eNow everyone can see you glow!"
                    : "§6" + best.getName() + " §ehas the most kills and now glows!"));
        }
    }

    private int count(Player player) {
        return kills.getOrDefault(player.getUniqueId(), 0);
    }

    private boolean isPlaying(Player player) {
        return plugin.getLobbyManager().isGameRunning() && !plugin.getLobbyManager().isInLobby(player)
                && player.getGameMode() == GameMode.SURVIVAL && !player.isDead();
    }
}
