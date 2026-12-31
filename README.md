# 🎯 McManhunt+ — Minecraft Random Item Manhunt Plugin (Vibecoded for fun)

A Paper plugin for Minecraft 26.4+ that runs a **Random Item Manhunt** game mode. Players are teleported to a brand new random world every round and receive random items on a timer — last player standing wins!

---

## ✨ Features

### 🎲 Random Item Drops
- Every configurable interval (default: 60 seconds), each surviving player receives a **random item** from a curated list of survival-friendly items.
- Players get **1 stack in their inventory + 7 stacks dropped** around them.
- Dropped items are **owner-protected** — other players can never pick up your items.
- Items are selected using a **weighted random system** that players can influence with boosts.
- **Gear comes enchanted**: every weapon, tool and armor piece rolls 1–3 random enchantments that fit it, and each dropped copy rolls its own.
- **Spears always have Lunge III** and maces always have Wind Burst I, on top of the random ones. Crafted spears and maces get them too.

### 🗺️ New World Every Round
- No world setup needed: the next random world is **created while players wait in the lobby** and **deleted after its round**.
- Everything inside the starting border is generated in the background, so there is little lag when the round starts.
- Nether and End portals are disabled during a round.
- Players spawn on a **safe surface** (no suffocation, no lava, no water).
- Each player spawns at a **random offset** within 10 blocks of the spawn point — no two players on the same block.

### 🏟️ Lobby System
- A beautiful **circular lobby platform** is auto-built at the overworld spawn with:
  - Gradient floor (quartz → concrete → cyan terracotta)
  - Glass border walls
  - Central beacon with beam
  - Corner pillars with sea lanterns
  - Soul lantern ring
  - Info sign
- Players are kept in the lobby (Adventure mode) until a game starts.
- **PvP is disabled** in the lobby.

### 🌍 World Border
- Game worlds start with a **1500×1500 border** centered on spawn.
- Border **shrinks by 100 blocks every minute**, hard-stopping at **500×500**.
- **10-second warning** with a bright red title and sound before each shrink.
- Live countdown displayed on the actionbar during the final 10 seconds.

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
| `/boostitem <MATERIAL>` | Boost an item's drop probability by 5% (one boost per player) |
| `/track <player>` | Track a player with compass + boss bar |
| `/track stop` | Stop tracking |
| `/mhdebug` | Show debug info (world, coords, gamemode, world border) |

---

## 📁 Project Structure

```
src/main/
├── java/me/shamgar/
│   ├── McManhunt.java              # Main plugin class — item loading, scoring, border shrink
│   ├── ArenaManager.java           # Creates, pre-generates and deletes the world of each round
│   ├── LobbyManager.java           # Lobby building, event handling (death, PvP, drops, pickups)
│   ├── commands/
│   │   ├── RandomItemCommand.java       # /randomitem — starts/stops the game
│   │   ├── RandomItemTimerCommand.java  # /randomitemtimer — adjusts drop interval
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
   - Build the lobby automatically
   - Create and generate the first world in the background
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

