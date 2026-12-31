package me.shamgar;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.TitlePart;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * The strip of items that glides by below the crosshair and stops on the rolled item, like a case opening:
 * it slows down evenly, so the winner comes into view long before the stop and creeps to the middle.
 */
public final class ItemRoll {

    // In font pixels. An icon is 8 wide, the line always WIDTH, or it would wobble because it is centered.
    private static final int ICON = 8, PITCH = 12, WIDTH = 112;
    // Free space at both ends, see space()
    private static final int MARGIN = 6;
    // Icons left and right of the middle that can be in view
    private static final int SIDE = 4;

    // Mixed into the strip now and then, to keep it exciting
    private static final Material[] TEASERS = {
            Material.MACE, Material.ELYTRA, Material.NETHERITE_SWORD, Material.NETHERITE_CHESTPLATE, Material.ENCHANTED_GOLDEN_APPLE,
            Material.TOTEM_OF_UNDYING, Material.TRIDENT, Material.DIAMOND_SWORD, Material.NETHER_STAR,
    };

    private static final Component[] STARS = { ItemSprites.particle("glitter_3"), ItemSprites.particle("glitter_5"), ItemSprites.particle("glitter_7") };

    private static final Map<UUID, ItemRoll> ROLLS = new HashMap<>();
    private static BukkitTask task;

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
    private int tick = 0;
    private Title after;          // of someone else's item
    private int passed = 0;       // which icon is in the middle

    private ItemRoll(McManhunt plugin, Player player, Material result, int ticks, Runnable onDone) {
        this.plugin = plugin;
        this.player = player;
        this.world = player.getWorld();
        this.result = result;
        this.onDone = onDone;
        this.ticks = ticks;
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
    }

    /**
     * Shows the roll to the player and runs onDone when it is over. With ticks <= 0 there is no animation.
     * A roll of the same player that is still running is finished at once. If the player dies, leaves or
     * changes world meanwhile, the roll just ends and onDone is never run.
     */
    public static void start(McManhunt plugin, Player player, Material result, int ticks, Runnable onDone) {
        ItemRoll old = ROLLS.remove(player.getUniqueId());
        if (old != null && old.canGoOn()) old.done();
        if (ticks <= 0) {
            onDone.run();
            return;
        }

        ItemRoll roll = new ItemRoll(plugin, player, result, ticks, onDone);
        ROLLS.put(player.getUniqueId(), roll);
        // Only the subtitle is used. The time is generous because a lagging server takes longer than the client.
        roll.show(roll.strip(0), 4, ticks * 2 + 40, 0);
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, ItemRoll::tickAll, 1L, 1L);
    }

    public static boolean isRolling(Player player) {
        return ROLLS.containsKey(player.getUniqueId());
    }

    /** Shows a title now, or after the player's own roll, because both need the same place on the screen. */
    static void showTitle(Player player, Title title) {
        ItemRoll roll = ROLLS.get(player.getUniqueId());
        if (roll == null) player.showTitle(title);
        else roll.after = title;
    }

    /** Ends all rolls without giving anyone their item. */
    public static void cancelAll() {
        for (ItemRoll roll : ROLLS.values()) roll.player.clearTitle();
        ROLLS.clear();
        stopTask();
    }

    private static void stopTask() {
        if (task != null) task.cancel();
        task = null;
    }

    private static void tickAll() {
        List<ItemRoll> done = new ArrayList<>();
        for (ItemRoll roll : List.copyOf(ROLLS.values())) {
            if (!roll.canGoOn()) {
                ROLLS.remove(roll.player.getUniqueId());
                // Only our own part: a title of someone else may be showing by now
                roll.player.sendTitlePart(TitlePart.SUBTITLE, Component.empty());
            } else if (++roll.tick >= roll.ticks) {
                done.add(roll);
            } else if (roll.plugin.getCombatTracker().isBusy(roll.player)) {
                // A fight or other trouble: clear the screen at once, the item arrives without the rest of the show
                roll.player.sendTitlePart(TitlePart.SUBTITLE, Component.empty());
                done.add(roll);
            } else {
                roll.frame();
            }
        }
        // Everyone's roll ends in the same tick. An item can come with a title for the whole server, so frames go first.
        for (ItemRoll roll : done) {
            // Unless an earlier one ended or replaced it
            if (ROLLS.remove(roll.player.getUniqueId(), roll)) roll.done();
        }
        if (ROLLS.isEmpty()) stopTask();
    }

    private boolean canGoOn() {
        return player.isOnline() && !player.isDead() && player.getGameMode() == GameMode.SURVIVAL && player.getWorld().equals(world);
    }

    private void done() {
        try {
            onDone.run();
            if (after != null && !plugin.getCombatTracker().isBusy(player)) player.showTitle(after);
        } catch (RuntimeException e) {
            // Must not cost the other players their items
            plugin.getLogger().log(Level.SEVERE, "Could not finish the item roll of " + player.getName(), e);
        }
    }

    private void frame() {
        if (tick < revealTick) {
            // The strip fades away, epic items end in a flash instead
            if (tick == revealTick - 2 && !flashes()) player.sendTitlePart(TitlePart.TIMES, times(0, 0, 2));
            player.sendTitlePart(TitlePart.SUBTITLE, strip(tick));
        } else if (tick == revealTick) {
            show(name(0), flashes() ? 0 : 3, ticks - tick + 10, 10);
        } else {
            player.sendTitlePart(TitlePart.SUBTITLE, name(tick - revealTick));
        }

        int middle = (int) (positionAt(tick, landTick, steps) + 0.5);
        if (tick == landTick) {
            ItemSounds.land(player, result);
        } else if (middle != passed) {
            ItemSounds.tick(player, strip[middle + SIDE], (float) tick / landTick);
        }
        passed = middle;
    }

    private boolean flashes() {
        return Rarity.of(result).compareTo(Rarity.EPIC) >= 0;
    }

    /** How many icons have glided by. Slows down evenly: what is left shrinks with the square of the time left. */
    static double positionAt(int tick, int landTick, int steps) {
        double left = 1 - Math.min(1, (double) tick / landTick);
        return steps * (1 - left * left);
    }

    /** The icons around the middle, bright there and dark at the ends, each with a line in the colour of its rarity. */
    private Component strip(int tick) {
        double position = positionAt(tick, landTick, steps);
        // After the stop everything rests for a moment, then the others part and leave the winner alone
        double gone = Math.clamp((tick - landTick - 2) / (double) Math.max(1, revealTick - landTick - 4), 0, 1);
        TextComponent.Builder line = Component.text();
        double end = -WIDTH / 2.0;
        for (int i = 0; i < strip.length; i++) {
            double middle = (i - SIDE - position) * PITCH;
            middle += Math.signum(middle) * Math.round(WIDTH / 2.0 * gone * gone);
            double start = Math.round((middle - ICON / 2.0) * 2) / 2.0;
            if (Math.abs(middle) > WIDTH / 2.0 - MARGIN - ICON / 2.0) continue;
            double focus = 0.25 + 0.75 * Math.pow(1 - Math.max(0, Math.abs(middle) - 3) / (WIDTH / 2.0), 3);
            if (i != steps + SIDE) focus *= 1 - gone / 2;
            // Epic items turn into a growing star just before the name
            int star = i == steps + SIDE && flashes() ? tick - revealTick + STARS.length : -1;
            line.append(space(start - end), star >= 0 ? STARS[star]
                    : ItemSprites.lined(strip[i], (float) focus, Rarity.of(strip[i]).textColor()));
            end = start + ICON;
        }
        return line.append(space(WIDTH / 2.0 - end)).build();
    }

    /** The name in the colour of its rarity between two pictures, which slide into place from both sides. */
    private Component name(int age) {
        TextColor color = Rarity.of(result).textColor();
        if (flashes()) color = TextColor.lerp(Math.min(1, age / 6f), NamedTextColor.WHITE, color);
        Component space = space(4 + Math.round(10 * (1 - easeOut(age / 8.0))));
        return Component.text().append(ItemSprites.of(result), space,
                Component.translatable(result.translationKey(), color), space, ItemSprites.of(result)).build();
    }

    /**
     * Empty space of any width in half pixels, except 0.5 to 5. A bold character is one pixel wider than a normal one,
     * so a bold zero width character is one pixel. The no-break space has only 0.5 more, because it is from the finer Unifont.
     */
    private static Component space(double width) {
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

    private void show(Component line, int fadeIn, int stay, int fadeOut) {
        player.sendTitlePart(TitlePart.TIMES, times(fadeIn, stay, fadeOut));
        player.sendTitlePart(TitlePart.SUBTITLE, line);
        player.sendTitlePart(TitlePart.TITLE, Component.empty()); // starts the time
    }

    private static Title.Times times(int fadeIn, int stay, int fadeOut) {
        return Title.Times.times(Duration.ofMillis(fadeIn * 50L), Duration.ofMillis(stay * 50L), Duration.ofMillis(fadeOut * 50L));
    }
}
