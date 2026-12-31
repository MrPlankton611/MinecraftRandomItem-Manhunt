package me.shamgar;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.Material;

import java.util.Set;

/** How special an item is. Decides the colour and the effects of an item roll, not how likely the item is. */
public enum Rarity {
    COMMON("§f", NamedTextColor.WHITE),
    UNCOMMON("§a", NamedTextColor.GREEN),
    RARE("§9", NamedTextColor.BLUE),
    EPIC("§5", NamedTextColor.DARK_PURPLE),
    LEGENDARY("§6", NamedTextColor.GOLD);

    private static final Set<String> GEAR = Set.of(
            "SWORD", "SPEAR", "AXE", "PICKAXE", "SHOVEL", "HOE", "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "ARMOR");

    private final String color;
    private final TextColor textColor;

    Rarity(String color, TextColor textColor) {
        this.color = color;
        this.textColor = textColor;
    }

    public String color() {
        return color;
    }

    public TextColor textColor() {
        return textColor;
    }

    public Color particleColor() {
        return Color.fromRGB(textColor.value());
    }

    public String title() {
        return color + "§l" + name();
    }

    /** What a tool, weapon or piece of armor is made of ("DIAMOND", "WOODEN"...), or null for anything else. */
    public static String gearTier(Material material) {
        String name = material.name();
        return GEAR.contains(name.substring(name.lastIndexOf('_') + 1)) && name.contains("_")
                ? name.substring(0, name.indexOf('_')) : null;
    }

    public static Rarity of(Material material) {
        String tier = gearTier(material);
        if (tier != null) {
            switch (tier) {
                case "NETHERITE": return LEGENDARY;
                case "DIAMOND": return EPIC;
                case "IRON", "TURTLE": return RARE;
                case "GOLDEN", "COPPER", "CHAINMAIL": return UNCOMMON;
                case "WOODEN", "STONE", "LEATHER": return COMMON;
                default: break;
            }
        }
        return switch (material) {
            case MACE, ELYTRA, ENCHANTED_GOLDEN_APPLE, NETHER_STAR, BEACON, NETHERITE_BLOCK, NETHERITE_UPGRADE_SMITHING_TEMPLATE,
                 DRAGON_EGG, DRAGON_HEAD, HEAVY_CORE -> LEGENDARY;
            case TRIDENT, TOTEM_OF_UNDYING, END_CRYSTAL, RESPAWN_ANCHOR, WIND_CHARGE, BREEZE_ROD, NETHERITE_INGOT, NETHERITE_SCRAP,
                 ANCIENT_DEBRIS, DIAMOND_BLOCK, HEART_OF_THE_SEA, CONDUIT, SHULKER_BOX, ENDER_CHEST, ENCHANTING_TABLE,
                 WITHER_SKELETON_SKULL -> EPIC;
            case ENDER_PEARL, ENDER_EYE, TNT, TNT_MINECART, GOLDEN_APPLE, POTION, SPLASH_POTION, LINGERING_POTION, TIPPED_ARROW,
                 DIAMOND, DIAMOND_ORE, EMERALD_BLOCK, IRON_BLOCK, GOLD_BLOCK, ENCHANTED_BOOK, EXPERIENCE_BOTTLE, OBSIDIAN,
                 CRYING_OBSIDIAN, ANVIL, BREWING_STAND, CROSSBOW, LAVA_BUCKET, LODESTONE, RECOVERY_COMPASS, ECHO_SHARD,
                 DRAGON_BREATH, GHAST_TEAR, SCULK, GOAT_HORN, CHORUS_FRUIT, FIREWORK_ROCKET, GOLDEN_DANDELION, SULFUR_CUBE_BUCKET -> RARE;
            case BOW, SHIELD, ARROW, SPECTRAL_ARROW, FISHING_ROD, FLINT_AND_STEEL, SHEARS, SPYGLASS, BRUSH, ICE_BALL, FIRE_CHARGE,
                 IRON_INGOT, GOLD_INGOT, COPPER_INGOT, RAW_IRON, RAW_GOLD, RAW_COPPER, EMERALD, LAPIS_LAZULI, REDSTONE, AMETHYST_SHARD,
                 IRON_ORE, GOLD_ORE, COPPER_ORE, EMERALD_ORE, LAPIS_ORE, REDSTONE_ORE, NETHER_GOLD_ORE, COAL_BLOCK, LAPIS_BLOCK,
                 REDSTONE_BLOCK, COPPER_BLOCK, FURNACE, BLAST_FURNACE, SMOKER, GRINDSTONE, SMITHING_TABLE, BOOKSHELF, HOPPER, DROPPER,
                 DISPENSER, PISTON, STICKY_PISTON, OBSERVER, COMPARATOR, REPEATER, DAYLIGHT_DETECTOR, TARGET, JUKEBOX, NOTE_BLOCK, BELL,
                 LIGHTNING_ROD, SCAFFOLDING, CAULDRON, SLIME_BLOCK, HONEY_BLOCK, POWERED_RAIL, SOUL_CAMPFIRE, BUCKET, WATER_BUCKET,
                 MILK_BUCKET, SADDLE, NAME_TAG, COMPASS, CLOCK, HONEY_BOTTLE, BLAZE_ROD, BLAZE_POWDER, MAGMA_CREAM, GLISTERING_MELON_SLICE,
                 FERMENTED_SPIDER_EYE, RABBIT_FOOT, PHANTOM_MEMBRANE, NAUTILUS_SHELL, DISC_FRAGMENT_5, GLOW_INK_SAC, GUNPOWDER,
                 CHEST_MINECART, HOPPER_MINECART, FURNACE_MINECART, GLOWSTONE, END_ROD, POTENT_SULFUR -> UNCOMMON;
            default -> {
                // Items that owners may add themselves
                String name = material.name();
                yield name.endsWith("_SHULKER_BOX") ? EPIC
                        : name.startsWith("MUSIC_DISC") || name.endsWith("_SMITHING_TEMPLATE") ? RARE
                        : COMMON;
            }
        };
    }
}
