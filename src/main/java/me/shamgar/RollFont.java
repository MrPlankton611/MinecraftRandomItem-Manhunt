package me.shamgar;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Locale;
import java.util.TreeMap;

/**
 * A font for the item roll, part of the resource pack: item pictures of any size, and spaces of any width, so the strip
 * can glide in tiny steps. It has no pictures of its own, it only refers to those the client already has.
 */
final class RollFont {

    static final Key KEY = Key.key("mcmanhunt", "roll");
    /** Width and height of an icon, in the units of the client's GUI scale. */
    static final int ICON = 12;
    /** Spaces are multiples of this. */
    static final double STEP = 1 / 16.0;

    // Private use characters: one for each line of item_sprites.txt, then ours
    private static final char FIRST_ICON = '\uE000', LINE = '\uF700', FIRST_STAR = '\uF710', FIRST_SHADE = '\uF720';
    // For every power of two from STEP to 128 a space of that width, and one that goes back by it
    private static final char FIRST_SPACE = '\uF800', FIRST_BACK = '\uF820';
    private static final int POWERS = 12;

    private static final String[] STARS = {"glitter_3", "glitter_5", "glitter_7"};
    private static final double[] STAR_WIDTHS = {7 / 8.0, 1, 1};

    /** The dark strip behind the icons, how many versions of it there are, each a bit darker, and the darkest alpha. */
    static final int SHADE_WIDTH = 200, SHADE_HEIGHT = 20, SHADES = 6, DARKEST = 150;
    // The client doesn't draw anything fainter
    private static final int FAINTEST = 27;

    private RollFont() {}

    /** The dark strip, more or less visible from 0 to 1, for a line of the given width that starts here. Takes no space. */
    static Component shade(double visible, double lineWidth) {
        int shade = (int) Math.round(Math.clamp(visible, 0, 1) * SHADES);
        if (shade == 0) return Component.empty();
        double before = (SHADE_WIDTH - lineWidth) / 2;
        return Component.text(gap(-before) + (char) (FIRST_SHADE + shade - 1) + gap(before - SHADE_WIDTH - 1))
                .font(KEY).shadowColor(ShadowColor.none());
    }

    /** Alpha of a column of the dark strip, soft at both ends. */
    static int shadeAlpha(int shade, int x) {
        double edge = Math.min(1, Math.min(x, SHADE_WIDTH - 1 - x) / 50.0);
        return (int) (FAINTEST + (DARKEST - FAINTEST) * shade / (SHADES - 1.0) * edge * edge * (3 - 2 * edge));
    }

    /** An item, darkened: brightness 1 is normal, 0 is black. Exactly ICON wide, like everything here. */
    static Component icon(Material material, double brightness) {
        ItemSprites.Sprite sprite = ItemSprites.sprite(material);
        return text(icon(sprite), sprite.width(), dark(sprite.tint(), brightness));
    }

    /** The same with a line in the given colour below it. */
    static Component lined(Material material, double brightness, TextColor line) {
        return Component.text().append(icon(material, brightness), text(gap(-ICON) + LINE, 1, dark(line, brightness))).build();
    }

    /** A star in one of three sizes. */
    static Component star(int size) {
        return text(String.valueOf((char) (FIRST_STAR + size)), STAR_WIDTHS[size], NamedTextColor.WHITE);
    }

    /** Text as high as the icons. */
    static Component text(TextComponent.Builder text, TextColor color) {
        return text.font(KEY).color(color).shadowColor(ShadowColor.shadowColor(dark(color, 0.25), 255)).build();
    }

    /** Empty space, also negative. */
    static Component space(double width) {
        return Component.text(gap(width)).font(KEY);
    }

    static TextColor dark(TextColor color, double brightness) {
        return TextColor.lerp((float) Math.clamp(brightness, 0, 1), NamedTextColor.BLACK, color);
    }

    private static Component text(String character, double filled, TextColor color) {
        // The client leaves out empty columns on the right, rounds, and adds one
        int width = (int) (0.5 + filled * ICON) + 1;
        return Component.text(character + gap(ICON - width), color).font(KEY).shadowColor(ShadowColor.none());
    }

    private static String icon(ItemSprites.Sprite sprite) {
        return String.valueOf((char) (FIRST_ICON + sprite.number()));
    }

    private static String gap(double width) {
        StringBuilder gap = new StringBuilder();
        long steps = Math.round(Math.abs(width) / STEP);
        for (int i = 0; i < POWERS; i++) {
            if ((steps >> i & 1) != 0) gap.append((char) ((width < 0 ? FIRST_BACK : FIRST_SPACE) + i));
        }
        return gap.toString();
    }

    /** The font file, with pictures of these items. */
    static byte[] file(Collection<Material> items) throws IOException {
        StringBuilder json = new StringBuilder("{\"providers\":[\n{\"type\":\"space\",\"advances\":{\" \":6");
        for (int i = 0; i < POWERS; i++) {
            json.append(String.format(Locale.ROOT, ",\"\\u%04x\":%s,\"\\u%04x\":-%2$s", FIRST_SPACE + i, (1 << i) * STEP, FIRST_BACK + i));
        }
        json.append("}}");
        // The icons hang below the place for the text, so they don't touch the edge of the screen
        picture(json, "mcmanhunt:line.png", 1, -13, LINE, 1);
        for (int i = 0; i < SHADES; i++) picture(json, "mcmanhunt:shade_" + i + ".png", SHADE_HEIGHT, 3, (char) (FIRST_SHADE + i), 1);
        for (int i = 0; i < STARS.length; i++) picture(json, "minecraft:particle/" + STARS[i] + ".png", ICON, 0, (char) (FIRST_STAR + i), 1);
        TreeMap<Integer, ItemSprites.Sprite> sprites = new TreeMap<>(); // sorted, so that the pack stays the same
        sprites.put(ItemSprites.sprite(ItemSprites.UNKNOWN).number(), ItemSprites.sprite(ItemSprites.UNKNOWN));
        for (Material item : items) sprites.put(ItemSprites.sprite(item).number(), ItemSprites.sprite(item));
        for (ItemSprites.Sprite sprite : sprites.values()) {
            picture(json, "minecraft:" + sprite.file() + ".png", ICON, 0, icon(sprite).charAt(0), sprite.frames());
        }
        try (InputStream letters = RollFont.class.getResourceAsStream("/roll_letters.json")) {
            String array = new String(letters.readAllBytes(), StandardCharsets.UTF_8).strip();
            json.append(",\n").append(array, 1, array.length() - 1);
        }
        // For names in other alphabets
        return json.append(",\n{\"type\":\"reference\",\"id\":\"minecraft:default\"}\n]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void picture(StringBuilder json, String file, int height, int ascent, char character, int frames) {
        json.append(",\n{\"type\":\"bitmap\",\"file\":\"").append(file).append("\",\"height\":").append(height)
                .append(",\"ascent\":").append(ascent).append(",\"chars\":[").append(String.format("\"\\u%04x\"", (int) character));
        // Animated textures have their pictures below each other, only the first one is used
        json.append(",\"\\u0000\"".repeat(frames - 1)).append("]}");
    }
}
