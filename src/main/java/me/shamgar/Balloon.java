package me.shamgar;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The striped hot air balloon that carries a supply drop down. Everything rides on one invisible display, so only that
 * one has to be moved, and the client does it smoothly.
 */
final class Balloon {

    /** The envelope from the bottom up: height above the chest, radius and thickness of each layer. */
    private static final float[][] LAYERS = {{2.4f, 0.8f, 0.6f}, {3.0f, 1.5f, 0.7f}, {3.7f, 2.1f, 0.9f}, {4.6f, 2.5f, 1.7f},
            {6.3f, 2.1f, 0.8f}, {7.1f, 1.5f, 0.5f}, {7.6f, 0.8f, 0.3f}};
    /** Pairs of opposite sides. An even number, so that the two colours take turns all the way around. */
    private static final int PAIRS = 6;
    // The same as a round shape, for projectiles
    private static final double MIDDLE = 5.2, RADIUS = 2.5, HALF_HEIGHT = 2.9;

    private enum State { FLOATING, POPPED, LEAVING }

    private final Location ground;
    private final double sinking; // blocks per tick
    private final BooleanSupplier canPop;
    private final Consumer<Player> onPop; // who did it, or null if it was not a player
    private final Runnable onCrash;

    private final ItemDisplay carrier, chest;
    private final List<Display> envelope = new ArrayList<>(); // and the ropes
    private final BukkitTask task;
    private State state = State.FLOATING;
    private double height, speed;
    private int age;

    /** Floats down and is on the ground after that many ticks. onCrash runs if the chest gets there sooner. */
    Balloon(McManhunt plugin, Location ground, double height, int ticks, BooleanSupplier canPop, Consumer<Player> onPop, Runnable onCrash) {
        this.ground = ground.clone();
        this.height = height;
        this.sinking = height / ticks;
        this.canPop = canPop;
        this.onPop = onPop;
        this.onCrash = onCrash;

        carrier = spawn(ItemDisplay.class, new Vector3f(), new Quaternionf(), new Vector3f(1), d -> d.setTeleportDuration(3));
        chest = spawn(ItemDisplay.class, new Vector3f(0, 0.5f, 0), new Quaternionf(), new Vector3f(1),
                d -> d.setItemStack(new ItemStack(Material.CHEST)));
        carrier.addPassenger(chest);
        for (float[] layer : LAYERS) {
            // Every box reaches from one side through the middle to the opposite side
            float width = (float) (2 * layer[1] * Math.tan(Math.PI / (2 * PAIRS)));
            for (int i = 0; i < PAIRS; i++) {
                boolean red = i % 2 == 0;
                Quaternionf turn = new Quaternionf().rotateY((float) Math.PI * i / PAIRS);
                // White ones are a bit thicker, because surfaces at the same height would flicker
                envelope(red ? Material.RED_CONCRETE : Material.WHITE_CONCRETE, turn, new Vector3f(0, layer[0] - (red ? 0 : 0.02f), 0),
                        new Vector3f(width, layer[2] + (red ? 0 : 0.04f), 2 * layer[1]));
            }
        }
        for (int corner = 0; corner < 4; corner++) {
            envelope(Material.STRIPPED_OAK_WOOD, new Quaternionf(), new Vector3f(corner % 2 == 0 ? -0.4f : 0.4f, 0.8f, corner < 2 ? -0.4f : 0.4f),
                    new Vector3f(0.06f, 1.7f, 0.06f));
        }
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2L, 1L); // the client has to know the start first
    }

    /** A box that stands on the middle of its bottom. */
    private void envelope(Material block, Quaternionf turn, Vector3f bottom, Vector3f size) {
        Vector3f corner = turn.transform(new Vector3f(-size.x / 2, 0, -size.z / 2)).add(bottom);
        BlockDisplay display = spawn(BlockDisplay.class, corner, turn, size, d -> d.setBlock(block.createBlockData()));
        carrier.addPassenger(display);
        envelope.add(display);
    }

    private <T extends Display> T spawn(Class<T> type, Vector3f offset, Quaternionf turn, Vector3f size, Consumer<T> more) {
        return ground.getWorld().spawn(position(), type, d -> {
            d.setTransformation(new Transformation(offset, turn, size, new Quaternionf(new AxisAngle4f())));
            d.setBrightness(new Display.Brightness(15, 15));
            d.setViewRange(10); // as far as the server sends it
            d.setPersistent(false);
            more.accept(d);
        });
    }

    /** Sways a little, but not near the ground. Stays above its block, whose chunk is kept loaded. */
    private Location position() {
        double sway = 0.4 * Math.min(1, height / 15);
        return ground.clone().add(Math.sin(age / 19.0) * sway, height, Math.cos(age / 23.0) * sway);
    }

    private void tick() {
        age++;
        switch (state) {
            case FLOATING -> {
                height = Math.max(0, height - sinking);
                World world = ground.getWorld();
                if (age % 3 == 0) world.spawnParticle(Particle.FLAME, position().add(0, 1.9, 0), 2, 0.1, 0.1, 0.1, 0.02, null, true);
                if (canPop.getAsBoolean()) {
                    for (Projectile projectile : world.getNearbyEntitiesByType(Projectile.class, position().add(0, MIDDLE, 0), 12)) {
                        if (!isHitBy(projectile)) continue;
                        pop(projectile);
                        break;
                    }
                }
            }
            case POPPED -> {
                speed += 0.04;
                height -= speed;
                if (height <= 0) {
                    onCrash.run();
                    return;
                }
            }
            case LEAVING -> {
                speed = Math.min(0.7, speed + 0.01);
                height += speed;
                if (speed >= 0.7 && height > 90) {
                    remove();
                    return;
                }
            }
        }
        carrier.teleport(position());
    }

    /** Whether its way during the last tick went through the envelope. */
    private boolean isHitBy(Projectile projectile) {
        Vector way = projectile.getVelocity();
        if (projectile.getTicksLived() < 1 || way.lengthSquared() < 0.01) return false; // just shot, or stuck in a block
        // Squeezed so that the envelope is a ball with the radius 1 around 0
        Vector squeeze = new Vector(1 / RADIUS, 1 / HALF_HEIGHT, 1 / RADIUS);
        Vector to = projectile.getLocation().subtract(position().add(0, MIDDLE, 0)).toVector().multiply(squeeze);
        way.multiply(squeeze);
        double back = Math.clamp(to.dot(way) / way.lengthSquared(), 0, 1); // to the closest point of the way
        return to.subtract(way.multiply(back)).lengthSquared() <= 1;
    }

    private void pop(Projectile projectile) {
        state = State.POPPED;
        envelope.forEach(Display::remove);
        World world = ground.getWorld();
        Location middle = position().add(0, MIDDLE, 0);
        for (Color color : new Color[]{Color.RED, Color.WHITE}) {
            world.spawnParticle(Particle.DUST, middle, 80, 1.2, 1.4, 1.2, 0, new Particle.DustOptions(color, 3f), true);
        }
        world.playSound(middle, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 6f, 1.2f);
        onPop.accept(projectile.getShooter() instanceof Player player ? player : null);
        projectile.remove();
    }

    boolean isPopped() {
        return state == State.POPPED;
    }

    /** Leaves the chest behind and flies away. */
    void leave() {
        chest.remove();
        state = State.LEAVING;
    }

    void remove() {
        task.cancel();
        chest.remove();
        envelope.forEach(Display::remove);
        carrier.remove();
    }
}
