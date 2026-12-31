package me.shamgar;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The height limit that comes down with the border: the highest natural ground inside the border plus a margin,
 * so standing on natural ground is always allowed. Being above it hurts and nothing can be placed there.
 * Driven by the BorderController, which ticks it.
 */
public class HeightLimit implements Listener {

    // Blocks per tick. Rising is fast because it can't hurt anyone: with the border drifting at 2.5 blocks per
    // second and looking LOOK_AHEAD blocks ahead there are 12.8 seconds, enough to climb 256 blocks.
    private static final double RISE = 1.0;
    private static final double MIN_FALL = 0.05;
    private static final double MAX_FALL = 0.2;
    /** How far outside the border the ground already counts once the border can move. */
    public static final int LOOK_AHEAD = 32;

    private static final double JUMP = 1.3; // a jump at the limit is not a violation
    private static final int GRACE_TICKS = 60;
    private static final double VISIBLE_DISTANCE = 6;
    private static final Particle.DustTransition DUST =
            new Particle.DustTransition(Color.fromRGB(255, 40, 20), Color.fromRGB(255, 160, 40), 1.2f);

    private final McManhunt plugin;
    private UUID worldId; // null while there is no limit
    private double ceiling = Double.MAX_VALUE;
    private int margin;
    private double minSquare; // side of the square of ground that counts even when the border is smaller
    private double fall;
    private int clock;
    private final Map<UUID, Integer> ticksAbove = new HashMap<>();

    public HeightLimit(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** The highest Y a player's feet may be at right now, Double.MAX_VALUE if there is no limit. */
    public double getCeiling() {
        return ceiling;
    }

    /** The limit for a square of this size, or the world height if part of the ground there is not generated yet. */
    public int heightFor(World world, Location center, double size, int margin) {
        ArenaManager.Ground ground = plugin.getArenaManager().getGround(world);
        int highest = ground == null ? ArenaManager.Ground.UNKNOWN : ground.highest(center.getX(), center.getZ(), size);
        return Math.min(world.getMaxHeight(), highest + 1 + margin);
    }

    /** Lets the limit come down to the height for this square of ground within the given time (or later, if that would be too fast). */
    public void shrinkTo(World world, Location center, double square, int margin, int ticks) {
        if (worldId == null) {
            worldId = world.getUID();
            ceiling = world.getMaxHeight();
            Bukkit.getPluginManager().registerEvents(this, plugin);
        }
        this.margin = margin;
        minSquare = square;
        double from = Math.min(ceiling, world.getMaxHeight());
        double distance = from - heightFor(world, center, square, margin);
        fall = Math.clamp(distance / ticks, MIN_FALL, MAX_FALL);
    }

    /** From now on the limit follows the ground under the moving border, coming down only slowly. */
    public void drift() {
        fall = MIN_FALL;
    }

    public void stop() {
        HandlerList.unregisterAll(this);
        worldId = null;
        ceiling = Double.MAX_VALUE;
        ticksAbove.clear();
    }

    public void tick(World world, WorldBorder border) {
        if (worldId == null) return;
        clock++;
        // The whole current border counts, not just the next one: ground that is still inside must stay allowed.
        // Looking at every chunk takes a few microseconds, so nothing is cached and late chunks count at once.
        int max = world.getMaxHeight();
        double from = Math.min(ceiling, max);
        double target = heightFor(world, border.getCenter(), Math.max(border.getSize(), minSquare), margin);
        double now = target > from ? Math.min(target, from + RISE) : Math.max(target, from - fall);
        ceiling = now < max ? now : Double.MAX_VALUE;

        for (Player player : world.getPlayers()) {
            if (player.getGameMode() == GameMode.SURVIVAL && !player.isDead()) check(player);
        }
    }

    private void check(Player player) {
        UUID id = player.getUniqueId();
        double above = player.getLocation().getY() - ceiling;
        if (clock % 10 == 0 && Math.abs(above) <= VISIBLE_DISTANCE) showPlane(player, Math.abs(above));

        if (above <= (player.isOnGround() ? 0 : JUMP)) {
            // Runs back down instead of starting over, so dipping below for a moment does not help
            ticksAbove.computeIfPresent(id, (k, t) -> t > 1 ? Math.min(t, GRACE_TICKS) - 1 : null);
            return;
        }
        int ticks = ticksAbove.merge(id, 1, Integer::sum);
        int graceLeft = GRACE_TICKS - ticks;
        if (ticks % 2 == 1) { // often, because the item countdown writes to the action bar as well
            int blocks = (int) Math.ceil(above);
            player.sendActionBar(Component.text("§c§l⚠ TOO HIGH! §fGo down §c§l" + blocks + (blocks == 1 ? " block" : " blocks")
                    + (graceLeft > 0 ? " §7(damage in " + (graceLeft + 19) / 20 + "s)" : "")));
        }
        if (graceLeft > 0) {
            if (ticks % 20 == 1) player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, 0.6f);
        } else if (clock % 20 == 0) {
            // One heart at first, up to three with 10 blocks or 5 seconds more for every half heart
            double damage = Math.min(6, 2 + above / 10 - graceLeft / 100.0);
            player.damage(damage, DamageSource.builder(DamageType.OUTSIDE_BORDER).build());
        }
    }

    /** A shimmering patch of the limit around the player, larger the closer they are to it. */
    private void showPlane(Player player, double distance) {
        Location at = player.getLocation();
        double radius = 2 + (VISIBLE_DISTANCE - distance) * 0.75;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        // Points on a fixed grid, so the plane stands still while the player moves
        for (int x = Math.ceilDiv((int) Math.floor(at.getX() - radius), 2) * 2; x <= at.getX() + radius; x += 2) {
            for (int z = Math.ceilDiv((int) Math.floor(at.getZ() - radius), 2) * 2; z <= at.getZ() + radius; z += 2) {
                if (Math.hypot(x - at.getX(), z - at.getZ()) > radius || random.nextBoolean()) continue;
                player.spawnParticle(Particle.DUST_COLOR_TRANSITION, x, ceiling, z, 1, 0, 0, 0, 0, DUST);
            }
        }
    }

    // Also called for beds, doors and other blocks that take up more than one
    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        int y = event.getBlock().getY();
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState state : multi.getReplacedBlockStates()) y = Math.max(y, state.getY());
        }
        refuseAbove(event, event.getPlayer(), event.getBlock(), y);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent event) {
        refuseAbove(event, event.getPlayer(), event.getBlock(), event.getBlock().getY());
    }

    private void refuseAbove(Cancellable event, Player player, Block block, int y) {
        // Standing on the block has to be allowed, so its top counts
        if (y + 1 <= ceiling || player.getGameMode() != GameMode.SURVIVAL) return;
        if (!block.getWorld().getUID().equals(worldId)) return;
        event.setCancelled(true);
        player.sendActionBar(Component.text("§cYou can't build above §fY " + (int) Math.floor(ceiling)));
    }
}
