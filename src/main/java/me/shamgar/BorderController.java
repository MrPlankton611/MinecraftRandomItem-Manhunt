package me.shamgar;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The border of a round: starts at full size, shrinks smoothly to the next size once a minute,
 * and at the smallest size drifts around inside the area it started with. A height limit comes down with it.
 */
public class BorderController {

    // One size per minute
    private static final int[] SIZES = {1000, 500, 400, 300, 200, 100};
    // How far above the highest natural ground players may go at each size. Full size has no limit.
    private static final int[] HEIGHT_MARGINS = {60, 40, 32, 24, 18, 12};
    private static final double MIN_SIZE = SIZES[SIZES.length - 1];
    private static final int STAGE_SECONDS = 60;
    private static final double DRIFT_PER_TICK = 0.125; // 2.5 blocks per second
    private static final double MIN_DRIFT_DISTANCE = 100;

    private enum Phase { IDLE, WAIT, SHRINK, DRIFT }

    private final McManhunt plugin;
    private final HeightLimit heightLimit;
    private Phase phase = Phase.IDLE;
    private BukkitTask task;
    private UUID worldId; // not the World itself, so a deleted round world is never kept in memory
    private double originX, originZ;
    private double targetX, targetZ, nextX, nextZ; // where it drifts to, and after that
    private int stage; // index of the next size
    private int stageTicks; // length of a stage
    private int ticksLeft; // until the next shrink starts
    private boolean warned; // whether the big warning of this stage was shown

    public BorderController(McManhunt plugin) {
        this.plugin = plugin;
        this.heightLimit = new HeightLimit(plugin);
    }

    /** Starts the border of a round. The first shrink comes after one minute. */
    public void start(World world, double centerX, double centerZ) {
        start(world, centerX, centerZ, STAGE_SECONDS);
    }

    /** Same with another stage length, so tests don't take several minutes. */
    public void start(World world, double centerX, double centerZ, int stageSeconds) {
        stop();
        WorldBorder border = world.getWorldBorder();
        border.setCenter(centerX, centerZ);
        border.setSize(ArenaManager.BORDER_SIZE);

        worldId = world.getUID();
        originX = centerX;
        originZ = centerZ;
        stage = 0;
        stageTicks = stageSeconds * 20;
        ticksLeft = stageTicks;
        warned = false;
        phase = Phase.WAIT;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    /** Stops everything and leaves the border where it is right now. */
    public void stop() {
        if (task == null) return;
        task.cancel();
        task = null;
        heightLimit.stop();
        World world = Bukkit.getWorld(worldId);
        if (phase == Phase.SHRINK && world != null) {
            // The server keeps shrinking on its own until it is given a fixed size
            WorldBorder border = world.getWorldBorder();
            border.setSize(border.getSize());
        }
        worldId = null;
        phase = Phase.IDLE;
    }

    /** The highest Y a player's feet may be at right now, Double.MAX_VALUE if there is no limit or no round. */
    public double getCeiling() {
        return heightLimit.getCeiling();
    }

    /** Where the middle of the border will be. Exact, unless it reaches two targets until then. */
    public Location centerIn(World world, int ticks) {
        Location center = world.getWorldBorder().getCenter();
        if (phase != Phase.DRIFT) return center;
        double way = ticks * DRIFT_PER_TICK;
        double first = Math.hypot(targetX - center.getX(), targetZ - center.getZ());
        if (way <= first) return towards(center, targetX, targetZ, way / first);
        double second = Math.hypot(nextX - targetX, nextZ - targetZ);
        return towards(new Location(world, targetX, 0, targetZ), nextX, nextZ, Math.min(1, (way - first) / second));
    }

    private static Location towards(Location from, double x, double z, double part) {
        return new Location(from.getWorld(), from.getX() + (x - from.getX()) * part, 0, from.getZ() + (z - from.getZ()) * part);
    }

    /** The size the border has now, or after the shrink that is running or comes next. */
    public double sizeAfterShrink(World world) {
        return phase == Phase.WAIT || phase == Phase.SHRINK ? SIZES[stage] : world.getWorldBorder().getSize();
    }

    /** Title of the sidebar, showing what the border is doing. */
    public String scoreboardTitle() {
        World world = worldId == null ? null : Bukkit.getWorld(worldId);
        if (world == null) return "§6McManhunt - Leaderboard";
        return switch (phase) {
            case WAIT -> "§6McManhunt - " + SIZES[stage] + "x" + SIZES[stage] + " in: §e" + (ticksLeft + 19) / 20 + "s";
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
        ticksLeft--;
        switch (phase) {
            case WAIT -> tickWait(world, border);
            case SHRINK -> {
                // Ask the border instead of counting ticks: it has its own clock, which /tick freeze also stops.
                // It ends on exactly the size it was given.
                if (border.getSize() <= SIZES[stage]) {
                    stage++;
                    if (stage == SIZES.length) startDrift(border);
                    else phase = Phase.WAIT;
                }
            }
            case DRIFT -> drift(border);
            case IDLE -> { }
        }
        // After the messages above, so its warnings are the ones that stay on screen
        heightLimit.tick(world, border);
    }

    /** ", max height Y 104" for the size of a stage, or nothing if there is no limit (yet). */
    private String heightText(World world, WorldBorder border, int stage) {
        int height = heightLimit.heightFor(world, border.getCenter(), groundSquare(stage), HEIGHT_MARGINS[stage]);
        return height < world.getMaxHeight() ? "§f, max height §cY " + height : "";
    }

    /** Side of the square whose ground sets the height. Only the smallest border moves, so only there it is larger. */
    private int groundSquare(int stage) {
        return stage == SIZES.length - 1 ? SIZES[stage] + 2 * HeightLimit.LOOK_AHEAD : SIZES[stage];
    }

    private void tickWait(World world, WorldBorder border) {
        int size = SIZES[stage];
        if (ticksLeft <= 0) {
            // The big steps take 50 of the 60 seconds (the edge comes at 5 blocks per second, slower than
            // sprinting), the 100 block steps 20 seconds. The rest of the minute the border stands still.
            int shrinkTicks = border.getSize() - size > 100 ? stageTicks * 5 / 6 : stageTicks / 3;
            phase = Phase.SHRINK;
            ticksLeft = stageTicks;
            warned = false;
            border.changeSize(size, shrinkTicks); // the client animates this
            heightLimit.shrinkTo(world, border.getCenter(), groundSquare(stage), HEIGHT_MARGINS[stage], shrinkTicks);
            String height = heightText(world, border, stage);
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendMessage(Component.text("§eThe border is shrinking to §b" + size + "x" + size + height + "§e. Keep moving!"));
            }
            return;
        }
        // Not at exactly 10 seconds: after a big step a little less than that is left
        if (!warned && ticksLeft <= 200) {
            warned = true;
            plugin.announce("§c§lBORDER SHRINKS", "§fto §c" + size + "x" + size + heightText(world, border, stage) + " §fin " + (ticksLeft + 19) / 20 + " seconds",
                    Sound.ENTITY_WITHER_SPAWN, 0.8f);
        }
        if (ticksLeft % 20 == 0 && ticksLeft <= 200) {
            int seconds = ticksLeft / 20;
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendActionBar(Component.text("§c§lBorder shrinking in: §f" + seconds + "s"));
            }
        }
    }

    private void startDrift(WorldBorder border) {
        phase = Phase.DRIFT;
        heightLimit.drift();
        pickNext(border.getCenter().getX(), border.getCenter().getZ());
        goToNext();
        int margin = HEIGHT_MARGINS[HEIGHT_MARGINS.length - 1];
        plugin.announce("§c§lTHE BORDER IS MOVING", "§cStay inside!", Sound.ENTITY_WITHER_SPAWN, 0.8f);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(Component.text("§cThe world border has reached its minimum size and now starts moving. Stay inside!"));
            if (getCeiling() != Double.MAX_VALUE) {
                p.sendMessage(Component.text("§eThe max height moves with it: always §b" + margin + " §eblocks above the highest ground around."));
            }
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
            goToNext();
            return;
        }
        double step = DRIFT_PER_TICK / distance;
        border.setCenter(center.getX() + dx * step, center.getZ() + dz * step);
    }

    private void goToNext() {
        targetX = nextX;
        targetZ = nextZ;
        pickNext(targetX, targetZ);
    }

    /** Random point that keeps the whole border inside the starting area, not too close to the one before. */
    private void pickNext(double fromX, double fromZ) {
        double reach = (ArenaManager.BORDER_SIZE - MIN_SIZE) / 2;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        do {
            nextX = originX + random.nextDouble(-reach, reach);
            nextZ = originZ + random.nextDouble(-reach, reach);
        } while (Math.hypot(nextX - fromX, nextZ - fromZ) < MIN_DRIFT_DISTANCE);
    }
}
