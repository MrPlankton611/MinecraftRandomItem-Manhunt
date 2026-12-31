package me.shamgar;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.Equippable;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.SoundGroup;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import static org.bukkit.Sound.*;

/**
 * Everything you hear of an item roll: the clicks of the strip, the stop, and the item itself. An item sounds like what
 * it is (glass clinks, a bow shoots), gear also like what it is made of, and the rarer it is, the more music there is.
 * <p>
 * All melodies are in F sharp major, the note that note blocks play at pitch 1. Only the chime also rings a fourth
 * higher, so it gets the notes that fit with that (-5, 4 and 7). The volumes come from measuring the
 * samples: at volume 1 they are up to 30 dB apart.
 */
public final class ItemSounds {

    // The "UI" slider: it can be turned down without missing anything of the game itself
    private static final SoundCategory CATEGORY = SoundCategory.UI;

    private static final double NEARBY = 24;       // blocks, how far others hear a legendary item
    private static final double NEARBY_VOLUME = 0.4;

    private ItemSounds() {}

    record Note(int tick, Sound sound, double volume, double pitch) {}

    /** What is played when. */
    static final class Score extends ArrayList<Note> {
        Score at(int tick, Sound sound, double volume, double pitch) {
            // A block without its own sounds has null here
            if (sound != null) add(new Note(tick, sound, volume, pitch));
            return this;
        }

        /** Notes of a note block instrument at the same time, in semitones from the middle F sharp (-12 to 12). */
        Score chord(int tick, Sound instrument, double volume, int... semitones) {
            for (int semitone : semitones) at(tick, instrument, volume, Math.pow(2, semitone / 12.0));
            return this;
        }

        /** Notes of a note block instrument one after the other. */
        Score run(int tick, int step, Sound instrument, double volume, int... semitones) {
            for (int i = 0; i < semitones.length; i++) chord(tick + i * step, instrument, volume, semitones[i]);
            return this;
        }
    }

    // ---- what the plugin calls ----

    /** One item of the strip passes the center. Progress goes from 0 (start) to 1 (stop). Safe on any thread. */
    public static void tick(Player player, Material passing, float progress) {
        for (Note note : tickScore(Rarity.of(passing), Math.clamp(progress, 0f, 1f))) send(player, note, 1);
    }

    /** The strip stops. The chord stays open, reveal() resolves it. */
    public static void land(Player player, Material result) {
        Rarity rarity = Rarity.of(result);
        for (Note note : landScore(rarity)) hear(player, rarity, note);
    }

    /** The item is handed over. Mace and elytra have their own show instead. */
    public static void reveal(McManhunt plugin, Player player, Material mat) {
        if (mat == Material.MACE || mat == Material.ELYTRA) return;
        Rarity rarity = Rarity.of(mat);
        play(plugin, player, revealScore(mat), note -> hear(player, rarity, note));
    }

    /** Charges up, some ticks of silence, the hit (where the song starts) and the aftershocks, all timed by RevealEffects. */
    public static void maceShow(McManhunt plugin, Player player) {
        play(plugin, player, maceScore(), note -> everyone(player, note));
    }

    /** Wind, the wings open and beat twice, a melody goes up to the burst in the sky, then a soft end. Timed by RevealEffects. */
    public static void elytraShow(McManhunt plugin, Player player) {
        play(plugin, player, elytraScore(), note -> everyone(player, note));
    }

    /** The big moment of a reveal, in ticks after the item was handed over. The same as HIT in RevealEffects. */
    public static int hitTick(Rarity rarity) {
        return switch (rarity) {
            case COMMON -> 3;
            case UNCOMMON -> 6;
            case RARE -> 12;
            case EPIC -> 20;
            case LEGENDARY -> 36;
        };
    }

    // ---- the strip ----

    static Score tickScore(Rarity passing, float progress) {
        Score score = new Score().at(0, BLOCK_NOTE_BLOCK_HAT, 0.16 + 0.14 * progress, 0.8 + 0.6 * progress);
        if (passing == Rarity.EPIC) score.chord(0, BLOCK_NOTE_BLOCK_BELL, 0.14, 0);
        if (passing == Rarity.LEGENDARY) score.chord(0, BLOCK_NOTE_BLOCK_BELL, 0.18, 7);
        return score;
    }

    static Score landScore(Rarity rarity) {
        Score score = new Score().at(0, BLOCK_LEVER_CLICK, 0.35, 0.8).at(0, BLOCK_NOTE_BLOCK_BASEDRUM, 0.15, 1);
        switch (rarity) {
            case COMMON -> { }
            case UNCOMMON -> score.chord(0, BLOCK_NOTE_BLOCK_HARP, 0.4, -5);
            case RARE -> score.chord(0, BLOCK_NOTE_BLOCK_HARP, 0.4, -5, 2);
            case EPIC -> score.chord(0, BLOCK_NOTE_BLOCK_HARP, 0.4, -5, -1, 2).chord(0, BLOCK_NOTE_BLOCK_BELL, 0.25, 7);
            case LEGENDARY -> score.chord(0, BLOCK_NOTE_BLOCK_HARP, 0.45, -5, -1, 2, 5).chord(0, BLOCK_NOTE_BLOCK_BELL, 0.3, 7)
                    .at(0, ENTITY_WARDEN_HEARTBEAT, 0.5, 1);
        }
        return score;
    }

    // ---- the item ----

    static Score revealScore(Material mat) {
        Rarity rarity = Rarity.of(mat);
        String tier = Rarity.gearTier(mat);
        Score score = new Score();
        type(score, mat, hitTick(rarity));
        if (tier != null) strike(score, tier, hitTick(rarity));
        music(score, rarity, tier);
        return score;
    }

    /** The better the item, the more notes. The last one always comes at the hit tick. */
    private static void music(Score score, Rarity rarity, String tier) {
        int hit = hitTick(rarity);
        switch (rarity) {
            case COMMON -> { }
            case UNCOMMON -> {
                // Gold is the best gear in here
                int[] notes = "GOLDEN".equals(tier) ? new int[]{4, 7} : new int[]{7};
                score.run(hit - 2 * (notes.length - 1), 2, BLOCK_NOTE_BLOCK_BELL, 0.9, notes)
                        .chord(hit, BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, 0.2, 7);
            }
            case RARE -> score.run(hit - 5, 5, BLOCK_NOTE_BLOCK_IRON_XYLOPHONE, 0.4, 0, 7)
                    .run(hit - 5, 5, BLOCK_NOTE_BLOCK_BELL, 0.8, 0, 7)
                    .chord(hit, BLOCK_NOTE_BLOCK_CHIME, 0.6, -5);
            case EPIC -> score.run(hit - 12, 4, BLOCK_NOTE_BLOCK_PLING, 0.35, 0, 4, 7, 12)
                    .run(hit - 12, 4, BLOCK_NOTE_BLOCK_BELL, 0.7, 0, 4, 7, 12)
                    .chord(hit, BLOCK_NOTE_BLOCK_HARP, 0.35, 0, 4, 7).chord(hit, BLOCK_NOTE_BLOCK_BASS, 0.45, 0)
                    .run(hit, 3, BLOCK_NOTE_BLOCK_CHIME, 0.7, 7, -5, 7, -5)
                    .at(hit, ENTITY_FIREWORK_ROCKET_TWINKLE_FAR, 0.4, 1.3);
            case LEGENDARY -> score.run(hit - 24, 4, BLOCK_NOTE_BLOCK_TRUMPET, 0.3, -12, -8, -5)
                    .run(hit - 8, 4, BLOCK_NOTE_BLOCK_TRUMPET, 0.35, -8, -5, 0)
                    .run(hit - 24, 4, BLOCK_NOTE_BLOCK_BELL, 0.8, 0, 4, 7).run(hit - 8, 4, BLOCK_NOTE_BLOCK_BELL, 0.9, 4, 7, 12)
                    .run(hit - 24, 8, BLOCK_NOTE_BLOCK_BASS, 0.5, -12, -5)
                    // Everything together: chord, bass drum and a shimmer that fades away
                    .chord(hit, BLOCK_NOTE_BLOCK_TRUMPET, 0.22, -12, -8, -5).chord(hit, BLOCK_NOTE_BLOCK_PLING, 0.28, 0, 4, 7)
                    .chord(hit, BLOCK_NOTE_BLOCK_BASS, 0.5, 0).at(hit, ENTITY_WARDEN_HEARTBEAT, 0.7, 1)
                    .at(hit, BLOCK_NOTE_BLOCK_BASEDRUM, 0.45, 0.7).at(hit, ENTITY_EVOKER_CAST_SPELL, 0.5, 1)
                    .run(hit, 3, BLOCK_NOTE_BLOCK_CHIME, 0.9, 7, -5, 4, 7).run(hit + 12, 3, BLOCK_NOTE_BLOCK_CHIME, 0.45, 7, 4, -5)
                    .at(hit, ENTITY_FIREWORK_ROCKET_TWINKLE_FAR, 0.6, 1.1);
        }
    }

    /** What the material sounds like: wood dull, stone gritty, copper bright, iron a clang, gold a bell... */
    private static Score strike(Score score, String tier, int tick) {
        return switch (tier) {
            case "WOODEN" -> score.at(tick, BLOCK_WOOD_PLACE, 0.9, 0.8);
            case "LEATHER" -> score.at(tick, BLOCK_WOOL_PLACE, 1, 0.9);
            case "STONE" -> score.at(tick, BLOCK_STONE_BREAK, 0.9, 0.8).at(tick, BLOCK_GRAVEL_BREAK, 1, 0.9);
            case "COPPER" -> score.at(tick, BLOCK_COPPER_BULB_PLACE, 1, 1.2).at(tick, BLOCK_COPPER_PLACE, 1, 1.4);
            case "CHAINMAIL" -> score.at(tick, BLOCK_CHAIN_PLACE, 0.7, 1).at(tick + 2, BLOCK_CHAIN_PLACE, 0.6, 1.2);
            case "GOLDEN" -> score.at(tick, BLOCK_BELL_USE, 0.05, 1.05).at(tick, ITEM_ARMOR_EQUIP_GOLD, 1, 1.2);
            case "IRON" -> score.at(tick, BLOCK_ANVIL_LAND, 0.3, 1.3).at(tick, BLOCK_IRON_PLACE, 0.7, 0.9);
            case "TURTLE" -> score.at(tick, BLOCK_CORAL_BLOCK_PLACE, 1, 0.8).at(tick, BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 0.8, 1.2);
            case "DIAMOND" -> score.at(tick, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1.2).at(tick, BLOCK_AMETHYST_BLOCK_BREAK, 0.8, 1.2)
                    .at(tick + 3, BLOCK_AMETHYST_CLUSTER_BREAK, 0.6, 1.5);
            case "NETHERITE" -> score.at(tick, BLOCK_NETHERITE_BLOCK_PLACE, 1, 0.7).at(tick, BLOCK_ANVIL_LAND, 0.3, 0.55)
                    .at(tick, ITEM_MACE_SMASH_GROUND, 0.5, 0.7);
            default -> score;
        };
    }

    /** What the item itself sounds like. Loud or late things are placed on the hit tick. */
    private static Score type(Score score, Material mat, int hit) {
        String name = mat.name();
        return switch (mat) {
            // Weapons and tools
            case BOW -> score.at(0, ITEM_LEAD_TIED, 0.8, 0.7).at(0, ITEM_CROSSBOW_QUICK_CHARGE_3, 1, 1.4).at(hit, ENTITY_ARROW_SHOOT, 0.6, 1);
            case CROSSBOW -> score.at(0, ITEM_CROSSBOW_QUICK_CHARGE_3, 1, 1).at(0, ITEM_LEAD_TIED, 0.6, 0.6)
                    .at(6, ITEM_CROSSBOW_LOADING_END, 1, 1).at(hit, ITEM_CROSSBOW_SHOOT, 0.5, 1);
            case ARROW, SPECTRAL_ARROW, TIPPED_ARROW -> {
                score.at(0, ENTITY_ARROW_SHOOT, 0.45, 1.2).at(4, ENTITY_ARROW_HIT, 0.5, 1.2);
                if (mat == Material.TIPPED_ARROW) score.at(5, ITEM_BOTTLE_EMPTY, 0.8, 1.3);
                yield mat == Material.SPECTRAL_ARROW ? score.at(4, BLOCK_AMETHYST_CLUSTER_PLACE, 1, 1.3) : score;
            }
            case SHIELD -> score.at(0, ITEM_ARMOR_EQUIP_GENERIC, 1, 0.9).at(4, ITEM_SHIELD_BLOCK, 0.25, 1);
            case TRIDENT -> score.at(0, ITEM_TRIDENT_THROW, 0.45, 1).at(5, ITEM_TRIDENT_HIT_GROUND, 0.5, 1).at(8, ITEM_TRIDENT_RETURN, 1, 1.2)
                    .at(hit, ITEM_TRIDENT_RIPTIDE_1, 0.6, 1);
            case FISHING_ROD -> score.at(0, ENTITY_FISHING_BOBBER_THROW, 0.45, 1).at(5, ENTITY_FISHING_BOBBER_SPLASH, 0.14, 1.3);
            case FLINT_AND_STEEL -> score.at(0, ITEM_FLINTANDSTEEL_USE, 0.9, 1).at(3, ITEM_FLINTANDSTEEL_USE, 0.9, 1.1)
                    .at(4, ITEM_FIRECHARGE_USE, 0.15, 1.5);
            case FLINT -> score.at(0, ITEM_FLINTANDSTEEL_USE, 0.8, 0.7);
            case SHEARS -> score.at(0, ITEM_SHEARS_SNIP, 0.6, 1).at(4, ITEM_SHEARS_SNIP, 0.6, 1.2);
            case BRUSH -> score.at(0, ITEM_BRUSH_BRUSHING_GRAVEL_COMPLETE, 0.6, 1.3).at(4, ITEM_BRUSH_BRUSHING_GRAVEL_COMPLETE, 0.6, 1.5);
            case SPYGLASS -> score.at(0, ITEM_SPYGLASS_USE, 1, 1).at(0, ITEM_ARMOR_EQUIP_COPPER, 0.9, 1.5)
                    .at(4, ITEM_ARMOR_EQUIP_COPPER, 0.7, 1.8);

            // Thrown and magic things
            case ENDER_PEARL -> score.at(0, ENTITY_ENDER_PEARL_THROW, 0.4, 0.8).at(hit - 3, ENTITY_ENDERMAN_TELEPORT, 0.5, 1);
            case ENDER_EYE -> score.at(0, ENTITY_ENDER_EYE_LAUNCH, 1, 1).at(hit, ENTITY_ENDER_EYE_DEATH, 1, 1);
            case SNOWBALL -> score.at(0, ENTITY_SNOWBALL_THROW, 0.4, 1).at(3, BLOCK_SNOW_BREAK, 1, 1.2);
            case ICE_BALL -> score.at(0, ENTITY_SNOWBALL_THROW, 0.4, 0.9).at(4, BLOCK_ICE_BREAK, 0.4, 1.4);
            case EGG -> score.at(0, ENTITY_CHICKEN_EGG, 0.8, 1).at(3, ENTITY_CHICKEN_AMBIENT, 0.7, 1.3);
            case EXPERIENCE_BOTTLE -> score.at(0, ENTITY_EXPERIENCE_BOTTLE_THROW, 0.4, 0.8).at(4, BLOCK_GLASS_BREAK, 0.25, 1.2)
                    .at(5, ENTITY_EXPERIENCE_ORB_PICKUP, 0.25, 0.8).at(8, ENTITY_EXPERIENCE_ORB_PICKUP, 0.25, 1);
            case WIND_CHARGE -> score.at(0, ENTITY_WIND_CHARGE_THROW, 0.4, 0.8).at(5, ENTITY_WIND_CHARGE_WIND_BURST, 0.4, 1)
                    .at(hit, ENTITY_BREEZE_WIND_BURST, 0.4, 0.9);
            case BREEZE_ROD -> score.at(0, ENTITY_BREEZE_IDLE_AIR, 0.8, 1).at(6, ENTITY_BREEZE_SHOOT, 0.4, 1)
                    .at(hit, ENTITY_BREEZE_JUMP, 0.4, 1);
            case FIRE_CHARGE -> score.at(0, ITEM_FIRECHARGE_USE, 0.4, 1);
            case BLAZE_POWDER -> score.at(0, ENTITY_BLAZE_HURT, 0.2, 1.6).at(2, ITEM_FIRECHARGE_USE, 0.25, 1.6);
            case BLAZE_ROD -> score.at(0, ENTITY_BLAZE_HURT, 0.35, 1).at(2, ITEM_FIRECHARGE_USE, 0.2, 1.2);
            case TNT -> score.at(0, ENTITY_TNT_PRIMED, 1, 1.5).at(hit - 2, ENTITY_GENERIC_EXPLODE, 0.3, 0.7);
            case GUNPOWDER -> score.at(0, BLOCK_SUSPICIOUS_SAND_BREAK, 0.5, 1.4).at(2, ENTITY_TNT_PRIMED, 0.8, 2);
            case FIREWORK_ROCKET -> score.at(0, ENTITY_FIREWORK_ROCKET_LAUNCH, 0.6, 1.2)
                    .at(hit, ENTITY_FIREWORK_ROCKET_LARGE_BLAST_FAR, 0.9, 1)
                    .at(hit + 4, ENTITY_FIREWORK_ROCKET_TWINKLE_FAR, 0.6, 1);
            case GOAT_HORN -> score.at(0, ITEM_GOAT_HORN_SOUND_1, 0.55, Math.pow(2, 6 / 12.0));
            case TOTEM_OF_UNDYING -> score.at(0, ITEM_ARMOR_EQUIP_GOLD, 1, 1.1).at(hit, ITEM_TOTEM_USE, 0.25, 1.1);
            case END_CRYSTAL -> score.at(0, BLOCK_GLASS_PLACE, 0.8, 1.4).at(3, ENTITY_ENDER_EYE_DEATH, 1, 0.8)
                    .at(hit - 2, ENTITY_GENERIC_EXPLODE, 0.25, 0.8);
            case NETHER_STAR -> score.at(0, BLOCK_BEACON_POWER_SELECT, 0.5, 1.4).at(hit, ENTITY_WITHER_SHOOT, 0.12, 0.6)
                    .at(hit, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1);
            case HEART_OF_THE_SEA -> score.at(0, BLOCK_CONDUIT_ACTIVATE, 1, 1.2).at(5, ENTITY_GENERIC_SPLASH, 0.6, 0.8);
            case NAUTILUS_SHELL -> score.at(0, ITEM_ARMOR_EQUIP_NAUTILUS, 1, 1.1).at(3, BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 0.8, 1.3);
            case ECHO_SHARD -> score.at(0, BLOCK_AMETHYST_CLUSTER_PLACE, 1, 0.7).at(3, BLOCK_SCULK_SENSOR_CLICKING, 0.5, 0.8)
                    .at(hit, BLOCK_SCULK_CHARGE, 1, 0.7);
            case GOLDEN_DANDELION -> score.at(0, ITEM_GOLDEN_DANDELION_USE, 0.5, 1);

            // Food, bottles and brewing
            case GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE -> {
                score.at(0, ENTITY_GENERIC_EAT, 0.9, 1).at(4, ENTITY_GENERIC_EAT, 0.9, 1.1).at(8, ENTITY_GENERIC_EAT, 0.9, 1)
                        .at(4, BLOCK_AMETHYST_CLUSTER_BREAK, 0.9, 1.2).at(hit, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1.5);
                yield mat == Material.GOLDEN_APPLE ? score
                        : score.at(10, BLOCK_ENCHANTMENT_TABLE_USE, 0.8, 1).at(hit, ITEM_TOTEM_USE, 0.2, 1.3);
            }
            case GLISTERING_MELON_SLICE -> score.at(0, ENTITY_GENERIC_EAT, 0.8, 1.2).at(3, BLOCK_AMETHYST_CLUSTER_BREAK, 0.9, 1.4);
            case POPPED_CHORUS_FRUIT -> score.at(0, ENTITY_GENERIC_EAT, 0.8, 1.4).at(3, BLOCK_CHORUS_FLOWER_GROW, 1, 1.6);
            case CHORUS_FRUIT -> score.at(0, ENTITY_GENERIC_EAT, 0.9, 1).at(4, ENTITY_GENERIC_EAT, 0.9, 1.1)
                    .at(hit - 3, ITEM_CHORUS_FRUIT_TELEPORT, 0.4, 1.2);
            case GLASS_BOTTLE -> score.at(0, BLOCK_AMETHYST_CLUSTER_PLACE, 1, 1.4).at(0, BLOCK_GLASS_PLACE, 0.6, 1.8);
            // They all arrive as splash potions
            case POTION, SPLASH_POTION, LINGERING_POTION -> score.at(0, BLOCK_AMETHYST_CLUSTER_PLACE, 1, 1.4)
                    .at(0, BLOCK_GLASS_PLACE, 0.6, 1.8)
                    .at(2, BLOCK_BREWING_STAND_BREW, 0.55, 1).at(hit, ENTITY_SPLASH_POTION_BREAK, 0.3, 1);
            case DRAGON_BREATH -> score.at(0, ITEM_BOTTLE_FILL_DRAGONBREATH, 0.4, 1).at(hit, ENTITY_ENDER_DRAGON_GROWL, 0.1, 1.5);
            case HONEY_BOTTLE -> score.at(0, ITEM_HONEY_BOTTLE_DRINK, 0.5, 1);
            case BREWING_STAND -> score.at(0, BLOCK_STONE_PLACE, 0.8, 1.2).at(2, BLOCK_BREWING_STAND_BREW, 0.6, 1);
            case GHAST_TEAR -> score.at(0, ENTITY_GHAST_AMBIENT, 0.8, 1.2);
            case MAGMA_CREAM -> score.at(0, ENTITY_MAGMA_CUBE_SQUISH, 0.6, 0.9).at(4, BLOCK_LAVA_POP, 0.9, 1);
            case FERMENTED_SPIDER_EYE -> score.at(0, ENTITY_SPIDER_AMBIENT, 0.8, 1.3).at(0, BLOCK_SLIME_BLOCK_PLACE, 0.3, 1.5);
            case RABBIT_FOOT -> score.at(0, ENTITY_RABBIT_HURT, 0.8, 1.1);
            case PHANTOM_MEMBRANE -> score.at(0, ENTITY_PHANTOM_AMBIENT, 1, 1.1).at(0, ITEM_ARMOR_EQUIP_ELYTRA, 0.8, 1.3);

            // Raw materials
            case DIAMOND, EMERALD, AMETHYST_SHARD, QUARTZ -> {
                score.at(0, BLOCK_AMETHYST_CLUSTER_PLACE, 1, mat == Material.QUARTZ ? 0.8 : 1.2);
                yield switch (mat) {
                    case DIAMOND -> strike(score, "DIAMOND", hit).at(0, BLOCK_AMETHYST_BLOCK_PLACE, 0.7, 1.4);
                    case EMERALD -> score.at(3, ENTITY_VILLAGER_YES, 0.4, 1);
                    case AMETHYST_SHARD -> score.at(0, BLOCK_AMETHYST_BLOCK_BREAK, 0.9, 1.1);
                    default -> score.at(0, BLOCK_NETHER_ORE_PLACE, 0.6, 1.4);
                };
            }
            case LAPIS_LAZULI -> score.at(0, BLOCK_STONE_PLACE, 0.7, 1.5).at(1, BLOCK_ENCHANTMENT_TABLE_USE, 0.6, 1.3);
            case REDSTONE, REDSTONE_BLOCK, REDSTONE_TORCH, OBSERVER, COMPARATOR, REPEATER, DAYLIGHT_DETECTOR, TRIPWIRE_HOOK -> {
                if (mat.isBlock()) block(score, mat, 0.7);
                int click = mat.isBlock() ? 3 : 0;
                yield score.at(click, BLOCK_COMPARATOR_CLICK, 0.7, 1.1).at(click + 3, BLOCK_COMPARATOR_CLICK, 0.7, 1.4);
            }
            case LEVER -> score.at(0, BLOCK_LEVER_CLICK, 0.8, 1).at(5, BLOCK_LEVER_CLICK, 0.7, 0.8);
            case NETHERITE_INGOT, NETHERITE_SCRAP -> strike(score, "NETHERITE", hit).at(0, BLOCK_ANCIENT_DEBRIS_BREAK, 0.9, 0.9)
                    .at(5, BLOCK_SMITHING_TABLE_USE, 0.4, 0.8);
            case NETHERITE_BLOCK -> strike(block(score, mat, 1), "NETHERITE", hit);
            case DIAMOND_BLOCK -> strike(block(score, mat, 1), "DIAMOND", hit);
            case IRON_BLOCK -> strike(block(score, mat, 1), "IRON", hit);
            case GOLD_BLOCK -> strike(block(score, mat, 1), "GOLDEN", hit);
            case EMERALD_BLOCK -> block(score, mat, 1).at(4, ENTITY_VILLAGER_YES, 0.4, 0.9).at(hit, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1);
            case COAL, CHARCOAL -> score.at(0, BLOCK_STONE_BREAK, 0.8, 1.4).at(0, BLOCK_GRAVEL_BREAK, 0.6, 1.4);
            case STICK -> score.at(0, BLOCK_BAMBOO_WOOD_PLACE, 1, 1.4);
            case BONE -> score.at(0, BLOCK_BONE_BLOCK_PLACE, 0.8, 1.2);
            case BONE_MEAL -> score.at(0, ITEM_BONE_MEAL_USE, 1, 1).at(0, ITEM_CROP_PLANT, 1, 1.3);
            case STRING -> score.at(0, BLOCK_WOOL_BREAK, 1, 1.6);
            case FEATHER -> score.at(0, ITEM_ARMOR_EQUIP_ELYTRA, 1, 1.6);
            case LEATHER -> score.at(0, ITEM_ARMOR_EQUIP_LEATHER, 1, 1);
            case SLIME_BALL -> score.at(0, ENTITY_SLIME_SQUISH, 0.5, 1.3);
            case HONEYCOMB -> score.at(0, BLOCK_HONEY_BLOCK_PLACE, 1, 1.2).at(2, ITEM_HONEYCOMB_WAX_ON, 1, 1);
            case INK_SAC -> score.at(0, ITEM_INK_SAC_USE, 1, 1).at(0, BLOCK_SLIME_BLOCK_PLACE, 0.3, 1.2);
            case GLOW_INK_SAC -> score.at(0, ITEM_GLOW_INK_SAC_USE, 1, 1).at(0, ENTITY_GLOW_SQUID_SQUIRT, 0.6, 1.4);
            case CLAY_BALL -> score.at(0, BLOCK_MUD_PLACE, 0.9, 1.2);
            case BRICK, NETHER_BRICK -> score.at(0, mat == Material.BRICK ? BLOCK_STONE_PLACE : BLOCK_NETHER_BRICKS_PLACE, 0.8, 1.4);

            // Books and paper
            case PAPER -> score.at(0, BLOCK_CHISELED_BOOKSHELF_PICKUP, 0.9, 1.7).at(0, ITEM_BOOK_PAGE_TURN, 1, 1.3)
                    .at(3, ITEM_BOOK_PAGE_TURN, 1, 1.1);
            case BOOK -> score.at(0, BLOCK_CHISELED_BOOKSHELF_PICKUP, 0.8, 1.2).at(2, ITEM_BOOK_PAGE_TURN, 1, 1.2);
            case MAP -> score.at(0, BLOCK_CHISELED_BOOKSHELF_PICKUP, 0.9, 1.5).at(0, UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1, 1.2)
                    .at(0, ITEM_BOOK_PAGE_TURN, 0.8, 1.1);
            case WRITABLE_BOOK -> score.at(0, BLOCK_CHISELED_BOOKSHELF_PICKUP, 0.8, 1.1).at(0, ITEM_BOOK_PAGE_TURN, 1, 1)
                    .at(3, UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1, 1.4);
            case ENCHANTED_BOOK -> score.at(0, BLOCK_CHISELED_BOOKSHELF_PICKUP, 0.8, 1).at(1, ITEM_BOOK_PAGE_TURN, 1, 1)
                    .at(3, BLOCK_ENCHANTMENT_TABLE_USE, 0.9, 1);

            // Everyday items
            case COMPASS -> score.at(0, ITEM_LODESTONE_COMPASS_LOCK, 0.9, 1.2);
            case RECOVERY_COMPASS -> score.at(0, ITEM_LODESTONE_COMPASS_LOCK, 0.9, 0.9).at(4, BLOCK_SCULK_SENSOR_CLICKING, 0.5, 0.7)
                    .at(hit, BLOCK_SCULK_CHARGE, 1, 0.8);
            case CLOCK -> score.at(0, BLOCK_NOTE_BLOCK_HAT, 0.8, 1.2).at(3, BLOCK_NOTE_BLOCK_HAT, 0.8, 0.9)
                    .at(6, BLOCK_NOTE_BLOCK_HAT, 0.8, 1.2).at(9, BLOCK_NOTE_BLOCK_HAT, 0.8, 0.9);
            case LEAD -> score.at(0, ITEM_LEAD_TIED, 1, 1);
            case NAME_TAG -> score.at(0, ENTITY_ITEM_FRAME_ADD_ITEM, 1, 1.4).at(2, BLOCK_CHAIN_PLACE, 0.5, 1.8);
            case BUCKET -> score.at(0, BLOCK_LANTERN_PLACE, 0.8, 1.1).at(3, ITEM_BUCKET_FILL, 0.6, 1.2);
            case WATER_BUCKET -> score.at(0, ITEM_BUCKET_FILL, 1, 1).at(6, ITEM_BUCKET_EMPTY, 1, 1);
            case LAVA_BUCKET -> score.at(0, ITEM_BUCKET_FILL_LAVA, 0.8, 1).at(8, BLOCK_LAVA_POP, 0.9, 1)
                    .at(hit, BLOCK_LAVA_EXTINGUISH, 0.2, 0.9);
            case MILK_BUCKET -> score.at(0, ENTITY_COW_MILK, 1, 1.1);
            case SULFUR_CUBE_BUCKET -> score.at(0, ITEM_BUCKET_FILL_SULFUR_CUBE, 1, 1).at(hit - 3, ENTITY_SULFUR_CUBE_ABSORB, 1, 1);
            case MINECART, CHEST_MINECART, HOPPER_MINECART, FURNACE_MINECART, TNT_MINECART -> {
                score.at(0, BLOCK_IRON_PLACE, 0.6, 1.1).at(0, ENTITY_MINECART_RIDING, 0.25, 1.8);
                yield switch (mat) {
                    case CHEST_MINECART -> score.at(4, BLOCK_CHEST_OPEN, 0.9, 1.1);
                    case HOPPER_MINECART -> score.at(6, ENTITY_ITEM_PICKUP, 0.5, 0.8);
                    case FURNACE_MINECART -> score.at(4, ITEM_FIRECHARGE_USE, 0.2, 1.2);
                    case TNT_MINECART -> score.at(2, ENTITY_TNT_PRIMED, 1, 1.5).at(hit, ENTITY_GENERIC_EXPLODE, 0.3, 0.8);
                    default -> score;
                };
            }
            case DISC_FRAGMENT_5 -> score.run(0, 2, BLOCK_NOTE_BLOCK_BIT, 0.6, 0, 7, 4);
            case PAINTING -> score.at(0, ENTITY_PAINTING_PLACE, 1, 1);
            case ITEM_FRAME, GLOW_ITEM_FRAME -> score.at(0, ENTITY_ITEM_FRAME_PLACE, 1, 1).at(3, ENTITY_ITEM_FRAME_ADD_ITEM, 0.8, 1.2);
            case ARMOR_STAND -> score.at(0, ENTITY_ARMOR_STAND_PLACE, 0.9, 1).at(2, BLOCK_WOOD_PLACE, 0.8, 1.2);
            case WHITE_CUSHION -> score.at(0, BLOCK_WOOL_PLACE, 1, 0.8).at(2, BLOCK_WOOL_PLACE, 1, 1);

            // Blocks that do something
            case ENDER_CHEST -> score.at(0, BLOCK_ENDER_CHEST_OPEN, 0.7, 1).at(hit - 6, BLOCK_ENDER_CHEST_CLOSE, 0.5, 1);
            case CHEST, TRAPPED_CHEST -> score.at(0, BLOCK_CHEST_OPEN, 1, 1);
            case BARREL -> score.at(0, BLOCK_BARREL_OPEN, 0.35, 1);
            case ANVIL -> score.at(0, BLOCK_ANVIL_PLACE, 0.35, 1).at(hit, BLOCK_ANVIL_LAND, 0.4, 0.8);
            case BELL -> score.at(0, BLOCK_BELL_USE, 0.07, 1.05);
            case ENCHANTING_TABLE -> block(score, mat, 0.8).at(4, BLOCK_ENCHANTMENT_TABLE_USE, 0.9, 1);
            case GRINDSTONE -> score.at(0, BLOCK_GRINDSTONE_USE, 1, 1);
            case SMITHING_TABLE -> score.at(0, BLOCK_SMITHING_TABLE_USE, 0.4, 1);
            case STONECUTTER -> score.at(0, UI_STONECUTTER_TAKE_RESULT, 0.8, 1);
            case CARTOGRAPHY_TABLE -> block(score, mat, 0.7).at(2, UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1, 1);
            case FLETCHING_TABLE -> score.at(0, ENTITY_VILLAGER_WORK_FLETCHER, 0.4, 1);
            case LOOM -> score.at(0, UI_LOOM_TAKE_RESULT, 0.9, 1);
            case COMPOSTER -> score.at(0, BLOCK_COMPOSTER_FILL_SUCCESS, 0.7, 1);
            case LECTERN, BOOKSHELF -> block(score, mat, 0.7).at(2, ITEM_BOOK_PAGE_TURN, 1, 1);
            case FURNACE, BLAST_FURNACE, SMOKER, CAMPFIRE, SOUL_CAMPFIRE -> block(score, mat, 0.8)
                    .at(3, ITEM_FIRECHARGE_USE, 0.15, mat == Material.SOUL_CAMPFIRE ? 0.9 : 1.2);
            case TORCH, SOUL_TORCH, CANDLE -> block(score, mat, 0.8).at(3, ITEM_FLINTANDSTEEL_USE, 0.6, 1.2);
            case DROPPER, DISPENSER -> block(score, mat, 0.8).at(hit - 2, BLOCK_DISPENSER_DISPENSE, 0.8, 1)
                    .at(hit, ENTITY_ITEM_PICKUP, 0.4, 0.8);
            case HOPPER -> block(score, mat, 0.9).at(4, ENTITY_ITEM_PICKUP, 0.4, 0.7).at(6, ENTITY_ITEM_PICKUP, 0.4, 0.9);
            case PISTON, STICKY_PISTON -> {
                score.at(0, BLOCK_PISTON_EXTEND, 0.8, 1).at(6, BLOCK_PISTON_CONTRACT, 0.6, 1);
                yield mat == Material.PISTON ? score : score.at(6, BLOCK_SLIME_BLOCK_PLACE, 0.4, 1.2);
            }
            case NOTE_BLOCK -> score.run(0, 3, BLOCK_NOTE_BLOCK_HARP, 0.7, 0, 4, 7);
            case JUKEBOX -> block(score, mat, 0.6).run(1, 2, BLOCK_NOTE_BLOCK_BIT, 0.6, 0, 4, 7);
            case RESPAWN_ANCHOR -> score.at(0, BLOCK_RESPAWN_ANCHOR_CHARGE, 0.6, 1).at(hit, BLOCK_RESPAWN_ANCHOR_SET_SPAWN, 0.6, 1.2);
            case LODESTONE -> score.at(0, BLOCK_LODESTONE_PLACE, 0.9, 1).at(4, ITEM_LODESTONE_COMPASS_LOCK, 0.8, 1);
            case BEACON -> score.at(0, BLOCK_BEACON_ACTIVATE, 1, 1.5).at(hit, BLOCK_BEACON_POWER_SELECT, 0.4, 1.4);
            case CONDUIT -> score.at(0, BLOCK_CONDUIT_ACTIVATE, 1, 1).at(6, BLOCK_BUBBLE_COLUMN_UPWARDS_INSIDE, 1, 1);
            case CAULDRON -> score.at(0, BLOCK_LANTERN_PLACE, 0.8, 0.8).at(3, ITEM_BUCKET_EMPTY, 0.8, 0.9);
            case LIGHTNING_ROD -> strike(score, "COPPER", 0).at(hit - 2, ENTITY_FIREWORK_ROCKET_LARGE_BLAST_FAR, 0.6, 0.7);
            case RAIL, POWERED_RAIL, DETECTOR_RAIL, ACTIVATOR_RAIL -> block(score, mat, 0.8).at(2, BLOCK_IRON_DOOR_OPEN, 0.5, 1.7);
            case TARGET -> block(score, mat, 1).at(3, ENTITY_ARROW_HIT, 0.5, 1);
            case FLOWER_POT -> score.at(0, BLOCK_DECORATED_POT_PLACE, 0.9, 1.2);
            case WHITE_BANNER -> score.at(0, BLOCK_WOOD_PLACE, 0.7, 1.2).at(2, ITEM_ARMOR_EQUIP_LEATHER, 1, 1.2);
            case GLASS, GLASS_PANE, GLOWSTONE -> score.at(0, BLOCK_GLASS_BREAK, 0.3, mat == Material.GLASS ? 1 : 1.3)
                    .at(3, BLOCK_AMETHYST_CLUSTER_PLACE, 1, 1.2);
            case END_ROD -> score.at(0, BLOCK_WOOD_PLACE, 0.7, 1.4).at(2, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1.4);
            case OBSIDIAN, CRYING_OBSIDIAN -> score.at(0, BLOCK_STONE_BREAK, 1, 0.6).at(3, BLOCK_LAVA_EXTINGUISH, 0.3, 0.8)
                    .at(hit, BLOCK_DEEPSLATE_PLACE, 1, 0.7);
            case SCULK -> block(score, mat, 1).at(4, BLOCK_SCULK_CHARGE, 1, 1).at(hit, ENTITY_WARDEN_HEARTBEAT, 0.4, 1);
            case GRASS_BLOCK, MOSS_BLOCK -> block(score, mat, 1).at(0, BLOCK_WET_GRASS_BREAK, 1, mat == Material.MOSS_BLOCK ? 0.7 : 1)
                    .at(2, BLOCK_ROOTED_DIRT_PLACE, 1, 0.9);
            case HAY_BLOCK, SUGAR_CANE, STRAW_BED -> block(score, mat, 1).at(0, BLOCK_ROOTS_BREAK, 1, 1).at(2, BLOCK_ROOTS_PLACE, 1, 0.8);
            case SNOW_BRICKS -> block(score, mat, 1).at(2, BLOCK_PACKED_ICE_PLACE, 0.5, 0.8);
            case SULFUR, SULFUR_SPIKE, POTENT_SULFUR -> block(score, mat, 1).at(0, BLOCK_CALCITE_BREAK, 0.8, 1.2)
                    .at(2, BLOCK_CALCITE_PLACE, 1, 1);
            case SHELF_MUSHROOM -> block(score, mat, 1).at(0, BLOCK_FUNGUS_BREAK, 1, 1);
            case ICICLE, BRITTLE_ICE, PACKED_ICE_BRICKS, ICE_CRYSTAL, SLIME_BLOCK -> block(score, mat, 0.45);
            case BASALT, POLISHED_BASALT, NETHERRACK, LANTERN, SOUL_LANTERN -> block(score, mat, 0.65);
            case SAND -> score.at(0, BLOCK_SUSPICIOUS_SAND_BREAK, 0.8, 1);
            case ANCIENT_DEBRIS -> block(score, mat, 1).at(8, BLOCK_ANCIENT_DEBRIS_BREAK, 1, 0.8)
                    .at(hit, BLOCK_NETHERITE_BLOCK_PLACE, 1, 0.7);
            default -> byName(score, mat, name.substring(name.lastIndexOf('_') + 1), hit);
        };
    }

    /** Things that come in many kinds, by the last word of the name. This also covers items that owners add themselves. */
    private static Score byName(Score score, Material mat, String last, int hit) {
        String name = mat.name();
        boolean metal = !name.startsWith("WOODEN_") && !name.startsWith("STONE_");
        if (name.startsWith("MUSIC_DISC_")) return score.run(0, 3, BLOCK_NOTE_BLOCK_BIT, 0.6, 0, 4, 7, 4);
        if (name.startsWith("RAW_") && !mat.isBlock()) return score.at(0, BLOCK_STONE_BREAK, 0.8, 1.2).at(2, metal(name), 1, 0.9);
        return switch (last) {
            case "SWORD" -> {
                if (metal) score.at(0, ITEM_AXE_SCRAPE, 1, 1.5).at(1, ITEM_TRIDENT_HIT_GROUND, 0.25, 1.6);
                else score.at(0, ITEM_SPEAR_WOOD_USE, 0.6, 1.4);
                yield score.at(4, ENTITY_PLAYER_ATTACK_SWEEP, 0.4, 1.1);
            }
            case "SPEAR" -> score.at(0, name.startsWith("WOODEN") ? ITEM_SPEAR_WOOD_USE : ITEM_SPEAR_USE, 0.8, 1)
                    .at(4, name.startsWith("WOODEN") ? ITEM_SPEAR_WOOD_ATTACK : ITEM_SPEAR_ATTACK, 0.5, 1)
                    .at(hit, name.startsWith("WOODEN") ? ITEM_SPEAR_WOOD_HIT : ITEM_SPEAR_HIT, 0.2, 1);
            case "AXE" -> score.at(0, ITEM_AXE_STRIP, 0.7, 1).at(0, BLOCK_WOOD_BREAK, 0.5, 0.9).at(4, ITEM_AXE_STRIP, 0.6, 0.9)
                    .at(4, BLOCK_WOOD_BREAK, 0.4, 0.8);
            case "PICKAXE" -> {
                score.at(0, BLOCK_STONE_BREAK, 0.9, 1).at(4, BLOCK_STONE_BREAK, 0.9, 0.9);
                yield metal ? score.at(0, ITEM_SPEAR_HIT, 0.12, 1.7).at(4, ITEM_SPEAR_HIT, 0.12, 1.5) : score;
            }
            case "SHOVEL" -> score.at(0, ITEM_SHOVEL_FLATTEN, 0.9, 1).at(4, BLOCK_GRAVEL_BREAK, 1, 0.9);
            case "HOE" -> score.at(0, ITEM_HOE_TILL, 1, 1).at(4, ITEM_CROP_PLANT, 1, 1);
            case "INGOT", "NUGGET" -> score.at(0, metal(name), 0.9, last.equals("INGOT") ? 1.1 : 1.6)
                    .at(0, BLOCK_LANTERN_PLACE, 0.4, last.equals("INGOT") ? 1.3 : 1.8);
            case "ORE" -> block(score, mat, 1).at(4, metal(name), 0.9, 1.2);
            case "BOAT", "RAFT" -> score.at(0, BLOCK_WOOD_PLACE, 0.8, 0.9).at(2, ITEM_BUCKET_EMPTY, 0.8, 1.4)
                    .at(4, ENTITY_BOAT_PADDLE_LAND, 1, 1);
            case "BUCKET" -> score.at(0, ITEM_BUCKET_FILL_FISH, 1, 1);
            case "SEEDS", "BEANS", "WHEAT" -> score.at(0, ITEM_CROP_PLANT, 1, 1).at(2, ITEM_CROP_PLANT, 1, 1.2);
            case "WART" -> score.at(0, ITEM_NETHER_WART_PLANT, 1, 1).at(0, BLOCK_NETHER_WART_BREAK, 1, 1);
            case "SAPLING" -> score.at(0, ITEM_CROP_PLANT, 1, 0.9).at(0, BLOCK_ROOTS_BREAK, 1, 1.2).at(3, ITEM_CROP_PLANT, 1, 1.1);
            case "DYE" -> score.at(0, ITEM_DYE_USE, 1, 1);
            case "EGG" -> score.at(0, ENTITY_CHICKEN_EGG, 0.8, 0.9);
            case "BOX" -> score.at(0, BLOCK_SHULKER_BOX_OPEN, 0.3, 1).at(hit - 9, BLOCK_SHULKER_BOX_CLOSE, 0.3, 1);
            case "BUTTON" -> score.at(0, BLOCK_COMPARATOR_CLICK, 0.7, 1.2).at(4, BLOCK_COMPARATOR_CLICK, 0.6, 1);
            case "BED" -> score.at(0, BLOCK_WOOD_PLACE, 0.7, 0.9).at(2, BLOCK_WOOL_PLACE, 1, 0.9);
            case "TEMPLATE" -> score.at(0, BLOCK_SMITHING_TABLE_USE, 0.4, 1);
            default -> byProperties(score, mat);
        };
    }

    /** Whatever is left: what Minecraft itself plays when it is worn, eaten or placed. */
    private static Score byProperties(Score score, Material mat) {
        Equippable equippable = mat.getDefaultData(DataComponentTypes.EQUIPPABLE);
        if (equippable != null && !mat.isBlock()) {
            double pitch = switch (equippable.slot()) {
                case HEAD -> 1.15;
                case LEGS -> 0.95;
                case FEET -> 1.25;
                default -> 0.85;
            };
            return score.at(0, equippable.equipSound(), 1, pitch).at(3, equippable.equipSound(), 0.7, pitch * 1.1);
        }
        Consumable consumable = mat.getDefaultData(DataComponentTypes.CONSUMABLE);
        if (consumable != null) return score.at(0, consumable.sound(), 0.8, 1).at(4, consumable.sound(), 0.8, 1.1);
        if (mat.isBlock()) return block(score, mat, 1);
        return score.at(0, ENTITY_ITEM_PICKUP, 0.6, 1);
    }

    /** The block is broken and put down again. */
    private static Score block(Score score, Material mat, double volume) {
        SoundGroup sounds = mat.createBlockData().getSoundGroup();
        return score.at(0, sounds.getBreakSound(), volume, 1).at(2, sounds.getPlaceSound(), volume, 0.85);
    }

    /** The metal in the name of an item, or a gem or coal. */
    private static Sound metal(String name) {
        return name.contains("IRON") ? BLOCK_IRON_PLACE
                : name.contains("GOLD") ? ITEM_ARMOR_EQUIP_GOLD
                : name.contains("COPPER") ? BLOCK_COPPER_BULB_PLACE
                : name.contains("COAL") ? BLOCK_GRAVEL_BREAK
                : BLOCK_AMETHYST_CLUSTER_PLACE;
    }

    // ---- the shows ----

    static Score maceScore() {
        int silence = RevealEffects.MACE_SLAM - 8, hit = RevealEffects.MACE_HIT;
        Score score = new Score()
                // Drums that get faster and higher below a rising roar. The roar lasts 33 ticks at pitch 1.
                .at(0, ENTITY_WARDEN_SONIC_CHARGE, 0.35, Math.clamp(33.0 / silence, 0.5, 2)).at(silence - 17, ENTITY_BREEZE_INHALE, 0.8, 1);
        double[] drums = {0, 0.25, 0.45, 0.6, 0.73, 0.82, 0.89, 0.95};
        for (int i = 0; i < drums.length; i++) {
            score.at((int) (drums[i] * silence), BLOCK_NOTE_BLOCK_BASEDRUM, 0.12 + 0.03 * i, 0.6 + 0.1 * i);
        }
        score.at(hit, ITEM_MACE_SMASH_GROUND_HEAVY, 0.8, 0.7).at(hit, ENTITY_WITHER_BREAK_BLOCK, 0.22, 0.5)
                .at(hit, BLOCK_NOTE_BLOCK_BASEDRUM, 0.6, 0.5).at(hit, BLOCK_ANVIL_LAND, 0.25, 0.5)
                .at(hit, ENTITY_WARDEN_ATTACK_IMPACT, 0.8, 0.8).at(hit + 2, ENTITY_LIGHTNING_BOLT_THUNDER, 0.2, 1.3);
        // Low and without a tone, so that they fit below any song
        return score.at(RevealEffects.MACE_AFTERSHOCK_1, ITEM_MACE_SMASH_GROUND, 0.35, 0.6)
                .at(RevealEffects.MACE_AFTERSHOCK_1, BLOCK_NOTE_BLOCK_BASEDRUM, 0.4, 0.5)
                .at(RevealEffects.MACE_AFTERSHOCK_2, ITEM_MACE_SMASH_GROUND, 0.25, 0.6)
                .at(RevealEffects.MACE_AFTERSHOCK_2, BLOCK_NOTE_BLOCK_BASEDRUM, 0.3, 0.5);
    }

    static Score elytraScore() {
        int open = RevealEffects.WINGS_OPEN, launch = RevealEffects.WINGS_LAUNCH, burst = RevealEffects.SKY_BURST;
        Score score = new Score()
                // Wind that swells up until the wings open
                .at(0, ITEM_TRIDENT_RIPTIDE_1, 0.2, 0.6).at(open - 28, ENTITY_BREEZE_IDLE_GROUND, 0.6, 0.9)
                .at(open - 14, ITEM_TRIDENT_RIPTIDE_2, 0.4, 0.7)
                .chord(open, BLOCK_NOTE_BLOCK_BELL, 0.5, -5, 0).chord(open, BLOCK_NOTE_BLOCK_HARP, 0.5, -12, -5);
        // The gust of a beat comes 4 ticks after the wings start to move, the flap is loudest 3 ticks after it starts
        for (int beat : new int[]{open, RevealEffects.WINGS_BEAT_1 + 1, RevealEffects.WINGS_BEAT_2 + 1}) {
            score.at(beat, ENTITY_ENDER_DRAGON_FLAP, 1, 0.8).at(beat, ENTITY_BAT_TAKEOFF, 0.25, 0.5)
                    .at(beat, ITEM_ARMOR_EQUIP_ELYTRA, 1, 0.7);
        }
        return score.run(burst - 36, 4, BLOCK_NOTE_BLOCK_HARP, 0.6, -12, -8, -5, -3, 0, 4, 7, 9, 12)
                .run(burst - 36, 4, BLOCK_NOTE_BLOCK_BELL, 0.5, -12, -8, -5, -3, 0, 4, 7, 9, 12)
                .at(launch, ENTITY_FIREWORK_ROCKET_LAUNCH, 0.5, 1.4).at(launch, ENTITY_BAT_TAKEOFF, 0.25, 0.6)
                .at(burst, ENTITY_FIREWORK_ROCKET_LARGE_BLAST_FAR, 0.9, 1.3).at(burst, ENTITY_FIREWORK_ROCKET_TWINKLE, 0.35, 1.3)
                .at(burst, BLOCK_AMETHYST_CLUSTER_BREAK, 1, 1.2)
                .chord(burst, BLOCK_NOTE_BLOCK_HARP, 0.5, 0, 4, 7).chord(burst, BLOCK_NOTE_BLOCK_BELL, 0.7, 7, 12)
                .chord(burst, BLOCK_NOTE_BLOCK_BASS, 0.6, 0)
                .run(burst, 4, BLOCK_NOTE_BLOCK_CHIME, 0.7, -5, 4, 7).run(burst + 12, 5, BLOCK_NOTE_BLOCK_CHIME, 0.35, 7, 4, -5)
                .at(burst + 6, ENTITY_BREEZE_IDLE_AIR, 0.5, 0.8);
    }

    // ---- helpers ----

    /** To the player, and if it is legendary also quietly to whoever is near. */
    private static void hear(Player player, Rarity rarity, Note note) {
        send(player, note, 1);
        if (rarity != Rarity.LEGENDARY || CombatTracker.isHiding(player)) return;
        for (Player other : player.getWorld().getPlayers()) {
            double distance = other.getLocation().distance(player.getLocation());
            if (other != player && distance < NEARBY) send(other, note, NEARBY_VOLUME * (1 - distance / NEARBY));
        }
    }

    /** To the whole server: full volume next to the player, half of it from 32 blocks on. */
    private static void everyone(Player player, Note note) {
        Location at = player.getLocation();
        for (Player other : Bukkit.getOnlinePlayers()) {
            double distance = other.getWorld().equals(at.getWorld()) ? other.getLocation().distance(at) : Double.MAX_VALUE;
            send(other, note, Math.max(0.5, 1 - distance / 64));
        }
    }

    // Everyone hears it from themselves: stereo sounds don't get quieter with distance, so the distance is in the volume
    private static void send(Player listener, Note note, double volume) {
        // With a seed of our own, because the player's random generator may only be used by the main thread
        listener.playSound(listener, note.sound(), CATEGORY, (float) (note.volume() * volume), (float) note.pitch(),
                ThreadLocalRandom.current().nextLong());
    }

    /** Plays a score. Stops early when the player leaves, dies, changes world or gets into a fight, or when the round ends (like RevealEffects). */
    private static void play(McManhunt plugin, Player player, Score score, Consumer<Note> listener) {
        World world = player.getWorld();
        boolean inRound = plugin.getLobbyManager().isGameRunning();
        int last = score.stream().mapToInt(Note::tick).max().orElse(-1);
        new BukkitRunnable() {
            private int t = 0;

            @Override
            public void run() {
                boolean stopped = !player.isOnline() || player.isDead() || !player.getWorld().equals(world)
                        || inRound && (!plugin.getLobbyManager().isGameRunning() || plugin.getLobbyManager().isDecided() || plugin.getCombatTracker().isBusy(player));
                if (stopped) player.stopSound(CATEGORY);
                if (stopped || t > last) {
                    cancel();
                    return;
                }
                for (Note note : score) {
                    if (note.tick() == t) listener.accept(note);
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }
}
