package me.shamgar;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.LockSupport;
import java.util.logging.Level;

/**
 * The strip of items that glides by at the top of the screen and stops on the rolled item, like a case opening:
 * it slows down evenly, so the winner comes into view long before the stop and creeps to the middle.
 * <p>
 * It is the name of a boss bar. The client shows a new name in its very next frame, so the frames don't have to wait
 * for the server's ticks: a thread of its own sends 120 per second. Everything that touches the game stays on the main thread.
 */
public final class ItemRoll {

    private static final long FRAME_NANOS = 1_000_000_000L / 120, TICK_NANOS = 50_000_000L;

    // In pixels of an icon that is 8 wide; the pack makes everything bigger. The line is always WIDTH, or it would
    // wobble because it is centered.
    private static final int ICON = 8, PITCH = 12, WIDTH = 112;
    // Free space at both ends, see space()
    private static final int MARGIN = 6;
    // Icons left and right of the middle that can be in view
    private static final int SIDE = 4;
    // Ticks the strip needs to unfold, and how long the name stays after the item was handed over
    private static final int OPEN = 6, STAY = 14;

    // Mixed into the strip now and then, to keep it exciting
    private static final Material[] TEASERS = {
            Material.MACE, Material.ELYTRA, Material.NETHERITE_SWORD, Material.NETHERITE_CHESTPLATE, Material.ENCHANTED_GOLDEN_APPLE,
            Material.TOTEM_OF_UNDYING, Material.TRIDENT, Material.DIAMOND_SWORD, Material.NETHER_STAR,
    };

    private static final Component[] STARS = { ItemSprites.particle("glitter_3"), ItemSprites.particle("glitter_5"), ItemSprites.particle("glitter_7") };

    // Languages whose letters our font can't make bigger
    private static final Set<String> OTHER_LETTERS = Set.of("ar", "fa", "hi", "ja", "kn", "ko", "lo", "lzh", "ta", "th", "zh", "zlm");

    // Changed only by the main thread
    private static final Map<UUID, ItemRoll> ROLLS = new ConcurrentHashMap<>();
    private static BukkitTask task;
    private static Thread painter; // guarded by ROLLS

    private final McManhunt plugin;
    private final Player player;
    private final World world;
    private final Material result;
    private final Runnable onDone;
    private final Material[] strip;
    private final int ticks;
    private final int steps;      // how many icons glide by
    private final int landTick;   // the strip stands still on the result from here on
    private final int revealTick; // from here on the name is shown, until the end
    private final boolean pack;   // the player has our font
    private final boolean bigName; // and it has the letters of their language
    private final double scale;
    private final long started = System.nanoTime();
    private final BossBar bar;
    private boolean landed;
    private volatile long delivered; // when the item was handed over, 0 before that

    // Guarded by this
    private boolean hidden;
    private boolean broken;       // could not be drawn, the bar still has to be hidden
    private int passed = 0;       // which icon is in the middle

    private ItemRoll(McManhunt plugin, Player player, Material result, int ticks, Runnable onDone) {
        this.plugin = plugin;
        this.player = player;
        this.world = player.getWorld();
        this.result = result;
        this.onDone = onDone;
        this.ticks = ticks;
        this.pack = plugin.getServerPack().has(player);
        this.bigName = pack && !OTHER_LETTERS.contains(player.locale().getLanguage());
        this.scale = pack ? (double) RollFont.ICON / ICON : 1;
        this.landTick = Math.max(1, ticks * 3 / 4);
        this.revealTick = Math.min(ticks - 1, landTick + Math.max(6, ticks / 10));
        // At most 8 icons per second, that is as much as the eye can follow
        this.steps = Math.max(1, landTick / 5);

        List<Material> items = plugin.getAllowedItems();
        strip = new Material[steps + 2 * SIDE + 1];
        for (int i = 0; i < strip.length; i++) {
            strip[i] = items.isEmpty() || plugin.getRandom().nextInt(8) == 0
                    ? TEASERS[plugin.getRandom().nextInt(TEASERS.length)]
                    : items.get(plugin.getRandom().nextInt(items.size()));
        }
        strip[steps + SIDE] = result;
        // The pack makes green bars invisible. Without it a white one runs down until the strip stops.
        bar = BossBar.bossBar(line(0), 1, pack ? BossBar.Color.GREEN : BossBar.Color.WHITE, BossBar.Overlay.PROGRESS);
    }

    /**
     * Shows the roll to the player and runs onDone when it is over. With ticks <= 0 there is no animation.
     * A roll of the same player that is still running is finished at once. If the player dies, leaves or
     * changes world meanwhile, the roll just ends and onDone is never run.
     */
    public static void start(McManhunt plugin, Player player, Material result, int ticks, Runnable onDone) {
        ItemRoll old = ROLLS.remove(player.getUniqueId());
        if (old != null) {
            old.hide();
            if (old.delivered == 0 && old.canGoOn()) old.done();
        }
        if (ticks <= 0) {
            onDone.run();
            return;
        }

        ItemRoll roll = new ItemRoll(plugin, player, result, ticks, onDone);
        player.showBossBar(roll.bar);
        synchronized (ROLLS) {
            ROLLS.put(player.getUniqueId(), roll);
            if (painter == null) {
                painter = new Thread(ItemRoll::paint, "McManhunt item rolls");
                painter.setDaemon(true);
                painter.start();
            }
        }
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, ItemRoll::tickAll, 1L, 1L);
    }

    /** Everything a strip can show. */
    static Set<Material> possibleItems(McManhunt plugin) {
        Set<Material> items = EnumSet.copyOf(Arrays.asList(TEASERS));
        items.addAll(plugin.getAllowedItems());
        return items;
    }

    /** Ends all rolls without giving anyone their item. */
    public static void cancelAll() {
        ROLLS.values().forEach(ItemRoll::hide);
        ROLLS.clear();
        stopTask();
    }

    private static void stopTask() {
        if (task != null) task.cancel();
        task = null;
    }

    // ---- main thread ----

    private static void tickAll() {
        List<ItemRoll> done = new ArrayList<>();
        for (ItemRoll roll : ROLLS.values()) {
            boolean skip = roll.plugin.getCombatTracker().skipsRoll(roll.player);
            double now = roll.ticksSince(roll.started);
            // A fight or other trouble, if that skips rolls: clear the screen at once, the item arrives without the rest of the show
            if (skip || !roll.canGoOn()) roll.hide();
            if (!roll.canGoOn() || roll.delivered != 0 && (skip || roll.ticksSince(roll.delivered) >= STAY)) {
                roll.hide();
                ROLLS.remove(roll.player.getUniqueId());
            } else if (roll.delivered == 0 && (skip || now >= roll.ticks)) {
                done.add(roll);
            } else if (!roll.landed) {
                if (now >= roll.landTick) {
                    roll.landed = true;
                    ItemSounds.land(roll.player, roll.result);
                }
                if (!roll.pack) roll.bar.progress((float) Math.clamp(1 - now / roll.landTick, 0, 1));
            }
        }
        for (ItemRoll roll : done) {
            // Unless an earlier one ended or replaced it
            if (ROLLS.get(roll.player.getUniqueId()) == roll) roll.done();
        }
        if (ROLLS.isEmpty()) stopTask();
    }

    private boolean canGoOn() {
        return player.isOnline() && !player.isDead() && player.getGameMode() == GameMode.SURVIVAL && player.getWorld().equals(world);
    }

    private void done() {
        delivered = System.nanoTime();
        try {
            onDone.run();
        } catch (RuntimeException e) {
            // Must not cost the other players their items
            plugin.getLogger().log(Level.SEVERE, "Could not finish the item roll of " + player.getName(), e);
        }
    }

    private synchronized void hide() {
        if (hidden) return;
        hidden = true;
        player.hideBossBar(bar);
    }

    // ---- frames ----

    /** Runs while there are rolls. */
    private static void paint() {
        long next = System.nanoTime();
        while (true) {
            synchronized (ROLLS) {
                if (ROLLS.isEmpty()) {
                    painter = null;
                    return;
                }
            }
            for (ItemRoll roll : ROLLS.values()) roll.frame();
            next = Math.max(next + FRAME_NANOS, System.nanoTime());
            for (long wait; (wait = next - System.nanoTime()) > 0; ) LockSupport.parkNanos(wait);
        }
    }

    private synchronized void frame() {
        if (hidden || broken) return;
        try {
            // By the clock, so it stays smooth even when the server lags
            double now = ticksSince(started);
            bar.name(line(now)); // sends nothing if it is the same as before
            int middle = (int) (positionAt(now, landTick, steps) + 0.5);
            if (middle != passed && now < landTick) ItemSounds.tick(player, strip[middle + SIDE], (float) now / landTick);
            passed = middle;
        } catch (RuntimeException e) {
            // Without the animation the item still arrives
            broken = true;
            if (player.isOnline()) plugin.getLogger().log(Level.WARNING, "Could not show the item roll of " + player.getName(), e);
        }
    }

    private double ticksSince(long nanos) {
        return (System.nanoTime() - nanos) / (double) TICK_NANOS;
    }

    private Component line(double now) {
        return now < revealTick ? strip(now) : name(now - revealTick);
    }

    private boolean flashes() {
        return Rarity.of(result).compareTo(Rarity.EPIC) >= 0;
    }

    /** How many icons have glided by. Slows down evenly: what is left shrinks with the square of the time left. */
    static double positionAt(double tick, int landTick, int steps) {
        double left = 1 - Math.min(1, tick / landTick);
        return steps * (1 - left * left);
    }

    /** The icons around the middle, bright there and dark at the ends, each with a line in the colour of its rarity. */
    private Component strip(double now) {
        double position = positionAt(now, landTick, steps);
        // After the stop everything rests for a moment, then the others part and leave the winner alone
        double gone = Math.clamp((now - landTick - 2) / Math.max(1, revealTick - landTick - 4), 0, 1);
        // The strip unfolds from the middle. Without the pack there are no spaces to let icons overlap.
        double open = pack ? easeOut((now + 1) / OPEN) : 1;
        double icon = ICON * scale, width = WIDTH * scale;
        TextComponent.Builder line = Component.text();
        if (pack) line.append(RollFont.shade(Math.min(open, 1 - gone), width));
        double end = -width / 2;
        for (int i = 0; i < strip.length; i++) {
            double middle = (i - SIDE - position) * PITCH * scale * open;
            middle += Math.signum(middle) * whole(width / 2 * gone * gone);
            if (Math.abs(middle) > width / 2 - MARGIN - icon / 2) continue;
            double start = snap(middle - icon / 2);
            double focus = 0.3 + 0.7 * Math.pow(1 - Math.max(0, Math.abs(middle) / scale - 3) / (WIDTH / 2.0), 3);
            if (i != steps + SIDE) focus *= 1 - gone / 2;
            // Epic items turn into a growing star just before the name
            int star = i == steps + SIDE && flashes() ? (int) Math.floor(now - revealTick + STARS.length) : -1;
            line.append(space(start - end), star >= 0 ? star(star) : lined(strip[i], focus));
            end = start + icon;
        }
        return line.append(space(width / 2 - end)).build();
    }

    /** The name in the colour of its rarity between two pictures, which slide into place from both sides. */
    private Component name(double age) {
        TextColor color = Rarity.of(result).textColor();
        if (flashes()) color = TextColor.lerp((float) Math.min(1, age / 6), NamedTextColor.WHITE, color);
        // Text can't become transparent, so at the end it turns into a star that shrinks
        int left = delivered == 0 ? STAY : (int) (STAY - ticksSince(delivered));
        if (left < STARS.length) return star(Math.max(left, 0));
        // What they leave behind is added outside: with a constant width the centered line can't wobble
        double gap = snap(whole((4 + 10 * (1 - easeOut(age / 8))) * scale));
        Component space = space(gap), outside = space(14 * scale - gap);
        TextComponent.Builder name = Component.text().append(Component.translatable(result.translationKey()));
        Component text = bigName ? RollFont.text(name, color) : name.color(color).build();
        Component picture = bigName ? RollFont.icon(result, 1) : ItemSprites.of(result);
        return Component.text().append(outside, picture, space, text, space, picture, outside).build();
    }

    private Component star(int size) {
        return pack ? RollFont.star(size) : STARS[size];
    }

    private Component lined(Material material, double focus) {
        TextColor color = Rarity.of(material).textColor();
        return pack ? RollFont.lined(material, focus, color) : ItemSprites.lined(material, (float) focus, color);
    }

    /** Without the pack, distances that change have to do so in whole pixels, see space(). */
    private double whole(double x) {
        return pack ? x : Math.round(x);
    }

    /** To the nearest place that space() can reach. */
    private double snap(double x) {
        double step = pack ? RollFont.STEP : 0.5;
        return Math.round(x / step) * step;
    }

    /**
     * Empty space. Without the pack any width in half pixels, except 0.5 to 5: a bold character is one pixel wider than
     * a normal one, so a bold zero width character is one pixel. The no-break space has only 0.5 more, because it is
     * from the finer Unifont.
     */
    private Component space(double width) {
        if (pack) return RollFont.space(width);
        TextComponent.Builder space = Component.text();
        if (width % 1 != 0) {
            space.append(Component.text("\u00a0").decorate(TextDecoration.BOLD));
            width -= 5.5;
        }
        int pixels = (int) width;
        return space.append(Component.text(" ".repeat(pixels / 4)),
                Component.text("\u200c".repeat(pixels % 4)).decorate(TextDecoration.BOLD)).build();
    }

    private static double easeOut(double progress) {
        return 1 - Math.pow(1 - Math.clamp(progress, 0, 1), 3);
    }
}
