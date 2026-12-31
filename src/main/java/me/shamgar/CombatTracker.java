package me.shamgar;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Tag;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Knows who is fighting right now, so that effects and titles don't get in the way.
 * A fight lasts until 10 seconds after the last hit. Hitting or being hit by a player counts, and so does being
 * attacked by a mob, but not attacking an animal.
 */
public class CombatTracker implements Listener {

    /** Whether busy players get their item at once instead of the scrolling animation. Off: everyone always sees the roll. */
    private static final boolean SKIP_ROLLS = false;

    private static final int COMBAT_TICKS = 200;

    private static final double LOW_HEALTH = 6; // 3 hearts

    private final Map<UUID, Integer> lastHit = new HashMap<>(); // server tick

    public boolean isInCombat(Player player) {
        Integer hit = lastHit.get(player.getUniqueId());
        return hit != null && Bukkit.getCurrentTick() - hit < COMBAT_TICKS;
    }

    /** Fighting, aiming or in any other trouble: a bad moment for big effects. */
    public boolean isBusy(Player player) {
        return isInCombat(player) || isInDanger(player) || isAiming(player);
    }

    public boolean skipsRoll(Player player) {
        return SKIP_ROLLS && isBusy(player);
    }

    /** About to die of something: also a bad moment to have items land on the ground. */
    public boolean isInDanger(Player player) {
        return player.getHealth() <= LOW_HEALTH || player.getFireTicks() > 0 || player.isInLava()
                || player.isGliding() || player.getFallDistance() > 3
                || !player.getWorld().getWorldBorder().isInside(player.getLocation());
    }

    private boolean isAiming(Player player) {
        return player.hasActiveItem() && switch (player.getActiveItem().getType()) {
            case BOW, CROSSBOW, TRIDENT, SPYGLASS -> true;
            default -> Tag.ITEMS_SPEARS.isTagged(player.getActiveItem().getType()); // charging
        };
    }

    /** Someone who sneaks or is invisible doesn't want effects that show everyone where they are. */
    public static boolean isHiding(Player player) {
        return player.isSneaking() || player.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    public void clear() {
        lastHit.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        // Whoever shot the arrow, lit the TNT or hit the crystal
        Entity attacker = event.getDamageSource().getCausingEntity();
        // Own arrows, ender pearls and the like are not a fight
        if (attacker == victim || !(attacker instanceof LivingEntity)) return;
        hit(victim);
        if (attacker instanceof Player player) hit(player);
    }

    private void hit(Player player) {
        if (player.getGameMode() != GameMode.SURVIVAL) return;
        lastHit.put(player.getUniqueId(), Bukkit.getCurrentTick());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        lastHit.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastHit.remove(event.getPlayer().getUniqueId());
    }
}
