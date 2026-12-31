package me.shamgar;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The lobby: a floating cherry island with a beacon plaza, ponds and waterfalls.
 * The whole island is first drawn into a grid (coordinates relative to the beacon) and only then
 * placed, so later steps can look at what earlier ones built. It is the same island every time.
 */
public final class LobbyIsland {

    /** The walkable island ends inside this radius. */
    public static final int RADIUS = 24;

    // Size of the grid around the beacon
    private static final int REACH = 45;
    private static final int LOW = -24;
    private static final int HIGH = 16;

    private static final String WATER = "water";
    private static final String GRASS = "grass_block";
    private static final String GLOW = "pearlescent_froglight";
    private static final String LANTERN = "lantern";
    private static final String HANGING_LANTERN = "lantern[hanging=true]";
    private static final String CHERRY = "cherry_leaves[persistent=true]";
    private static final String ROOF = "waxed_oxidized_cut_copper";

    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final String[] SIDE_NAMES = {"east", "west", "south", "north"};

    /** One quarter of the plaza floor, mirrored to the other three. The beacon is the top left corner. */
    private static final String[] PLAZA = {
            "BQDDDDLG",
            "QQAACCPG",
            "DAPPCCPG",
            "DAPPCPG",
            "DCCCLPG",
            "DCCPPG",
            "LPPGG",
            "GGG"
    };

    interface Placer {
        void place(int dx, int dy, int dz, String block);
    }

    /** A path: points along its middle line and how far it reaches to each side of it. */
    private record Path(List<double[]> line, double halfWidth) {
    }

    private record Tree(int x, int z, double size, double leanX, double leanZ) {
    }

    private final String[][][] grid = new String[2 * REACH + 1][HIGH - LOW + 1][2 * REACH + 1];
    private final int[][] ground = new int[2 * REACH + 1][2 * REACH + 1];

    // The +X path is straight and flat because the parkour starts at its end
    private final List<Path> paths = List.of(
            new Path(curve(7, 0, 12, 0, 18, 0, 23, 0), 2.4),
            new Path(curve(-7, 0, -10, 1.5, -13, 2, -16, 0.5, -19, 0), 2.1),
            new Path(curve(0, 7, -1.5, 10, 0, 13, 3, 15, 5, 16), 2.1),
            new Path(curve(0, -7, 2, -10, 2.5, -13, 0.5, -16, 0, -18, 0, -20), 2.1));

    private final List<Tree> trees = List.of(
            new Tree(12, -11, 1.0, 2, -1.5),
            new Tree(13, 10, 0.95, -1.5, 2),
            new Tree(-17, 8, 1.0, 3, 1.5),
            new Tree(-8, -17, 1.0, -2.5, 1.5),
            new Tree(-3, 17, 0.62, -1.5, 1),
            new Tree(8, -18, 0.6, 1, 1));

    private LobbyIsland() {
    }

    /** Builds the island. The area has to be empty; floorY is the height of the beacon in the plaza floor. */
    public static void build(World world, int cx, int floorY, int cz) {
        Map<String, BlockData> cache = new HashMap<>();
        // No physics: water, petals and lanterns stay exactly where they are put
        layout((dx, dy, dz, block) -> world.getBlockAt(cx + dx, floorY + dy, cz + dz)
                .setBlockData(cache.computeIfAbsent(block, Bukkit::createBlockData), false));
    }

    /** Works out every block of the island, without needing a server. */
    static void layout(Placer placer) {
        LobbyIsland island = new LobbyIsland();
        island.design();
        for (int y = LOW; y <= HIGH; y++) {
            for (int x = -REACH; x <= REACH; x++) {
                for (int z = -REACH; z <= REACH; z++) {
                    String block = island.get(x, y, z);
                    if (block != null) placer.place(x, y, z, "minecraft:" + block);
                }
            }
        }
    }

    private void design() {
        terrain();
        plaza();
        paths.forEach(this::pave);

        // Two ponds. Each one runs over the rim and lands in the pool of a small island below,
        // so the water is always contained and never spreads, even if something updates it.
        pond(0, -11, 11.5, 4.3, 3.4);
        stream(0, -11, 13, 0, 1, 19);
        pond(0, -12, -10.5, 4.6, 3.6);
        stream(0, -13, -11, -1, 0, 19);
        islet(-24, -9, -11, 6.8, 8);
        pond(-9, -22.5, -11, 3.6, 2.7);
        waterfall(-20, -11, -1, 0, 0, -9);
        stream(-9, -25, -11, -1, 0, 30);
        islet(-36, -17, -11, 5.2, 5);
        pond(-17, -33.5, -11, 3, 2.4);
        waterfall(-31, -11, -1, 0, -9, -17);
        islet(-12, -11, 25, 5.4, 7);
        pond(-11, -11, 22.5, 2.7, 3);
        waterfall(-11, 20, 0, 1, 0, -11);

        planters();
        torii();
        moonGate();
        gazebo();
        lookout();
        bench(-5, 14, 0, 1, "east");
        bench(-12, -5, 1, 0, "south");
        for (int side = -1; side <= 1; side += 2) {
            lanternPost(10, 3 * side, 1, 0);
            lanternPost(21, 3 * side, 1, 0);
        }
        lanternPost(-13, 5, 1, 0);
        lanternPost(-13, -1, 1, 0);
        lanternPost(-4, 12, 0, 1);
        lanternPost(5, -12, 0, 1);

        for (Tree tree : trees) tree(tree.x, ground(tree.x, tree.z), tree.z, tree.size, tree.leanX, tree.leanZ);
        tree(-27, -9, -14, 0.4, -1, -1);
        tree(-38, -17, -9, 0.32, 0.5, 1);
        tree(-14, -11, 27, 0.38, -1, 0.5);

        rimDetails();
        boulder(-20, -6);
        boulder(20, 8);
        boulder(18, -6);
        boulder(-1, 20);
        boulder(-16, -15);
        grassUnderBlocks();
        plants();
        underside();
        connect();
    }

    // ---------------------------------------------------------------- terrain

    private static double rim(int x, int z) {
        double a = Math.atan2(z, x);
        double rim = 20.7 + 1.3 * Math.sin(3 * a + 0.8) + 1.0 * Math.sin(5 * a + 2.1) + 0.5 * Math.sin(9 * a + 4)
                + 1.3 * noise(x * 0.4, 0, z * 0.4)
                + 3 * Math.exp(-a * a * 12);
        return Math.min(rim, 23.6);
    }

    private boolean isLand(int x, int z) {
        double r = Math.hypot(x, z);
        if (r > 23.6) return false;
        if (x > 0 && x <= 23 && Math.abs(z) <= 3) return true; // the +X path
        if (Math.hypot(x + 19, z) < 4.2) return true; // the lookout
        // The two places where the water runs over the edge
        if (Math.abs(x + 11) <= 2 && z > 10) return z <= 19;
        if (Math.abs(z + 11) <= 2 && x < -10) return x >= -19;
        return r < rim(x, z);
    }

    private void terrain() {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                if (!isLand(x, z)) continue;
                double r = Math.hypot(x, z);
                double inside = Math.max(0, 1 - r / rim(x, z)); // 0 at the rim, 1 in the middle

                // Gentle hills under the trees, level next to paths, plaza and water
                double hill = 0.7 * noise(x * 0.16 + 7, 3, z * 0.16);
                for (Tree tree : trees) {
                    hill += 2.6 * tree.size * Math.exp(-(sq(x - tree.x) + sq(z - tree.z)) / 26);
                }
                double level = Math.min(Math.min(pathDistance(x, z), waterDistance(x, z)), r - 9.5);
                int top = (int) Math.round(Math.min(Math.max(hill, -0.6), Math.min(2, level * 0.65)));
                if (level < 1.2) top = 0;
                if (r > rim(x, z) - 1.6 && level > 2) top--;
                top = Math.max(-1, Math.min(2, top));
                ground[x + REACH][z + REACH] = top;

                // Underside: a shallow bowl with several long points hanging from it
                double depth = 2.6 + 9.5 * Math.pow(inside, 0.75) + 1.6 * noise(x * 0.35, 9, z * 0.35)
                        + point(x, z, -1, 1, 6.5, 12) + point(x, z, 8, -7, 4.8, 11)
                        + point(x, z, -9, -6, 4.6, 8) + point(x, z, 6, 9, 4.6, 11)
                        + point(x, z, -8, 9, 4.2, 7) + point(x, z, 15, 2, 3.8, 10)
                        + point(x, z, -15, 1, 3.6, 8) + point(x, z, 0, -15, 3.8, 10);
                column(x, top, z, Math.max(-23, (int) Math.round(-depth)), rnd(x, 1, z) < 0.5 ? 2 : 1);
            }
        }
    }

    /** One hanging point of the underside. */
    private static double point(int x, int z, double px, double pz, double radius, double length) {
        double d = Math.hypot(x - px, z - pz) / radius;
        return d >= 1 ? 0 : length * Math.pow(1 - d, 1.25);
    }

    private void column(int x, int top, int z, int bottom, int soil) {
        for (int y = bottom; y <= top; y++) {
            String block;
            if (y == top) block = GRASS;
            else if (y > top - soil) block = rnd(x, y, z) < 0.2 ? "rooted_dirt" : "dirt";
            else block = rock(x, y, z, top);
            set(x, y, z, block);
        }
    }

    /** Stone that gets darker the deeper it is, in patches instead of single random blocks. */
    private static String rock(int x, int y, int z, int top) {
        double depth = (top - y) + 4 * noise(x * 0.28, y * 0.28, z * 0.28) + 2 * rnd(x, y, z);
        double patch = noise(x * 0.4 + 50, y * 0.4, z * 0.4);
        if (depth < 5) return patch > 0.2 ? "moss_block" : patch > -0.05 ? "mossy_cobblestone" : "stone";
        if (depth < 9) return patch > 0.25 ? "andesite" : patch < -0.45 ? "mossy_cobblestone" : "stone";
        if (depth < 13) return patch > 0.1 ? "tuff" : "andesite";
        if (depth < 17) return patch > 0.2 ? "deepslate" : "tuff";
        return patch > 0.3 ? "cobbled_deepslate" : "deepslate";
    }

    private void islet(int cx, int top, int cz, double radius, double depth) {
        int reach = (int) radius + 1;
        for (int x = cx - reach; x <= cx + reach; x++) {
            for (int z = cz - reach; z <= cz + reach; z++) {
                double r = Math.hypot(x - cx, z - cz) / (radius + noise(x * 0.5, 4, z * 0.5));
                if (r >= 1 || x > -6) continue;
                double thick = 1.6 + depth * Math.pow(1 - r, 0.9) + noise(x * 0.5, 8, z * 0.5);
                column(x, top, z, Math.max(LOW + 1, (int) Math.round(top - thick)), rnd(x, 1, z) < 0.3 ? 2 : 1);
            }
        }
    }

    // ------------------------------------------------------------------ water

    private void pond(int y, double cx, double cz, double rx, double rz) {
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                double d = sq((x - cx) / rx) + sq((z - cz) / rz) + 0.25 * noise(x * 0.6, 5, z * 0.6);
                if (d < 1) water(x, y, z, d < 0.45);
            }
        }
    }

    /** Three blocks wide, from the pond to the rim. */
    private void stream(int y, int x, int z, int dirX, int dirZ, int end) {
        while (Math.abs(dirX != 0 ? x : z) <= end) {
            for (int w = -1; w <= 1; w++) water(x + w * dirZ, y, z + w * dirX, false);
            x += dirX;
            z += dirZ;
        }
    }

    private void water(int x, int y, int z, boolean deep) {
        set(x, y, z, WATER);
        int bed = y - 1;
        if (deep) set(x, bed--, z, WATER);
        set(x, bed, z, rnd(x, 2, z) < 0.14 ? "sea_lantern" : rnd(x, 3, z) < 0.5 ? "clay" : "prismarine");
        set(x, bed - 1, z, "stone");
        // The banks have to hold the water
        for (int[] side : SIDES) {
            if (get(x + side[0], y, z + side[1]) == null) set(x + side[0], y, z + side[1], "mossy_cobblestone");
            set(x + side[0], y + 1, z + side[1], null);
        }
        set(x, y + 1, z, null);
    }

    /** Three blocks of water falling from just outside a rim into the pool below. */
    private void waterfall(int x, int z, int dirX, int dirZ, int from, int pool) {
        for (int w = -1; w <= 1; w++) water(x + w * dirZ, pool, z + w * dirX, false);
        for (int w = -1; w <= 1; w++) {
            int wx = x + w * dirZ;
            int wz = z + w * dirX;
            // Exactly what the game itself would make of it: one flowing block, then falling water
            set(wx, from, wz, "water[level=1]");
            for (int y = from - 1; y > pool; y--) set(wx, y, wz, "water[level=8]");
        }
    }

    private static double waterDistance(int x, int z) {
        double a = 4 * (Math.hypot((x + 11) / 4.3, (z - 11.5) / 3.4) - 1);
        double b = 4 * (Math.hypot((x + 12) / 4.6, (z + 10.5) / 3.6) - 1);
        double streamA = z > 11 ? Math.abs(x + 11) - 1.5 : 99;
        double streamB = x < -12 ? Math.abs(z + 11) - 1.5 : 99;
        return Math.min(Math.min(a, b), Math.min(streamA, streamB));
    }

    // -------------------------------------------------------- plaza and paths

    private void plaza() {
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                String row = PLAZA[Math.abs(z)];
                if (Math.abs(x) >= row.length()) continue;
                set(x, 0, z, switch (row.charAt(Math.abs(x))) {
                    case 'B' -> "beacon";
                    case 'D' -> "dark_prismarine";
                    case 'A' -> "waxed_oxidized_cut_copper";
                    case 'P' -> "cherry_planks";
                    case 'L' -> GLOW;
                    case 'G' -> "stone_bricks";
                    case 'C' -> "calcite";
                    default -> "smooth_quartz";
                });
                set(x, -1, z, Math.abs(x) <= 1 && Math.abs(z) <= 1 ? "iron_block" : "stone");
            }
        }
    }

    private void pave(Path path) {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                if (Math.hypot(x, z) < 7.5 || !isLand(x, z)) continue;
                double d = distance(path, x, z);
                if (d > path.halfWidth) continue;
                boolean border = d > path.halfWidth - 1;
                double roll = rnd(x, 0, z);
                set(x, 0, z, border ? (roll < 0.15 ? "mossy_stone_bricks" : "stone_bricks")
                        : roll < 0.3 ? "polished_andesite" : "smooth_stone");
            }
        }
        // Pairs of lights in the border, evenly spaced along the path
        double walked = 2;
        for (int i = 1; i < path.line.size() - 1; i++) {
            double[] p = path.line.get(i);
            double[] next = path.line.get(i + 1);
            double stepX = next[0] - p[0];
            double stepZ = next[1] - p[1];
            double step = Math.hypot(stepX, stepZ);
            walked += step;
            if (walked < 4 || step == 0) continue;
            walked -= 4;
            for (int side = -2; side <= 2; side += 4) {
                int x = (int) Math.round(p[0] - side * stepZ / step);
                int z = (int) Math.round(p[1] + side * stepX / step);
                String floor = get(x, 0, z);
                if (Math.hypot(x, z) > 7.5 && floor != null && floor.endsWith("stone_bricks")) set(x, 0, z, GLOW);
            }
        }
    }

    private double pathDistance(int x, int z) {
        double best = 99;
        for (Path path : paths) best = Math.min(best, distance(path, x, z) - path.halfWidth);
        // The gazebo and the lookout are level too
        best = Math.min(best, Math.max(Math.abs(x - 5), Math.abs(z - 16)) - 3);
        return Math.min(best, Math.hypot(x + 19, z) - 3.6);
    }

    private static double distance(Path path, int x, int z) {
        double best = 99;
        for (double[] p : path.line) best = Math.min(best, Math.hypot(x - p[0], z - p[1]));
        return best;
    }

    /** Points of a smooth curve through the given x, z pairs. */
    private static List<double[]> curve(double... p) {
        List<double[]> points = new ArrayList<>();
        int last = p.length / 2 - 1;
        for (int i = 0; i < last; i++) {
            int a = Math.max(0, i - 1) * 2;
            int d = Math.min(last, i + 2) * 2;
            for (double t = 0; t <= 1; t += 0.05) {
                double[] point = new double[2];
                for (int k = 0; k < 2; k++) {
                    double p0 = p[a + k], p1 = p[i * 2 + k], p2 = p[i * 2 + 2 + k], p3 = p[d + k];
                    point[k] = 0.5 * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t
                            + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t);
                }
                points.add(point);
            }
        }
        return points;
    }

    // ------------------------------------------------------------- structures

    /** Four curved flower beds around the plaza. */
    private void planters() {
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                double r = Math.hypot(x, z);
                int side = Math.min(Math.abs(x), Math.abs(z));
                if (side < 4 || r < 8.45 || r > 10.4) continue;
                set(x, 0, z, "dirt");
                boolean edge = r < 9.3 || side == 4;
                set(x, 1, z, edge ? "smooth_quartz" : GRASS);
                if (side == 4 && r < 9.3) set(x, 2, z, LANTERN);
                if (side == 7) set(x, 2, z, "flowering_azalea");
            }
        }
    }

    /** The gate over the +X path. Its opening is 5 wide and 5 high. */
    private void torii() {
        for (int side = -1; side <= 1; side += 2) {
            set(16, 0, 3 * side, "stone_bricks");
            set(16, 1, 3 * side, "polished_deepslate");
            for (int y = 2; y <= 7; y++) set(16, y, 3 * side, "stripped_cherry_log");
            set(16, 6, 4 * side, "stripped_cherry_log[axis=z]");
            set(16, 5, 4 * side, HANGING_LANTERN);
        }
        for (int z = -2; z <= 2; z++) set(16, 6, z, "stripped_cherry_log[axis=z]");
        set(16, 7, 0, GLOW);
        for (int z = -5; z <= 5; z++) {
            set(16, 8, z, "stripped_cherry_log[axis=z]");
            for (int x = 15; x <= 17; x++) set(x, 9, z, ROOF + "_slab");
        }
        // The ends of the roof curve up
        for (int x = 15; x <= 17; x++) {
            set(x, 9, 5, ROOF + "_stairs[facing=south]");
            set(x, 9, -5, ROOF + "_stairs[facing=north]");
            set(x, 9, 6, ROOF + "_slab[type=top]");
            set(x, 9, -6, ROOF + "_slab[type=top]");
        }
    }

    /** A round stone gate over the path to the north. */
    private void moonGate() {
        for (int x = -5; x <= 5; x++) {
            for (int y = 0; y <= 8; y++) {
                double d = Math.hypot(x, y - 3.5);
                if (d < 3.2 || d > 5) continue;
                set(x, y, -18, d > 4.1 ? "stone_bricks" : "calcite");
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            set(5 * side, 1, -18, "stone_bricks");
            set(3 * side, 1, -17, "stone_brick_wall");
            set(3 * side, 2, -17, LANTERN);
        }
        // Overgrown on one side
        cloud(-4, 6.5, -18, 1.9, 1.8, "flowering_azalea_leaves[persistent=true]");
        cloud(5, 1.5, -18, 1.7, 1.6, "azalea_leaves[persistent=true]");
    }

    private void gazebo() {
        int cx = 5;
        int cz = 16;
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                boolean edge = Math.abs(x - cx) == 2 || Math.abs(z - cz) == 2;
                set(x, 0, z, edge ? "stone_bricks" : "cherry_planks");
            }
        }
        for (int x = cx - 2; x <= cx + 2; x += 4) {
            for (int z = cz - 2; z <= cz + 2; z += 4) {
                for (int y = 1; y <= 3; y++) set(x, y, z, "stripped_cherry_log");
            }
        }
        for (int step = 0; step < 3; step++) roof(cx, 4 + step, cz, 3 - step);
        set(cx, 7, cz, ROOF + "_slab");
        set(cx, 6, cz, "cherry_planks");
        set(cx, 5, cz, "iron_chain");
        set(cx, 4, cz, HANGING_LANTERN);
        for (int z = cz - 1; z <= cz + 1; z++) set(cx + 2, 1, z, "cherry_stairs[facing=east]");
        for (int x = cx - 1; x <= cx + 1; x++) set(x, 1, cz + 2, "cherry_stairs[facing=south]");
    }

    /** One square ring of roof stairs. */
    private void roof(int cx, int y, int cz, int half) {
        String stairs = ROOF + "_stairs";
        for (int i = -half + 1; i < half; i++) {
            set(cx + i, y, cz - half, stairs + "[facing=south]");
            set(cx + i, y, cz + half, stairs + "[facing=north]");
            set(cx - half, y, cz + i, stairs + "[facing=east]");
            set(cx + half, y, cz + i, stairs + "[facing=west]");
        }
        set(cx - half, y, cz - half, stairs + "[facing=south,shape=outer_left]");
        set(cx + half, y, cz - half, stairs + "[facing=south,shape=outer_right]");
        set(cx + half, y, cz + half, stairs + "[facing=north,shape=outer_left]");
        set(cx - half, y, cz + half, stairs + "[facing=north,shape=outer_right]");
    }

    /** A round terrace at the end of the -X path, with a view of the waterfalls and the small islands. */
    private void lookout() {
        for (int x = -23; x <= -15; x++) {
            for (int z = -4; z <= 4; z++) {
                double d = Math.hypot(x + 19, z);
                if (d > 4.2) continue;
                // Blocks next to the outside, also diagonally, so that the wall is closed
                boolean edge = Math.hypot(Math.abs(x + 19) + 1, Math.abs(z) + 1) > 4.2;
                set(x, 0, z, edge ? "stone_bricks" : d < 0.5 ? GLOW : d > 2 ? "calcite" : "dark_prismarine");
                if (edge && x < -17) {
                    boolean post = z == 0 || x == -18;
                    set(x, 1, z, post ? "stone_bricks" : "cherry_fence");
                    if (post) set(x, 2, z, LANTERN);
                }
            }
        }
    }

    /** Three seats next to a pond, with their backs to the given side. */
    private void bench(int x, int z, int dirX, int dirZ, String back) {
        for (int i = -1; i <= 1; i++) {
            int bx = x + i * dirX;
            int bz = z + i * dirZ;
            set(bx, 0, bz, "stone_bricks");
            set(bx, 1, bz, "cherry_stairs[facing=" + back + "]");
            set(bx, 2, bz, null);
        }
    }

    /** A post with two hanging lanterns, its arms along the given direction. */
    private void lanternPost(int x, int z, int dirX, int dirZ) {
        int y = ground(x, z);
        set(x, y + 1, z, "stone_brick_wall");
        for (int i = 2; i <= 4; i++) set(x, y + i, z, "cherry_fence");
        for (int side = -1; side <= 1; side += 2) {
            set(x + side * dirX, y + 4, z + side * dirZ, "cherry_fence");
            set(x + side * dirX, y + 3, z + side * dirZ, HANGING_LANTERN);
        }
    }

    // ------------------------------------------------------------------ trees

    /** A cherry tree: a bent trunk that splits into branches, each carrying its own cloud of leaves. */
    private void tree(int x, int y, int z, double size, double leanX, double leanZ) {
        double height = 9 * size;
        double[] base = {x, y, z};
        double[] bend = {x + leanX * 0.9, y + height * 0.45, z + leanZ * 0.9};
        double[] fork = {x + leanX * 0.6, y + height * 0.72, z + leanZ * 0.6};
        double thick = size > 0.8 ? 1.05 : size > 0.5 ? 0.75 : 0.5;
        branch(base, bend, thick, thick * 0.8);
        branch(bend, fork, thick * 0.8, 0.55);
        if (size > 0.8) {
            for (int[] side : SIDES) {
                if (rnd(x + side[0], 6, z + side[1]) < 0.7) wood(x + 2 * side[0], y + 1, z + 2 * side[1]);
                wood(x + side[0], y + 1, z + side[1]);
            }
        }

        int branches = size > 0.8 ? 5 : size > 0.5 ? 4 : 3;
        double turn = 6.28 * rnd(x, y, z);
        for (int i = 0; i < branches; i++) {
            double angle = turn + i * 6.283 / branches;
            double reach = size * (3.8 + 1.2 * rnd(x, i, z));
            double[] end = {fork[0] + Math.cos(angle) * reach,
                    y + height * (0.68 + 0.34 * rnd(x, i + 20, z)), fork[2] + Math.sin(angle) * reach};
            branch(fork, end, 0.5, 0.5);
            cloud(end[0], end[1] + 0.6, end[2], size * (2.4 + 0.8 * rnd(x, i + 40, z)), Math.max(1.3, size * 1.7), CHERRY);
            if (size > 0.8 && i % 2 == 0) treeLantern((int) Math.round(end[0]), (int) Math.round(end[1]), (int) Math.round(end[2]));
        }
        double[] crown = {fork[0], y + height * 1.12, fork[2]};
        branch(fork, crown, 0.5, 0.5);
        cloud(crown[0], crown[1] + 0.5, crown[2], size * 3.1, Math.max(1.5, size * 2.3), CHERRY);
    }

    /** A lantern on a chain below the end of a branch, if there is room to walk under it. */
    private void treeLantern(int x, int y, int z) {
        while (y > 5 && get(x, y, z) != null) y--;
        if (y <= 5 || !isOpen(x, y - 1, z) || get(x, y - 1, z) != null) return;
        set(x, y, z, "iron_chain");
        set(x, y - 1, z, HANGING_LANTERN);
    }

    private void branch(double[] from, double[] to, double startRadius, double endRadius) {
        int steps = 4 * (int) Math.ceil(Math.abs(to[0] - from[0]) + Math.abs(to[1] - from[1]) + Math.abs(to[2] - from[2]));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double radius = startRadius + (endRadius - startRadius) * t;
            double px = from[0] + (to[0] - from[0]) * t;
            double py = from[1] + (to[1] - from[1]) * t;
            double pz = from[2] + (to[2] - from[2]) * t;
            for (int x = (int) Math.ceil(px - radius); x <= px + radius; x++) {
                for (int z = (int) Math.ceil(pz - radius); z <= pz + radius; z++) {
                    if (Math.hypot(x - px, z - pz) <= radius) wood(x, (int) Math.round(py), z);
                }
            }
        }
    }

    private void wood(int x, int y, int z) {
        if (isOpen(x, y, z)) set(x, y, z, "cherry_wood");
    }

    /** A flat-bottomed cloud of leaves with a ragged edge and a few strands hanging down. */
    private void cloud(double cx, double cy, double cz, double radius, double height, String leaves) {
        int reach = (int) Math.ceil(radius) + 1;
        for (int x = (int) cx - reach; x <= cx + reach; x++) {
            for (int z = (int) cz - reach; z <= cz + reach; z++) {
                int lowest = 99;
                for (int y = (int) (cy - height); y <= cy + height + 1; y++) {
                    double up = y - cy;
                    double d = (sq(x - cx) + sq(z - cz)) / sq(radius) + sq(up / (up < 0 ? height * 0.55 : height))
                            + 0.35 * noise(x * 0.55, y * 0.55, z * 0.55);
                    if (d < 1) {
                        leaf(x, y, z, leaves);
                        lowest = Math.min(lowest, y);
                    }
                }
                double edge = Math.hypot(x - cx, z - cz) / radius;
                if (lowest < 99 && edge > 0.55 && rnd(x, 7, z) < 0.3) {
                    int strand = 1 + (int) (2 * rnd(x, 8, z));
                    for (int i = 1; i <= strand; i++) leaf(x, lowest - i, z, leaves);
                }
            }
        }
        // A light hidden between the leaves makes the tree glow at night
        int x = (int) Math.round(cx);
        int y = (int) Math.round(cy + 1);
        int z = (int) Math.round(cz);
        if (radius > 1.8 && isLeaf(x, y + 1, z) && isLeaf(x, y, z)) set(x, y, z, GLOW);
    }

    private boolean isLeaf(int x, int y, int z) {
        String block = get(x, y, z);
        return block != null && block.startsWith("cherry_leaves");
    }

    private void leaf(int x, int y, int z, String leaves) {
        if (isOpen(x, y, z) && get(x, y, z) == null) set(x, y, z, leaves);
    }

    /** False where the air has to stay free: over the plaza, over the +X path and outside the island's space. */
    private static boolean isOpen(int x, int y, int z) {
        if (y > HIGH || y < LOW) return false;
        double r = Math.hypot(x, z);
        if (r < 7.5) return false;
        if (x > 0 && Math.abs(z) <= 2 && y <= 6) return false;
        return r < 24.8 || x < -5 && y < -2;
    }

    // ---------------------------------------------------------------- details

    /** Bushes that spill over the edge, and a few boulders. */
    private void rimDetails() {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                if (!isLand(x, z) || pathDistance(x, z) < 1.5 || waterDistance(x, z) < 1.5) continue;
                int y = ground(x, z);
                double patch = noise(x * 0.3 + 20, 1, z * 0.3);
                for (int[] side : SIDES) {
                    int ox = x + side[0];
                    int oz = z + side[1];
                    if (isLand(ox, oz) || Math.hypot(ox, oz) > 23.9) continue;
                    if (patch > 0.1) {
                        String leaves = rnd(x, 4, z) < 0.35 ? "flowering_azalea_leaves" : "azalea_leaves";
                        int drop = 1 + (int) (3 * rnd(ox, 5, oz));
                        for (int i = 0; i <= drop; i++) leaf(ox, y - i, oz, leaves + "[persistent=true]");
                        if (rnd(x, 9, z) < 0.5) leaf(x, y + 1, z, leaves + "[persistent=true]");
                    }
                }
            }
        }
    }

    private void boulder(int x, int z) {
        int y = ground(x, z);
        for (int i = 0; i < 12; i++) {
            int bx = x + i % 3 - 1;
            int bz = z + i / 3 % 2;
            int by = ground(bx, bz) + 1 + i / 6;
            if (get(bx, by, bz) != null || get(bx, by - 1, bz) == null || rnd(bx, by, bz) < 0.2 + 0.35 * (i / 6)) continue;
            double roll = rnd(bx, by + 40, bz);
            set(bx, by, bz, roll < 0.4 ? "mossy_cobblestone" : roll < 0.7 ? "andesite" : "stone");
        }
    }

    /** Grass would die under a solid block, so it is dirt there from the start. */
    private void grassUnderBlocks() {
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                for (int y = LOW; y < HIGH; y++) {
                    if (GRASS.equals(get(x, y, z)) && isFull(get(x, y + 1, z))) set(x, y, z, "dirt");
                }
            }
        }
    }

    private void plants() {
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                for (int y = -18; y <= 3; y++) {
                    if (!GRASS.equals(get(x, y, z)) || get(x, y + 1, z) != null) continue;
                    String plant = plant(x, y, z);
                    if (plant == null) continue;
                    if (plant.equals("peony") || plant.equals("lilac")) {
                        if (get(x, y + 2, z) != null) continue;
                        set(x, y + 1, z, plant + "[half=lower]");
                        set(x, y + 2, z, plant + "[half=upper]");
                    } else {
                        set(x, y + 1, z, plant);
                    }
                }
                // Lily pads, away from the current
                if (WATER.equals(get(x, 0, z)) && get(x, 1, z) == null && Math.hypot(x, z) < 17
                        && rnd(x, 12, z) < 0.22) {
                    set(x, 1, z, "lily_pad");
                }
            }
        }
    }

    private String plant(int x, int y, int z) {
        double roll = rnd(x, 10, z);
        // Fallen petals below the trees
        double under = 0;
        for (Tree tree : trees) {
            double d = Math.hypot(x - tree.x - tree.leanX, z - tree.z - tree.leanZ);
            under = Math.max(under, 1.3 - d / (7.5 * tree.size));
        }
        if (y < -4) under = 0.45;
        if (roll < under) {
            int amount = 1 + (int) Math.min(3, 4 * under * rnd(x, 11, z) + under);
            return "pink_petals[flower_amount=" + amount + ",facing=" + SIDE_NAMES[(int) (4 * rnd(x, 13, z))] + "]";
        }
        if (y == 0 && waterDistance(x, z) < 1.6 && rnd(x, 19, z) < 0.16) return "firefly_bush";
        boolean bed = y == 1 && Math.hypot(x, z) < 10.5;
        double kind = noise(x * 0.25 + 31, 2, z * 0.25);
        roll = rnd(x, 14, z);
        if (roll < (bed ? 0.9 : 0.16)) {
            if (kind > 0.3) return rnd(x, 15, z) < 0.3 ? "peony" : "pink_tulip";
            if (kind > 0) return rnd(x, 15, z) < 0.5 ? "allium" : "white_tulip";
            if (kind > -0.3) return "azure_bluet";
            return rnd(x, 15, z) < 0.5 ? "cornflower" : "oxeye_daisy";
        }
        if (roll < 0.42) return "short_grass";
        if (roll < 0.47) return "fern";
        if (roll < 0.5) return "bush";
        return null;
    }

    /** Glowing vines, roots and lichen below the islands. */
    private void underside() {
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) {
                int y = LOW;
                while (y < 0 && get(x, y, z) == null) y++;
                if (y >= 0 || !isFull(get(x, y, z)) || y - 1 < LOW) continue;
                double roll = rnd(x, 16, z);
                if (get(x, y, z).endsWith("dirt")) {
                    if (roll < 0.4) set(x, y - 1, z, "hanging_roots");
                } else if (roll < (noise(x * 0.35, 6, z * 0.35) > 0.2 ? 0.16 : 0.02)) {
                    int length = Math.min(y - LOW, 2 + (int) (5 * rnd(x, 17, z)));
                    for (int i = 1; i <= length; i++) {
                        boolean berries = rnd(x, 18 + i, z) < 0.45;
                        // At age 25 the vine is fully grown and stays as long as it is
                        set(x, y - i, z, i == length ? "cave_vines[age=25,berries=" + berries + "]"
                                : "cave_vines_plant[berries=" + berries + "]");
                    }
                } else if (y < -7 && roll > 0.94) {
                    set(x, y, z, "amethyst_block");
                    set(x, y - 1, z, "amethyst_cluster[facing=down]");
                } else if (roll < 0.22) {
                    set(x, y - 1, z, "glow_lichen[up=true,down=false]");
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Joins fences and walls to their neighbours, which the game only does with physics on. */
    private void connect() {
        for (int x = -REACH + 1; x < REACH; x++) {
            for (int z = -REACH + 1; z < REACH; z++) {
                for (int y = LOW; y < HIGH; y++) {
                    String block = get(x, y, z);
                    if (block == null || !(block.endsWith("_fence") || block.endsWith("_wall"))) continue;
                    boolean wall = block.endsWith("_wall");
                    StringBuilder data = new StringBuilder(block).append('[');
                    boolean[] joined = new boolean[4];
                    for (int i = 0; i < 4; i++) {
                        String other = get(x + SIDES[i][0], y, z + SIDES[i][1]);
                        joined[i] = other != null && (other.startsWith(block) || isFull(other));
                        data.append(SIDE_NAMES[i]).append('=')
                                .append(wall ? (joined[i] ? "low" : "none") : String.valueOf(joined[i])).append(',');
                    }
                    if (wall) {
                        // A straight piece of wall has no post, unless something stands on it
                        boolean straight = joined[0] == joined[1] && joined[2] == joined[3] && joined[0] != joined[2];
                        data.append("up=").append(!straight || get(x, y + 1, z) != null).append(',');
                    }
                    data.setCharAt(data.length() - 1, ']');
                    set(x, y, z, data.toString());
                }
            }
        }
    }

    /** True for whole solid blocks. */
    private static boolean isFull(String block) {
        if (block == null || block.startsWith(WATER)) return false;
        for (String part : new String[]{"leaves", "slab", "stairs", "_wall", "fence", "lantern", "chain", "petals",
                "roots", "vines", "lichen", "lily", "tulip", "allium", "bluet", "flower", "daisy", "peony", "short_grass",
                "fern", "bush", "cluster"}) {
            if (block.contains(part)) return block.equals("sea_lantern");
        }
        return true;
    }

    private String get(int x, int y, int z) {
        if (y < LOW || y > HIGH || Math.abs(x) > REACH || Math.abs(z) > REACH) return null;
        return grid[x + REACH][y - LOW][z + REACH];
    }

    private void set(int x, int y, int z, String block) {
        grid[x + REACH][y - LOW][z + REACH] = block;
    }

    private int ground(int x, int z) {
        return ground[x + REACH][z + REACH];
    }

    private static double sq(double v) {
        return v * v;
    }

    /** A number from 0 to 1 that is always the same for the same place. */
    private static double rnd(int x, int y, int z) {
        long h = x * 73856093L ^ y * 19349663L ^ z * 83492791L;
        h = (h ^ (h >>> 30)) * 0xbf58476d1ce4e5b9L;
        h = (h ^ (h >>> 27)) * 0x94d049bb133111ebL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }

    /** Smooth noise from -1 to 1. */
    private static double noise(double x, double y, double z) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = x - ix, fy = y - iy, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        double sum = 0;
        for (int i = 0; i < 8; i++) {
            int a = i & 1, b = i >> 1 & 1, c = i >> 2;
            sum += rnd(ix + a, iy + b + 1000, iz + c)
                    * (a == 1 ? fx : 1 - fx) * (b == 1 ? fy : 1 - fy) * (c == 1 ? fz : 1 - fz);
        }
        return sum * 2 - 1;
    }
}
