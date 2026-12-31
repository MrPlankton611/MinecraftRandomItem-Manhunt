package me.shamgar;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The border of a round: waits at full size, shrinks smoothly to the minimum size,
 * then drifts around inside the area it started with.
 */
public class BorderController {

    private static final double MIN_SIZE = 500;
    private static final double DRIFT_PER_TICK = 0.125; // 2.5 blocks per second
    private static final double MIN_DRIFT_DISTANCE = 100;

    private enum Phase { IDLE, GRACE, SHRINK, DRIFT }

    private final McManhunt plugin;
    private Phase phase = Phase.IDLE;
    private BukkitTask task;
    private UUID worldId; // not the World itself, so a deleted round world is never kept in memory
    private double originX, originZ;
    private double targetX, targetZ;
    private int graceTicks; // left until the shrink starts
    private int shrinkSeconds;

    public BorderController(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Starts the border of a round: 1 minute of grace, minimum size reached 10 minutes after the start. */
    public void start(World world, double centerX, double centerZ) {
        start(world, centerX, centerZ, 60, 540);
    }

    public void start(World world, double centerX, double centerZ, int graceSeconds, int shrinkSeconds) {
        stop();
        WorldBorder border = world.getWorldBorder();
        border.setCenter(centerX, centerZ);
        border.setSize(ArenaManager.BORDER_SIZE);

        worldId = world.getUID();
        originX = centerX;
        originZ = centerZ;
        graceTicks = graceSeconds * 20;
        this.shrinkSeconds = shrinkSeconds;
        phase = Phase.GRACE;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    /** Stops everything and leaves the border where it is right now. */
    public void stop() {
        if (task == null) return;
        task.cancel();
        task = null;
        World world = Bukkit.getWorld(worldId);
        if (phase == Phase.SHRINK && world != null) {
            // The server keeps shrinking on its own until it is given a fixed size
            WorldBorder border = world.getWorldBorder();
            border.setSize(border.getSize());
        }
        worldId = null;
        phase = Phase.IDLE;
    }

    /** Title of the sidebar, showing what the border is doing. */
    public String scoreboardTitle() {
        World world = worldId == null ? null : Bukkit.getWorld(worldId);
        if (world == null) return "§6McManhunt - Leaderboard";
        return switch (phase) {
            case GRACE -> "§6McManhunt - Shrink in: §e" + (graceTicks + 19) / 20 + "s";
            case SHRINK -> "§6McManhunt - Border: §e" + (int) world.getWorldBorder().getSize();
            case DRIFT -> "§6McManhunt - §cBorder is moving";
            case IDLE -> "§6McManhunt - Leaderboard";
        };
    }

    private void tick() {
        World world = Bukkit.getWorld(worldId);
        if (world == null) { // unloaded
            stop();
            return;
        }
        WorldBorder border = world.getWorldBorder();
        switch (phase) {
            case GRACE -> tickGrace(border);
            case SHRINK -> {
                // Ask the border instead of counting ticks: it has its own clock, which /tick freeze also stops.
                // It ends on exactly the minimum size.
                if (border.getSize() <= MIN_SIZE) startDrift(border);
            }
            case DRIFT -> drift(border);
            case IDLE -> { }
        }
    }

    private void tickGrace(WorldBorder border) {
        if (graceTicks <= 0) {
            phase = Phase.SHRINK;
            border.changeSize(MIN_SIZE, shrinkSeconds * 20L); // the client animates this
            String size = (int) MIN_SIZE + "x" + (int) MIN_SIZE;
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(Component.text("§eThe world border is now shrinking slowly to §b" + size + "§e. Keep moving!"));
            }
            return;
        }
        if (graceTicks % 20 == 0 && graceTicks <= 200) {
            int seconds = graceTicks / 20;
            if (seconds == 10) announce("§c§l!!! BORDER SHRINK !!!", "§c§l10 seconds");
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendActionBar(Component.text("§c§lBorder shrinking in: §f" + seconds + "s"));
            }
        }
        graceTicks--;
    }

    private void startDrift(WorldBorder border) {
        phase = Phase.DRIFT;
        pickTarget(border.getCenter());
        announce("§c§lTHE BORDER IS MOVING", "§cStay inside!");
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(Component.text("§cThe world border has reached its minimum size and now starts moving. Stay inside!"));
        }
    }

    /** Slides the center one step towards the target, and picks a new target on arrival. */
    private void drift(WorldBorder border) {
        Location center = border.getCenter();
        double dx = targetX - center.getX();
        double dz = targetZ - center.getZ();
        double distance = Math.hypot(dx, dz);
        if (distance <= DRIFT_PER_TICK) {
            border.setCenter(targetX, targetZ);
            pickTarget(border.getCenter());
            return;
        }
        double step = DRIFT_PER_TICK / distance;
        border.setCenter(center.getX() + dx * step, center.getZ() + dz * step);
    }

    /** Random point that keeps the whole border inside the starting area, not too close to the current center. */
    private void pickTarget(Location center) {
        double reach = (ArenaManager.BORDER_SIZE - MIN_SIZE) / 2;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        do {
            targetX = originX + random.nextDouble(-reach, reach);
            targetZ = originZ + random.nextDouble(-reach, reach);
        } while (Math.hypot(targetX - center.getX(), targetZ - center.getZ()) < MIN_DRIFT_DISTANCE);
    }

    private void announce(String title, String subtitle) {
        Title.Times times = Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(250));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(Title.title(Component.text(title), Component.text(subtitle), times));
            p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1.0f, 0.8f);
        }
    }
}
