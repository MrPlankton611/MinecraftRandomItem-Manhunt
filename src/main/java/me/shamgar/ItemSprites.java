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

    private record Sprite(ObjectContents contents, TextColor tint) {}

    private static final Sprite UNKNOWN = sprite("items", "item/barrier", 0xFFFFFF);
    private static final Map<Material, Sprite> SPRITES = load();

    private ItemSprites() {}

    /** The picture of an item, 8 pixels wide like every sprite in text. */
    public static Component of(Material material) {
        Sprite sprite = SPRITES.getOrDefault(material, UNKNOWN);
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
        TextColor tint = SPRITES.getOrDefault(material, UNKNOWN).tint;
        return of(material).decorate(TextDecoration.UNDERLINED)
                .color(TextColor.lerp(brightness, NamedTextColor.BLACK, tint))
                .shadowColor(ShadowColor.shadowColor(line, (int) (255 * brightness)));
    }

    private static Sprite sprite(String atlas, String name, int tint) {
        return new Sprite(ObjectContents.sprite(Key.key(atlas), Key.key(name)), TextColor.color(tint));
    }

    private static Map<Material, Sprite> load() {
        Map<Material, Sprite> sprites = new EnumMap<>(Material.class);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                ItemSprites.class.getResourceAsStream("/item_sprites.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] parts = line.split(" ");
                Material material = Material.getMaterial(parts[0]);
                if (material == null) continue;
                sprites.put(material, sprite(parts[1], parts[2], parts.length > 3 ? Integer.parseInt(parts[3], 16) : 0xFFFFFF));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sprites;
    }
}
