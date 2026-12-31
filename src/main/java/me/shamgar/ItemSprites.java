package me.shamgar;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.object.ObjectContents;
import org.bukkit.Material;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/** Flat item pictures inside text. The client already has the textures, item_sprites.txt says which one shows which item. */
public final class ItemSprites {

    /**
     * @param number which line of the list it is
     * @param file   of the texture, without the ending
     * @param width  part of it from the left that is not empty
     * @param frames how many pictures it has below each other
     */
    record Sprite(int number, ObjectContents contents, String file, TextColor tint, double width, int frames) {}

    private static final Map<Material, Sprite> SPRITES = load();
    static final Material UNKNOWN = Material.BARRIER;

    private ItemSprites() {}

    static Sprite sprite(Material material) {
        return SPRITES.getOrDefault(material, SPRITES.get(UNKNOWN));
    }

    /** The picture of an item, 8 pixels wide like every sprite in text. */
    public static Component of(Material material) {
        Sprite sprite = sprite(material);
        // The text colour is multiplied with the texture, and the text shadow would draw it a second time
        return Component.object(sprite.contents).color(sprite.tint).shadowColor(ShadowColor.none());
    }

    /** A white picture that is normally used for particles, as wide as an item. */
    static Component particle(String name) {
        return Component.object(ObjectContents.sprite(Key.key("particles"), Key.key(name))).shadowColor(ShadowColor.none());
    }

    /**
     * An item with a line in the given colour below it, all darkened: brightness 1 is normal, 0 is black.
     * The line is the shadow of the underline, because the underline itself always has the tint of the picture.
     */
    static Component lined(Material material, float brightness, TextColor line) {
        TextColor tint = sprite(material).tint;
        return of(material).decorate(TextDecoration.UNDERLINED)
                .color(TextColor.lerp(brightness, NamedTextColor.BLACK, tint))
                .shadowColor(ShadowColor.shadowColor(line, (int) (255 * brightness)));
    }

    private static Sprite parse(int number, String[] parts) {
        int tint = 0xFFFFFF, frames = 1;
        double width = 1;
        for (int i = 3; i < parts.length; i++) {
            String value = parts[i].substring(1);
            switch (parts[i].charAt(0)) {
                case 'w' -> {
                    String[] columns = value.split("/");
                    width = Double.parseDouble(columns[0]) / Double.parseDouble(columns[1]);
                }
                case 'f' -> frames = Integer.parseInt(value); // a tint is in capitals
                default -> tint = Integer.parseInt(parts[i], 16);
            }
        }
        String file = parts[1].equals("map_decorations") ? "map/decorations/" + parts[2] : parts[2];
        return new Sprite(number, ObjectContents.sprite(Key.key(parts[1]), Key.key(parts[2])), file, TextColor.color(tint), width, frames);
    }

    private static Map<Material, Sprite> load() {
        Map<Material, Sprite> sprites = new EnumMap<>(Material.class);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                ItemSprites.class.getResourceAsStream("/item_sprites.txt"), StandardCharsets.UTF_8))) {
            String line;
            int number = 0;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] parts = line.split(" ");
                Material material = Material.getMaterial(parts[0]);
                Sprite sprite = parse(number++, parts);
                if (material != null) sprites.put(material, sprite);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sprites;
    }
}
