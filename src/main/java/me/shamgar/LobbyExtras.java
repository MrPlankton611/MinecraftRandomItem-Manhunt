package me.shamgar;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The moving parts of the lobby: title, leaderboard and map status holograms, the spinning
 * item above the beacon, and the parkour.
 */
public class LobbyExtras implements Listener {

    private static final String TAG = "mh_lobby";
    private static final int SPIN_TICKS = 10;
    private static final TextColor[] MEDALS = {
            TextColor.color(0xFFD700), TextColor.color(0xD0D8E0), TextColor.color(0xCD7F32)};
    private static final Color PANEL = Color.fromARGB(120, 10, 30, 45);
    private static final Color CLEAR = Color.fromARGB(0, 0, 0, 0);

    private final McManhunt plugin;
    private Location spawn;
    private World world;
    private LobbyParkour parkour;
    private BukkitTask task;
    private int runs; // how often the task has done something

    private final List<Display> displays = new ArrayList<>();
    private final List<int[]> heldChunks = new ArrayList<>();
    private final Map<TextDisplay, Component> shownText = new HashMap<>();
    private List<Material> items;
    private float angle;

    private ItemDisplay item;
    private TextDisplay itemName;
    private TextDisplay leaderboard;
    private TextDisplay mapStatus;
    private TextDisplay parkourStart;
    private String shownScores; // what the leaderboard was last built from

    public LobbyExtras(McManhunt plugin) {
        this.plugin = plugin;
    }

    public LobbyParkour getParkour() {
        return parkour;
    }

    /** Call once the island has been built. The holograms are laid out for a player looking ahead at the spawn. */
    public void start(Location spawn) {
        this.spawn = spawn.clone();
        world = spawn.getWorld();
        items = plugin.getAllowedItems().stream().filter(m -> m.isItem() && !m.isAir()).toList();
        int cx = spawn.getBlockX();
        int cz = spawn.getBlockZ();

        // Keep the center and the parkour loaded: the displays are not saved, so they would be gone after an unload
        for (int x = (cx - 34) >> 4; x <= (cx + 32) >> 4; x++) {
            for (int z = (cz - 7) >> 4; z <= (cz + 34) >> 4; z++) {
                world.getChunkAt(x, z);
                if (world.addPluginChunkTicket(x, z, plugin)) heldChunks.add(new int[]{x, z});
            }
        }

        parkour = new LobbyParkour(plugin, world, cx, spawn.getBlockY() - 1, cz);
        parkour.build();
        Bukkit.getPluginManager().registerEvents(parkour, plugin);

        spawnDisplays();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::update, SPIN_TICKS / 2, SPIN_TICKS / 2);
    }

    public void stop() {
        if (task != null) task.cancel();
        if (world == null) return; // never started
        removeDisplays();
        for (int[] chunk : heldChunks) world.removePluginChunkTicket(chunk[0], chunk[1], plugin);
        heldChunks.clear();
    }

    private void removeDisplays() {
        for (Display display : world.getEntitiesByClass(Display.class)) {
            if (display.getScoreboardTags().contains(TAG)) display.remove();
        }
        displays.clear();
        shownText.clear();
        shownScores = null;
    }

    private void spawnDisplays() {
        removeDisplays();

        text(at(5.5, 0, 4.4), Display.Billboard.CENTER, 2.2f, 0, CLEAR,
                Component.text("§b§l✦ §6§lMcManhunt+ §b§l✦"));
        text(at(5.5, 0, 3.6), Display.Billboard.CENTER, 0.8f, 0, CLEAR,
                Component.text("§fEveryone keeps getting random items.\n§7Survive the border, last one standing wins!"));
        leaderboard = text(at(4.4, -3.0, 1.2), Display.Billboard.VERTICAL, 0.7f, 0, PANEL, Component.empty());
        mapStatus = text(at(4.4, 3.0, 1.8), Display.Billboard.VERTICAL, 0.7f, 0, PANEL, Component.empty());

        item = display(at(0, 0, 4.0), ItemDisplay.class);
        item.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
        // Moved half a block towards whoever is looking, so the beacon beam does not run through the letters
        itemName = text(at(0, 0, 2.45), Display.Billboard.VERTICAL, 0.9f, 0.5f, CLEAR, Component.empty());

        parkourStart = text(parkour.startSign(), Display.Billboard.VERTICAL, 0.9f, 0, PANEL, parkour.startText());
        text(parkour.finishSign(), Display.Billboard.VERTICAL, 1.5f, 0.5f, CLEAR, Component.text("§6§l✦ Finish ✦"));

        nextItem();
        spin();
        updateTexts();
    }

    /** A spot relative to the spawn point, for a player looking the way the spawn point faces. */
    private Location at(double ahead, double right, double up) {
        Vector forward = spawn.getDirection().setY(0).normalize();
        return spawn.clone().add(forward.getX() * ahead - forward.getZ() * right, up,
                forward.getZ() * ahead + forward.getX() * right);
    }

    private <T extends Display> T display(Location loc, Class<T> type) {
        T display = world.spawn(loc, type, d -> {
            d.setPersistent(false);
            d.addScoreboardTag(TAG);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(2f); // readable from the far end of the parkour
        });
        displays.add(display);
        return display;
    }

    private TextDisplay text(Location loc, Display.Billboard billboard, float scale, float towardsViewer,
                             Color background, Component text) {
        TextDisplay display = display(loc, TextDisplay.class);
        display.setBillboard(billboard);
        display.setLineWidth(400);
        display.setShadowed(true);
        display.setBackgroundColor(background);
        display.setTransformation(new Transformation(new Vector3f(0, 0, towardsViewer), new Quaternionf(),
                new Vector3f(scale), new Quaternionf()));
        show(display, text);
        return display;
    }

    private void show(TextDisplay display, Component text) {
        if (!text.equals(shownText.put(display, text))) display.text(text);
    }

    /** Runs every 5 ticks. */
    private void update() {
        if (world.getPlayers().isEmpty()) return;
        runs++;
        parkour.showClocks();
        if (runs % 2 == 0) spin();
        if (runs % 12 == 0) nextItem();
        if (runs % 8 == 0) {
            // Something like /kill @e got them
            if (!displays.stream().allMatch(Display::isValid)) spawnDisplays();
            updateTexts();
        }
    }

    /** Sends the next eighth of a turn, which the client then animates by itself. */
    private void spin() {
        angle = (angle + (float) Math.PI / 4) % ((float) Math.PI * 2);
        item.setInterpolationDelay(0);
        item.setInterpolationDuration(SPIN_TICKS);
        item.setTransformation(new Transformation(new Vector3f(0, 0.15f * (float) Math.sin(angle), 0),
                new Quaternionf().rotateY(angle), new Vector3f(2.2f), new Quaternionf()));
        world.spawnParticle(Particle.END_ROD, item.getLocation(), 1, 0.7, 0.6, 0.7, 0.01);
    }

    private void nextItem() {
        if (items.isEmpty()) return;
        Material material = items.get(plugin.getRandom().nextInt(items.size()));
        item.setItemStack(new ItemStack(material));
        show(itemName, Component.translatable(material.translationKey(), NamedTextColor.AQUA));
    }

    private void updateTexts() {
        updateLeaderboard();
        show(mapStatus, mapStatusText());
        show(parkourStart, parkour.startText());
    }

    private void updateLeaderboard() {
        List<UUID> top = plugin.getTopPlayers(10);
        StringBuilder scores = new StringBuilder();
        for (UUID id : top) {
            scores.append(id).append(plugin.getTotalWins(id)).append('/').append(plugin.getTotalLosses(id)).append(' ');
        }
        // Looking up names can read player files, so only do it when a score changed
        if (scores.toString().equals(shownScores)) return;
        shownScores = scores.toString();

        Component text = Component.text("§6§l✦ Top Players ✦");
        if (top.isEmpty()) text = text.append(Component.text("\n§fNobody has played yet.\n§7Will you be the first to win?"));
        for (int i = 0; i < top.size(); i++) {
            UUID id = top.get(i);
            String name = Bukkit.getOfflinePlayer(id).getName();
            text = text.append(Component.text("\n#" + (i + 1) + " " + (name == null ? "unknown" : name),
                            i < MEDALS.length ? MEDALS[i] : NamedTextColor.GRAY))
                    .append(Component.text("  §a" + plugin.getTotalWins(id) + "W §8/ §c" + plugin.getTotalLosses(id) + "L"));
        }
        show(leaderboard, text);
    }

    private Component mapStatusText() {
        if (plugin.getLobbyManager().isGameRunning()) {
            return Component.text("§c§l⚔ Round in progress ⚔\n§7You can join the next one.\n§7Try the parkour until then!");
        }
        int percent = plugin.getArenaManager().percentGenerated();
        int filled = percent / 5;
        return Component.text("§b§l✦ Next World ✦\n§a" + "■".repeat(filled) + "§8" + "■".repeat(20 - filled)
                + " §f" + percent + "%\n"
                + (percent < 100 ? "§7Generating the map..." : "§aReady! §7Operator: §f/randomitem"));
    }
}
