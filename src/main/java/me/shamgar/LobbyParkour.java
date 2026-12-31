package me.shamgar;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Jump course around the outside of the lobby island: 18 jumps in a half circle that climbs
 * from the end of the +X path to a golden platform with a beacon.
 */
public class LobbyParkour implements Listener {

    // Every platform: {x, z of its lowest corner, height, size along x, size along z}, relative to the
    // center of the island. Heights are in half blocks above the lobby floor (odd = slab).
    // Gaps between edges: at most 3 blocks on the level, 2.3 when going up half, 2 when going up one.
    private static final int[][] COURSE = {
            {24, -2, 0, 4, 5}, // start
            {29, 4, 2, 3, 3},
            {30, 10, 2, 2, 2},
            {27, 14, 3, 2, 2},
            {23, 18, 4, 3, 2},
            {18, 22, 4, 3, 3}, // checkpoint 1
            {17, 27, 6, 2, 2},
            {12, 28, 6, 2, 2},
            {7, 29, 7, 3, 2},
            {3, 32, 8, 2, 2},
            {-3, 30, 8, 3, 3}, // checkpoint 2
            {-7, 29, 10, 2, 2},
            {-11, 29, 11, 2, 2},
            {-15, 27, 12, 2, 3},
            {-21, 24, 12, 3, 3}, // checkpoint 3
            {-23, 20, 14, 2, 2},
            {-27, 16, 14, 2, 2},
            {-29, 12, 16, 2, 2},
            {-33, 4, 16, 5, 5}, // finish
    };
    // Indexes in COURSE of the start, the checkpoints and the finish
    private static final int[] STOPS = {0, 5, 10, 14, 18};
    private static final int LAST = STOPS.length - 1;

    // Look of the platforms between one stop and the next: full block, slab, light in the middle
    private static final Material[][] THEMES = {
            {Material.CHERRY_PLANKS, Material.CHERRY_SLAB, Material.PEARLESCENT_FROGLIGHT},
            {Material.SMOOTH_QUARTZ, Material.SMOOTH_QUARTZ_SLAB, Material.SEA_LANTERN},
            {Material.PRISMARINE_BRICKS, Material.PRISMARINE_BRICK_SLAB, Material.SEA_LANTERN},
            {Material.AMETHYST_BLOCK, null, Material.PEARLESCENT_FROGLIGHT}, // no slabs in this part
    };

    private static class Run {
        final long started = System.currentTimeMillis();
        int reached = 0; // last entry of STOPS this player got to
    }

    private final McManhunt plugin;
    private final World world;
    private final int cx;
    private final int floorY;
    private final int cz;
    private final Map<UUID, Run> runs = new HashMap<>();
    // Best time in milliseconds per player name, since the server started
    private final Map<String, Long> bestTimes = new HashMap<>();

    public LobbyParkour(McManhunt plugin, World world, int cx, int floorY, int cz) {
        this.plugin = plugin;
        this.world = world;
        this.cx = cx;
        this.floorY = floorY;
        this.cz = cz;
    }

    public void build() {
        int stop = 0;
        for (int i = 0; i < COURSE.length; i++) {
            boolean isStop = i == STOPS[stop];
            int[] p = COURSE[i];
            Material[] theme = THEMES[Math.max(0, stop - 1)];
            boolean slab = p[2] % 2 != 0;
            int y = (p[2] + 1) / 2;
            int midX = p[0] + p[3] / 2;
            int midZ = p[1] + p[4] / 2;

            for (int x = p[0]; x < p[0] + p[3]; x++) {
                for (int z = p[1]; z < p[1] + p[4]; z++) {
                    boolean middle = x == midX && z == midZ;
                    boolean corner = (x == p[0] || x == p[0] + p[3] - 1) && (z == p[1] || z == p[1] + p[4] - 1);
                    Material material;
                    if (isStop) {
                        material = middle ? Material.SEA_LANTERN : corner ? Material.CYAN_CONCRETE : Material.SMOOTH_QUARTZ;
                    } else {
                        material = slab ? theme[1] : middle ? theme[2] : theme[0];
                    }
                    set(x, y, z, material.createBlockData()); // slabs are bottom slabs by default
                    // Room to jump
                    for (int above = 1; above <= 4; above++) set(x, y + above, z, Material.AIR.createBlockData());
                }
            }

            int lanternY = y - 1;
            if (isStop) {
                boolean ends = stop == 0 || stop == LAST;
                set(midX, y + 1, midZ, (ends ? Material.LIGHT_WEIGHTED_PRESSURE_PLATE
                        : Material.HEAVY_WEIGHTED_PRESSURE_PLATE).createBlockData());
                if (stop > 0) {
                    // Cherry leaves below the checkpoints, a beacon base below the finish
                    BlockData below = stop == LAST ? Material.GOLD_BLOCK.createBlockData()
                            : Material.CHERRY_LEAVES.createBlockData("[persistent=true]");
                    for (int x = midX - 1; x <= midX + 1; x++) {
                        for (int z = midZ - 1; z <= midZ + 1; z++) set(x, y - 1, z, below);
                    }
                    // Lanterns can't hang from leaves
                    if (stop < LAST) set(midX, y - 1, midZ, Material.CHERRY_LOG.createBlockData());
                    lanternY--;
                }
                if (stop < LAST) stop++;
            }
            set(midX, lanternY, midZ, Material.SOUL_LANTERN.createBlockData("[hanging=true]"));
        }

        // The finish: a gold ring around a real beacon, and two lights on the side away from the last jump
        int[] f = COURSE[STOPS[LAST]];
        int y = (f[2] + 1) / 2;
        for (int x = f[0] + 1; x <= f[0] + 3; x++) {
            for (int z = f[1] + 1; z <= f[1] + 3; z++) set(x, y, z, Material.GOLD_BLOCK.createBlockData());
        }
        set(f[0] + 2, y, f[1] + 2, Material.BEACON.createBlockData());
        for (int x : new int[]{f[0], f[0] + 4}) {
            set(x, y + 1, f[1], Material.QUARTZ_PILLAR.createBlockData());
            set(x, y + 2, f[1], Material.QUARTZ_PILLAR.createBlockData());
            set(x, y + 3, f[1], Material.END_ROD.createBlockData()); // points up by default
        }
    }

    private void set(int dx, int dy, int dz, BlockData data) {
        world.getBlockAt(cx + dx, floorY + dy, cz + dz).setBlockData(data, false);
    }

    /** Whether this is on the course or close enough that a player there may be jumping (or just fell). */
    public boolean contains(Location loc) {
        return loc.getWorld() == world && isNear(loc, 8, 7);
    }

    /** Within the given distance beside and below any of the platforms. */
    private boolean isNear(Location loc, double beside, double below) {
        for (int[] p : COURSE) {
            if (isAt(p, loc, beside, below, 6)) return true;
        }
        return false;
    }

    private boolean isOn(int[] platform, Location loc) {
        return isAt(platform, loc, 0.3, 0.1, 1.3); // 0.3: players can stand half over the edge
    }

    private boolean isAt(int[] p, Location loc, double beside, double below, double above) {
        double x = loc.getX() - cx - p[0];
        double z = loc.getZ() - cz - p[1];
        double y = loc.getY() - standingY(p);
        return x >= -beside && x <= p[3] + beside && z >= -beside && z <= p[4] + beside
                && y >= -below && y <= above;
    }

    private double standingY(int[] platform) {
        return floorY + 1 + platform[2] / 2.0;
    }

    /** Where a player stands in the middle of a stop, facing the next platform. */
    private Location standingAt(int stop) {
        Location loc = middleOf(COURSE[STOPS[stop]]);
        if (stop < LAST) {
            loc.setDirection(middleOf(COURSE[STOPS[stop] + 1]).toVector().subtract(loc.toVector()).setY(0));
        }
        return loc;
    }

    private Location middleOf(int[] p) {
        return new Location(world, cx + p[0] + p[3] / 2.0, standingY(p), cz + p[1] + p[4] / 2.0);
    }

    // Lowest priority: puts fallen players back before the lobby checks whether they left the island
    @EventHandler(priority = EventPriority.LOWEST)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if (to.getWorld() != world || !event.hasChangedPosition()) return;
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (player.getGameMode() != GameMode.ADVENTURE) {
            runs.remove(id);
            return;
        }

        // The clock starts over for as long as the player is on the start pad
        if (isOn(COURSE[STOPS[0]], to)) {
            if (runs.put(id, new Run()) == null) {
                player.playSound(to, Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, 1.2f);
            }
            return;
        }
        Run run = runs.get(id);
        if (run == null) return;

        // Went back to the island
        if (Math.hypot(to.getX() - cx - 0.5, to.getZ() - cz - 0.5) < LobbyIsland.RADIUS) {
            runs.remove(id);
            return;
        }
        // Fell off
        if (!isNear(to, 5, 2.5)) {
            player.setVelocity(new Vector());
            player.setFallDistance(0f);
            event.setTo(standingAt(run.reached));
            player.playSound(event.getTo(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.5f, 1.2f);
            return;
        }
        if (!isOn(COURSE[STOPS[run.reached + 1]], to)) return;
        run.reached++;
        if (run.reached == LAST) {
            runs.remove(id);
            finish(player, System.currentTimeMillis() - run.started);
        } else {
            player.sendMessage(Component.text("§b✦ Checkpoint " + run.reached + "/" + (LAST - 1)));
            player.playSound(to, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.0f + run.reached * 0.2f);
        }
    }

    private void finish(Player player, long time) {
        Long before = bestTimes.get(player.getName());
        boolean best = before == null || time < before;
        if (best) bestTimes.put(player.getName(), time);
        player.sendActionBar(Component.text(""));
        player.showTitle(Title.title(Component.text("§6§l✦ Parkour finished! ✦"),
                Component.text("§fTime: §e" + format(time) + (best ? " §a(your best)" : " §7(best " + format(before) + ")")),
                Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(3), Duration.ofMillis(500))));
        player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1.2f);
        world.spawnParticle(Particle.FIREWORK, player.getLocation().add(0, 1, 0), 40, 0.5, 0.8, 0.5, 0.1);

        // Back to the spawn, unless the player left the platform or was sent into a round by then
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isConnected() && player.getGameMode() == GameMode.ADVENTURE
                    && player.getWorld() == world && isOn(COURSE[STOPS[LAST]], player.getLocation())) {
                player.teleport(plugin.getLobbyManager().getLobbySpawn());
            }
        }, 80L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        runs.remove(event.getPlayer().getUniqueId());
    }

    /** Also covers the start of a round, which teleports everyone into another world. */
    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        runs.remove(event.getPlayer().getUniqueId());
    }

    /** Shows the running clocks. Called a few times per second by LobbyExtras. */
    void showClocks() {
        // The countdown to the next item uses the action bar during a round, also in the lobby
        if (plugin.getLobbyManager().isGameRunning()) return;
        runs.forEach((id, run) -> {
            Player player = Bukkit.getPlayer(id);
            if (player == null) return;
            long seconds = (System.currentTimeMillis() - run.started) / 1000;
            player.sendActionBar(Component.text(String.format("§b⏱ §f%d:%02d  §7Checkpoint %d/%d",
                    seconds / 60, seconds % 60, run.reached, LAST - 1)));
        });
    }

    /** Text above the start pad, with the three fastest players since the server started. */
    Component startText() {
        String times = bestTimes.entrySet().stream()
                .sorted(Map.Entry.comparingByValue()).limit(3)
                .map(e -> "\n§f" + e.getKey() + " §e" + format(e.getValue()))
                .collect(Collectors.joining());
        return Component.text("§b§l✦ Parkour ✦\n§7Jump all the way to the golden beacon"
                + (times.isEmpty() ? "\n§8No times yet, be the first!" : "\n§6Best times" + times));
    }

    /** Where the hologram above the start pad goes. */
    Location startSign() {
        return middleOf(COURSE[STOPS[0]]).add(0, 2.6, 0);
    }

    /** Where the hologram above the finish goes. */
    Location finishSign() {
        return middleOf(COURSE[STOPS[LAST]]).add(0, 2.6, 0);
    }

    private static String format(long ms) {
        return String.format("%d:%02d.%02d", ms / 60000, ms / 1000 % 60, ms / 10 % 100);
    }
}
