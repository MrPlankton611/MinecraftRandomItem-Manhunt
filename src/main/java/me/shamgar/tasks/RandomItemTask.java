package me.shamgar.tasks;

import me.shamgar.McManhunt;
import me.shamgar.EnchantmentUtil;
import me.shamgar.ItemRoll;
import me.shamgar.RevealEffects;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.List;
import java.util.Random;

public class RandomItemTask extends BukkitRunnable {

    private final McManhunt plugin;

    // Survival-useful potion types to randomly apply
    private static final PotionType[] USEFUL_POTIONS = {
            PotionType.FIRE_RESISTANCE,
            PotionType.FREEZING,
            PotionType.HARMING,
            PotionType.HEALING,
            PotionType.INVISIBILITY,
            PotionType.LEAPING,
            PotionType.LONG_FIRE_RESISTANCE,
            PotionType.LONG_FREEZING,
            PotionType.LONG_INVISIBILITY,
            PotionType.LONG_LEAPING,
            PotionType.LONG_NIGHT_VISION,
            PotionType.LONG_POISON,
            PotionType.LONG_REGENERATION,
            PotionType.LONG_SLOWNESS,
            PotionType.LONG_SLOW_FALLING,
            PotionType.LONG_STRENGTH,
            PotionType.LONG_SWIFTNESS,
            PotionType.LONG_TURTLE_MASTER,
            PotionType.LONG_WEAKNESS,
            PotionType.NIGHT_VISION,
            PotionType.POISON,
            PotionType.REGENERATION,
            PotionType.SLOWNESS,
            PotionType.SLOW_FALLING,
            PotionType.STRENGTH,
            PotionType.STRONG_HARMING,
            PotionType.STRONG_HEALING,
            PotionType.STRONG_LEAPING,
            PotionType.STRONG_POISON,
            PotionType.STRONG_REGENERATION,
            PotionType.STRONG_SLOWNESS,
            PotionType.STRONG_STRENGTH,
            PotionType.STRONG_SWIFTNESS,
            PotionType.STRONG_TURTLE_MASTER,
            PotionType.SWIFTNESS,
            PotionType.TURTLE_MASTER,
            PotionType.WEAKNESS,
            PotionType.WIND_CHARGED,
            PotionType.OOZING,
            PotionType.INFESTED,
            PotionType.WEAVING,
    };

    public RandomItemTask(McManhunt plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        List<Material> items = plugin.getAllowedItems();
        if (items.isEmpty()) {
            plugin.getLogger().warning("No allowed items loaded – skipping random item drop.");
            return;
        }

        // Reset countdown to interval
        plugin.resetCountdown();

        for (Player player : Bukkit.getOnlinePlayers()) {
            // Skip spectators/dead players
            if (player.getGameMode() != GameMode.SURVIVAL) continue;

            Material mat = plugin.rollItem(player);
            if (mat != null) roll(plugin, player, mat);

            // Ensure hunger full + low saturation so regen is slow
            player.setFoodLevel(20);
            player.setSaturation(0f);
        }

        // Start countdown for next drop
        plugin.startCountdown((int)(plugin.getItemIntervalTicks() / 20L));
    }

    /**
     * Shows the scrolling items, then gives the player the item with the effects for its rarity.
     * Players who are fighting or in trouble get it without the effects.
     */
    public static void roll(McManhunt plugin, Player player, Material mat) {
        // 4 seconds, shorter for quick timers and skipped for very quick ones
        int ticks = (int) Math.min(80L, plugin.getItemIntervalTicks() / 2);
        if (ticks < 40 || player.getGameMode() != GameMode.SURVIVAL || plugin.getCombatTracker().skipsRoll(player)) ticks = 0;
        ItemRoll.start(plugin, player, mat, ticks, () -> {
            if (mat == Material.ELYTRA) plugin.markElytraReceived(player.getUniqueId());
            giveDrop(plugin, player, mat);
            RevealEffects.play(plugin, player, mat);
        });
    }

    /**
     * Gives one player a drop of the material and tells them about it.
     * Stackable items: 3 stacks, one in the inventory and two on the ground around the player (all in the
     * inventory if the player is in danger).
     * Unstackable items: exactly 1. Any kind of potion: 2 splash potions with the same random effect.
     */
    public static void giveDrop(McManhunt plugin, Player player, Material mat) {
        Random random = plugin.getRandom();
        ItemStack stack = makeStack(mat, random);
        boolean isPotion = stack.getType() == Material.SPLASH_POTION;
        boolean stackable = !isPotion && stack.getMaxStackSize() > 1;
        int total = isPotion ? 2 : stackable ? 3 * stack.getAmount() : 1;
        String itemName = formatName(stack.getType().name());
        if (isPotion) itemName += " (" + formatName(((PotionMeta) stack.getItemMeta()).getBasePotionType().name()) + ")";

        giveToInventory(plugin, player, stack);
        if (isPotion) giveToInventory(plugin, player, stack);

        if (stackable && plugin.getCombatTracker().isInDanger(player)) {
            // Someone who is falling, flying or burning would never get them back from the ground
            giveToInventory(plugin, player, stack);
            giveToInventory(plugin, player, stack);
        } else if (stackable) {
            // The other two stacks land around the player
            for (int i = 0; i < 2; i++) {
                double ox = (random.nextDouble() - 0.5) * 4.0;
                double oz = (random.nextDouble() - 0.5) * 4.0;
                dropOwned(plugin, player, player.getLocation().add(ox, 0.5, oz), stack);
            }
        }

        player.sendMessage("§a§lRandom Item! §r§7You received: §f" + itemName + (total > 1 ? " §7x" + total : ""));
    }

    /** One stack of the material as the game hands it out: with enchantments, a random effect for potions, and so on. */
    public static ItemStack makeStack(Material mat, Random random) {
        boolean isPotion = (mat == Material.POTION || mat == Material.SPLASH_POTION || mat == Material.LINGERING_POTION);
        ItemStack stack = new ItemStack(isPotion ? Material.SPLASH_POTION : mat);
        if (isPotion) {
            PotionType effect = USEFUL_POTIONS[random.nextInt(USEFUL_POTIONS.length)];
            stack.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(effect));
        } else if (stack.getMaxStackSize() > 1) {
            stack.setAmount(switch (mat) {
                case ENCHANTED_GOLDEN_APPLE -> 1;
                case GOLDEN_APPLE -> 16;
                default -> stack.getMaxStackSize();
            });
        } else if (mat == Material.ELYTRA) {
            // Elytra are handed out at half durability
            stack.setDurability((short) (mat.getMaxDurability() / 2));
        }
        // Give gear random enchantments
        EnchantmentUtil.applyRandomEnchantments(stack, random);
        return stack;
    }

    /** Whatever doesn't fit in the inventory is dropped at the player's feet. */
    private static void giveToInventory(McManhunt plugin, Player player, ItemStack stack) {
        for (ItemStack leftover : player.getInventory().addItem(stack.clone()).values()) {
            dropOwned(plugin, player, player.getLocation(), leftover);
        }
    }

    /** Drops a stack that only this player can pick up (0 = protected forever). */
    private static void dropOwned(McManhunt plugin, Player player, Location location, ItemStack stack) {
        plugin.protectDroppedItem(player.getWorld().dropItemNaturally(location, stack), player.getUniqueId(), 0L);
    }

    private static String formatName(String name) {
        String[] parts = name.split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (!sb.isEmpty()) sb.append(" ");
            sb.append(part.charAt(0)).append(part.substring(1).toLowerCase());
        }
        return sb.toString();
    }
}
