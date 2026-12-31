package me.shamgar;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The song everyone hears when someone gets a mace. The server owner puts it in the plugin folder as
 * mace_music.ogg; players get it with the resource pack. Whoever doesn't have it hears a music disc instead.
 */
public class MaceMusic {

    private static final Sound SONG = Sound.sound(
            Key.key("mcmanhunt", "mace_music"), Sound.Source.RECORD, 1000f, 1f);
    private static final Sound DISC = Sound.sound(
            Key.key("minecraft", "music_disc.pigstep"), Sound.Source.RECORD, 1000f, 1f);
    private static final Component CREDIT = Component.text(
            "§6♪ Now playing: §eChaos Construct §7© Azali §8(used with permission)");

    private final McManhunt plugin;
    private boolean inPack; // whether the pack has the song

    public MaceMusic(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** The song for the resource pack, or null if there is no usable one: then everyone gets the disc. */
    public byte[] load() {
        Path file = plugin.getDataFolder().toPath().resolve("mace_music.ogg");
        if (!Files.exists(file)) {
            plugin.getLogger().info("No mace_music.ogg in the plugin folder, a mace plays a music disc instead.");
            return null;
        }
        try {
            byte[] ogg = Files.readAllBytes(file);
            inPack = isOggVorbis(ogg);
            if (inPack) return ogg;
            plugin.getLogger().warning("mace_music.ogg is not an Ogg Vorbis file (renaming an mp3 or m4a is"
                    + " not enough, it has to be converted). A mace plays a music disc instead.");
        } catch (IOException e) {
            plugin.getLogger().warning("Could not read mace_music.ogg, a music disc plays instead: " + e);
        }
        return null;
    }

    /** Plays the music for everyone, from the start. */
    public void play() {
        stop();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean hasSong = inPack && plugin.getServerPack().has(player);
            // From a fixed place, because a sound on the player ends when they die. It is so far up and so loud that
            // it is the same everywhere.
            Location at = player.getLocation();
            player.playSound(hasSong ? SONG : DISC, at.getX(), at.getY() + 1000, at.getZ());
            if (hasSong) player.sendMessage(CREDIT);
        }
    }

    public void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.stopSound(SoundStop.namedOnSource(SONG.name(), SONG.source()));
            player.stopSound(SoundStop.namedOnSource(DISC.name(), DISC.source()));
        }
    }

    static boolean isOggVorbis(byte[] data) {
        // The first page starts with "OggS" and holds only the codec's header
        String start = new String(data, 0, Math.min(data.length, 64), StandardCharsets.ISO_8859_1);
        return start.startsWith("OggS") && start.contains("\u0001vorbis");
    }
}
