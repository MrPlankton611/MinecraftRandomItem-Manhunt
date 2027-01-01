package me.shamgar;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Music for the whole server: a song when someone gets a mace or a netherite sword, and a short part of a song when
 * someone hits a player with one of those weapons. Once only two players or teams are left there is just the final
 * song, which any hit starts. There is never more than one song at a time.
 * The server owner puts the songs in the music folder of the plugin, named like "mace - Artist - Title.ogg" (the full
 * song) and "mace hit 1 - Artist - Title.ogg" (a part); players get them with the resource pack. Whoever doesn't have
 * them hears a music disc instead.
 */
public class BattleMusic implements Listener {

    public enum Theme {
        // In this order: a full song is only replaced by one of a later theme
        SWORD("creator"), MACE("pigstep"), FINAL("precipice");

        private final Sound disc;
        private final List<Song> full = new ArrayList<>(), parts = new ArrayList<>();

        Theme(String disc) {
            this.disc = sound(Key.key("minecraft", "music_disc." + disc));
        }
    }

    private record Song(Sound sound, Component credit, int ticks) {}

    private static final Pattern NAME = Pattern.compile("(mace|sword|final)( hit \\d+)? - (.+?) - (.+)\\.ogg");

    /** Silence after a song before a hit can start the next one. */
    private static final int PAUSE = 30 * 20;

    // How long discs play if there are no songs
    private static final int DISC = 120 * 20, DISC_PART = 15 * 20;

    private final McManhunt plugin;
    private Theme playing; // null if there is no music
    private boolean playingFull;
    private Song last; // the latest part, so that the same one doesn't come twice in a row
    private int quietUntil; // server tick
    private BukkitTask end;

    public BattleMusic(McManhunt plugin) {
        this.plugin = plugin;
    }

    private static Sound sound(Key key) {
        return Sound.sound(key, Sound.Source.RECORD, 1000f, 1f);
    }

    /** Reads the songs. Returns them for the resource pack, by the name of their sound. */
    public Map<String, byte[]> load() {
        for (Theme theme : Theme.values()) {
            theme.full.clear();
            theme.parts.clear();
        }
        Map<String, byte[]> songs = new LinkedHashMap<>();
        Path folder = plugin.getDataFolder().toPath().resolve("music");
        try {
            Files.createDirectories(folder);
            List<Path> files;
            try (Stream<Path> list = Files.list(folder)) {
                files = list.sorted().toList();
            }
            for (Path file : files) {
                Matcher name = NAME.matcher(file.getFileName().toString());
                byte[] ogg = name.matches() ? read(file) : new byte[0];
                int ticks = ticks(ogg);
                if (ticks <= 0) {
                    plugin.getLogger().warning("Can't use music/" + file.getFileName() + ". It has to be an Ogg Vorbis file (renaming"
                            + " an mp3 is not enough) with a name like \"mace - Artist - Title.ogg\" or \"sword hit 1 - Artist - Title.ogg\".");
                    continue;
                }
                String key = "music_" + songs.size();
                songs.put(key, ogg);
                Theme theme = Theme.valueOf(name.group(1).toUpperCase(Locale.ROOT));
                (name.group(2) == null ? theme.full : theme.parts).add(new Song(sound(Key.key("mcmanhunt", key)), Component.text(
                        "§6♪ Now playing: §e" + name.group(4) + " §7© " + name.group(3)), ticks));
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read the music folder: " + e);
        }
        return songs;
    }

    private byte[] read(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read music/" + file.getFileName() + ": " + e);
            return new byte[0]; // the other songs still work
        }
    }

    /** Someone got the weapon: its song. A running song isn't started again. */
    public void got(Theme theme) {
        if (plugin.getLobbyManager().isFinal()) return;
        if (playing != null && playingFull && playing.compareTo(theme) >= 0) return;
        start(theme, true);
    }

    /** Someone was hit: a part of a song of the weapon or the whole final song, unless there was music a moment ago. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        boolean last = plugin.getLobbyManager().isFinal();
        Object by = last && event.getDamager() instanceof Projectile projectile ? projectile.getShooter() : event.getDamager();
        if (!(event.getEntity() instanceof Player victim) || !(by instanceof Player attacker) || attacker == victim) return;
        if (event.getCause() == DamageCause.THORNS) return;
        // Blocked with a shield. What only costs yellow hearts still is a hit.
        if (event.getFinalDamage() - event.getDamage(DamageModifier.ABSORPTION) <= 0) return;
        if (last && playing != null && playing != Theme.FINAL) stop(); // what was left of an earlier song
        if (!plugin.getLobbyManager().isGameRunning() || playing != null || Bukkit.getCurrentTick() < quietUntil) return;
        if (last) {
            start(Theme.FINAL, true);
            return;
        }
        Material weapon = attacker.getInventory().getItemInMainHand().getType();
        if (weapon == Material.MACE) start(Theme.MACE, false);
        else if (weapon == Material.NETHERITE_SWORD) start(Theme.SWORD, false);
    }

    private void start(Theme theme, boolean full) {
        stop();
        Song song = pick(full ? theme.full : theme.parts);
        if (!full) last = song;
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean hasSong = song != null && plugin.getServerPack().has(player);
            // From a fixed place, because a sound on the player ends when they die. It is so far up and so loud that
            // it is the same everywhere.
            Location at = player.getLocation();
            player.playSound(hasSong ? song.sound : theme.disc, at.getX(), at.getY() + 1000, at.getZ());
            if (hasSong) player.sendMessage(song.credit);
        }
        playing = theme;
        playingFull = full;
        int ticks = song != null ? song.ticks : full ? DISC : DISC_PART;
        end = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            stop(); // the discs
            // What was left of an earlier song doesn't delay the final one
            if (theme == Theme.FINAL || !plugin.getLobbyManager().isFinal()) quietUntil = Bukkit.getCurrentTick() + PAUSE;
        }, ticks);
    }

    private Song pick(List<Song> songs) {
        List<Song> others = songs.stream().filter(song -> song != last).toList();
        if (others.isEmpty()) others = songs;
        return others.isEmpty() ? null : others.get(plugin.getRandom().nextInt(others.size()));
    }

    /** Ends the music if it is this one. */
    public void stop(Theme theme) {
        if (playing == theme) stop();
    }

    /** Only two players or teams are left: the next hit starts the final song, however long the last music is ago. */
    public void expectFinal() {
        quietUntil = 0;
    }

    /** Ends the music. The next hit may start it again. */
    public void stop() {
        quietUntil = 0;
        if (playing == null) return;
        end.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) {
            for (Song song : playingFull ? playing.full : playing.parts) stop(player, song.sound);
            stop(player, playing.disc);
        }
        playing = null;
    }

    private static void stop(Player player, Sound sound) {
        player.stopSound(SoundStop.namedOnSource(sound.name(), sound.source()));
    }

    /** Length of an Ogg Vorbis file, or 0 if it isn't one: the number of the last sample is in the last page, the rate in the first. */
    static int ticks(byte[] ogg) {
        String text = new String(ogg, StandardCharsets.ISO_8859_1);
        int lastPage = text.lastIndexOf("OggS");
        // The first page holds only the header of the codec
        if (!text.startsWith("OggS\0") || text.indexOf("\u0001vorbis") != 28 || lastPage < 44 || lastPage + 14 > ogg.length) return 0;
        ByteBuffer data = ByteBuffer.wrap(ogg).order(ByteOrder.LITTLE_ENDIAN);
        int rate = data.getInt(40);
        return rate <= 0 ? 0 : (int) (data.getLong(lastPage + 6) * 20 / rate);
    }
}
