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
- Every item is equally likely, except for the one you boosted.
- **Rolls are animated**: items scroll by at the top of your screen at 120 frames per second, slow down and stop on yours.
- **Every kind of item has its own sound**, richer for better items, and the **effects match the rarity** (common, uncommon, rare, epic, legendary). Armor, weapons and tools have their own effects in the color of their material. A **mace** or an **elytra** gets a huge one that the whole server sees, and a mace also starts music for everyone.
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
- It shrinks once a minute, always with a **10-second warning** and as a **smooth movement**, never a jump:

  | Minute | 0 | 1 | 2 | 3 | 4 | 5 | 6 |
  |---|---|---|---|---|---|---|---|
  | Shrinks to | (1500) | 1000 | 500 | 400 | 300 | 200 | 100 |

- At **100×100** the whole border **starts moving**: it drifts at 2.5 blocks per second toward random spots, so you have to keep up. It never leaves the original 1500×1500 area.
- The sidebar shows what the border is doing and the current height limit.

### ⛰️ Height Limit
- With the border, the **maximum height comes down** too. It is measured from the highest natural ground inside the border, so standing on a mountain is always allowed:

  | Border | 1500 | 1000 | 500 | 400 | 300 | 200 | 100 |
  |---|---|---|---|---|---|---|---|
  | Blocks above the highest ground | no limit | 60 | 40 | 32 | 24 | 18 | 12 |

- Above it you get a warning, and after 3 seconds **damage that armor doesn't stop**. Blocks can't be placed above it.

### ⚔️ Combat
- Item rolls keep running during a fight, but whoever is **fighting** (until 10 seconds after the last hit), aiming, badly hurt, burning, falling or flying gets the item **without the big effects** around them.
- During a fight, border warnings are small and there are no big titles.
- Sneaking or invisible players are not given away by the effects of their items.

### 🔥 Kill Streaks
- Kills are announced to everyone from the second one on: **Double Kill**, **Triple Kill**, **Rampage** (4) and **Unstoppable** (5 or more). They count for the whole round.
- The player with the most kills (at least 2) **glows** and can be seen through walls, until they die or someone overtakes them.
- When only **two players** (or teams) are left, everyone is told, and the next hit starts the final song.

### 📦 Supply Drops
- Every **3 minutes** a chest floats down on a **hot air balloon** near the middle of the border, with **3 epic or legendary items** in it. The first one to get there can take everything.
- It is announced **30 seconds** before with its coordinates. A **beam of light** and a golden mark on the **locator bar** show the place until someone opens the chest.
- One hit from an arrow or another projectile **pops the balloon**, and the chest falls to the ground right away. This only works once the place is inside the border.
- It always lands **inside the border**, also while the border moves: the place is where the border will be by then.

### 💀 Death & Spectating
- When a player dies, they become a **spectator** in the game world so they can watch the remaining players.
- A **player and their bot teammate** are one team: they can't hurt each other, may pick up each other's items and win together. The bots come from a separate plugin, which registers them with `Teams`. The player chooses with the compass whether the bot fights, is peaceful or is off.
- Death drops are **protected** — other players cannot pick up a dead player's items.
- When only **1 player remains**, also because the others left, they win! The game announces the winner and returns everyone to the lobby.
- **Block and mob drops are disabled** during the game to keep focus on random items. Mobs still give experience.

### 🏆 Persistent Leaderboard
- Wins and losses are tracked in `scores.txt` inside the plugin data folder.
- A **sidebar scoreboard** displays all known players with their win/loss record.
- Stats **persist across server restarts**.

### 🧭 Player Tracker
- Everyone starts the round with a **tracking compass**. Right-click it and pick a player's head to track them. `/track <player>` works too.
- A **boss bar** shows the tracked player's name, distance, and color-coded proximity:
  - 🔴 Red: < 50 blocks
  - 🟡 Yellow: < 150 blocks
  - 🔵 Blue: > 150 blocks

### ⚡ Item Boosting
- Open the boost menu with the item in the lobby hotbar or `/boostitem`. It works like the creative inventory: **category tabs** and a **search**, but only with the items of this game.
- Your boosted item is **10 times as likely** in your own rolls. It doesn't affect other players.
- You have **one boost**. Choosing another item moves it there. Boosts are cleared after each round.

### 📦 Resource Pack
- Players are offered a small resource pack when they join, sent through the normal Minecraft port, so no extra port is needed. It makes the item rolls bigger and smoother, and it has the music if there is any.
- It's optional: without it the rolls are a bit smaller, and music discs play instead of the songs.
- **Slow computers**: the effects respect the *Particles* video setting. *Decreased* gets a third of them, *Minimal* none.

### 🎵 Battle Music (optional)
- Whoever gets a **mace** or a **netherite sword** starts its song for the whole server. When a player is **hit** with one, everyone hears a random short part instead.
- With only **two players** or teams left, just the final song plays: any hit starts it, it plays to the end, and after 30 seconds of silence the next hit starts it again.
- There is never more than one song at a time: hits don't interrupt or restart anything, and stay silent until 30 seconds after the last music. A new mace replaces the song of a sword, but not the other way round.
- Put songs you have the rights to into `plugins/McManhuntPlus/music/` as Ogg Vorbis files. The names say when they play and who gets the credit in the chat. With several songs for the same occasion one is picked at random:

  | File name | Plays |
  |---|---|
  | `mace - Artist - Title.ogg` | the song, or just its best part (e.g. 30 seconds), when someone gets a mace |
  | `mace hit 1 - Artist - Title.ogg`, `mace hit 2 - ...` | the short parts (e.g. 15 seconds), when someone is hit with a mace |
  | `sword - Artist - Title.ogg`, `sword hit 1 - ...` | the same for netherite swords |
  | `final - Artist - Title.ogg` | the song for the last two players |

- An older `mace_music.ogg` has to be moved there and renamed. The songs become part of the resource pack. Without files, built-in music discs play. The songs are **not** part of this repository.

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
| `/clearmusic` | Stop the music and the silence after it (operators, for testing) |
| `/manhunt` | Admin menu: start or stop the round and set the item timer (operators) |
| `/boostitem` | Open the boost menu (`/boostitem <MATERIAL>` boosts directly) |
| `/track` | Open the tracking menu (`/track <player>` tracks directly) |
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
│   ├── HeightLimit.java            # Shrinking maximum height
│   ├── CombatTracker.java          # Knows who is fighting or in trouble
│   ├── Teams.java                  # Players with a bot teammate
│   ├── KillStreaks.java            # Kill announcements, and the leader who glows
│   ├── SupplyDrops.java            # Chests that come down from the sky
│   ├── Balloon.java                # The balloon that carries them
│   ├── LobbyManager.java           # Lobby rules and event handling (death, PvP, drops, pickups)
│   ├── LobbyIsland.java            # Builds the floating island
│   ├── LobbyExtras.java            # Holograms and spinning item display
│   ├── LobbyParkour.java           # Parkour course around the island
│   ├── ItemRoll.java               # Scrolling item animation
│   ├── ItemSprites.java            # Icons for the animation
│   ├── RollFont.java               # Font for the animation, part of the resource pack
│   ├── ServerPack.java             # Builds the resource pack and sends it to players
│   ├── Rarity.java                 # Rarity of every item
│   ├── RevealEffects.java          # Effects when an item is handed out
│   ├── ItemSounds.java             # Sounds for every kind of item
│   ├── BattleMusic.java            # Music for maces, netherite swords and the last two players
│   ├── menu/                       # Boost, tracking and admin menus, lobby hotbar items
│   ├── EnchantmentUtil.java        # Random and guaranteed enchantments
│   ├── CraftingListener.java       # Enchantments on crafted spears and maces
│   ├── commands/
│   │   ├── RandomItemCommand.java       # /randomitem — starts/stops the game
│   │   ├── RandomItemTimerCommand.java  # /randomitemtimer — adjusts drop interval
│   │   ├── GiveItemCommand.java         # /giveitem — one real drop of a chosen item
│   │   ├── BoostItemCommand.java        # /boostitem — opens the boost menu
│   │   ├── TrackCommand.java            # /track — opens the tracking menu
│   │   ├── DebugCommand.java            # /mhdebug — debug info
│   │   └── ManhuntCommand.java          # /manhunt — opens the admin menu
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

