# 🎯 McManhunt+ — Minecraft Random Item Manhunt Plugin (Vibecoded for fun)

A Paper plugin for Minecraft 26.4+ that runs a **Random Item Manhunt** game mode. Players are teleported to a brand new random world every round and receive random items on a timer — last player standing wins!

**No maps to download or pregenerate.** The plugin generates its own maps on the fly: a new random one for every round, made in the background while everyone waits in the lobby.

---

## ✨ Features

### 🎲 Random Item Drops
- Every configurable interval (default: 60 seconds), each surviving player receives a **random item** from a curated list of survival-friendly items.
- How much you get depends on the item:

  | Item | Amount |
  |---|---|
  | Stackable items (blocks, food, materials...) | **3 stacks**: 1 in your inventory + 2 on the ground |
  | Non-stackable items (swords, tools, armor, elytra...) | **1** |
  | Potions | **2 splash potions** with the same random effect |

- If your inventory is full, the item lands at your feet.
- Dropped items are **owner-protected** — other players can never pick up your items.
- Items are selected using a **weighted random system** that players can influence with boosts.
- **Gear comes enchanted**: every weapon, tool and armor piece rolls 1–3 random enchantments that fit it.
- **Spears always have Lunge III** and maces always have Wind Burst I, on top of the random ones. Crafted spears and maces get them too.

### 🗺️ Maps Generated On The Fly
- The plugin **generates every map itself**. There is no `pregen_worlds` folder, no Chunky and no world setup.
- How it works:
  1. When the server starts, the plugin creates a new world with a random seed.
  2. It generates everything inside the 1500×1500 border in the background, from the spawn outwards. The lobby shows the progress.
  3. `/randomitem` sends everyone there. If the map is not finished yet the round still starts, but may lag a little.
  4. After the round, that world is **deleted** and the next one is generated.
- Worlds left over from a crash are cleaned up at the next start.
- Nether and End portals are disabled during a round.
- Players spawn on a **safe surface** (no suffocation, no lava, no water).
- Each player spawns at a **random offset** within 10 blocks of the spawn point — no two players on the same block.

### 🏟️ Lobby System
- A **floating sky island** is built automatically high above the overworld spawn, with cherry trees, ponds, waterfalls, glowing paths and a beacon plaza.
- **Live leaderboard** hologram with the top players' wins and losses.
- **Map status** hologram that shows how much of the next map is generated.
- **Spinning display** of random items from the drop list above the beacon.
- **Parkour course** around the island with checkpoints, a timer and best times.
- Players stay in the lobby (Adventure mode) until a game starts. Falling off puts you back.
- **No damage, PvP, hunger or mobs** in the lobby.
- The island is built once and kept after that, so your own changes to it survive restarts.

### 🌍 World Border
- Game worlds start with a **1500×1500 border** centered on spawn.
- After 1 minute (with a **10-second warning**) it **shrinks smoothly** and reaches **500×500** 10 minutes into the round.
- Then the whole border **starts moving**: it drifts at 2.5 blocks per second toward random spots, so you have to keep up. It never leaves the original 1500×1500 area.
- The sidebar shows what the border is doing.

### 💀 Death & Spectating
- When a player dies, they become a **spectator** in the game world so they can watch the remaining players.
- Death drops are **protected** — other players cannot pick up a dead player's items.
- When only **1 player remains**, they win! The game announces the winner and returns everyone to the lobby.
- **Block drops are disabled** during the game to keep focus on random items.

### 🏆 Persistent Leaderboard
- Wins and losses are tracked in `scores.txt` inside the plugin data folder.
- A **sidebar scoreboard** displays all known players with their win/loss record.
- Stats **persist across server restarts**.

### 🧭 Player Tracker
- Use `/track <player>` to get a **tracking compass** that points to another player.
- A **boss bar** shows the tracked player's name, distance, and color-coded proximity:
  - 🔴 Red: < 50 blocks
  - 🟡 Yellow: < 150 blocks
  - 🔵 Blue: > 150 blocks

### ⚡ Item Boosting
- Players can use `/boostitem <MATERIAL>` to **boost an item's drop probability by 5%**.
- Each player can only have **one active boost** at a time.
- Switching boosts removes the previous one automatically.
- Boosting the same item twice gives an error.

### 🍖 Hunger System
- Players always have **full hunger** (20 food) but **zero saturation**.
- This means health regeneration is **slow but permanent** — no fast healing from food.

### 🛡️ Grace Period
- A **10-second PvP grace period** at the start of each game prevents immediate fighting after teleport.

---

## 📋 Commands

| Command | Description |
|---|---|
| `/randomitem` | Start a new random item game (teleports players to a new world, starts item drops) |
| `/randomitem stop` | Stop the current game and return everyone to the lobby |
| `/randomitemtimer <seconds>` | Change the interval between random item drops |
| `/giveitem <MATERIAL>` | Give yourself one real drop of an item from the list (operators, for testing) |
| `/boostitem <MATERIAL>` | Boost an item's drop probability by 5% (one boost per player) |
| `/track <player>` | Track a player with compass + boss bar |
| `/track stop` | Stop tracking |
| `/mhdebug` | Show debug info (world, coords, gamemode, world border) |

---

## 📁 Project Structure

```
src/main/
├── java/me/shamgar/
│   ├── McManhunt.java              # Main plugin class — item loading, scoring
│   ├── ArenaManager.java           # Creates, pre-generates and deletes the world of each round
│   ├── BorderController.java       # Shrinks the border smoothly, then moves it around
│   ├── LobbyManager.java           # Lobby rules and event handling (death, PvP, drops, pickups)
│   ├── LobbyIsland.java            # Builds the floating island
│   ├── LobbyExtras.java            # Holograms and spinning item display
│   ├── LobbyParkour.java           # Parkour course around the island
│   ├── EnchantmentUtil.java        # Random and guaranteed enchantments
│   ├── CraftingListener.java       # Enchantments on crafted spears and maces
│   ├── commands/
│   │   ├── RandomItemCommand.java       # /randomitem — starts/stops the game
│   │   ├── RandomItemTimerCommand.java  # /randomitemtimer — adjusts drop interval
│   │   ├── GiveItemCommand.java         # /giveitem — one real drop of a chosen item
│   │   ├── BoostItemCommand.java        # /boostitem — per-player item probability boost
│   │   ├── TrackCommand.java            # /track — player tracking with compass + bossbar
│   │   ├── DebugCommand.java            # /mhdebug — debug info
│   │   └── ManhuntCommand.java          # /manhunt — placeholder
│   └── tasks/
│       ├── RandomItemTask.java          # Scheduled task that gives random items to all alive players
│       └── PlayerTrackerTask.java       # Scheduled task that updates compass + bossbar every second
└── resources/
    ├── plugin.yml                   # Plugin metadata & command registration
    └── allowed_items.txt            # Curated list of survival-friendly items (editable!)
```

---

## ⚙️ Setup

### Prerequisites
- **Paper** server running Minecraft **26.4+** (Spigot and Fabric are not supported)
- **Java 25+**
- **Maven** (for building)

### Installation

1. **Clone the repository:**
   ```bash
   git clone https://github.com/MrPlankton611/MinecraftRandomItem-Manhunt.git
   cd MinecraftRandomItem-Manhunt
   ```

2. **Build the plugin:**
   ```bash
   mvn clean package
   ```

3. **Copy the JAR** from `target/mcmanhuntplus-1.0-SNAPSHOT.jar` to your server's `plugins/` folder.

4. **Start your server** and the plugin will:
   - Build the lobby island automatically
   - Generate the first map in the background (no pregenerated worlds needed)
   - Copy `allowed_items.txt` to the plugin data folder (editable from there)

### Faster World Generation

In `config/paper-global.yml`, raise `chunk-system.worker-threads` (default: half of your CPU cores). With 8 threads on a 6-core Ryzen 5 7600X, a whole arena took about 23 seconds instead of 44.

### Customizing Items

Edit `plugins/McManhuntPlus/allowed_items.txt` on your server to add or remove items. The file uses Bukkit `Material` names, one per line. Lines starting with `#` are comments.

---

## 🔧 Building

```bash
mvn clean package
```

The compiled JAR will be at `target/mcmanhuntplus-1.0-SNAPSHOT.jar`.

---

## 📝 License

This project is open source. Feel free to modify and use it for your server!

