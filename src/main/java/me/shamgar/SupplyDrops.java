package me.shamgar;

import me.shamgar.tasks.RandomItemTask;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Chests with strong items that fall from the sky every few minutes, near the middle of the border. A beam of light
 * marks the place from the announcement until someone opens the chest.
 */
public class SupplyDrops implements Listener {

    // Seconds
    private static final int PERIOD = 180, WARNING = 30, FALL = 3;
    /** The place is the middle of the border this long after the landing, so a moving one doesn't leave it behind at once. */
    private static final int AHEAD = 8;

    private static final int ITEMS = 3;
    private static final int FALL_HEIGHT = 60, BEAM_HEIGHT = 150;

    /** Rare, but nothing to fight with. */
    private static final Set<Material> DULL = Set.of(Material.HEART_OF_THE_SEA, Material.NETHER_STAR, Material.ENDER_CHEST,
            Material.SHULKER_BOX, Material.BREEZE_ROD, Material.NETHERITE_SCRAP, Material.ANCIENT_DEBRIS);

    private static final class Drop {
        private Location place; // where the chest stands or will stand, in the middle of the block
        private final List<Display> beam = new ArrayList<>();
        private ItemDisplay falling;
        private boolean landed;
    }

    private final McManhunt plugin;
    private final List<Drop> drops = new ArrayList<>(); // not opened yet
    private final Set<Block> chests = new HashSet<>(); // of this round, also opened ones
    private Drop next; // announced, but not landed
    private World world;
    private BukkitTask task;
    private int seconds;

    public SupplyDrops(McManhunt plugin) {
        this.plugin = plugin;
    }

    /** Starts the drops of a round, after the border was started. */
    public void start(World world) {
        stop();
        this.world = world;
        seconds = 0;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    /** No more drops. Chests that have landed stay. */
    public void stop() {
        if (task == null) return;
        task.cancel();
        task = null;
        for (Drop drop : drops) hide(drop);
        drops.clear();
        chests.clear();
        next = null;
        world.removePluginChunkTickets(plugin);
        world = null;
    }

    private void tick() {
        // Broken or blown up
        drops.removeIf(drop -> {
            boolean gone = drop.landed && drop.place.getBlock().getType() != Material.CHEST;
            if (gone) hide(drop);
            return gone;
        });
        int left = PERIOD - ++seconds % PERIOD; // until the next landing
        if (left == WARNING) announce();
        if (next == null) return;
        if (left <= FALL && !isInside(next.place)) {
            // Should not happen, but nobody can get to a chest outside the border
            hide(next);
            place(next, left);
            tell("§6The supply drop changed course: §f" + coordinates(next));
        }
        if (left == FALL) fall(next);
        if (left == PERIOD) land();
    }

    // ---- where ----

    private void announce() {
        next = new Drop();
        drops.add(next);
        place(next, WARNING);
        plugin.announce("§6§lSUPPLY DROP", "§fin " + WARNING + " seconds at §e" + coordinates(next), Sound.BLOCK_BELL_RESONATE, 1f);
        if (!isInside(next.place)) tell("§7That is still outside, but the border is moving there. It will be inside when the drop lands.");
    }

    /** Finds a place for a drop that lands in some seconds, and puts the beam there. */
    private void place(Drop drop, int secondsLeft) {
        BorderController border = plugin.getBorderController();
        Location middle = border.centerIn(world, (secondsLeft + AHEAD) * 20);
        double reach = border.sizeAfterShrink(world) * 0.1;
        Random random = plugin.getRandom();
        drop.place = null;
        for (int i = 0; i < 60 && drop.place == null; i++) {
            Location spot = plugin.checkColumnSafe(world, (int) Math.floor(middle.getX() + (random.nextDouble() * 2 - 1) * reach),
                    (int) Math.floor(middle.getZ() + (random.nextDouble() * 2 - 1) * reach));
            // Not on a tree
            if (spot == null) continue;
            Material ground = spot.clone().subtract(0, 1, 0).getBlock().getType();
            if (!Tag.LEAVES.isTagged(ground) && !Tag.LOGS.isTagged(ground)) drop.place = spot;
        }
        // In the sea or a dense forest
        if (drop.place == null) drop.place = onGround(middle);
        // Keeps the displays and the chest loaded while nobody is near
        world.addPluginChunkTicket(drop.place.getBlockX() >> 4, drop.place.getBlockZ() >> 4, plugin);
        beam(drop, Material.WHITE_STAINED_GLASS, 0.2f);
        beam(drop, Material.ORANGE_STAINED_GLASS, 0.5f);
    }

    private Location onGround(Location at) {
        int x = at.getBlockX(), z = at.getBlockZ();
        return new Location(world, x + 0.5, world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1, z + 0.5);
    }

    private boolean isInside(Location place) {
        Location center = world.getWorldBorder().getCenter();
        double reach = world.getWorldBorder().getSize() / 2 - 3;
        return Math.abs(place.getX() - center.getX()) <= reach && Math.abs(place.getZ() - center.getZ()) <= reach;
    }

    /** Places of the drops nobody has opened yet, also of an announced one. Where one has landed, there is a chest. */
    public List<Location> getPlaces() {
        return drops.stream().map(drop -> drop.place.clone()).toList();
    }

    private static String coordinates(Drop drop) {
        return drop.place.getBlockX() + ", " + drop.place.getBlockY() + ", " + drop.place.getBlockZ();
    }

    // ---- what you see ----

    private void beam(Drop drop, Material glass, float width) {
        drop.beam.add(world.spawn(drop.place, BlockDisplay.class, d -> {
            d.setBlock(glass.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-width / 2, 0, -width / 2), new AxisAngle4f(),
                    new Vector3f(width, BEAM_HEIGHT, width), new AxisAngle4f()));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(10); // as far as the server sends it
            d.setPersistent(false);
        }));
    }

    private void fall(Drop drop) {
        drop.falling = world.spawn(drop.place.clone().add(0, FALL_HEIGHT, 0), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.CHEST));
            d.setTransformation(new Transformation(new Vector3f(0, 0.5f, 0), new AxisAngle4f(), new Vector3f(1), new AxisAngle4f()));
            d.setTeleportDuration(FALL * 20 - 5); // the client moves it smoothly
            d.setViewRange(10);
            d.setPersistent(false);
        });
        // The client has to know the start first
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (drop.falling != null) drop.falling.teleport(drop.place);
        }, 3L);
        world.playSound(drop.place, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 4f, 0.6f);
    }

    private static void hide(Drop drop) {
        drop.beam.forEach(Display::remove);
        drop.beam.clear();
        if (drop.falling != null) drop.falling.remove();
        drop.falling = null;
    }

    private static void tell(String message) {
        for (Player player : Bukkit.getOnlinePlayers()) player.sendMessage(Component.text(message));
    }

    // ---- the chest ----

    private void land() {
        Drop drop = next;
        next = null;
        if (drop.falling != null) drop.falling.remove();
        drop.falling = null;
        drop.place = onGround(drop.place); // someone may have built or dug there
        Block block = drop.place.getBlock();
        block.setType(Material.CHEST);
        Chest chest = (Chest) block.getState();
        chest.customName(Component.text("§6§lSupply Drop"));
        chest.update();
        fill(((Chest) block.getState()).getBlockInventory());
        drop.landed = true;
        chests.add(block);
        world.playSound(drop.place, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.8f);
        world.spawnParticle(Particle.EXPLOSION, drop.place, 4, 0.8, 0.5, 0.8, 0);
        world.spawnParticle(Particle.FIREWORK, drop.place, 40, 0.3, 0.5, 0.3, 0.2);
        tell("§6§lThe supply drop has landed §fat §e" + coordinates(drop) + "§f!");
    }

    private void fill(Inventory chest) {
        List<Material> loot = new ArrayList<>(plugin.getAllowedItems().stream().distinct()
                .filter(m -> Rarity.of(m).compareTo(Rarity.EPIC) >= 0 && !DULL.contains(m)).toList());
        if (loot.size() < ITEMS) loot = new ArrayList<>(plugin.getAllowedItems()); // the owner's own list has nothing better
        Collections.shuffle(loot, plugin.getRandom());
        for (int i = 0; i < Math.min(ITEMS, loot.size()); i++) {
            chest.setItem(11 + 2 * i, RandomItemTask.makeStack(loot.get(i), plugin.getRandom()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (event.getInventory() instanceof DoubleChestInventory both) { // someone put another chest next to it
            claim(player, both.getLeftSide().getLocation().getBlock());
            claim(player, both.getRightSide().getLocation().getBlock());
        } else if (event.getInventory().getLocation() != null) {
            claim(player, event.getInventory().getLocation().getBlock());
        }
    }

    /** Broken blocks drop nothing during a round, not even what is in them. These chests are the exception. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!chests.remove(block) || !(block.getState() instanceof Chest chest)) return;
        claim(event.getPlayer(), block);
        for (ItemStack item : chest.getBlockInventory()) {
            if (item != null) world.dropItemNaturally(block.getLocation(), item);
        }
        chest.getBlockInventory().clear();
    }

    private void claim(Player player, Block block) {
        if (player.getGameMode() != GameMode.SURVIVAL) return; // spectators can look into chests
        for (Drop drop : drops) {
            if (!drop.landed || !drop.place.getBlock().equals(block)) continue;
            drops.remove(drop);
            hide(drop);
            tell("§6§l" + player.getName() + " §egot to the supply drop first!");
            Inventory loot = ((Chest) block.getState()).getBlockInventory();
            if (loot.contains(Material.NETHERITE_SWORD)) plugin.getBattleMusic().got(BattleMusic.Theme.SWORD);
            if (loot.contains(Material.MACE)) plugin.getBattleMusic().got(BattleMusic.Theme.MACE);
            return;
        }
    }
}
