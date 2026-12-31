package me.shamgar;

import com.destroystokyo.paper.ClientOption;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.DoubleConsumer;
import java.util.function.ObjIntConsumer;

/**
 * What you see when a rolled item arrives: the rarer, the bigger. Every show builds up in layers, ends in one clear hit
 * and is over soon after it. Particles, item displays and harmless lightning only; the sounds are in ItemSounds.
 * Up to EPIC only the player notices, so that an ordinary roll doesn't give away where someone hides.
 */
public final class RevealEffects {

    /** Ticks after the start of the show, for sounds that have to fit. */
    public static final int MACE_SLAM = 42, MACE_HIT = 46, MACE_AFTERSHOCK_1 = 68, MACE_AFTERSHOCK_2 = 86;
    public static final int WINGS_OPEN = 36, WINGS_BEAT_1 = 52, WINGS_BEAT_2 = 68, WINGS_LAUNCH = 86, SKY_BURST = 96;
    private static final int JACKPOT_TICKS = 120;

    // By rarity: when the hit comes and when the show is over
    private static final int[] HIT = {3, 6, 12, 20, 36}, END = {6, 10, 18, 30, 50};

    private static final String TAG = "mh_effect";
    private static final Color GOLD = Color.fromRGB(0xFFC23D), EMBER = Color.fromRGB(0xFF6A1A), LIGHT = Color.fromRGB(0xFFF6D8);
    private static final Color VIOLET = Color.fromRGB(0xB45CFF), PALE = Color.fromRGB(0xF3E8FF), PINK = Color.fromRGB(0xFF8CF0);

    // The client shows items in displays from the back, this turns them around again
    private static final Quaternionf TURNED = new Quaternionf().rotateY((float) Math.PI);

    private static final List<Show> SHOWS = new ArrayList<>();
    private static final Random RANDOM = new Random();

    private RevealEffects() {}

    public static void play(McManhunt plugin, Player player, Material mat) {
        boolean jackpot = mat == Material.MACE || mat == Material.ELYTRA;
        if (mat == Material.NETHERITE_SWORD) plugin.getBattleMusic().got(BattleMusic.Theme.SWORD);
        if (plugin.getCombatTracker().isBusy(player) || jackpot && CombatTracker.isHiding(player)) {
            // Nothing that distracts from a fight or shows everyone where someone hides
            player.playSound(player, Sound.ENTITY_ITEM_PICKUP, SoundCategory.UI, 0.6f, 1f);
            if (jackpot) {
                String item = mat == Material.MACE ? "MACE!" : "ELYTRA!";
                tell(player, mat, item);
                announce(plugin, player, mat, item);
                if (mat == Material.MACE) plugin.getBattleMusic().got(BattleMusic.Theme.MACE);
            }
            return;
        }
        switch (mat) {
            case MACE -> mace(plugin, player);
            case ELYTRA -> elytra(plugin, player);
            default -> {
                ItemSounds.reveal(plugin, player, mat);
                Rarity rarity = Rarity.of(mat);
                Gear gear = Gear.of(mat);
                // An ordinary common item only gets the hit
                int hit = gear == null && rarity == Rarity.COMMON ? 0 : HIT[rarity.ordinal()];
                new Show(plugin, player, rarity == Rarity.LEGENDARY && !CombatTracker.isHiding(player), END[rarity.ordinal()]).start((show, t) -> {
                    if (t >= hit) hit(show, t - hit, rarity);
                    else if (gear != null) gear.motif.draw(show, t, hit, rarity.ordinal() + 1, gear);
                    else buildUp(show, t, rarity);
                });
            }
        }
    }

    /** Ends all shows and removes their displays. For the end of a round and when the plugin stops. */
    public static void cleanup() {
        for (Show show : List.copyOf(SHOWS)) show.stop();
    }

    // ---- by rarity ----

    private static void buildUp(Show show, int t, Rarity rarity) {
        Color color = color(rarity), light = mix(color, Color.WHITE, 0.6);
        switch (rarity) {
            case COMMON -> {}
            case UNCOMMON -> show.helix(t, 6, 2, 1, 0.8, 0.8, 0.8, color, light);
            case RARE -> show.helix(t, 11, 2, 2, 1.5, 1, 0.9, color, light);
            case EPIC -> {
                // Drawn in from all sides, then a short silence
                if (t < 12) show.drawIn(2 + t / 4, 3.2, 1, 6, t % 2 == 0 ? color : light);
                show.helix(t, 15, 3, 2, 1.8, 0.9, 1.2, color, light);
            }
            case LEGENDARY -> {
                if (t < 24) show.drawIn(2 + t / 6, 5.5, 1, 9, t % 2 == 0 ? color : LIGHT);
                // Beams of light shoot up around the player, one after the other, never next to each other or straight ahead
                if (t % 4 == 1 && t / 4 < 5) {
                    double angle = (t / 4 * 2 + 0.5) * 2 * Math.PI / 5;
                    show.beam(Math.sin(angle) * 2.3, Math.cos(angle) * 2.3, 6, 0.1, HIT[4] - t, true);
                }
            }
        }
    }

    private static Color color(Rarity rarity) {
        return mix(rarity.particleColor(), Color.WHITE, 0.15);
    }

    private static void hit(Show show, int t, Rarity rarity) {
        Color color = color(rarity), light = mix(color, Color.WHITE, 0.6);
        switch (rarity) {
            case COMMON -> show.pulse(t, 6, 0.4, 1.4, 0.1, 30, color);
            case UNCOMMON -> {
                show.pulse(t, 7, 0.5, 2.7, 0.2, 48, color);
                if (t == 0) show.burst(8, 0.9, 1.3, 0.6, 7, light);
            }
            case RARE -> {
                show.pulse(t, 8, 0.5, 2.4, 0.1, 56, color);
                show.pulse(t - 2, 6, 0.5, 1.7, 0.1, 36, light);
                if (t == 0) show.burst(16, 1, 2, 0.8, 7, light);
                if (t == 0) show.ring(1, 0.9, 8, 0, show.of(Particle.ELECTRIC_SPARK));
            }
            case EPIC -> {
                show.pulse(t, 9, 0.5, 3.6, 0.15, 80, color);
                show.pulse(t - 2, 8, 0.5, 2.8, 0.15, 56, light);
                if (t == 1) show.burst(30, 1, 3.2, 0.8, 9, light);
                if (t == 0) show.ring(1.1, 1, 10, 0, show.of(Particle.ELECTRIC_SPARK));
            }
            case LEGENDARY -> {
                show.pulse(t, 11, 0.5, 6, 0.15, 90, color);
                show.pulse(t - 2, 10, 0.5, 5, 0.15, 70, LIGHT);
                show.pulse(t - 5, 8, 0.5, 3, 0.15, 48, color);
                if (t == 0) {
                    show.others(Particle.FLASH, 0, 1.2, 0, LIGHT);
                    show.star(5, 5, 0.4, 0.3, Particle.FIREWORK);
                }
                if (t == 1) show.burst(36, 1, 4.5, 0.8, 11, LIGHT);
                // Golden glitter hangs in the air for a moment
                if (t > 2 && t < 10) for (int i = 0; i < 4; i++) show.scatter(2.6, 0.3 + RANDOM.nextDouble() * 2.6, show.of(Particle.WAX_ON));
            }
        }
    }

    // ---- tools, weapons and armor ----

    @FunctionalInterface
    private interface Motif {
        /** One tick of the build-up that ends in the hit. Power is 1 for common items and 5 for legendary ones. */
        void draw(Show show, int t, int hit, int power, Gear gear);
    }

    /** What the build-up of a tool, weapon or piece of armor looks like, in the colours of what it is made of. */
    private record Gear(Motif motif, Color light, Color dark, Material block) {

        static Gear of(Material mat) {
            String name = mat.name(), tier = Rarity.gearTier(mat);
            Motif motif = RevealEffects::sparks;
            if (tier == null) {
                switch (mat) {
                    case BOW, CROSSBOW -> { tier = "WOODEN"; motif = RevealEffects::streaks; }
                    case TRIDENT -> { tier = "TURTLE"; motif = RevealEffects::streaks; }
                    case SHIELD -> { tier = "IRON"; motif = RevealEffects::plates; }
                    case FISHING_ROD -> tier = "WOODEN";
                    case BRUSH, SPYGLASS -> tier = "COPPER";
                    case SHEARS, FLINT_AND_STEEL -> tier = "IRON";
                    default -> { return null; }
                }
            } else if (name.endsWith("_SWORD") || name.endsWith("_SPEAR") || name.endsWith("_AXE")) {
                motif = RevealEffects::slashes;
            } else if (!name.endsWith("_PICKAXE") && !name.endsWith("_SHOVEL") && !name.endsWith("_HOE")) {
                motif = RevealEffects::plates;
            }
            return switch (tier) {
                case "WOODEN" -> new Gear(motif, Color.fromRGB(0xE0B878), Color.fromRGB(0x8A6236), Material.OAK_PLANKS);
                case "LEATHER" -> new Gear(motif, Color.fromRGB(0xE08A55), Color.fromRGB(0x8A4526), Material.BROWN_WOOL);
                case "STONE" -> new Gear(motif, Color.fromRGB(0xD0D0D0), Color.fromRGB(0x707070), Material.COBBLESTONE);
                case "COPPER" -> new Gear(motif, Color.fromRGB(0xFFA27A), Color.fromRGB(0xB8532F), Material.COPPER_BLOCK);
                case "CHAINMAIL" -> new Gear(motif, Color.fromRGB(0xD5DAE6), Color.fromRGB(0x7C8290), Material.IRON_BLOCK);
                case "IRON" -> new Gear(motif, Color.WHITE, Color.fromRGB(0xB4B8C4), Material.IRON_BLOCK);
                case "TURTLE" -> new Gear(motif, Color.fromRGB(0x9FF5DC), Color.fromRGB(0x2E9E86), Material.PRISMARINE);
                case "GOLDEN" -> new Gear(motif, Color.fromRGB(0xFFF59A), Color.fromRGB(0xF2B01E), Material.GOLD_BLOCK);
                case "DIAMOND" -> new Gear(motif, Color.fromRGB(0xD5FFF6), Color.fromRGB(0x35D6BC), Material.DIAMOND_BLOCK);
                case "NETHERITE" -> new Gear(motif, Color.fromRGB(0xD9B8CE), Color.fromRGB(0x7D5D74), Material.NETHERITE_BLOCK);
                default -> null;
            };
        }
    }

    /** Armor: rings of plates fly up from the ground and close around the body, from the feet to the head, and stay until the hit. */
    private static void plates(Show show, int t, int hit, int power, Gear gear) {
        int rings = Math.min(4, 1 + power), length = Math.max(2, hit / 4);
        for (int i = 0; i < rings; i++) {
            int start = i * (hit - length - 1) / (rings - 1);
            double height = 0.15 + 1.6 * i / (rings - 1), from = 3, to = 0.65;
            if (t != start && t != start + length) continue;
            // Six plates with gaps between them
            for (int dot = 0; dot < 48; dot++) {
                double angle = (dot / 8 + dot % 4 * 0.24) * Math.PI / 3 + i * 0.5, x = Math.sin(angle), z = Math.cos(angle);
                double y = height + (dot % 8 < 4 ? 0 : 0.12);
                Color color = dot % 8 < 4 ? gear.dark : gear.light;
                if (t == start) show.trail(x * from, y - height + 0.1, z * from, x * to, y, z * to, color, length);
                else show.trail(x * to, y, z * to, x * to, y, z * to, color, hit - t);
            }
            if (t == start + length) show.ring(0.75, height, 6, i, show.of(Particle.ELECTRIC_SPARK));
        }
    }

    /** Swords, axes and spears: slashes cross around the player. */
    private static void slashes(Show show, int t, int hit, int power, Gear gear) {
        int slashes = power == 1 ? 1 : power < 4 ? 2 : power == 4 ? 3 : 7, length = Math.clamp(hit / slashes, 3, 4);
        for (int i = 0; i < slashes; i++) {
            int start = slashes == 1 ? 0 : i * (hit - length) / (slashes - 1), side = i % 2 == 0 ? 1 : -1;
            if (t < start || t >= start + length) continue;
            double tilt = side * (0.4 + 0.15 * (i / 2 % 2));
            // A crescent: thin at both ends, light at the edge
            stroke(easeInOut((t - start) / (double) length), easeInOut((t - start + 1) / (double) length), 0.014, f -> {
                double angle = side * (f * 4 - 2), layers = 1 + 4.4 * Math.sin(Math.PI * f);
                for (int layer = 0; layer < (int) layers; layer++) {
                    double r = 1.9 - 0.08 * layer, out = Math.sin(angle) * r, x = out * Math.cos(tilt), y = 0.75 + out * Math.sin(tilt), z = Math.cos(angle) * r;
                    show.trail(x, y, z, x * 1.08, y, z * 1.08, layer == 0 ? Color.WHITE : layer < 3 ? gear.light : gear.dark, 6 - layer);
                }
            });
        }
    }

    /** Tools: they are hammered into shape in front of the player's feet, the sparks fly further with every strike. */
    private static void sparks(Show show, int t, int hit, int power, Gear gear) {
        int strikes = Math.min(4, power), pause = Math.max(3, hit / strikes);
        if (t % pause != 0 || t / pause >= strikes) return;
        double x = -0.4, y = 0.2, z = 1.3, reach = 0.8 + 0.25 * (t / pause);
        for (int i = 0; i < 10 + 4 * (t / pause); i++) {
            double angle = i * 2.4, r = reach * (0.5 + RANDOM.nextDouble() * 0.5), up = 0.5 + RANDOM.nextDouble() * 0.9;
            int ticks = 5 + RANDOM.nextInt(4);
            Color color = i % 3 == 0 ? EMBER : i % 3 == 1 ? gear.light : gear.dark;
            show.streak(x, y, z, x + Math.sin(angle) * r, y + up, z + Math.cos(angle) * r, color, ticks);
        }
        show.draw(Particle.ELECTRIC_SPARK, x, y, z, 4, 0.1, 0.3, null);
        show.draw(Particle.BLOCK, x, y, z, 5, 0.08, 0, gear.block.createBlockData());
        for (int i = 0; i < 20; i++) {
            double dx = Math.sin(i * Math.PI / 10), dz = Math.cos(i * Math.PI / 10);
            show.trail(x + dx * 0.15, 0.1, z + dz * 0.15, x + dx * reach * 0.7, 0.1, z + dz * reach * 0.7, gear.light, 4);
        }
    }

    /** Bows and tridents: shots streak away to all sides. */
    private static void streaks(Show show, int t, int hit, int power, Gear gear) {
        int volleys = Math.min(4, power), pause = Math.max(2, (hit - 1) / volleys);
        if (t % pause != 0 || t / pause >= volleys) return;
        for (int i = 0; i < 6; i++) {
            double angle = (i + t / pause * 0.5) * Math.PI / 3 + 0.26, x = Math.sin(angle), z = Math.cos(angle);
            for (int dot = 0; dot < 9; dot++) {
                double back = dot * 0.1;
                show.trail(x * (1.4 - back), 0.9, z * (1.4 - back), x * (4.6 - back), 1.2, z * (4.6 - back),
                        dot < 2 ? Color.WHITE : dot < 5 ? gear.light : gear.dark, 6);
            }
        }
    }

    // ---- jackpots, for the whole server ----

    /** Weight and thunder: a giant mace gathers its power above the player, silence, then it slams down into them. */
    private static void mace(McManhunt plugin, Player player) {
        tell(player, Material.MACE, "MACE!");
        ItemSounds.maceShow(plugin, player);
        Show show = new Show(plugin, player, true, JACKPOT_TICKS);
        show.moment(MACE_HIT, () -> {
            announce(plugin, player, Material.MACE, "MACE!");
            plugin.getBattleMusic().got(BattleMusic.Theme.MACE);
        });
        // It is made of what a mace is crafted from: a heavy core on a breeze rod, two crossed ones look round
        List<ItemDisplay> mace = List.of(show.display(Material.HEAVY_CORE), show.display(Material.BREEZE_ROD), show.display(Material.BREEZE_ROD));
        show.start((s, t) -> {
            maceDisplay(s, mace, t);
            int silence = MACE_SLAM - 8;
            if (t < silence - 8) {
                // Light is torn from the ground into the mace, faster and faster
                for (int i = 0; i < 2 + t / 5; i++) {
                    double angle = RANDOM.nextDouble() * 2 * Math.PI, r = 3.5 + RANDOM.nextDouble() * 4, x = Math.sin(angle) * r, z = Math.cos(angle) * r;
                    s.streak(x, s.ground(x, z) + 0.1, z, 0, 4.5 + 0.1 * t, 0, i % 2 == 0 ? GOLD : EMBER, 12);
                }
            }
            if (t < silence - 4) {
                // Three arms tighten around the player
                for (int arm = 0; arm < 3; arm++) {
                    double turn = arm * 2 * Math.PI / 3;
                    stroke(t, t + 1, 0.12, time -> {
                        double f = time / (silence - 4.0), angle = turn + 7 * f * f, r = 8 - 7 * f, x = Math.sin(angle) * r, z = Math.cos(angle) * r, y = s.ground(x, z) + 0.1;
                        for (int layer = 0; layer < 3; layer++) s.glow(x, y + 0.1 * layer, z, layer == 0 ? EMBER : GOLD, 9);
                    });
                }
            }
            if (t == MACE_HIT) {
                s.yaw = Math.toRadians(player.getLocation().getYaw());
                s.others(Particle.FLASH, 0, 1, 0, LIGHT);
                s.star(18, 2, 0.95, 0, Particle.FLAME);
                s.send(s.others, Particle.LAVA, s.feet.getX(), s.feet.getY() + 0.3, s.feet.getZ(), 8, 0.5, 0, 0.5, 0, null);
            }
            if (t == MACE_HIT + 1) s.burst(50, 0.4, 7, 0.75, 13, LIGHT);
            shockwave(s, t - MACE_HIT, 15, 12, 1);
            shockwave(s, t - MACE_AFTERSHOCK_1, 11, 7, 0.6);
            shockwave(s, t - MACE_AFTERSHOCK_2, 9, 5, 0.4);
            // A circle of lightning, two opposite bolts at a time but none straight ahead, and a pillar of light where each one struck
            for (int i = 0; i < 4; i++) {
                double angle = (i + 0.5) * Math.PI / 4, x = Math.sin(angle) * 7, z = Math.cos(angle) * 7;
                for (int side = -1; side <= 1; side += 2) {
                    if (t == MACE_HIT + 3 * i) s.lightning(side * x, side * z);
                    if (t == MACE_HIT + 3 + 3 * i) s.beam(side * x, side * z, 12, 0.22, 34 - 2 * i, false);
                }
            }
            if (t > MACE_HIT + 8 && t < JACKPOT_TICKS - 20) {
                for (int i = 0; i < 5; i++) {
                    s.scatter(7, 3.5 + RANDOM.nextDouble() * 4, (x, y, z) -> s.fling(
                            RANDOM.nextInt(3) == 0 ? Particle.FLAME : Particle.SMALL_FLAME, x, y, z, 0.02, -0.09, 0.02));
                }
            }
        });
    }

    private static void maceDisplay(Show show, List<ItemDisplay> mace, int t) {
        int silence = MACE_SLAM - 8;
        if (t < silence) {
            if (t % 4 == 0) show.placeMace(mace, 4, 3.4 + 3 * easeOut((t + 4.0) / silence), 5.5 * easeOut((t + 4.0) / silence), (t + 4) * (t + 4) * 0.01);
        } else if (t == silence) {
            show.placeMace(mace, 7, 8.2, 6, silence * silence * 0.01 + 1);
        } else if (t == MACE_SLAM) {
            // The player would only see it from the inside
            for (ItemDisplay part : mace) show.player.hideEntity(show.plugin, part);
            show.placeMace(mace, MACE_HIT - MACE_SLAM, 0.8, 4, silence * silence * 0.01 + 1);
        } else if (t == MACE_HIT) {
            mace.forEach(ItemDisplay::remove);
        }
    }

    /** A ring that rolls outwards over the ground and throws up what the ground is made of. */
    private static void shockwave(Show show, int t, int ticks, double reach, double power) {
        if (t < 0 || t >= ticks) return;
        show.pulse(t, ticks, 0.8, reach, 0.15, (int) (7 * reach), GOLD);
        show.pulse(t - 2, ticks - 2, 0.8, reach - 1, 0.15, (int) (5 * reach), EMBER);
        double r = 0.8 + (reach - 0.8) * easeOut(t / (double) ticks);
        show.ring(r, 0, (int) (8 * power), t, (x, y, z) -> show.draw(Particle.ELECTRIC_SPARK, x, show.ground(x, z) + 0.3, z, 1, 0.1, 0, null));
        show.ring(r, 0, (int) ((7 + 1.6 * r) * power), t, (x, y, z) -> {
            BlockData ground = show.groundData(x, z);
            if (ground == null) return;
            double wx = show.worldX(x, z), wy = show.feet.getY() + show.ground(x, z) + 0.1, wz = show.worldZ(x, z);
            // They fly up to the height of the eyes
            List<Player> to = r < 3.5 ? show.others : show.viewers(wx, wy, wz, 0, 1.6, 0);
            show.send(to, Particle.DUST_PILLAR, wx, wy, wz, 3, 0.15, 0.15, 0.15, 0, ground);
        });
    }

    /** Flight and light: feathers swirl up and become wings, which beat twice and shoot a star into the sky. */
    private static void elytra(McManhunt plugin, Player player) {
        tell(player, Material.ELYTRA, "ELYTRA!");
        ItemSounds.elytraShow(plugin, player);
        Show show = new Show(plugin, player, true, JACKPOT_TICKS);
        show.moment(WINGS_OPEN, () -> announce(plugin, player, Material.ELYTRA, "ELYTRA!"));
        List<ItemDisplay> feathers = new ArrayList<>();
        for (int i = 0; i < 2 * WING.length; i++) {
            ItemDisplay feather = show.display(Material.FEATHER);
            // Shaded, so that the feathers stand out against each other
            feather.setBrightness(new Display.Brightness(i / 2 < 9 ? 15 - i / 2 % 2 * 3 : 9, 0));
            // The player would have them in front of the eyes until they are on the back
            player.hideEntity(plugin, feather);
            feathers.add(feather);
        }
        show.start((s, t) -> {
            s.yaw = Math.toRadians(player.getBodyYaw());
            if (t % 2 == 0 && t <= SKY_BURST + 4) {
                for (int i = 0; i < feathers.size(); i++) feather(s, feathers.get(i), i, t);
            }
            if (t == SKY_BURST + 7) feathers.forEach(ItemDisplay::remove);

            s.helix(t, WINGS_OPEN - 8, 3, 3, 2.8, 1.2, 0.9, VIOLET, PALE);
            if (t == WINGS_OPEN - 4) for (ItemDisplay feather : feathers) player.showEntity(plugin, feather);
            if (t == WINGS_OPEN) {
                s.others(Particle.FLASH, 0, 1.6, -0.6, PALE);
            }
            for (int beat : new int[]{WINGS_OPEN, WINGS_BEAT_1 + 4, WINGS_BEAT_2 + 4, WINGS_LAUNCH + 2}) wind(s, t - beat);
            if (t >= WINGS_OPEN + 4 && t < WINGS_LAUNCH) {
                ribbons(s, t - WINGS_OPEN - 4, WINGS_LAUNCH - WINGS_OPEN - 4);
                s.scatter(5, 1 + RANDOM.nextDouble() * 4.5, s.of(Particle.END_ROD));
            }
            if (t == WINGS_LAUNCH) s.others(Particle.FLASH, 0, 2.5, 0, PALE);
            if (t >= WINGS_LAUNCH && t < SKY_BURST) {
                double from = 14 * easeIn((t - WINGS_LAUNCH) / 10.0), to = 14 * easeIn((t - WINGS_LAUNCH + 1) / 10.0);
                stroke(from, to, 0.1, y -> s.glow(0, 2.2 + y, 0, Color.WHITE, 9));
                for (int i = 0; i < 3; i++) {
                    double turn = i * 2 * Math.PI / 3;
                    stroke(from, to, 0.12, y -> s.glow(Math.sin(y * 1.2 + turn) * 0.5, 2.2 + y, Math.cos(y * 1.2 + turn) * 0.5, turn == 0 ? PINK : VIOLET, 9));
                }
            }
            if (t == SKY_BURST) {
                s.others(Particle.FLASH, 0, 16.2, 0, PALE);
                s.sphere(80, 16.2, 1, Particle.FIREWORK);
                s.sphere(40, 16.2, 0.55, Particle.END_ROD);
            }
            if (t == SKY_BURST + 3) {
                for (int i = 0; i < 36; i++) {
                    double up = 1 - 2 * (i + 0.5) / 36, r = Math.sqrt(1 - up * up) * 11, angle = i * 2.4;
                    s.streak(0, 16.2, 0, Math.sin(angle) * r, 16.2 + up * 11, Math.cos(angle) * r, i % 2 == 0 ? VIOLET : PINK, 12);
                }
            }
            // Clouds of colour, one after the other
            if (t == SKY_BURST + 2 || t == SKY_BURST + 5) {
                Color color = t == SKY_BURST + 2 ? VIOLET : PINK;
                double size = t - SKY_BURST;
                s.others(Particle.FLASH, 0, 16.2, 0, color);
                for (int i = 0; i < 40; i++) {
                    double up = 1 - 2 * (i + 0.5) / 40, r = Math.sqrt(1 - up * up) * size, angle = i * 2.4;
                    s.cloud(Math.sin(angle) * r, 16.2 + up * size, Math.cos(angle) * r, color, PALE, 3);
                }
            }
            if (t > SKY_BURST + 4) {
                for (int i = 0; i < 4; i++) s.scatter(5, 6 + RANDOM.nextDouble() * 6, (x, y, z) -> s.fling(Particle.END_ROD, x, y, z, 0, -0.2, 0));
            }
        });
    }

    /** A gust that runs away over the ground when the wings beat down. */
    private static void wind(Show show, int t) {
        show.pulse(t, 9, 0.8, 5, 0.15, 60, Color.WHITE);
        show.pulse(t - 2, 8, 0.8, 4, 0.15, 44, PALE);
    }

    /** Two ribbons of light in wide arcs around the player, crossing in front and behind. */
    private static void ribbons(Show show, int t, int ticks) {
        for (int side = -1; side <= 1; side += 2) {
            double turn = side * Math.PI / 2;
            Color color = side > 0 ? VIOLET : PINK;
            stroke(t, t + 1, 0.12, time -> {
                double angle = turn * time * 0.13 + turn, r = 1.2 + 3 * easeOut(time / 12), width = 1 + 3.9 * Math.sin(Math.PI * Math.min(1, time / 12) / 2);
                for (int layer = 0; layer < (int) width; layer++) {
                    double y = 1.9 + 1.4 * Math.sin(angle * 1.5 + turn) * easeOut(time / 12) + 1.4 * time / ticks + 0.11 * layer;
                    show.glow(Math.sin(angle) * r, y, Math.cos(angle) * r, layer == 0 || layer == 4 ? PALE : color, 13);
                }
            });
        }
    }

    // Feathers of one wing: where on the arm (0 shoulder, 1 elbow, 2 hand), the direction in degrees when open, the size.
    // The last ones are the short ones that cover the arm.
    private static final double[][] WING = {
            {2, 52, 1.7}, {1.9, 31, 2.1}, {1.75, 11, 2.35}, {1.6, -8, 2.35}, {1.4, -26, 2.2}, {1.2, -43, 2}, {0.95, -59, 1.75}, {0.6, -72, 1.5}, {0.25, -85, 1.2},
            {1.85, 33, 1}, {1.5, 0, 1.15}, {1.15, -25, 1.15}, {0.75, -48, 1}, {0.35, -66, 0.85},
    };

    private static void feather(Show show, ItemDisplay display, int index, int t) {
        int side = index % 2, i = index / 2;
        double[] feather = WING[i];
        double open = easeOutBack((t + 2 - WINGS_OPEN) / 10.0), beat = beat(t + 2);

        // The arm in the plane of the wing, x points outwards
        double arm = Math.toRadians(-70 + 132 * open), hand = Math.toRadians(-85 + 115 * open);
        double upper = Math.min(1, feather[0]) * 0.75, lower = Math.max(0, feather[0] - 1) * 0.95;
        double x = Math.cos(arm) * upper + Math.cos(hand) * lower, y = Math.sin(arm) * upper + Math.sin(hand) * lower;
        double angle = Math.toRadians(-92 + (feather[1] + 92) * open), size = feather[2] * (0.75 + 0.25 * open);
        Vector3f at = new Vector3f((float) (x + Math.cos(angle) * size * 0.5), (float) (y + Math.sin(angle) * size * 0.5), (float) (i < 9 ? -0.02 * i : 0.06 + 0.02 * i));
        // The picture points up to the right. The other wing is the same turned around, seen from its back.
        Quaternionf turn = new Quaternionf().rotateY(side == 0 ? 0 : (float) Math.PI)
                .rotateY((float) ((side == 0 ? 1 : -1) * (0.25 + 0.5 * (1 - open)))).rotateZ((float) (beat * (0.7 + 0.15 * feather[0])));
        turn.transform(at).add((side == 0 ? 1 : -1) * 0.15f, 1.3f, -0.35f);
        turn.rotateZ((float) (angle - Math.toRadians(50)));

        double gather = easeInOut((t + 2 - 20 - index * 0.25) / 9.0);
        if (gather < 1) {
            // Before that it swirls around the player's legs
            double rise = Math.clamp((t + 2) / 26.0, 0, 1), swirl = index * 2.4 + (t + 2) * 0.2, r = 2.1 - 0.5 * rise;
            Vector3f loose = new Vector3f((float) (Math.sin(swirl) * r), (float) (0.15 + (0.2 + index % 5 * 0.18) * rise), (float) (Math.cos(swirl) * r));
            at = loose.lerp(at, (float) gather);
            turn = new Quaternionf().rotateY((float) swirl).rotateZ((float) (t * 0.15 + index)).slerp(turn, (float) gather);
            size = (0.7 * easeOut((t + 2) / 8.0)) * (1 - gather) + size * gather;
        }
        // At the launch they fly off after the star
        double gone = easeIn((t + 2 - WINGS_LAUNCH - 3) / 12.0);
        if (gone > 0) {
            at.mul((float) (1 + gone)).add(0, (float) (4 * gone), 0);
            size *= 1 - gone;
        }
        show.place(display, 2, at, turn, new Vector3f((float) size));
    }

    /** How far the wings are raised: up slowly, down fast. */
    private static double beat(int t) {
        double raised = 0.1;
        for (int start : new int[]{WINGS_BEAT_1, WINGS_BEAT_2, WINGS_LAUNCH - 4}) {
            int age = t - start;
            if (age < -6 || age > 12) continue;
            raised += age < 0 ? 0.5 * easeInOut((age + 6) / 6.0) : 0.5 - 1.15 * easeOut(age / 5.0) + (age < 5 ? 0 : 0.65 * easeInOut((age - 5) / 7.0));
        }
        return raised;
    }

    /** The chat line for the whole server, right at the start: the show may end early, when the player dies. */
    private static void tell(Player player, Material mat, String item) {
        Component picture = ItemSprites.of(mat);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(Component.text().append(picture, Component.text(" §6§l" + player.getName() + " GOT THE " + item + " "), picture));
        }
    }

    /** The title for the whole server, except for those who are busy fighting: they have the chat line. */
    private static void announce(McManhunt plugin, Player player, Material mat, String item) {
        // The name goes into the smaller line, a long one wouldn't fit on the screen in the big one
        Component picture = ItemSprites.of(mat);
        Component big = Component.text().append(picture, Component.text(" §6§l" + item + " "), picture).build();
        Title title = Title.title(big, Component.text("§6§l" + player.getName() + " GOT THE " + item),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(2500), Duration.ofSeconds(1)));
        if (plugin.getLobbyManager().isDecided()) return; // the winner's title comes first
        for (Player p : Bukkit.getOnlinePlayers()) if (!plugin.getCombatTracker().isBusy(p)) p.showTitle(title);
    }

    // ---- curves ----

    private static double easeOut(double f) {
        return 1 - Math.pow(1 - Math.clamp(f, 0, 1), 3);
    }

    private static double easeIn(double f) {
        return Math.pow(Math.clamp(f, 0, 1), 2);
    }

    private static double easeInOut(double f) {
        double x = Math.clamp(f, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Overshoots a little and comes back. */
    private static double easeOutBack(double f) {
        double x = Math.clamp(f, 0, 1) - 1;
        return 1 + 2.7 * x * x * x + 1.7 * x * x;
    }

    private static Color mix(Color a, Color b, double f) {
        return Color.fromRGB((int) (a.getRed() + (b.getRed() - a.getRed()) * f), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * f),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * f));
    }

    /** Calls the dot for every step between two values, so that fast lines have no gaps. */
    private static void stroke(double from, double to, double step, DoubleConsumer dot) {
        int dots = Math.max(1, (int) Math.ceil((to - from) / step));
        for (int i = 0; i < dots; i++) dot.accept(from + (to - from) * i / dots);
    }

    // ---- drawing ----

    /** Draws one dot. Places are relative to the player's feet: x is left, y is up, z is ahead. */
    @FunctionalInterface
    private interface Brush {
        void at(double x, double y, double z);
    }

    /** A running animation. Ends early when the player leaves, dies or changes world, or when the round ends. */
    private static final class Show extends BukkitRunnable {

        private final McManhunt plugin;
        private final Player player;
        private final World world;
        private final boolean everyone, inRound;
        private final int ticks;
        private final List<Display> displays = new ArrayList<>(), following = new ArrayList<>();
        private final Map<Integer, List<Runnable>> later = new HashMap<>();
        private ObjIntConsumer<Show> frame;
        private int t = 0;
        private int momentTick = -1;
        private int sent = 0; // particles, to leave some out
        private Runnable moment;
        private double yaw;
        // Of the current tick
        private Location feet;
        private Vector eyes, look;
        private List<Player> viewers, others;

        Show(McManhunt plugin, Player player, boolean everyone, int ticks) {
            this.plugin = plugin;
            this.player = player;
            this.world = player.getWorld();
            this.everyone = everyone;
            this.inRound = plugin.getLobbyManager().isGameRunning();
            this.ticks = ticks;
            this.yaw = Math.toRadians(player.getLocation().getYaw());
        }

        void start(ObjIntConsumer<Show> frame) {
            this.frame = frame;
            SHOWS.add(this);
            runTaskTimer(plugin, 1L, 1L);
            run();
        }

        @Override
        public void run() {
            if (t >= ticks || !player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR || !player.getWorld().equals(world)
                    || inRound && !plugin.getLobbyManager().isGameRunning()) {
                stop();
                return;
            }
            if (inRound && plugin.getCombatTracker().isBusy(player)) {
                // A fight began: no more show, but the server still gets to know
                if (t <= momentTick) moment.run();
                stop();
                return;
            }
            if (t == momentTick) moment.run();
            feet = player.getLocation();
            Location eye = player.getEyeLocation();
            eyes = eye.toVector();
            look = eye.getDirection();
            others = new ArrayList<>();
            if (everyone) for (Player p : world.getPlayers()) if (p != player && p.getLocation().distanceSquared(feet) < 96 * 96) others.add(p);
            viewers = new ArrayList<>(others);
            viewers.add(player);
            Location base = new Location(world, feet.getX(), feet.getY(), feet.getZ(), (float) Math.toDegrees(yaw), 0);
            for (Display display : following) if (display.isValid()) display.teleport(base);
            for (Runnable task : later.getOrDefault(t, List.of())) task.run();
            frame.accept(this, t++);
        }

        /** Something that also happens, just earlier, when a fight ends the show before this tick. */
        void moment(int tick, Runnable moment) {
            momentTick = tick;
            this.moment = moment;
        }

        /** Runs something in a later tick of this show, if it lasts that long. */
        void later(int ticks, Runnable task) {
            // The frame that calls this has already counted up
            later.computeIfAbsent(t - 1 + ticks, k -> new ArrayList<>()).add(task);
        }

        void stop() {
            cancel();
            SHOWS.remove(this);
            displays.forEach(Display::remove);
        }

        // Everything that is drawn goes through here. What everyone may see is also visible from far away.
        private void send(List<Player> to, Particle type, double x, double y, double z, int count, double dx, double dy, double dz, double speed, Object data) {
            // For slow computers: the particle setting of each player counts, and what they won't see isn't even sent
            boolean third = sent++ % 3 == 0;
            to = to.stream().filter(p -> switch (p.getClientOption(ClientOption.PARTICLE_VISIBILITY)) {
                case ALL -> true;
                case DECREASED -> third;
                case MINIMAL -> false;
            }).toList();
            if (!to.isEmpty()) world.spawnParticle(type, to, null, x, y, z, count, dx, dy, dz, speed, data, everyone);
        }

        /** Everyone who may see something at this place. The player's own view stays clear: nothing close to or right in front of their eyes. */
        private List<Player> viewers(double x, double y, double z) {
            Vector way = new Vector(x, y, z).subtract(eyes);
            double distance = way.length();
            double clear = Math.toRadians(distance < 0.9 ? 55 : Math.clamp(28 - 4.5 * (distance - 2.5), 10, 28));
            return way.dot(look) > distance * Math.cos(clear) ? others : viewers;
        }

        /** The same for something that flies that far. */
        private List<Player> viewers(double x, double y, double z, double dx, double dy, double dz) {
            for (int i = 0; i <= 4; i++) {
                if (viewers(x + dx * i / 4, y + dy * i / 4, z + dz * i / 4) == others) return others;
            }
            return viewers;
        }

        private double worldX(double x, double z) {
            return feet.getX() + x * Math.cos(yaw) - z * Math.sin(yaw);
        }

        private double worldZ(double x, double z) {
            return feet.getZ() + x * Math.sin(yaw) + z * Math.cos(yaw);
        }

        void draw(Particle type, double x, double y, double z, int count, double spread, double speed, Object data) {
            double wx = worldX(x, z), wy = feet.getY() + y, wz = worldZ(x, z);
            send(viewers(wx, wy, wz), type, wx, wy, wz, count, spread, spread, spread, speed, data);
        }

        /** For things that would blind the player. */
        void others(Particle type, double x, double y, double z, Object data) {
            send(others, type, worldX(x, z), feet.getY() + y, worldZ(x, z), 1, 0, 0, 0, 0, data);
        }

        /** One particle that flies off, in blocks per tick. */
        void fling(Particle type, double x, double y, double z, double vx, double vy, double vz) {
            double wx = worldX(x, z), wy = feet.getY() + y, wz = worldZ(x, z), dx = vx * Math.cos(yaw) - vz * Math.sin(yaw), dz = vx * Math.sin(yaw) + vz * Math.cos(yaw);
            // The air stops them after about 10 ticks
            send(viewers(wx, wy, wz, 10 * dx, 10 * vy, 10 * dz), type, wx, wy, wz, 0, dx, vy, dz, 1, null);
        }

        /** A dot of light that glides from one place to another. */
        void trail(double x, double y, double z, double tx, double ty, double tz, Color color, int ticks) {
            double wx = worldX(x, z), wy = feet.getY() + y, wz = worldZ(x, z);
            Location target = new Location(world, worldX(tx, tz), feet.getY() + ty, worldZ(tx, tz));
            send(viewers(wx, wy, wz, target.getX() - wx, ty - y, target.getZ() - wz), Particle.TRAIL, wx, wy, wz, 1, 0, 0, 0, 0, new Particle.Trail(target, color, ticks));
        }

        /** A dot of light that stays for exactly this long, rising a little. */
        void glow(double x, double y, double z, Color color, int ticks) {
            trail(x, y, z, x, y + 0.1, z, color, ticks);
        }

        /** Four gliding dots behind each other. */
        void streak(double x, double y, double z, double tx, double ty, double tz, Color color, int ticks) {
            for (double back = 0; back < 0.16; back += 0.04) {
                trail(x + (tx - x) * back, y + (ty - y) * back, z + (tz - z) * back, tx, ty, tz, color, ticks);
            }
        }

        /** A soft cloud that changes its colour and dissolves. */
        void cloud(double x, double y, double z, Color from, Color to, double size) {
            draw(Particle.DUST_COLOR_TRANSITION, x, y, z, 1, 0, 0, new Particle.DustTransition(from, to, (float) size));
        }

        Brush of(Particle type) {
            return (x, y, z) -> draw(type, x, y, z, 1, 0, 0, null);
        }

        // ---- shapes ----

        void ring(double r, double y, int dots, double turn, Brush brush) {
            for (int i = 0; i < dots; i++) {
                double angle = turn + i * 2 * Math.PI / dots;
                brush.at(Math.sin(angle) * r, y, Math.cos(angle) * r);
            }
        }

        /** A ring that runs outwards, fast at first and then slower. A wide one follows the ground up and down the hills. */
        void pulse(int t, int ticks, double from, double to, double above, int dots, Color color) {
            int turn = Math.max(1, ticks * 2 / 5);
            double middle = from + (to - from) * 0.65;
            if (t != 0 && t != turn) return;
            double r1 = t == 0 ? from : middle, r2 = t == 0 ? middle : to;
            for (int i = 0; i < dots; i++) {
                double angle = i * 2 * Math.PI / dots, x = Math.sin(angle), z = Math.cos(angle);
                double y1 = to > 2.5 ? ground(x * r1, z * r1) : 0, y2 = to > 2.5 ? ground(x * r2, z * r2) : 0;
                trail(x * r1, y1 + above, z * r1, x * r2, y2 + above, z * r2, color, t == 0 ? turn : ticks - turn);
            }
        }

        /** Ribbons that wind up around the player, each tick a piece. They follow their head like a tail. */
        void helix(int t, int ticks, int strands, int width, double fromR, double toR, double height, Color color, Color edge) {
            if (t >= ticks) return;
            for (int i = 0; i < strands; i++) {
                double turn = i * 2 * Math.PI / strands;
                stroke(t, t + 1, ticks / (45 * fromR), time -> {
                    double f = easeInOut(time / ticks), angle = turn + f * 1.4 * Math.PI, r = fromR + (toR - fromR) * f;
                    for (int layer = 0; layer <= width; layer++) {
                        glow(Math.sin(angle) * r, 0.1 + height * f + 0.08 * layer, Math.cos(angle) * r, layer == width ? edge : color, Math.min(8, 3 + ticks / 3));
                    }
                });
            }
        }

        /** Light from all around that is drawn into the player. */
        void drawIn(int streaks, double r, double y, int ticks, Color color) {
            for (int i = 0; i < streaks; i++) {
                double angle = RANDOM.nextDouble() * 2 * Math.PI, height = RANDOM.nextDouble() * r * 0.5;
                streak(Math.sin(angle) * r, 0.1 + height, Math.cos(angle) * r, 0, y, 0, color, ticks);
            }
        }

        /** Dots of light that shoot away to all sides, a bit upwards. */
        void burst(int dots, double y, double reach, double flat, int ticks, Color color) {
            for (int i = 0; i < dots; i++) {
                double angle = i * 2.4, up = (1 - flat) + RANDOM.nextDouble() * 0.6, r = reach * (0.7 + 0.3 * RANDOM.nextDouble());
                trail(Math.sin(angle) * 0.4, y, Math.cos(angle) * 0.4, Math.sin(angle) * r, y + up * r * 0.6, Math.cos(angle) * r, color, ticks - RANDOM.nextInt(3));
            }
        }

        /** Rays: rows of particles that fly the faster the further out they are. */
        void star(int rays, int dots, double speed, double up, Particle type) {
            for (int i = 0; i < rays * dots; i++) {
                double angle = (i / dots) * 2 * Math.PI / rays, v = speed * (i % dots + 1) / dots;
                fling(type, Math.sin(angle) * 0.3, 0.6, Math.cos(angle) * 0.3, Math.sin(angle) * v, up * (i % dots + 1) / dots, Math.cos(angle) * v);
            }
        }

        void sphere(int dots, double y, double speed, Particle type) {
            for (int i = 0; i < dots; i++) {
                double up = 1 - 2 * (i + 0.5) / dots, r = Math.sqrt(1 - up * up), angle = i * 2.4;
                fling(type, 0, y, 0, Math.sin(angle) * r * speed, up * speed, Math.cos(angle) * r * speed);
            }
        }

        /** A pillar of light that shoots out of the ground, gets thin and is gone after the given time. */
        void beam(double x, double z, double height, double width, int ticks, boolean follow) {
            Location at = new Location(world, worldX(x, z), feet.getY() + ground(x, z), worldZ(x, z));
            Vector3f offset = new Vector3f();
            if (follow) {
                offset.set((float) x, (float) ground(x, z), (float) z);
                at = feet.clone();
            }
            // Thin and white inside, yellow glass around it
            for (int i = 0; i < 2; i++) {
                ItemDisplay part = display(i == 0 ? Material.WHITE_CONCRETE : Material.YELLOW_STAINED_GLASS, at, follow);
                float w = (float) (i == 0 ? width : width * 2.2), h = (float) height;
                pillar(part, 0, offset, w, 0);
                later(1, () -> pillar(part, 5, offset, w, h));
                later(ticks - 5, () -> pillar(part, 5, offset, 0, h));
                later(ticks, part::remove);
            }
        }

        private void pillar(ItemDisplay part, int ticks, Vector3f offset, float width, float height) {
            place(part, ticks, new Vector3f(offset).add(0, height / 2, 0), new Quaternionf(), new Vector3f(width, height, width));
        }

        /** One dot somewhere around the player. */
        void scatter(double r, double y, Brush brush) {
            double angle = RANDOM.nextDouble() * 2 * Math.PI, out = r * Math.sqrt(RANDOM.nextDouble());
            brush.at(Math.sin(angle) * out, y, Math.cos(angle) * out);
        }

        // ---- ground ----

        /** The block whose top is the ground there: up or down from the player's feet, so that a ceiling never counts. */
        private Block groundBlock(double x, double z) {
            int bx = (int) Math.floor(worldX(x, z)), bz = (int) Math.floor(worldZ(x, z));
            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return null;
            Block block = world.getBlockAt(bx, feet.getBlockY(), bz);
            boolean up = !block.isPassable();
            for (int i = 0; i < (up ? 4 : 8); i++) {
                Block next = block.getRelative(0, up ? 1 : -1, 0);
                if (next.isPassable() == up) return up ? block : next;
                block = next;
            }
            return null;
        }

        /** How much higher than the player's feet the ground is there. */
        double ground(double x, double z) {
            Block block = groundBlock(x, z);
            return block == null ? 0 : block.getY() + 1 - feet.getY();
        }

        BlockData groundData(double x, double z) {
            Block block = groundBlock(x, z);
            return block == null ? null : block.getBlockData();
        }

        /** Lightning that only looks like it: the server does nothing with it, and its sound comes from ItemSounds. */
        void lightning(double x, double z) {
            world.strikeLightningEffect(new Location(world, worldX(x, z), feet.getY() + ground(x, z), worldZ(x, z))).setSilent(true);
        }

        // ---- displays ----

        /** A display that moves along with the player. */
        ItemDisplay display(Material item) {
            return display(item, player.getLocation(), true);
        }

        private ItemDisplay display(Material item, Location at, boolean follow) {
            at.setYaw((float) Math.toDegrees(yaw));
            at.setPitch(0);
            ItemDisplay display = world.spawn(at, ItemDisplay.class, d -> {
                d.setPersistent(false);
                d.setVisibleByDefault(everyone);
                d.addScoreboardTag(TAG);
                d.setItemStack(new ItemStack(item));
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(2);
                d.setViewRange(2);
                d.setTransformation(new Transformation(new Vector3f(0, 1, 0), new Quaternionf(), new Vector3f(), new Quaternionf(TURNED)));
            });
            if (!everyone) player.showEntity(plugin, display);
            displays.add(display);
            if (follow) following.add(display);
            return display;
        }

        /** Glides to a new place, size and rotation within the given time. */
        void place(ItemDisplay display, int ticks, Vector3f at, Quaternionf turn, Vector3f size) {
            display.setInterpolationDelay(0);
            display.setInterpolationDuration(ticks);
            display.setTransformation(new Transformation(at, turn, size, new Quaternionf(TURNED)));
        }

        /** The giant mace, with its head at the bottom at this height. */
        void placeMace(List<ItemDisplay> mace, int ticks, double y, double size, double turn) {
            float core = (float) size, rod = core * 0.7f;
            // The core fills the lower half of its block
            place(mace.get(0), ticks, new Vector3f(0, (float) y + core * 0.5f, 0), new Quaternionf().rotateY((float) turn), new Vector3f(core));
            for (int i = 1; i <= 2; i++) {
                // The picture of the rod points up to the right
                place(mace.get(i), ticks, new Vector3f(0, (float) y + core * 0.45f + rod * 0.55f, 0),
                        new Quaternionf().rotateY((float) (turn + i * Math.PI / 2)).rotateZ((float) (Math.PI / 4)), new Vector3f(rod));
            }
        }
    }
}
