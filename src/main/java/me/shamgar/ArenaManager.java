package me.shamgar;

import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.WorldCreator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Creates a new random world for every round, generates it in the background while
 * players wait in the lobby, and deletes it once the round is over.
 */
public class ArenaManager {

    public static final int BORDER_SIZE = 1500;
    private static final String PREFIX = "mh_arena_";
    private static final int CHUNKS_IN_FLIGHT = 128;
    private static final int CHUNK_RADIUS = BORDER_SIZE / 2 / 16 + 1; // of the generated area, around the spawn chunk

    private final McManhunt plugin;
    private Location next;      // spawn of the world waiting for the next round
    private World generating;   // world currently being generated in the background
    private int done;
    private int total;
    private final Map<UUID, Ground> grounds = new HashMap<>(); // by world, for the running and the next round

    public ArenaManager(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Creates the world for the next round, unless one is already waiting. */
    public void prepareNext() {
        if (next != null) return;
        World world = new WorldCreator(PREFIX + System.currentTimeMillis()).createWorld();
        if (world == null) {
            plugin.getLogger().severe("Could not create a new world for the next round.");
            return;
        }
        world.setTime(1000); // morning
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        next = plugin.findSafeSpawn(world);
        deleteLeftovers(world);
        generateAhead(next);
    }

    /** Hands over the prepared world (creating one now if needed). Returns null if that failed. */
    public Location takeNext() {
        prepareNext();
        Location spawn = next;
        next = null;
        return spawn;
    }

    /** How much of the most recent world has been generated ahead of time, in percent. */
    public int percentGenerated() {
        return total == 0 ? 0 : done * 100 / total;
    }

    /** The natural ground of a round's world, or null if this manager did not create it. */
    public Ground getGround(World world) {
        return grounds.get(world.getUID());
    }

    /** Unloads and deletes the world of a finished round, then prepares the next one. */
    public void retire(World world) {
        if (generating == world) generating = null;
        grounds.remove(world.getUID());
        // Give players a moment to finish teleporting out
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            unloadAndDelete(world);
            // A round that was started right away already made its own world, and the next one comes after it
            if (!plugin.getLobbyManager().isGameRunning()) prepareNext();
        }, 20L);
    }

    private void unloadAndDelete(World world) {
        Path folder = world.getWorldPath();
        if (Bukkit.unloadWorld(world, false)) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> delete(folder));
        } else {
            plugin.getLogger().warning("Could not unload " + world.getName() + " yet, trying again in 10s.");
            Bukkit.getScheduler().runTaskLater(plugin, () -> unloadAndDelete(world), 200L);
        }
    }

    /** Deletes worlds left behind by a crash or by a shutdown in the middle of a round. */
    private void deleteLeftovers(World current) {
        List<Path> loaded = Bukkit.getWorlds().stream().map(World::getWorldPath).toList();
        Path parent = current.getWorldPath().getParent();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try (Stream<Path> siblings = Files.list(parent)) {
                siblings.filter(p -> !loaded.contains(p)).forEach(this::delete);
            } catch (IOException e) {
                plugin.getLogger().warning("Could not look for old round worlds: " + e.getMessage());
            }
        });
    }

    /**
     * Deletes a round world's folder. Refuses anything that is not one of our own worlds.
     * One at a time, because deleteLeftovers can find a world that is just being deleted.
     */
    private synchronized void delete(Path folder) {
        if (!folder.getFileName().toString().startsWith(PREFIX) || !Files.exists(folder)) return;
        try (Stream<Path> files = Files.walk(folder)) {
            // Children first. Files Windows still has locked are picked up by the next deleteLeftovers.
            files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not fully delete " + folder + ": " + e.getMessage());
        }
    }

    /** Generates everything inside the starting border, from the spawn outwards. */
    private void generateAhead(Location spawn) {
        int centerX = spawn.getBlockX() >> 4;
        int centerZ = spawn.getBlockZ() >> 4;
        List<int[]> offsets = new ArrayList<>();
        for (int dx = -CHUNK_RADIUS; dx <= CHUNK_RADIUS; dx++) {
            for (int dz = -CHUNK_RADIUS; dz <= CHUNK_RADIUS; dz++) {
                offsets.add(new int[]{dx, dz});
            }
        }
        offsets.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));

        generating = spawn.getWorld();
        Ground ground = new Ground(centerX, centerZ);
        grounds.put(generating.getUID(), ground);
        done = 0;
        total = offsets.size();
        Iterator<int[]> queue = offsets.iterator();
        long started = System.currentTimeMillis();
        for (int i = 0; i < CHUNKS_IN_FLIGHT; i++) {
            generateOne(spawn.getWorld(), centerX, centerZ, ground, queue, started);
        }
    }

    private void generateOne(World world, int centerX, int centerZ, Ground ground, Iterator<int[]> queue, long started) {
        if (generating != world || !queue.hasNext()) return;
        int[] offset = queue.next();
        // Paper generates on its worker threads and completes this on the main thread
        world.getChunkAtAsync(centerX + offset[0], centerZ + offset[1], true).whenComplete((chunk, error) -> {
            if (generating != world) return;
            if (chunk != null) ground.set(chunk.getX(), chunk.getZ(), highestGround(world, chunk.getX(), chunk.getZ()));
            if (++done == total) {
                generating = null;
                plugin.getLogger().info("Next world is ready: generated " + total + " chunks in "
                        + (System.currentTimeMillis() - started) / 1000 + "s.");
            }
            generateOne(world, centerX, centerZ, ground, queue, started);
        });
    }

    /** Y of the highest block of a chunk that is not part of a tree. Water counts, players swim on it. */
    private static int highestGround(World world, int chunkX, int chunkZ) {
        int highest = world.getMinHeight();
        for (int x = chunkX << 4; x < (chunkX << 4) + 16; x++) {
            for (int z = chunkZ << 4; z < (chunkZ << 4) + 16; z++) {
                int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                if (y <= highest) continue;
                Material type = world.getType(x, y, z);
                if (!Tag.LOGS.isTagged(type) && type != Material.BAMBOO) highest = y;
            }
        }
        return highest;
    }

    /** Highest natural ground of every chunk of one arena. Recorded when a chunk is generated, so towers don't count. */
    public static final class Ground {

        /** Higher than any world, so nothing is limited where the ground is not known yet. */
        public static final int UNKNOWN = Short.MAX_VALUE;
        private static final int SIDE = 2 * CHUNK_RADIUS + 1;

        private final int firstX, firstZ;
        private final short[] heights = new short[SIDE * SIDE];

        Ground(int centerChunkX, int centerChunkZ) {
            firstX = centerChunkX - CHUNK_RADIUS;
            firstZ = centerChunkZ - CHUNK_RADIUS;
            Arrays.fill(heights, (short) UNKNOWN);
        }

        void set(int chunkX, int chunkZ, int y) {
            heights[(chunkX - firstX) * SIDE + chunkZ - firstZ] = (short) y;
        }

        /** Y of the highest ground block in all chunks this square touches. What lies outside the arena is ignored. */
        public int highest(double centerX, double centerZ, double size) {
            int toX = Math.min(SIDE - 1, chunk(centerX + size / 2) - firstX);
            int fromZ = Math.max(0, chunk(centerZ - size / 2) - firstZ);
            int toZ = Math.min(SIDE - 1, chunk(centerZ + size / 2) - firstZ);
            int highest = Short.MIN_VALUE;
            for (int x = Math.max(0, chunk(centerX - size / 2) - firstX); x <= toX; x++) {
                for (int z = fromZ; z <= toZ; z++) highest = Math.max(highest, heights[x * SIDE + z]);
            }
            return highest == Short.MIN_VALUE ? UNKNOWN : highest;
        }

        private static int chunk(double block) {
            return (int) Math.floor(block) >> 4;
        }
    }
}
