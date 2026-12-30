# Linked Companions

**English** | [简体中文](README.md)

> A Minecraft survival mod where you forge a bond with companions — a fox and a wolf — and fight side by side in a merged form.

> Minecraft 1.20.1 · Forge 47.x / Fabric · Required on both client and server

---

## Table of contents

- [What this is](#what-this-is)
- [Feature overview](#feature-overview)
- [Gameplay in detail](#gameplay-in-detail)
- [Key bindings](#key-bindings)
- [Panel tabs](#panel-tabs)
- [Installation](#installation)
- [Command reference](#command-reference)
- [Optional mods and compatibility](#optional-mods-and-compatibility)
- [Config files](#config-files)
- [Building from source](#building-from-source)
- [Forge vs Fabric](#forge-vs-fabric)
- [Troubleshooting](#troubleshooting)
- [Version status](#version-status)
- [Known limitations](#known-limitations)
- [Terms of use](#terms-of-use)
- [License and credits](#license-and-credits)

---

## What this is

Linked Companions is a survival mod built around the idea of a bond between a player and a companion.

Once linked, the player can enter **merged form**: the player keeps full control, the companion fights beside them as a standalone model, and the two share one set of skills and buffs. The companion takes a lethal hit in the player's place and then starts a revive countdown; if the player takes another lethal hit, they go down and can wait for a teammate to revive them or give up and respawn.

This is not "one extra pet". The mod ships with a whole gameplay skeleton:

- An **armor plate** system that runs separately from vanilla armor
- A **radiation dimension** that can be regenerated endlessly, with a four-stage radiation state machine
- Four **radio quest** types with team-wide sharing and vote-to-cancel
- A **coin economy** with two shop shelves
- **Inscription** progression, a rebuilt status bar, a custom chat panel and a music player
- Integration layers for guns, maps, player models and horror mods

There are two linkable companions for now: the **Nine-Tailed Fox** and the **Frostwind Wolf**. Each has its own skills, model and positioning logic, and you can swap which one is active at any time.

---

## Feature overview

| Module | In one line |
|---|---|
| Link / merge | One key toggles merged form; four skill categories, separate model, shared buffs |
| Body-block and downed | Companion dies in your place → companion countdown; you die again → downed, waiting for rescue |
| Armor plate | 450 points, resolved separately from health, break sound and recovery rules |
| Radiation zone | Own dimension, rotating districts, four-stage state machine, evacuation points, double bounty |
| Quest chain | Capture / hunt / deliver / sabotage, team-shared progress, 60% vote to cancel |
| Squad | Configurable cap, friendly fire off on creation, offline removal, automatic leader handover |
| Economy | Kills pay by health pool, hits pay coins; two shelves priced by item ID |
| Inscription | 12 levels, 2×7 panel, 6 status slots plus an overflow slot |
| Horror compatibility | Built-in horror entity list, behavior learning, karma field, blackout hookup |
| Guns | TaCZ magazines isolated per item, upgraded guns hurt special mobs, explosive ammo |
| Chat / music | Custom chat panel, radio / local / NetEase Cloud Music sources |

---

## Gameplay in detail

### 1. Linking and merging

Press **J** to link or unlink. In merged form the companion's model is attached to the player, player controls stay unchanged, and skills, armor plate and passives all apply at once.

There are six skills in the pool. Hold the panel's **Skills** tab to switch what is equipped — **no extra keybinding is used**:

| Form | Skill pool |
|---|---|
| Ice form | Chant / Blizzard / Ice Spike / Blizzard Field (60 s cooldown, radius 110, 35 s duration) |
| Purple Night | Chant / Ice Spike / Lightning Strike / Lightning Field (90 s cooldown, radius 110, 30 s duration) |
| Frostwind Wolf | Ice Blade / Tail Sweep / Whirlwind Blades / Frost Wolf Summon / Ultimate (giant wolf from the sky) |

Skills do not need a command to activate: hold the panel's skill tab for **2 seconds** with level 100 to equip it, releasing early cancels (the server counts 40 ticks to avoid mis-taps).

### 2. Companion: body-block, downed state, revive countdown

- On a lethal hit in merged form, the **companion dies first**, then the player's downed check runs. Unmerging does not restore "the health you had before linking" — it refills outright and corrects over a short window.
- After the companion falls, its own revive countdown starts; both companions share the same countdown logic. When the player respawns vanilla-style, the companion comes back too.
- If the player truly dies, the active companion also falls and runs the normal countdown — it is **not** simply stowed away.
- Pet stowage: the companion is recalled on death and auto-stowed for spectators; re-entering the world rebuilds it from UUID plus a save snapshot, so duplicates never appear.
- In pet form you can right-click your own Frostwind Wolf to ride it (single seat). In merged form only squad members can ride.

### 3. Armor plate

- Cap of **450 points**, absorbs damage before health and is resolved separately from it.
- Breaking has its own sound; after breaking it recovers by level and regenerates gradually out of combat.
- After respawn the HUD re-pushes three times so a fake "armor 0/450" reading never shows.
- Log keys `[护甲] 重生补推` and `[护甲自检]` help diagnose "health dropped but the plate did not move".

### 4. Radiation zone (`/jiuwei rad`)

A separate dimension. You drop in above a random street at Y464 with the parachute opening automatically.

**Four-stage state machine**

| Stage | Length | Notes |
|---|---|---|
| Quiet | 0–30 min (random) | Safe, normal looting |
| Radiation spread | 15 min | Radius advances R50 → 560 |
| Global radiation | 10 min | Evacuation points closed |
| Recession | 10 min | Evacuation points all relocate |

**Erosion order**: helmet filter time → protection pool (300 s cap) → armor −5/s → health −2/s.

**Other rules**

- Evacuation points: at least 4 green markers; closed while radiation is global; relocated during recession. You must press **F** with your crosshair on the point.
- Bounty: kills inside the radiation dimension are worth **2×** base value.
- Entry gate: solo, right-click a purple beacon or press F with the crosshair on it, 10 s countdown; in a squad everyone must confirm within 30 s, and a timeout or any cancellation voids the entry.
- `/jiuwei rad newmap` voids the current map, advances the round by one, and the next entry is an all-new district.

### 5. Quest chain (`/jiuwei quest`)

Four radio quest types — **capture / hunt / deliver / sabotage** — plus one "red-dress senior" quest.

- Sabotage requires planting C4 at three points at the same time.
- Progress is shared across the squad.
- Cancelling is a vote: solo cancels directly; in a squad it needs **60%** agreement (2 players = 2/2, 3 = 2/3, 4 = 3/4). Voting again retracts your vote.
- Quest cards appear in three places: the top-right HUD, the left side when the inventory is open, and inside the bag panel (Forge only).

### 6. Squad (`/jiuwei squad`)

- Cap defaults to 4, changeable with `/jiuwei squad max <1-64>` (written to `config/jiuwei-squad-max.txt`).
- Implemented as a vanilla scoreboard team named `jw_<leader>`, so it survives restarts.
- **Friendly fire is disabled the moment a squad is created.** Every damage path in the mod is filtered, with four extra fallbacks on top.
- Members who disconnect get a 30 s warning and are removed at 60 s; if the leader disconnects or leaves, leadership passes to an online member automatically.
- A squad of one is not auto-disbanded (only hidden in the display).

### 7. Economy and shops

- Kills pay by health pool, hits pay coins; check with `/jiuwei money`.
- Two shelves, no commands needed — just click the buttons:

| Shelf | Goods |
|---|---|
| Supply soldier (radiation dimension) | Free protection-pool refill (60 s cooldown) + ammo resupply; normal helmet 4500 / advanced 8000 / anti-rad pills ×4 4000 |
| Nine-Tailed Fox (Shift+right-click your own companion) | Normal helmet 5000 / advanced 15000 / anti-rad pills ×3 3000 / full anti-rad refill 1500 (40 s cooldown) |

- The panel shop has a "☢ Radiation supply" sub-page and an enchant book page at the bottom: anti-poison I–IV 3000 / 6000 / 10000 / 15000, anti-poison repair I/II 5000 / 8000.
- Pet-form shortcut: single-click F with the crosshair on, or within 4 blocks of, your own Frostwind Wolf (a squadmate's also counts).

### 8. Inscription and status display

- 12 inscription levels in all; the panel's **Inscription** tab is 2 × 7, headed "Inscription N/13".
- Persistent status bar: square cells (20 GUI pixels), 6 per row, up to 6 rows, overflow folded into "+N".
- Inventory detail column: 122 wide against the right edge of the bag panel, one line per effect — icon + name + seconds / permanent / Lv.
- Inactive effects are not drawn; vanilla's long "icon + name + duration" strip is truly suppressed.
- While any screen is open, the chat and music panels stop drawing.

### 9. Horror entity management

- `/jiuwei horror` family: list, scan 32 blocks around, view the behavior-learning list, purge by radius, reload the list, append by modid.
- The built-in list covers ARACHNID 2.0 (including the titan python) and Ophidiophobia (the full snake apocalypse), and filters out non-monster entities.
- If an unfamiliar mob hits you, your companion "learns" it and writes it into the behavior-learning list.

### 10. Guns and projectiles

- TaCZ integration: magazines isolated per item, upgraded guns can hurt special mobs, sniper rifles can carry explosive ammo enchantment.
- Peachwood sword, talisman paper and peachwood planks form a separate melee/item line.
- Friendly-fire interception covers four entry points: watchdog extra damage, three-hit kill, explosive ammo and gun special damage — allies are always skipped.

### 11. Chat panel and music

- Press **T** for the custom chat panel: Enter sends, Tab completes / switches channel, Esc closes, ↑↓ scrolls history.
- A persistent read-only bar shows the latest 2 lines plus a playback strip.
- Three audio sources: a local folder, radio stations, and NetEase Cloud Music (you paste a web cookie).
- `/jiuwei music panel corner` docks the panel to middle-right / bottom-left / bottom-right / top-left.

### 12. Movement and deployment

- Slide (C); parachute (double-tap Space to open, press again to stow).
- Three deploy modes: vanilla (death point / bed), airdrop (fall from height with a parachute), auto (only the custom radiation dimension airdrops).
- Spawn style, pick one: village or native spawn.
- Starting kit: a random gun, one stack of ammo, 6 armor plates, a melee weapon, plus a Nine-Tailed Fox egg.

---

## Key bindings

Defaults. Change them under **Options → Controls → Key Binds → Jiuwei**.

| Key | Action |
|---|---|
| J | Link / unlink (merged form) |
| Q | Ice skill (pool slot 1, merged form only) |
| E | Form skill (pool slot 2, merged form only) |
| V | Ice Cone (pool slot 3, merged form only) |
| X | Heavy strike / ultimate (always available) |
| K | Ultimate wheel |
| F | Nine-Tailed panel; with the crosshair on a target it also handles evacuation, beacon entry, pet resupply and pickup |
| C | Slide |
| U | Killstreak loadout (Killstreaks, Forge) |
| ALT | Tactical wheel: up = invite to squad, lower-left = leave squad, lower-right = mark enemy (Forge) |
| Space | Parachute: double-tap to open, press again to stow |
| T | Chat (custom panel) |
| Shift + right-click | Your own tamed Nine-Tailed Fox = shop shelf |

---

## Panel tabs

Press **F** to open.

- **Forge (10 tabs)**: bag / outfit / weapons / shop / skills / inscription / AI dialogue / killstreak / squad / optimize
- **Fabric (8 tabs)**: bag / outfit / weapons / shop / skills / inscription / AI dialogue / optimize

The **Outfit** tab is an introduction plus passive scroll, with a switch for the active companion at the top. The **Weapons** tab has two sub-pages: forging (the vanilla anvil flow) and upgrading (iron piece plus iron ingot or fox material for +1 level).

---

## Installation

**Minecraft 1.20.1**

### Forge 47.x

1. Install Forge 47.x on the client and the server
2. Drop `linked-companions-<version>.jar` into `mods/`
3. **This build does not bundle its dependency** — install `geckolib-forge-1.20.1-4.8.6.jar` separately (GeckoLib 4.8.6, must be 4.x)

### Fabric

1. Install Fabric Loader 0.15.x plus Fabric API
2. Drop `linked-companions-fabric-<version>.jar` into `mods/`
3. If startup complains about a missing GeckoLib, add the matching-loader GeckoLib 4.8.6

> A missing dependency aborts the game at startup with an error; it never reaches the main menu.
> For single-player saves, LAN and dedicated servers, install on both sides — the mod carries server logic (entities, sync, quests, the radiation dimension).

This repository currently holds the **Forge** source only.

---

## Command reference

The full command table spans twenty-three sections; the in-repo command documentation has the rest. Common entries are below. Root command is `/jiuwei`.

### Companions and skills

| Command | Effect |
|---|---|
| `/jiuwei link` | Link / unlink (same as J) |
| `/jiuwei pet fox\|wolf\|status` | Switch the active companion / check both |
| `/jiuwei wolf spawn\|link\|status` | Summon Frostwind Wolf, toggle merged form, check status (Forge) |
| `/jiuwei wolf cast blade\|tail\|tornado\|summon\|ult` | Cast a skill directly (acceptance-test channel) |
| `/jiuwei charge [all\|q\|e\|x\|0\|1\|3]` | Fill skill charge (OP) |
| `/jiuwei skill grant\|reset <player> <skillId>` | Activate / clear a skill (OP) |
| `/jiuwei downed` | Force the downed state (tests the rescue flow) |

### Radiation zone

| Command | Effect |
|---|---|
| `/jiuwei rad` | Enter the zone (returns you to the center if already inside) |
| `/jiuwei rad leave` | Leave the zone for the overworld |
| `/jiuwei rad newmap` | Advance to the next district round (OP) |
| `/jiuwei radstatus` | Self-check dimension / pool / helmet / stage |
| `/jiuwei radenter yes\|no` | Confirm or cancel the purple-beacon squad entry |
| `/jiuwei radshop helmet\|pill` | Supply-soldier shelf |

### Quests and squads

| Command | Effect |
|---|---|
| `/jiuwei quest` | Check the status of all four quests |
| `/jiuwei quest capture\|hunt\|deliver\|sabotage` | Start one quest (OP) |
| `/jiuwei quest cancel` / `vote` | Start cancelling / cast an agreeing vote |
| `/jiuwei squad max <1-64>` | Squad cap (OP) |
| `/jiuwei squad invite <player>` | Invite a nearby player (Fabric only) |
| `/jiuwei squad kick <player>` / `leave` | Kick / leave |

### Economy and supply

| Command | Effect |
|---|---|
| `/jiuwei money` | Check coins |
| `/jiuwei money add\|set\|take <n>` / `give <player> <n>` | Add / set / deduct / transfer (OP) |
| `/jiuwei starter` | Re-issue the starting kit plus one fox egg |
| `/jiuwei supply` | Summon the peddler supply |
| `/jiuwei anvil` | Place a fox forge at your feet |
| `/jiuwei deploy [vanilla\|airdrop\|auto]` | Respawn deploy mode |
| `/jiuwei spawn [village\|default]` | Spawn style |

### Rules and integrations

| Command | Effect |
|---|---|
| `/jiuwei pvp [on\|off\|reset\|query]` | PVP master switch (OP), takes effect immediately |
| `/jiuwei chat [chatty\|normal\|quiet\|off\|status]` | Chatter level |
| `/jiuwei horror list\|scan\|learned\|purge\|reload\|add` | Horror entity management |
| `/jiuwei compat status\|autotune\|streak` | Killstreak compatibility (only with Killstreaks installed, Forge) |
| `/jiuwei ysm [push <modelId>]` / `ysm upload on\|off` | Temporary YSM model sharing and the upload gate (Forge) |
| `/jiuwei ai status\|on\|off\|url\|key\|model\|prompt\|test` | AI dialogue endpoint |
| `/jiuwei marks [on\|off\|debug]` | Unit box marking (client) |
| `/jiuwei map label\|scale\|reload` | JourneyMap labels (client, Forge) |
| `/jiuwei music ...` | Chat panel / music player (client) |

---

## Optional mods and compatibility

| Mod | Relation | Notes |
|---|---|---|
| GeckoLib 4.8.6 | **Dependency** | Model and animation library; install it manually for this build |
| TaCZ (Timeless and Classics Zero) | Integration | Guns, ammo, magazine isolation, gun upgrades |
| JourneyMap | Integration | Map label style, icons, companion position |
| YSM (Yes Steve Model) | Integration | Temporarily hides the player skin in merged form (`/jiuwei ysm push`) |
| Killstreaks | Integration | Killstreak broadcasts and reward pacing; `/jiuwei compat` auto-tunes the config |

The following are recommended for flavor only. **There is no code integration** — installing them or not does not affect the mod:

The God (except the karma field hookup), Fog Dweller, Alarmist, It's Not My Dog (Rewritten), Weeping Angels, Lost Cities.

---

## Config files

They live in `config/`. Changes take effect within 5 seconds in most cases, otherwise on restart.

| File | Purpose |
|---|---|
| `jiuwei-squad.txt` | Squad whitelist, one player name per line |
| `jiuwei-squad-max.txt` | Squad size cap |
| `jiuwei-gun-drop.txt` | Gun drop chance |
| `jiuwei-streak-slots.txt` | Killstreak reward slots (Forge) |
| `jiuwei-horror.txt` / `jiuwei-horror-learned.txt` | Extra horror entity list / behavior-learning list (auto-written) |
| `jiuwei-ai.properties` | AI dialogue endpoint |
| `jiuwei-chat.properties` | Chatter level |
| `jiuwei-evac.properties` | Emergency evacuation settings |
| `jiuwei-memory.txt` | Memory optimization |
| `jiuwei/music.json`, `jiuwei/radio-bad.txt`, `jiuwei/music/` | Audio sources, bad-station list, local music folder |
| `yes_steve_model/custom/`, `auth/`, `jiuwei_share/` | YSM local models / server takeover / share markers |

Client display options (Forge uses `jiuwei-client.toml`): `marksHud`, `marksHudFollowJourneyMap`, `marksHudScaleGuard`, `inventoryEffectsScroll`.

---

## Building from source

JDK 17 is required. **Before you start, drop three third-party jars into `libs/`** — they are large and each carries its own licence, so they are not shipped with the repository:

| File to place in `libs/` | Where it comes from |
|---|---|
| `geckolib-forge-1.20.1-4.8.6.jar` | GeckoLib 4.8.6 (Forge / 1.20.1) from CurseForge or Modrinth — that is already the file name. It gets embedded into the built jar, so the version must match `geckolib_version` in `gradle.properties` |
| `journeymap-api-forge-1.20.1-2.0.0.jar` | JourneyMap API (1.20.1 / 2.0.0), from the official JourneyMap maven repository or the "JourneyMap API" CurseForge project page |
| `tacz-forge-1.20.1-1.2.0-hotfix.jar` | Timeless and Classics Zero (1.20.1 Forge / 1.2.0-hotfix) — **rename the download** to exactly this |

The two files under `libs/spi/` are already in the repository; nothing to prepare there.

Then build:

```bash
# Forge (the source is at this repository's root)
./gradlew build
```

The artifact lands in `build/libs/`. The mod version is `mod_version` in `gradle.properties`. A missing jar fails at compile time or in the `jarJar` step — it does not silently "succeed".

---

## Forge vs Fabric

**Both sides**: the whole radiation zone, the quest chain (with squad sharing and voting), wallet, deploy/spawn/supply, skill charging and zone skills, chatter, horror entities, AI dialogue, the fox and wolf bodies with armor plates, friendly-fire interception, the forge, throwables, peachwood sword and talisman paper, inscription, the rebuilt status display, chat panel and music, PVP master switch.

**Forge only**: `/jiuwei ysm`, `/jiuwei skill`, `/jiuwei wolf` (with cast), `/jiuwei pet`, `/jiuwei compat`, `/jiuwei marks`, `/jiuwei map`, the ALT tactical wheel, teammate blue outlines, squad ping markers, the panel's killstreak and squad tabs.

**Fabric only**: `/jiuwei squad invite <player>`.

**Different implementation, same gameplay**: inventory effect takeover (Forge via `ScreenEvent`, Fabric via `ScreenEvents`), status bar toggles (Forge via `ForgeConfigSpec`, Fabric via class constants).

**Still missing on Fabric**: the panel squad tab, ALT wheel, the killstreak compatibility layer, YSM sharing.

---

## Troubleshooting

Search the log for these keys:

| Key | Problem it points at |
|---|---|
| `[挡刀]` | Unmerge completed / body-block / refill correction |
| `[护甲] 重生补推` | Armor display after respawn |
| `[复活]` | Countdown start, tick down, completion |
| `[霜风狼跟随]`, `[九尾跟随]` | Following, cross-dimension transport, exception recovery |
| `[护甲自检]` | Health dropping but the armor plate not moving |
| `[队伍自检]` | Whether friendly-fire interception is active |
| `[辐射预载]`, `[空投]`, `[伞]` | Landing chunks, descent progress, parachute open/stow |
| `[界面守卫]` | UI state of `/jiuwei screen` |

Developer self-test flags (not needed for normal play): `-Djiuwei.selftest=anvil`, `-Djiuwei.throwtest=true`, `-Djiuwei.bagshot=true`, `-Djiuwei.icecanary=true`, `-Djiuwei.pushtest=true`.

---

## Version status

- The source in this repository is **0.7.1** for Forge; the Fabric project is at 0.6.75.
- The repository holds the **Forge** project only. The jar name is `linked-companions-<version>.jar`.
- **GeckoLib is not bundled**, so install the dependency separately; a Fabric build that complains about it needs the same fix.
- Highlights of recent versions: 0.6.66 fixed companions multiplying after re-entering a world, 0.6.67 fixed workbench and furnace failing to open (missing `crafting`/`furnace` constructors in the client screen registry).
- 0.7.1 removes the experimental first-person form arms; in merged form the first-person view is now whatever your player-render mod (e.g. YSM) leaves, which can be bare hands.

---

## Known limitations

- Horror mods get "detect and adapt" treatment; full feature interop is not guaranteed.
- Rules around friendly fire, PVP and squad ownership shift with versions — read the command documentation's rules section before playing online.
- The Fabric side has no YSM sharing, killstreak compatibility layer or ALT wheel; use the Forge side for those.
- Some models and sounds are still being polished; what ships in the jar is what you get.

---

## Terms of use

The project is open source: you may read, learn from, modify, build on and redistribute it. Two things are **strictly forbidden**, and the author does not consent to them:

- **No redevelopment that produces gore or violent content.** Do not use this project (code, models, textures, sounds, gameplay framework) as a base for anything blood-soaked, violent, snuff-like or shock-value oriented, and do not put it into a modpack that sells itself on that content.
- **No use by "Fenshu AI" (焚书 AI).** Fenshu AI may not use this project's code, assets or art, and may not produce derived works from it.

Full text: [使用范围.md](使用范围.md) (Chinese) — an English copy of the same terms is included at the end of that file.

---

## License and credits

Apart from the two prohibitions listed under Terms of use, see `LICENSE.txt` in this repository (source code under LGPL 2.1, with `assets/jiuwei` art handled separately). A Chinese-language guide to the licensing is in [许可说明.md](许可说明.md).

<img width="1280" height="720" alt="spawn selection screen" src="https://github.com/user-attachments/assets/6179175b-4660-46cf-a6fc-03699b13e207" />

<img width="1280" height="720" alt="shop main screen" src="https://github.com/user-attachments/assets/e7ea40a7-0ec3-4b5c-9253-f309c209bf3b" />
