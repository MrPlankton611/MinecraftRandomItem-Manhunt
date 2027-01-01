package me.shamgar;

import me.shamgar.commands.DebugCommand;
import me.shamgar.commands.ManhuntCommand;
import me.shamgar.commands.RandomItemCommand;
import me.shamgar.commands.RandomItemTimerCommand;
import me.shamgar.commands.TrackCommand;
import me.shamgar.menu.LobbyItems;
import me.shamgar.menu.MenuListener;
import me.shamgar.menu.TrackMenu;
import me.shamgar.tasks.PlayerTrackerTask;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;

import java.io.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class McManhunt extends JavaPlugin {

    private static McManhunt instance;
    private final List<Material> allowedItems = new ArrayList<>();
    private final Random random = new Random();
    private long itemIntervalTicks = 1200L; // default 60 seconds
    private LobbyManager lobbyManager;
    private final ArenaManager arenaManager = new ArenaManager(this);
    private RandomItemCommand randomItemCmd;
    private PlayerTrackerTask playerTrackerTask;
    private NamespacedKey ownerKey;

    // How many times as likely a boosted item is
    public static final int BOOST_FACTOR = 10;

    // Countdown / timer for next drop (seconds)
    private final AtomicInteger nextDropSeconds = new AtomicInteger(0);
    private BukkitTask countdownTask;

    // Hunger enforcer task
    private BukkitTask hungerEnforcerTask;

    // Scoreboard updater task
    private BukkitTask scoreboardTask;
    private LobbyItems lobbyItems;
    private BattleMusic battleMusic;
    private ServerPack serverPack;
    private CombatTracker combatTracker;
    private final BorderController borderController = new BorderController(this);
    private final SupplyDrops supplyDrops = new SupplyDrops(this);
    private final KillStreaks killStreaks = new KillStreaks(this);
    private Teams teams;

    // Protected item tracking: itemEntityUUID -> ProtectedEntry
    private final Map<UUID, ProtectedEntry> protectedItems = new ConcurrentHashMap<>();

    // Special sentinel UUID meaning "no player may pick this item up"
    public static final UUID NO_PICKUP = new UUID(0L, 0L);

    // Names (lower case) from lucky_players.txt
    private final Set<String> luckyPlayers = new java.util.HashSet<>();

    // Per-player boosted item: player UUID -> Material
    private final Map<UUID, Material> playerBoosts = new ConcurrentHashMap<>();

    // Wins per player for scoreboard (resets each round)
    private final Map<UUID, Integer> roundWins = new ConcurrentHashMap<>();

    // Persistent totals stored across restarts
    private final Map<UUID, Integer> totalWins = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> totalLosses = new ConcurrentHashMap<>();

    // Track which players have received elytra in the current game (only one per player)
    private final java.util.Set<UUID> elytraRecipients = ConcurrentHashMap.newKeySet();

    private static class ProtectedEntry {
        final UUID owner;
        final long expiryMs;

        ProtectedEntry(UUID owner, long expiryMs) {
            this.owner = owner;
            this.expiryMs = expiryMs;
        }
    }

    @Override
    public void onEnable() {
        instance = this;
        // key used to tag ItemStack meta with owner UUID so drops can be re-protect
        ownerKey = new NamespacedKey(this, "mc_owner");
        // Ensure data folder exists
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        // Load persistent scores
        loadPersistentScores();
        loadAllowedItems();
        loadLuckyPlayers();
        teams = new Teams(this);
        getLogger().info("McManhuntPlus enabled! Loaded " + allowedItems.size() + " allowed items.");

        // Setup lobby
        lobbyManager = new LobbyManager(this);
        Bukkit.getPluginManager().registerEvents(lobbyManager, this);

        // Register crafting listener for spear and mace enchantments
        Bukkit.getPluginManager().registerEvents(new CraftingListener(this), this);

        // Menus, the compass that opens one, and the items in the lobby hotbar
        Bukkit.getPluginManager().registerEvents(new MenuListener(), this);
        Bukkit.getPluginManager().registerEvents(new TrackMenu.CompassListener(this), this);
        lobbyItems = new LobbyItems(this);
        Bukkit.getPluginManager().registerEvents(lobbyItems, this);

        // Keeps item animations away from players who are fighting or in trouble
        combatTracker = new CombatTracker();
        Bukkit.getPluginManager().registerEvents(combatTracker, this);

        Bukkit.getPluginManager().registerEvents(supplyDrops, this);
        Bukkit.getPluginManager().registerEvents(killStreaks, this);

        // Music for maces, netherite swords and the last two players
        battleMusic = new BattleMusic(this);
        Bukkit.getPluginManager().registerEvents(battleMusic, this);
        // The resource pack with the songs and the font of the item roll
        serverPack = new ServerPack(this);
        Bukkit.getPluginManager().registerEvents(serverPack, this);
        serverPack.enable(battleMusic.load());

        // Build lobby after a short delay so the world is fully loaded
        Bukkit.getScheduler().runTaskLater(this, () -> {
            lobbyManager.buildLobby();
            // TP any already-online players to lobby
            for (org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                if (lobbyManager.getLobbySpawn() != null) {
                    player.teleport(lobbyManager.getLobbySpawn());
                    player.setGameMode(org.bukkit.GameMode.ADVENTURE);
                    lobbyItems.give(player);
                }
            }
            arenaManager.prepareNext();
        }, 20L); // 1 second delay

        randomItemCmd = new RandomItemCommand(this);
        getCommand("randomitem").setExecutor(randomItemCmd);
        getCommand("randomitemtimer").setExecutor(new RandomItemTimerCommand(this, randomItemCmd));
        getCommand("manhunt").setExecutor(new ManhuntCommand(this));
        getCommand("mhdebug").setExecutor(new DebugCommand());
        getCommand("track").setExecutor(new TrackCommand(this));
        getCommand("boostitem").setExecutor(new me.shamgar.commands.BoostItemCommand(this));
        getCommand("giveitem").setExecutor(new me.shamgar.commands.GiveItemCommand(this));
        getCommand("clearmusic").setExecutor((sender, command, label, args) -> {
            battleMusic.stop();
            sender.sendMessage("§aMusic cleared. The next hit or weapon can start a song right away.");
            return true;
        });

        // Start the player tracker task (updates compass + bossbar every second)
        playerTrackerTask = new PlayerTrackerTask(this);
        playerTrackerTask.runTaskTimer(this, 0L, 20L); // every 1 second

        // Start a lightweight hunger enforcer which keeps survival players' food full and saturation at 0 always
        // (no longer tied to game running state)
        hungerEnforcerTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                if (p.getGameMode() == org.bukkit.GameMode.SURVIVAL) {
                    p.setFoodLevel(20);
                    p.setSaturation(0f);
                }
            }
        }, 0L, 20L);

        // Scoreboard updater: show known players and their round wins in the sidebar
        scoreboardTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            try {
                ScoreboardManager mgr = Bukkit.getScoreboardManager();
                if (mgr == null) return;
                Scoreboard board = mgr.getNewScoreboard();
                // Title shows what the border is doing during a round
                Objective obj = board.registerNewObjective("mh_leader", "dummy", Component.text(borderController.scoreboardTitle()));
                obj.setDisplaySlot(DisplaySlot.SIDEBAR);

                // Build a combined set of all known player UUIDs (those with wins OR losses)
                java.util.Set<UUID> allKnown = new java.util.HashSet<>(totalWins.keySet());
                allKnown.addAll(totalLosses.keySet());

                // Build a list of players sorted by total wins (descending)
                List<Map.Entry<UUID, Integer>> entries = new ArrayList<>();
                for (UUID id : allKnown) {
                    entries.add(Map.entry(id, totalWins.getOrDefault(id, 0)));
                }
                entries.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

                int shown = 0;
                double ceiling = borderController.getCeiling();
                if (ceiling != Double.MAX_VALUE) {
                    Score height = obj.getScore("§cMax height: §fY " + (int) Math.floor(ceiling));
                    height.setScore(Integer.MAX_VALUE); // on top
                    height.numberFormat(NumberFormat.blank());
                    shown++;
                }
                for (Map.Entry<UUID, Integer> e : entries) {
                    if (shown >= 14) break; // keep room for title
                    String name = "unknown";
                    org.bukkit.OfflinePlayer off = Bukkit.getOfflinePlayer(e.getKey());
                    if (off != null && off.getName() != null) name = off.getName();
                    int wins = e.getValue();
                    int losses = totalLosses.getOrDefault(e.getKey(), 0);
                    // Scoreboard lines must be unique strings; include wins for score and losses in the label
                    String line = name + " §7(" + wins + "w/" + losses + "l)";
                    obj.getScore(line).setScore(wins);
                    shown++;
                }

                // Also show online players that may not be in totals at all (show 0)
                for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                    if (!allKnown.contains(p.getUniqueId())) {
                        if (shown >= 14) break;
                        String line = p.getName() + " §7(0w/0l)";
                        obj.getScore(line).setScore(0);
                        shown++;
                    }
                }

                // Apply scoreboard to players
                for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                    p.setScoreboard(board);
                }
            } catch (Throwable t) {
                getLogger().warning("Scoreboard update failed: " + t.getMessage());
            }
        }, 0L, 20L);
    }

    @Override
    public void onDisable() {
        ItemRoll.cancelAll();
        RevealEffects.cleanup();
        battleMusic.stop();
        serverPack.disable();
        lobbyManager.shutdown();
        // Save persistent scores on shutdown
        savePersistentScores();
        getLogger().info("McManhuntPlus disabled.");
    }

    /** Optional file with one name per line. These players get the rarer one of two rolls. */
    private void loadLuckyPlayers() {
        luckyPlayers.clear();
        java.nio.file.Path file = getDataFolder().toPath().resolve("lucky_players.txt");
        if (!java.nio.file.Files.exists(file)) return;
        try {
            for (String line : java.nio.file.Files.readAllLines(file)) {
                if (!line.isBlank() && !line.startsWith("#")) luckyPlayers.add(line.strip().toLowerCase(java.util.Locale.ROOT));
            }
        } catch (IOException e) {
            getLogger().warning("Could not read lucky_players.txt: " + e);
        }
    }

    private void loadAllowedItems() {
        allowedItems.clear();

        // Only copy bundled allowed_items.txt into plugin data folder if it doesn't already exist
        if (!new File(getDataFolder(), "allowed_items.txt").exists()) {
            saveResource("allowed_items.txt", false);
        }

        File file = new File(getDataFolder(), "allowed_items.txt");
        if (!file.exists()) {
            getLogger().warning("allowed_items.txt not found!");
            return;
        }

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                // Skip empty lines and comments
                if (line.isEmpty() || line.startsWith("#")) continue;

                try {
                    Material mat = Material.valueOf(line);
                    allowedItems.add(mat);
                } catch (IllegalArgumentException e) {
                    getLogger().warning("Unknown material in allowed_items.txt: " + line);
                }
            }
        } catch (IOException e) {
            getLogger().severe("Failed to read allowed_items.txt: " + e.getMessage());
        }
    }

    public List<Material> getAllowedItems() {
        return allowedItems;
    }

    public long getItemIntervalTicks() {
        return itemIntervalTicks;
    }

    public void setItemIntervalTicks(long ticks) {
        this.itemIntervalTicks = ticks;
    }

    public ArenaManager getArenaManager() {
        return arenaManager;
    }

    public LobbyItems getLobbyItems() {
        return lobbyItems;
    }

    public CombatTracker getCombatTracker() {
        return combatTracker;
    }

    public BattleMusic getBattleMusic() {
        return battleMusic;
    }

    public ServerPack getServerPack() {
        return serverPack;
    }

    public BorderController getBorderController() {
        return borderController;
    }

    public Teams getTeams() {
        return teams;
    }

    public SupplyDrops getSupplyDrops() {
        return supplyDrops;
    }

    public LobbyManager getLobbyManager() {
        return lobbyManager;
    }

    public RandomItemCommand getRandomItemCommand() {
        return randomItemCmd;
    }

    public PlayerTrackerTask getPlayerTrackerTask() {
        return playerTrackerTask;
    }

    public Random getRandom() {
        return random;
    }

    // ...existing code...
    private static final Set<Material> UNSAFE_GROUND = Set.of(
            Material.LAVA, Material.WATER, Material.MAGMA_BLOCK,
            Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.CACTUS, Material.SWEET_BERRY_BUSH,
            Material.POWDER_SNOW, Material.POINTED_DRIPSTONE
    );

    /**
     * Finds a safe spawn location in the given world.
     * Searches outward in a spiral from the world spawn to find solid ground
     * with 2 air blocks above (no water, lava, etc.). Generates the chunks it looks at,
     * so the search is kept small.
     */
    public Location findSafeSpawn(World world) {
        Location spawn = world.getSpawnLocation();
        int centerX = spawn.getBlockX();
        int centerZ = spawn.getBlockZ();

        // Search in an expanding square spiral, up to 160 blocks out
        for (int radius = 0; radius <= 160; radius += 4) {
            for (int dx = -radius; dx <= radius; dx += 4) {
                for (int dz = -radius; dz <= radius; dz += 4) {
                    // Only check the edges of each ring (skip inner already-checked area)
                    if (radius > 0 && Math.abs(dx) < radius && Math.abs(dz) < radius) continue;

                    int x = centerX + dx;
                    int z = centerZ + dz;

                    Location safe = checkColumnSafe(world, x, z);
                    if (safe != null) {
                        getLogger().info("Found safe spawn at " + safe.getBlockX() + ", "
                                + safe.getBlockY() + ", " + safe.getBlockZ());
                        return safe;
                    }
                }
            }
        }

        // Fallback: just use the highest block at spawn and place them on top
        getLogger().warning("No ideal safe spawn found, using highest block at world spawn.");
        int highestY = world.getHighestBlockYAt(centerX, centerZ);
        return new Location(world, centerX + 0.5, highestY + 1, centerZ + 0.5);
    }

    public Location checkColumnSafe(World world, int x, int z) {
        int highestY = world.getHighestBlockYAt(x, z);
        if (highestY < 1) return null;

        org.bukkit.block.Block ground = world.getBlockAt(x, highestY, z);
        Material groundType = ground.getType();

        // Ground must be solid and not dangerous
        if (!groundType.isSolid()) return null;
        if (UNSAFE_GROUND.contains(groundType)) return null;

        // The two blocks above must be air (room for the player)
        org.bukkit.block.Block feet = world.getBlockAt(x, highestY + 1, z);
        org.bukkit.block.Block head = world.getBlockAt(x, highestY + 2, z);
        if (!feet.getType().isAir()) return null;
        if (!head.getType().isAir()) return null;

        // +0.5 to center on the block
        return new Location(world, x + 0.5, highestY + 1, z + 0.5);
    }

    /**
     * Protects a dropped item entity so only `owner` can pick it up.
     * Protection lasts for durationMs milliseconds (if durationMs <= 0 then protection is permanent).
     */
    public void protectDroppedItem(org.bukkit.entity.Item itemEntity, UUID owner, long durationMs) {
        if (itemEntity == null) return;
        UUID id = itemEntity.getUniqueId();
        long expiry;
        if (durationMs <= 0L) {
            expiry = Long.MAX_VALUE;
        } else {
            expiry = System.currentTimeMillis() + durationMs;
        }
        protectedItems.put(id, new ProtectedEntry(owner, expiry));
        // We intentionally do NOT schedule automatic cleanup — protection remains until owner picks it up or item is removed
    }

    /**
     * Removes protection for a dropped item (e.g., when owner picks it up)
     */
    public void removeProtection(UUID itemEntityId) {
        if (itemEntityId == null) return;
        protectedItems.remove(itemEntityId);
    }

    /**
     * Returns the owner UUID if the item is currently protected, or null otherwise.
     * Cleans up expired entries.
     */
    public UUID getProtectedOwner(UUID itemEntityId) {
        ProtectedEntry e = protectedItems.get(itemEntityId);
        if (e == null) return null;
        if (e.expiryMs != Long.MAX_VALUE && System.currentTimeMillis() > e.expiryMs) {
            protectedItems.remove(itemEntityId);
            return null;
        }
        return e.owner;
    }

    /**
     * Stops the current game and sends everyone back to lobby.
     */
    public void stopGame() {
        // The delayed stop after a win can arrive after someone already used /randomitem stop
        if (!lobbyManager.isGameRunning()) return;
        randomItemCmd.forceStop();
        lobbyManager.clearPvPProtection();
        if (playerTrackerTask != null) {
            playerTrackerTask.stopAll();
        }
        borderController.stop();
        supplyDrops.stop();
        killStreaks.clear();

        ItemRoll.cancelAll();
        RevealEffects.cleanup();
        combatTracker.clear();
        battleMusic.stop();
        stopCountdown();
        protectedItems.clear();
        // Reset per-round wins, boosts and elytra limits
        resetRoundStats();
        // Reset advancements for all players so each round starts fresh
        resetAllAdvancements();
        World arena = lobbyManager.getGameSpawn().getWorld();
        lobbyManager.sendAllToLobby();
        // Delete the finished world and start on the next one
        arenaManager.retire(arena);
    }

    /** A chat line and a title for everyone. Who is fighting gets no title and only a quiet sound: nobody should lose a fight to it. */
    public void announce(String title, String subtitle, Sound sound, float pitch) {
        Title.Times times = Title.Times.times(Duration.ofMillis(250), Duration.ofSeconds(2), Duration.ofMillis(250));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(Component.text(title + " " + subtitle));
            if (combatTracker.isInCombat(p)) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 0.6f, 0.8f);
                continue;
            }
            p.showTitle(Title.title(Component.text(title), Component.text(subtitle), times));
            p.playSound(p.getLocation(), sound, 1.0f, pitch);
        }
    }

    /**
     * Tag an ItemStack with the owner's UUID so when it is dropped it can be protected.
     */
    public void tagItemStackOwner(org.bukkit.inventory.ItemStack stack, UUID owner) {
        if (stack == null || owner == null) return;
        if (!stack.hasItemMeta()) stack.setItemMeta(stack.getItemMeta());
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, owner.toString());
        stack.setItemMeta(meta);
    }

    public NamespacedKey getOwnerKey() {
        return ownerKey;
    }

    /** The item this player has boosted, or null. A boost only counts for the player's own rolls. */
    public Material getPlayerBoost(UUID player) {
        return playerBoosts.get(player);
    }

    /** Boosts an item for this player, replacing their previous boost. Null removes it. */
    public void setPlayerBoost(UUID player, Material mat) {
        if (mat == null) {
            playerBoosts.remove(player);
        } else {
            playerBoosts.put(player, mat);
        }
    }

    /** Rolls an item for this player. Lucky players get the rarer one of two, or their boosted item if it is one of them. */
    public Material rollItem(Player player) {
        Material first = rollOnce(player);
        if (first == null || !luckyPlayers.contains(player.getName().toLowerCase(java.util.Locale.ROOT))) return first;
        Material second = rollOnce(player), boost = getPlayerBoost(player.getUniqueId());
        if (first == boost || second == boost) return boost;
        return Rarity.of(second).compareTo(Rarity.of(first)) > 0 ? second : first;
    }

    /** Every item is equally likely, the boosted one BOOST_FACTOR times as likely. */
    private Material rollOnce(Player player) {
        // An elytra is only given once per game, so it can't come up again
        boolean noElytra = hasReceivedElytra(player.getUniqueId());
        List<Material> items = noElytra ? allowedItems.stream().filter(m -> m != Material.ELYTRA).toList() : allowedItems;
        if (items.isEmpty()) return null;
        Material boost = getPlayerBoost(player.getUniqueId());
        int extra = items.contains(boost) ? BOOST_FACTOR - 1 : 0;
        int roll = random.nextInt(items.size() + extra);
        return roll < items.size() ? items.get(roll) : boost;
    }

    // Win tracking for scoreboard
    public void addWin(UUID player) {
        if (player == null) return;
        roundWins.put(player, roundWins.getOrDefault(player, 0) + 1);
        // update persistent totals
        totalWins.put(player, totalWins.getOrDefault(player, 0) + 1);
        savePersistentScores();
    }

    public void addLoss(UUID player) {
        if (player == null) return;
        totalLosses.put(player, totalLosses.getOrDefault(player, 0) + 1);
        savePersistentScores();
    }

    /** Everyone with a recorded win or loss, most wins first. */
    public List<UUID> getTopPlayers(int limit) {
        java.util.Set<UUID> known = new java.util.HashSet<>(totalWins.keySet());
        known.addAll(totalLosses.keySet());
        return known.stream()
                .sorted(java.util.Comparator.comparingInt((UUID id) -> getTotalWins(id)).reversed()
                        .thenComparingInt(this::getTotalLosses))
                .limit(limit).toList();
    }

    public int getTotalWins(UUID player) {
        return totalWins.getOrDefault(player, 0);
    }

    public int getTotalLosses(UUID player) {
        return totalLosses.getOrDefault(player, 0);
    }

    public int getWins(UUID player) {
        return roundWins.getOrDefault(player, 0);
    }

    public Map<UUID, Integer> getRoundWinsMap() {
        return roundWins;
    }

    public void resetRoundStats() {
        roundWins.clear();
        // Someone in the lobby chose their boost for the next round, so they keep it
        playerBoosts.keySet().removeIf(id -> {
            Player player = Bukkit.getPlayer(id);
            return player == null || !lobbyManager.isInLobby(player);
        });
        // Clear elytra recipients for new round
        elytraRecipients.clear();
    }

    /**
     * Check if a player has already received elytra in the current game.
     */
    public boolean hasReceivedElytra(UUID playerUUID) {
        return elytraRecipients.contains(playerUUID);
    }

    /**
     * Mark a player as having received elytra in the current game.
     */
    public void markElytraReceived(UUID playerUUID) {
        elytraRecipients.add(playerUUID);
    }

    // Countdown control for actionbar timer
    public void startCountdown(int seconds) {
        nextDropSeconds.set(seconds);
        if (countdownTask != null) countdownTask.cancel();
        countdownTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            int s = nextDropSeconds.getAndDecrement();
            if (s < 0) {
                nextDropSeconds.set(0);
                return;
            }
            String msg = "§eNext item in: §f" + s + "s";
            for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
                p.sendActionBar(Component.text(combatTracker.isInCombat(p) ? msg + "  §c⚔ In combat" : msg));
            }
        }, 0L, 20L);
    }

    public void resetCountdown() {
        nextDropSeconds.set((int)(itemIntervalTicks / 20L));
    }

    public void stopCountdown() {
        if (countdownTask != null) countdownTask.cancel();
        countdownTask = null;
        nextDropSeconds.set(0);
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
            p.sendActionBar(Component.text(""));
        }
    }

    public void stopScoreboardTask() {
        if (scoreboardTask != null) scoreboardTask.cancel();
        scoreboardTask = null;
        // Reset player scoreboards to main server board
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    /**
     * Load persistent scores from plugin data folder (scores.txt).
     * Format: uuid|wins|losses per line
     */
    private void loadPersistentScores() {
        File f = new File(getDataFolder(), "scores.txt");
        if (!f.exists()) return;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\\|", -1);
                if (parts.length < 3) continue;
                try {
                    UUID id = UUID.fromString(parts[0]);
                    int w = Integer.parseInt(parts[1]);
                    int l = Integer.parseInt(parts[2]);
                    if (w > 0) totalWins.put(id, w);
                    if (l > 0) totalLosses.put(id, l);
                } catch (Exception e) {
                    getLogger().warning("Invalid line in scores.txt: " + line);
                }
            }
        } catch (IOException e) {
            getLogger().severe("Failed to read scores.txt: " + e.getMessage());
        }
    }

    /**
     * Save persistent scores to plugin data folder (scores.txt).
     */
    private synchronized void savePersistentScores() {
        File f = new File(getDataFolder(), "scores.txt");
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(f))) {
            // header
            bw.write("# UUID|wins|losses"); bw.newLine();
            for (UUID id : totalWins.keySet()) {
                int w = totalWins.getOrDefault(id, 0);
                int l = totalLosses.getOrDefault(id, 0);
                bw.write(id.toString() + "|" + w + "|" + l);
                bw.newLine();
            }
            // ensure we also write any players that have losses but no wins
            for (UUID id : totalLosses.keySet()) {
                if (totalWins.containsKey(id)) continue;
                int w = totalWins.getOrDefault(id, 0);
                int l = totalLosses.getOrDefault(id, 0);
                bw.write(id.toString() + "|" + w + "|" + l);
                bw.newLine();
            }
        } catch (IOException e) {
            getLogger().severe("Failed to write scores.txt: " + e.getMessage());
        }
    }

    /**
     * Revoke all advancements for every online player so each round starts fresh.
     */
    public void resetAllAdvancements() {
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
            java.util.Iterator<org.bukkit.advancement.Advancement> it = Bukkit.advancementIterator();
            while (it.hasNext()) {
                org.bukkit.advancement.Advancement adv = it.next();
                org.bukkit.advancement.AdvancementProgress progress = p.getAdvancementProgress(adv);
                for (String criteria : progress.getAwardedCriteria()) {
                    progress.revokeCriteria(criteria);
                }
            }
        }
        getLogger().info("Reset all advancements for all online players.");
    }
}
