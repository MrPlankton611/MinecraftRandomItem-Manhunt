package me.shamgar;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Item;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.entity.Projectile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import java.time.Duration;
import java.util.UUID;

public class LobbyManager implements Listener {

    // Raise this when the design of the island changes, so existing servers rebuild it
    private static final int LOBBY_VERSION = 1;
    // Furthest the island, its islets and the parkour reach from the center
    private static final int LOBBY_REACH = 46;

    private final McManhunt plugin;
    private final LobbyExtras extras;
    private boolean gameRunning = false;
    // When true, players cannot damage each other (PvP disabled) temporarily (e.g., grace period)
    private boolean pvpProtected = false;
    private BukkitTask pvpTask;
    // Persistent lobby protection: players in the lobby should always be prevented from PvP
    private boolean lobbyProtected = false;
    private Location lobbySpawn;
    private Location gameSpawn; // where the current game is taking place
    private Location decidedRound; // gameSpawn of the last round that has a result
    private Location finalRound; // the round in which only two players or teams are left
    private int sidesAtStart;

    public LobbyManager(McManhunt plugin) {
        this.plugin = plugin;
        this.extras = new LobbyExtras(plugin);
        Bukkit.getPluginManager().registerEvents(extras, plugin);
    }

    private static Duration ticksToDuration(long ticks) {
        return Duration.ofMillis(ticks * 50L);
    }

    public boolean isPvPProtected() {
        return pvpProtected || lobbyProtected;
    }

    /**
     * Protects PvP (disables player-vs-player damage) for the specified number of seconds.
     * If seconds <= 0, protection is cleared immediately.
     */
    public void protectPvPForSeconds(int seconds) {
        clearPvPProtection();
        if (seconds <= 0) return;
        pvpProtected = true;
        String msg = "§ePvP disabled for §b" + seconds + "§es.";
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(Component.text(msg));
        // Schedule task to lift protection after seconds
        pvpTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            pvpProtected = false;
            String msg2 = "§aPvP is now enabled.";
            for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(Component.text(msg2));
        }, seconds * 20L);
    }

    public void clearPvPProtection() {
        if (pvpTask != null) pvpTask.cancel();
        pvpTask = null;
        pvpProtected = false;
    }

    /**
     * Set or clear the persistent lobby protection state. When true, PvP will be blocked by default
     * (useful when players are in the lobby outside of a game).
     */
    public void setLobbyProtected(boolean protectedState) {
        this.lobbyProtected = protectedState;
    }

    public boolean isGameRunning() {
        return gameRunning;
    }

    public void setGameRunning(boolean running) {
        this.gameRunning = running;
    }

    public Location getGameSpawn() {
        return gameSpawn;
    }

    public void setGameSpawn(Location gameSpawn) {
        this.gameSpawn = gameSpawn;
    }

    public Location getLobbySpawn() {
        return lobbySpawn;
    }

    /**
     * Builds the floating island lobby high above the world spawn. It is only built once per
     * LOBBY_VERSION, so later restarts keep it (and any changes made to it) as it is.
     */
    public void buildLobby() {
        World world = Bukkit.getWorlds().get(0); // default overworld
        PersistentDataContainer data = world.getPersistentDataContainer();
        // Saved, because the world spawn can be changed with /setworldspawn
        NamespacedKey centerKey = new NamespacedKey(plugin, "lobby_center");
        NamespacedKey versionKey = new NamespacedKey(plugin, "lobby_version");
        int[] saved = data.get(centerKey, PersistentDataType.INTEGER_ARRAY);
        int cx = saved != null ? saved[0] : world.getSpawnLocation().getBlockX();
        int cz = saved != null ? saved[2] : world.getSpawnLocation().getBlockZ();
        int version = data.getOrDefault(versionKey, PersistentDataType.INTEGER, 0);

        // Always early evening, without weather or mobs, so the lights look good
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setTime(12300);
        world.setStorm(false);
        world.setThundering(false);

        int floorY;
        if (saved == null) {
            removeOldPlatform(world, cx, world.getSpawnLocation().getBlockY() - 1, cz);
            floorY = findFloorHeight(world, cx, cz);
        } else {
            floorY = saved[1];
        }
        if (version != LOBBY_VERSION) {
            plugin.getLogger().info("Building lobby at " + cx + ", " + floorY + ", " + cz);
            if (saved != null) clear(world, cx, cz, LOBBY_REACH, floorY - 26, floorY + 20);
            LobbyIsland.build(world, cx, floorY, cz);
            data.set(centerKey, PersistentDataType.INTEGER_ARRAY, new int[]{cx, floorY, cz});
            data.set(versionKey, PersistentDataType.INTEGER, LOBBY_VERSION);
        }

        // Look towards +X, where the parkour starts
        lobbySpawn = new Location(world, cx + 0.5, floorY + 1, cz + 0.5, -90f, 0f);
        world.setSpawnLocation(cx, floorY + 1, cz);

        // Fix world border – center it on lobby and make it huge so players don't die
        WorldBorder border = world.getWorldBorder();
        border.setCenter(cx, cz);
        // clamp to safe max to avoid IllegalArgumentException from craft world border
        double safeMax = 59999967.0; // slightly below server-side maximum
        try {
            border.setSize(Math.min(safeMax, border.getSize()));
        } catch (Throwable t) {
            try {
                border.setSize(safeMax);
            } catch (Throwable ignored) {
                plugin.getLogger().warning("Failed to set large world border size: " + t.getMessage());
            }
        }

        // Ensure lobby is PvP protected so players can't hit in the lobby
        lobbyProtected = true;

        extras.start(lobbySpawn);
        plugin.getLogger().info("Lobby is ready.");
    }

    /** Removes the holograms and other lobby extras when the plugin stops. */
    public void shutdown() {
        extras.stop();
    }

    /** High enough that the underside of the island floats well above the terrain below it. */
    private int findFloorHeight(World world, int cx, int cz) {
        int highest = world.getSeaLevel();
        for (int dx = -LOBBY_REACH; dx <= LOBBY_REACH; dx += 4) {
            for (int dz = -LOBBY_REACH; dz <= LOBBY_REACH; dz += 4) {
                highest = Math.max(highest, world.getHighestBlockYAt(cx + dx, cz + dz));
            }
        }
        return Math.min(highest + 45, world.getMaxHeight() - 30);
    }

    /** Clears the round glass platform that older versions of this plugin built, if there is one. */
    private void removeOldPlatform(World world, int cx, int baseY, int cz) {
        if (world.getBlockAt(cx, baseY, cz).getType() == Material.BEACON) {
            clear(world, cx, cz, 11, baseY - 1, baseY + 5);
        }
    }

    private void clear(World world, int cx, int cz, int radius, int fromY, int toY) {
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                for (int y = fromY; y <= toY; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (!block.getType().isAir()) block.setType(Material.AIR, false);
                }
            }
        }
    }

    /** Test bots of the FakePlayers plugin, which don't belong on the leaderboard. */
    private static boolean isFake(Player player) {
        return player.getScoreboardTags().contains("fakeplayer");
    }

    public boolean isInLobby(Player player) {
        return lobbySpawn != null && player.getWorld().equals(lobbySpawn.getWorld())
                && player.getGameMode() == GameMode.ADVENTURE;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        // Mid-round, only players who were already in this round's world stay in it
        boolean inGame = gameRunning && gameSpawn != null
                && event.getPlayer().getWorld().equals(gameSpawn.getWorld());
        if (!inGame && lobbySpawn != null) {
            Player player = event.getPlayer();
            // Someone who quit on the death screen comes back dead, and the dead can't be teleported
            if (player.isDead()) player.setHealth(20);
            player.teleport(lobbySpawn);
            player.setGameMode(GameMode.ADVENTURE);
            // Someone who left during a round may still carry items and effects from it
            player.getInventory().clear();
            player.clearActivePotionEffects();
            plugin.getLobbyItems().give(player);
            player.showTitle(Title.title(Component.text("§6§l✦ McManhunt+ ✦"), Component.text("§bWaiting for game to start..."), Title.Times.times(ticksToDuration(10), ticksToDuration(60), ticksToDuration(20))));
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, 1.5f);
        }
        // Someone who had lost the connection is back: not only two any more
        if (inGame && finalRound == gameSpawn && livingSides().size() > 2) {
            finalRound = null;
            plugin.getBattleMusic().stop(BattleMusic.Theme.FINAL);
        }
        // Ensure the player appears on the scoreboard / roundWins map
        if (plugin != null) {
            UUID id = event.getPlayer().getUniqueId();
            plugin.getRoundWinsMap().putIfAbsent(id, 0);
        }
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!isInLobby(event.getPlayer()) || !event.hasChangedPosition()) return;
        Location to = event.getTo();
        // The parkour around the island puts fallen players back by itself
        if (extras.getParkour() != null && extras.getParkour().contains(to)) return;
        double dist = Math.hypot(to.getX() - lobbySpawn.getX(), to.getZ() - lobbySpawn.getZ());
        if (dist > LobbyIsland.RADIUS + 2 || to.getY() < lobbySpawn.getY() - 6) {
            event.getPlayer().setFallDistance(0f);
            event.setTo(lobbySpawn);
        }
    }

    /** Nothing hurts in the lobby or after the end of a round, except /kill. */
    @EventHandler
    public void onLobbyDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && (isInLobby(player) || isDecided())
                && event.getCause() != EntityDamageEvent.DamageCause.KILL) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onLobbyHunger(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && isInLobby(player)) event.setCancelled(true);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (gameRunning) {
            // Block still breaks, but no items drop
            event.setDropItems(false);
        }
    }

    @EventHandler
    public void onBlockDropItem(org.bukkit.event.block.BlockDropItemEvent event) {
        if (gameRunning) {
            // Cancel items being dropped by block breaking events
            event.setCancelled(true);
        }
    }

    /** Mobs leave no items behind when they die, only experience. Players and armor stands still do. */
    @EventHandler
    public void onMobDeath(EntityDeathEvent event) {
        if (gameRunning && event.getEntity() instanceof Mob) event.getDrops().clear();
    }

    /** Nor while they live: eggs, for example. */
    @EventHandler
    public void onMobDropItem(EntityDropItemEvent event) {
        if (gameRunning && event.getEntity() instanceof Mob) event.setCancelled(true);
    }

    @EventHandler
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        if (gameRunning) {
            // Allow explosions to destroy blocks normally, but prevent item drops
            event.setYield(0.0f);
        }
    }

    @EventHandler
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        if (gameRunning) {
            // Allow explosions (TNT, creepers, etc.) to destroy blocks normally,
            // but prevent item drops from the explosion
            event.setYield(0.0f);
        }
    }

    /** Only once it is certain that the item is picked up: other plugins may still have cancelled it. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickedUp(EntityPickupItemEvent event) {
        // Only when nothing is left: with a nearly full inventory
        // the owner takes just a part, and the rest stays on the ground
        if (event.getEntity() instanceof Player && event.getRemaining() == 0) plugin.removeProtection(event.getItem().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        // Only care about players picking up
        if (!(event.getEntity() instanceof Player)) return;
        Player p = (Player) event.getEntity();
        org.bukkit.entity.Item item = event.getItem();
        if (item == null) return;

        UUID owner = plugin.getProtectedOwner(item.getUniqueId());
        if (owner == null) return; // not protected

        // If owner is NO_PICKUP sentinel, nobody can pick it up
        if (owner.equals(McManhunt.NO_PICKUP)) {
            event.setCancelled(true);
            return;
        }

        // Allow owner and teammate to pick up; cancel for everyone else
        if (!p.getUniqueId().equals(owner) && !plugin.getTeams().areTeammates(p.getUniqueId(), owner)) event.setCancelled(true);
    }

    @EventHandler
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // Also explosions and everything else a teammate has caused
        if (event.getDamageSource().getCausingEntity() instanceof Player by && plugin.getTeams().areTeammates(by.getUniqueId(), event.getEntity().getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        // Determine attacker and victim players first
        org.bukkit.entity.Entity damager = event.getDamager();
        org.bukkit.entity.Entity victim = event.getEntity();
        Player attacker = null;
        if (damager instanceof Player) {
            attacker = (Player) damager;
        } else if (damager instanceof Projectile) {
            Projectile proj = (Projectile) damager;
            ProjectileSource src = proj.getShooter();
            if (src instanceof Player) attacker = (Player) src;
        }
        if (attacker == null) return;
        if (!(victim instanceof Player)) return;
        Player victimPlayer = (Player) victim;

        // If temporary global PvP protection is active, always cancel
        if (pvpProtected) {
            event.setCancelled(true);
            return;
        }

        // If lobby protection is enabled, only block PvP when players are in the lobby world
        // or when no game is running (safety)
        if (lobbyProtected) {
            if (!gameRunning) {
                event.setCancelled(true);
                return;
            }
            // If both players are in the lobby world (same as lobbySpawn world) cancel
            if (lobbySpawn != null) {
                World lobbyWorld = lobbySpawn.getWorld();
                if (lobbyWorld != null && attacker.getWorld().equals(lobbyWorld) && victimPlayer.getWorld().equals(lobbyWorld)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
        // Otherwise allow damage
    }

    @EventHandler
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (!gameRunning) return;
        org.bukkit.entity.Item dropped = event.getItemDrop();
        if (dropped == null) return;
        // Protect item so only the dropper can pick it up (permanent protection)
        plugin.protectDroppedItem(dropped, event.getPlayer().getUniqueId(), 0L);
    }

    @EventHandler
    public void onItemSpawn(ItemSpawnEvent event) {
        // When an Item entity spawns, check if its ItemStack contains owner metadata and protect it
        if (!(event.getEntity() instanceof Item)) return;
        Item spawned = event.getEntity();
        if (spawned == null) return;
        org.bukkit.inventory.ItemStack stack = spawned.getItemStack();
        if (stack == null || !stack.hasItemMeta()) return;
        try {
            String ownerStr = stack.getItemMeta().getPersistentDataContainer()
                    .get(plugin.getOwnerKey(), org.bukkit.persistence.PersistentDataType.STRING);
            if (ownerStr != null && !ownerStr.isEmpty()) {
                try {
                    UUID owner = UUID.fromString(ownerStr);
                    // protect permanently so others can never pick it up
                    plugin.protectDroppedItem(spawned, owner, 0L);
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (Throwable ignored) {
            // ignore if persistent data not present or any other issue
        }
    }

    /**
     * Sends all players back to lobby and resets game state.
     */
    public void sendAllToLobby() {
        if (lobbySpawn == null) return;
        gameRunning = false;
        // Ensure PvP remains disabled in the lobby
        lobbyProtected = true;
        gameSpawn = null;
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Dead players can't be teleported and would keep the round's world loaded
            if (player.isDead()) player.spigot().respawn();
            // Moves items on the cursor or in the crafting grid into the inventory, which is cleared below
            player.closeInventory();
            player.teleport(lobbySpawn);
            player.setGameMode(GameMode.ADVENTURE);
            player.getInventory().clear();
            player.getEnderChest().clear();
            plugin.getLobbyItems().give(player);
            // Nothing from the round follows players into the lobby
            player.clearActivePotionEffects();
            player.setFireTicks(0);
            player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
            player.setFoodLevel(20);
            player.showTitle(Title.title(Component.text("§6§lBack to Lobby"), Component.text("§7Game ended"), Title.Times.times(ticksToDuration(10), ticksToDuration(40), ticksToDuration(20))));
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (!gameRunning) return; // only during the game

        Player player = event.getEntity();
        // Tag all ItemStacks that will be dropped with the owner's UUID so spawned entities become protected
        if (player != null) {
            UUID ownerId = player.getUniqueId();
            for (org.bukkit.inventory.ItemStack drop : event.getDrops()) {
                if (drop != null) {
                    plugin.tagItemStackOwner(drop, ownerId);
                }
            }
        }

        // The winner of a decided round can't lose it anymore
        // and as long as one of a team is alive, the team hasn't lost
        if (!isDecided() && aliveTeammate(player) == null) {
            Player human = humanOf(player);
            if (human != null) plugin.addLoss(human.getUniqueId());
        }

        // Switch to spectator after a short delay (after respawn screen)
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (gameRunning) {
                player.setGameMode(GameMode.SPECTATOR);
                player.showTitle(Title.title(Component.text("§c§lYOU DIED"), Component.text("§7You are now spectating"), Title.Times.times(ticksToDuration(10), ticksToDuration(60), ticksToDuration(20))));
                player.sendMessage("§7You died and are now spectating. Wait for the game to end.");

                // Check if game should end (1 or 0 players left)
                checkGameOver();
            }
        }, 2L);
    }

    /**
     * Checks who remains. A player and their bot teammate are one side, everyone else is a side of their own.
     * If 0 — everyone died. If 1 side — it wins, unless it was the only one from the start.
     */
    private void checkGameOver() {
        if (!gameRunning || isDecided()) return;

        java.util.List<Player> sides = livingSides();
        int aliveCount = sides.size();
        boolean won = aliveCount == 1 && sidesAtStart > 1;
        if (aliveCount == 0 || won) {
            // The round is decided: no more items, whose animation would cover the winner's title
            decidedRound = gameSpawn;
            plugin.getBorderController().stop();
            plugin.getSupplyDrops().stop();
            plugin.getBattleMusic().stop();
            plugin.getRandomItemCommand().forceStop();
            plugin.stopCountdown();
            ItemRoll.cancelAll();
            RevealEffects.cleanup();
        }
        if (aliveCount == 2 && finalRound != gameSpawn) {
            finalRound = gameSpawn;
            plugin.getBattleMusic().expectFinal();
            // A bit later, so it doesn't cover the title of who just died or got the kill
            Location round = gameSpawn;
            String names = "§f" + sideName(sides.get(0)) + " §7vs §f" + sideName(sides.get(1));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (gameRunning && gameSpawn == round && finalRound == round && !isDecided()) {
                    plugin.announce("§c§lFINAL TWO", names, Sound.ITEM_GOAT_HORN_SOUND_0, 1f);
                }
            }, 50L);
        }
        if (aliveCount == 0) {
            String msg = "§c§l☠ Everyone has died! Game over! ☠";
            for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(Component.text(msg));
            stopThisRoundLater(60L);
        } else if (won) {
            // Last player standing wins!
            Player lastAlive = sides.get(0), teammate = aliveTeammate(lastAlive), human = humanOf(lastAlive);
            String winMsg = "§6§l✦ " + sideName(lastAlive) + (teammate == null ? " wins! ✦" : " win! ✦");
            for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(Component.text(winMsg));
            // Also for a player who is out, but whose bot made it
            (human == null ? lastAlive : human).showTitle(Title.title(Component.text("§6§l✦ YOU WIN! ✦"), Component.text(teammate == null && human == lastAlive ? "§aLast player standing!" : "§aLast team standing!"), Title.Times.times(ticksToDuration(10), ticksToDuration(80), ticksToDuration(20))));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p != lastAlive && p != teammate && p != human) {
                    p.showTitle(Title.title(Component.text("§c§lGAME OVER"), Component.text("§f" + sideName(lastAlive) + (teammate == null ? " §7wins!" : " §7win!")), Title.Times.times(ticksToDuration(10), ticksToDuration(80), ticksToDuration(20))));
                }
            }
             // Record win
             if (human != null) plugin.addWin(human.getUniqueId());
            stopThisRoundLater(100L); // 5 second delay
         }
     }

    /** One player of every side that is still in the round, the human if they are alive. */
    private java.util.List<Player> livingSides() {
        java.util.List<Player> sides = new java.util.ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!isAlive(p)) continue;
            Player teammate = plugin.getTeams().getTeammate(p);
            int known = teammate == null ? -1 : sides.indexOf(teammate);
            if (known < 0) sides.add(p);
            else if (!isFake(p)) sides.set(known, p);
        }
        return sides;
    }

    /** Called when everyone is in the arena. */
    public void countSidesAtStart() {
        sidesAtStart = livingSides().size();
        if (sidesAtStart == 2) finalRound = gameSpawn; // only two from the start, nothing to announce
    }

    // Two can die at the same moment: the second one is not a spectator yet, but dead
    private static boolean isAlive(Player player) {
        return player.getGameMode() == GameMode.SURVIVAL && !player.isDead();
    }

    private Player aliveTeammate(Player player) {
        Player teammate = plugin.getTeams().getTeammate(player);
        return teammate != null && isAlive(teammate) ? teammate : null;
    }

    /** Who a win or a loss counts for: the player, or the one whose bot this is. Null for other bots. */
    private Player humanOf(Player player) {
        return isFake(player) ? plugin.getTeams().getTeammate(player) : player;
    }

    private String sideName(Player player) {
        Player teammate = aliveTeammate(player);
        return teammate == null ? player.getName() : player.getName() + " + " + teammate.getName();
    }

    /** True while only two players or teams are left. */
    public boolean isFinal() {
        return gameRunning && gameSpawn != null && finalRound == gameSpawn && !isDecided();
    }

    /** True in the few seconds between the end of the fight and the way back to the lobby. */
    public boolean isDecided() {
        return gameSpawn != null && gameSpawn == decidedRound;
    }

    /** Someone who leaves is out of the round for now. Without this, the last player left would never win. */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean playing = gameRunning && gameSpawn != null && player.getGameMode() == GameMode.SURVIVAL
                && player.getWorld().equals(gameSpawn.getWorld());
        if (playing) Bukkit.getScheduler().runTask(plugin, this::checkGameOver);
    }

    /** Ends the current round after a delay, unless it was stopped (and maybe a new one started) by then. */
    private void stopThisRoundLater(long ticks) {
        Location round = gameSpawn;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (gameSpawn == round) plugin.stopGame();
        }, ticks);
    }

    /** No Nether or End during a round: they are outside the border, and lead back to the lobby world. */
    @EventHandler
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (gameRunning) event.setCancelled(true);
    }

    @EventHandler
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        if (gameRunning && gameSpawn != null) {
            // Respawn in the game world so they can spectate other players
            event.setRespawnLocation(gameSpawn);
        } else if (!gameRunning && lobbySpawn != null) {
            // Respawning outside game → send to lobby
            event.setRespawnLocation(lobbySpawn);
        }
    }
}
