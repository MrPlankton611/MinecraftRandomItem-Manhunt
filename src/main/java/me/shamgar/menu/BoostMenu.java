package me.shamgar.menu;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import me.shamgar.McManhunt;
import me.shamgar.Rarity;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** The /boostitem menu: every random item in creative-like tabs with a search. A click makes it the player's boost. */
public class BoostMenu extends Menu {

    private static final int FIRST_ITEM = 9;
    private static final int PAGE_SIZE = 36;

    // Bottom row
    private static final int PREVIOUS = 45;
    private static final int ALL = 46;
    private static final int SEARCH = 47;
    private static final int CURRENT = 49;
    private static final int PAGE = 51;
    private static final int NEXT = 53;

    private static final int MAX_QUERY = 32;

    private final McManhunt plugin;
    private final UUID owner;
    private final String query; // empty = not a search
    private final List<Material> items = new ArrayList<>(); // everything this menu can show, in file order
    private final List<Category> tabs;
    private Category selected; // null = all items
    private int page;

    public BoostMenu(McManhunt plugin, Player player) {
        this(plugin, player, "");
    }

    private BoostMenu(McManhunt plugin, Player player, String query) {
        super(6, Component.text(query.isEmpty() ? "Boost an item" : "Search: " + query));
        this.plugin = plugin;
        this.owner = player.getUniqueId();
        this.query = query;

        List<Material> all = plugin.getAllowedItems().stream().filter(m -> m.isItem() && !m.isAir()).distinct().toList();
        for (Material mat : all) {
            if (query.isEmpty() || matches(mat, query)) items.add(mat);
        }
        List<Category> used = all.stream().map(Category::of).toList();
        tabs = Arrays.stream(Category.values()).filter(used::contains).toList();
        refresh();
    }

    /** Makes the item this player's boost (null = no boost) and tells them what changed. */
    public static void boost(McManhunt plugin, Player player, Material mat) {
        Material old = plugin.getPlayerBoost(player.getUniqueId());
        if (mat == old) {
            if (mat == null) return;
            player.sendMessage(name(mat).append(Component.text("§e is already your boosted item.")));
            sound(player, Sound.ENTITY_VILLAGER_NO, 1f);
            return;
        }

        plugin.setPlayerBoost(player.getUniqueId(), mat);
        Component message = Component.text("§a§lItem Boost! ");
        if (mat != null) {
            message = message.append(name(mat))
                    .append(Component.text("§7 is now §a" + McManhunt.BOOST_FACTOR + "x§7 as likely in your rolls. "));
        }
        if (old != null) message = message.append(name(old)).append(Component.text("§7 lost your boost."));
        player.sendMessage(message);
        sound(player, mat == null ? Sound.BLOCK_BEACON_DEACTIVATE : Sound.ENTITY_PLAYER_LEVELUP, 1.5f);
    }

    @Override
    protected void click(Player player, int slot, ClickType click) {
        // A quick second click arrives as a normal click plus a DOUBLE_CLICK
        if (click == ClickType.DOUBLE_CLICK || !(click.isLeftClick() || click.isRightClick())) return;

        List<Material> shown = shown();
        if (slot < FIRST_ITEM) {
            if (slot < tabs.size()) show(player, tabs.get(slot));
        } else if (slot < FIRST_ITEM + PAGE_SIZE) {
            int index = page * PAGE_SIZE + slot - FIRST_ITEM;
            if (index >= shown.size()) return;
            boost(plugin, player, shown.get(index));
            refresh();
        } else if (slot == ALL) {
            show(player, null);
        } else if (slot == SEARCH) {
            sound(player, Sound.UI_BUTTON_CLICK, 1f);
            // Inventories may not be closed or opened while a click is still being handled
            plugin.getServer().getScheduler().runTask(plugin, () -> askQuery(player));
        } else if (slot == CURRENT) {
            boost(plugin, player, null);
            refresh();
        } else if (slot == PREVIOUS && page > 0) {
            turn(player, -1);
        } else if (slot == NEXT && page < lastPage(shown)) {
            turn(player, 1);
        }
    }

    private void turn(Player player, int pages) {
        page += pages;
        sound(player, Sound.ITEM_BOOK_PAGE_TURN, 1f);
        refresh();
    }

    /** Switches to a tab. A search has its own title, so leaving it takes a new menu. */
    private void show(Player player, Category category) {
        sound(player, Sound.UI_BUTTON_CLICK, 1f);
        BoostMenu menu = query.isEmpty() ? this : new BoostMenu(plugin, player);
        menu.selected = category;
        menu.page = 0;
        menu.refresh();
        if (menu != this) plugin.getServer().getScheduler().runTask(plugin, () -> menu.open(player));
    }

    /** Asks for a search text. Esc counts as "Back" and both return to this menu. */
    private void askQuery(Player player) {
        if (!player.isOnline()) return;
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Search items"))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("§7Parts of the English name are enough, like §fdia sword"))))
                        .inputs(List.of(DialogInput.text("query", Component.text("Item name"))
                                .initial(query).maxLength(MAX_QUERY).build()))
                        .build())
                .type(DialogType.confirmation(
                        button("Search", (response, audience) -> reopen(audience, response.getText("query"))),
                        button("Back", (response, audience) -> reopen(audience, query)))));
        player.closeInventory();
        player.showDialog(dialog);
    }

    /** Paper runs the callback on the main thread. After 10 minutes the button only closes the dialog. */
    private static ActionButton button(String label, DialogActionCallback callback) {
        return ActionButton.builder(Component.text(label))
                .action(DialogAction.customClick(callback,
                        ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build()))
                .build();
    }

    private void reopen(Audience audience, String input) {
        // A lot can have happened since the dialog was opened. Dead players keep their respawn screen.
        if (!(audience instanceof Player player) || !player.isOnline() || player.isDead()) return;

        // The text comes from the client, so its length limit can't be trusted
        String text = input == null ? "" : input.replace("§", "").strip();
        if (text.length() > MAX_QUERY) text = text.substring(0, MAX_QUERY);
        BoostMenu menu = text.equals(query) ? this : new BoostMenu(plugin, player, text);
        menu.refresh();
        menu.open(player);
    }

    private List<Material> shown() {
        return selected == null ? items : items.stream().filter(m -> Category.of(m) == selected).toList();
    }

    private static int lastPage(List<Material> shown) {
        return Math.max(0, (shown.size() - 1) / PAGE_SIZE);
    }

    /** Redraws everything in place. */
    private void refresh() {
        ItemStack filler = icon(Material.GRAY_STAINED_GLASS_PANE, Component.empty());
        filler.editMeta(meta -> meta.setHideTooltip(true));
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            boolean itemArea = slot >= FIRST_ITEM && slot < FIRST_ITEM + PAGE_SIZE;
            inventory.setItem(slot, itemArea ? null : filler);
        }

        boolean searching = !query.isEmpty();
        for (int i = 0; i < tabs.size(); i++) {
            Category tab = tabs.get(i);
            inventory.setItem(i, glint(icon(tab.icon, Component.text((tab == selected ? "§a§l" : "§f") + tab.title)),
                    tab == selected));
        }

        List<Material> shown = shown();
        int last = lastPage(shown);
        for (int i = 0; i < PAGE_SIZE && page * PAGE_SIZE + i < shown.size(); i++) {
            inventory.setItem(FIRST_ITEM + i, button(shown.get(page * PAGE_SIZE + i)));
        }
        if (shown.isEmpty() && searching) {
            inventory.setItem(FIRST_ITEM + 13, icon(Material.BARRIER, Component.text("§cNothing found for \"" + query + "\""),
                    Component.text("§7Use English item names, like §fdiamond sword§7."),
                    Component.text("§7Only items you can roll are listed.")));
        }

        if (searching) {
            inventory.setItem(ALL, icon(Material.BARRIER, Component.text("§cClear search"),
                    Component.text("§7Back to all items")));
        } else {
            inventory.setItem(ALL, glint(icon(Material.CHEST,
                    Component.text((selected == null ? "§a§l" : "§f") + "All Items")), selected == null));
        }
        inventory.setItem(SEARCH, glint(icon(Material.COMPASS, Component.text("§bSearch"),
                Component.text(searching ? "§7Results for: §f" + query : "§7Find an item by its name")), searching));

        Material boost = plugin.getPlayerBoost(owner);
        if (boost == null || !boost.isItem()) {
            inventory.setItem(CURRENT, icon(Material.LIGHT_GRAY_DYE, Component.text("§7You have no boost"),
                    Component.text("§7Click an item to make it §a" + McManhunt.BOOST_FACTOR + "x§7 as likely for you.")));
        } else {
            inventory.setItem(CURRENT, glint(icon(boost, Component.text("§aYour boost: ").append(name(boost)),
                    Component.text("§7Chance per roll: §f" + chance(boost)),
                    Component.text("§cClick to remove")), true));
        }

        inventory.setItem(PAGE, icon(Material.PAPER, Component.text("§fPage " + (page + 1) + " of " + (last + 1)),
                Component.text("§7" + shown.size() + (shown.size() == 1 ? " item" : " items"))));
        if (page > 0) inventory.setItem(PREVIOUS, icon(Material.ARROW, Component.text("§fPrevious page")));
        if (page < last) inventory.setItem(NEXT, icon(Material.ARROW, Component.text("§fNext page")));
    }

    private ItemStack button(Material mat) {
        boolean boosted = mat == plugin.getPlayerBoost(owner);
        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("§7Chance per roll: §f" + chance(mat)));
        if (mat == Material.ELYTRA && plugin.hasReceivedElytra(owner)) {
            lore.add(Component.text("§cYou already got yours this game"));
        }
        ItemStack item = new ItemStack(mat);
        boolean potion = mat != Material.TIPPED_ARROW && item.getItemMeta() instanceof PotionMeta;
        if (potion) lore.add(Component.text("§7Comes with a random effect"));
        lore.add(Component.text(boosted ? "§a§l✔ Boosted (" + McManhunt.BOOST_FACTOR + "x)"
                : "§eClick to boost (" + McManhunt.BOOST_FACTOR + "x)"));

        item = glint(icon(mat, name(mat), lore.toArray(Component[]::new)), boosted);
        // Without an effect potions are all the same pink
        if (potion) item.editMeta(PotionMeta.class, meta -> meta.setColor(Color.AQUA));
        return item;
    }

    /** The player's chance of getting this item, worked out the way McManhunt.rollItem picks one. */
    private String chance(Material mat) {
        List<Material> pool = plugin.getAllowedItems();
        if (plugin.hasReceivedElytra(owner)) pool = pool.stream().filter(m -> m != Material.ELYTRA).toList();
        Material boost = plugin.getPlayerBoost(owner);
        int extra = pool.contains(boost) ? McManhunt.BOOST_FACTOR - 1 : 0;
        int weight = Collections.frequency(pool, mat) + (mat == boost ? extra : 0);
        return String.format(Locale.ROOT, "%.2f%%", 100.0 * weight / Math.max(1, pool.size() + extra));
    }

    /** The item's name in the player's own language and in its rarity colour. */
    private static Component name(Material mat) {
        var format = LegacyComponentSerializer.parseChar(Rarity.of(mat).color().charAt(1));
        return Component.translatable(mat.translationKey(), format == null ? null : format.color());
    }

    private static ItemStack glint(ItemStack item, boolean on) {
        if (on) item.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        return item;
    }

    private static void sound(Player player, Sound sound, float pitch) {
        player.playSound(player.getLocation(), sound, 0.5f, pitch);
    }

    /** True if every word of the query is part of the item's English name or its material name, in any order. */
    private static boolean matches(Material mat, String query) {
        String english = PlainTextComponentSerializer.plainText().serialize(Component.translatable(mat.translationKey()));
        String name = words(english + " " + mat.name());
        String wanted = words(query);
        return !wanted.isEmpty() && Arrays.stream(wanted.split(" ")).allMatch(name::contains);
    }

    private static String words(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("['’]", "").replaceAll("[^a-z0-9]+", " ").strip();
    }

    /** The tabs, in the order they are shown. */
    enum Category {
        BUILDING("Building Blocks", Material.BRICKS, ""),
        NATURE("Stone, Ores & Nature", Material.GRASS_BLOCK,
                ".*_(ORE|INGOT|NUGGET|SCRAP)|RAW_.*|COAL|CHARCOAL|DIAMOND|EMERALD|LAPIS_LAZULI|.*AMETHYST.*"
                + "|(COAL|IRON|GOLD|DIAMOND|EMERALD|LAPIS|COPPER|NETHERITE)_BLOCK"
                + "|STONE|(MOSSY_)?COBBLESTONE|GRANITE|DIORITE|ANDESITE|(COBBLED_)?DEEPSLATE|TUFF|CALCITE|(RED_)?SANDSTONE"
                + "|(.*_)?(DIRT|SAND|ICE|MUD)|GRASS_BLOCK|PODZOL|MYCELIUM|GRAVEL|FLINT|CLAY|CLAY_BALL|SNOW|SNOW_BLOCK"
                + "|ICICLE|ICE_CRYSTAL|.*SULFUR.*|CINNABAR|.*DRIPSTONE.*|MOSS_.*|.*SCULK.*"
                + "|.*_(SAPLING|PROPAGULE|LEAVES|SEEDS|TULIP|BUSH|FERN|GRASS|LILY|PAD|CORAL|CORAL_BLOCK|CORAL_FAN)"
                + "|(.*_)?(MUSHROOM|AZALEA|DANDELION|DRIPLEAF|VINE|VINES|ROOTS|ORCHID|ROSE|KELP)"
                + "|WHEAT|COCOA_BEANS|SUGAR_CANE|BAMBOO|CACTUS|PUMPKIN|CARVED_PUMPKIN|MELON|FERN|SEAGRASS|POPPY|ALLIUM"
                + "|AZURE_BLUET|OXEYE_DAISY|CORNFLOWER|SUNFLOWER|LILAC|PEONY"),
        TOOLS("Tools & Travel", Material.DIAMOND_PICKAXE,
                ".*_(PICKAXE|AXE|SHOVEL|HOE|COMPASS|BOAT|RAFT|MINECART|BUNDLE|ON_A_STICK)|(?!MILK_).*_BUCKET|BUCKET|BUNDLE"
                + "|FISHING_ROD|FLINT_AND_STEEL|SHEARS|SPYGLASS|BRUSH|COMPASS|CLOCK|MAP|MINECART|SADDLE|LEAD|NAME_TAG"
                + "|ENDER_PEARL|ENDER_EYE|FIREWORK_ROCKET|FIRE_CHARGE|GOAT_HORN"),
        WEAPONS("Weapons & Combat", Material.NETHERITE_SWORD,
                ".*_(SWORD|SPEAR|ARROW)|BOW|CROSSBOW|ARROW|TRIDENT|MACE|SHIELD|WIND_CHARGE|ICE_BALL|SNOWBALL"
                + "|(BLUE_|BROWN_)?EGG|TOTEM_OF_UNDYING"),
        ARMOR("Armor", Material.DIAMOND_CHESTPLATE, ".*_(HELMET|CHESTPLATE|LEGGINGS|BOOTS|ARMOR|HARNESS)|ELYTRA"),
        FOOD("Food & Potions", Material.GOLDEN_APPLE,
                "(.*_)?POTION|(GLASS|HONEY|EXPERIENCE)_BOTTLE|MILK_BUCKET|(.*_)?CAKE|BREWING_STAND|BLAZE_(POWDER|ROD)"
                + "|NETHER_WART|GHAST_TEAR|MAGMA_CREAM|FERMENTED_SPIDER_EYE|GLISTERING_MELON_SLICE|RABBIT_FOOT"
                + "|PHANTOM_MEMBRANE|DRAGON_BREATH"),
        UTILITY("Redstone & Utility", Material.REDSTONE,
                "(.*_)?(CHEST|SHULKER_BOX|FURNACE|ANVIL|CAMPFIRE|LANTERN|TORCH|RAIL|PISTON|BUTTON|PRESSURE_PLATE|DOOR"
                + "|TRAPDOOR|FENCE_GATE|TABLE|CAULDRON|LIGHTNING_ROD|SCULK_SENSOR)|REDSTONE|REDSTONE_(BLOCK|LAMP)|LEVER"
                + "|SMOKER|GRINDSTONE|STONECUTTER|LOOM|COMPOSTER|BARREL|HOPPER|DROPPER|DISPENSER|CRAFTER|OBSERVER"
                + "|COMPARATOR|REPEATER|TRIPWIRE_HOOK|NOTE_BLOCK|JUKEBOX|BELL|RESPAWN_ANCHOR|LODESTONE|BEACON|CONDUIT"
                + "|LECTERN|SCAFFOLDING|LADDER|TNT|DAYLIGHT_DETECTOR|TARGET|SLIME_BLOCK|HONEY_BLOCK"),
        NETHER("Nether & End", Material.NETHERRACK,
                "(RED_)?NETHER_.*|NETHERRACK|END_.*|.*(SOUL_|BLACKSTONE|BASALT|QUARTZ|PURPUR|CHORUS|OBSIDIAN|WART_BLOCK).*"
                + "|(CRIMSON|WARPED)_(FUNGUS|ROOTS|NYLIUM)|GLOWSTONE.*|ANCIENT_DEBRIS|MAGMA_BLOCK|SHROOMLIGHT|DRAGON_.*"
                + "|WITHER_.*|SHULKER_SHELL"),
        MISC("Decoration & Misc", Material.PAINTING,
                ".*_(BED|BANNER|CARPET|CANDLE|CUSHION|SIGN|HEAD|SKULL|POT)|CANDLE");

        // Some names fit more than one tab, the first one here wins
        private static final List<Category> ORDER = List.of(ARMOR, WEAPONS, TOOLS, FOOD, UTILITY, NETHER, NATURE, MISC);

        private final String title;
        private final Material icon;
        private final Pattern names;

        Category(String title, Material icon, String names) {
            this.title = title;
            this.icon = icon;
            this.names = Pattern.compile(names);
        }

        /** Decided by name, so items added to allowed_items.txt later find a tab too: other blocks are building blocks. */
        static Category of(Material mat) {
            for (Category category : ORDER) {
                if (category.names.matcher(mat.name()).matches() || category == FOOD && mat.isEdible()) return category;
            }
            return mat.isBlock() ? BUILDING : MISC;
        }
    }
}
