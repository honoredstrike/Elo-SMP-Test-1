# RankedSMP

Elo-ranked SMP plugin for **Paper 1.21.11** (Java 21).

## Build

You need Java 21 installed. From this folder:

- Windows: `gradlew.bat build`
- Mac/Linux: `./gradlew build`

The plugin jar appears in `build/libs/RankedSMP-1.0.0.jar`. Put it in your server's `plugins` folder and restart.
All settings are in `plugins/RankedSMP/config.yml` after the first start (`/rsa reload` to apply changes).

## Commands

| Command | Who | What |
|---|---|---|
| `/elo [player]` | everyone | Elo, rank, leaderboard spot, fights |
| `/leaderboard` (`/lb`, `/top`) | everyone | Top 10 |
| `/backpack` (`/bp`) | top 5 | Open the backpack |
| `/rsa setelo <player> <n>` / `addelo` | ops | Change Elo |
| `/rsa respin <player>` | ops | Redo the first-join rank spin |
| `/rsa bounty start\|stop\|status` | ops | Control the Bounty Hunter event |
| `/rsa season reset\|info` | ops | End the season now, or see time left |
| `/rsa reload` | ops | Reload config |

Permissions: `rankedsmp.admin` and `rankedsmp.bypass.teleport` (both default to op).

## Features

- First join: welcome title, rules, slot-machine rank spin (Unranked 50%, Coal 25%, Copper 15%, Iron 10%), 30 min protection.
- Elo: K 32 (48 for the first 10 fights), PvP kills only, Elo split by damage in the last 15 s, floor 100.
- Ore ranks: Unranked → Coal → Copper → Iron → Gold → Redstone → Emerald → Diamond → Netherite. Shown in chat and tab.
- Top 3 swap: kill someone in the top 3 who's ranked above you and you trade Elo with them.
- Perks: #1 20 hearts and glows near players, #2/#3 15 hearts. Backpack 27/18/18/9/9 slots, locked (items kept) outside the top 5.
- Bounty Hunter: random target every 2–3 h (5+ players), live coordinates in the boss bar, double Elo, survival bonus +10 per kill (cap 50).
- Combat tag 20 s: no elytra, firework boosting, riptide or ender pearls. Logging out while tagged kills you.
- No teleport commands (`/home`, `/spawn`, `/tpa`, `/warp`...).
- Max 4 totems in inventory + backpack. Shulker boxes and ender chest don't count.
- Spear Lunge: 3 uses every 30 s.
- Anti-abuse: 1 h same-victim cooldown, same-IP blocking, 24 h swap cooldown per pair.
- Netherite decay (10/day after 3 days offline, never below 1500). 6-week seasons pull Elo halfway back to 800; top 3 get a ★ badge.

## Test these in-game first

- **Spear Lunge limit**: spears are new in 1.21.11. The limiter counts swings/attacks with a Lunge-enchanted item and stops the dash when over the limit. Check that it catches every lunge.
- **Riptide**: blocked by stopping the trident charge; a backup cancels the launch movement.
- **Combat logging**: the player is killed as they log out; check that items drop and Elo goes to the attacker.

Data is stored in `plugins/RankedSMP/data.db` (SQLite).
