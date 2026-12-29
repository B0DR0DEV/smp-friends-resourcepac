# RulexSMP Core 1.1.0

Paper 1.21.11 / Java 21.

## Included
- SQLite-backed balances and quest progress.
- Existing right-side server sidebar remains unchanged.
- Permanent top-left quest card rendered by BetterHud (no client-side Fabric/Forge mod).
- Card reads the active quest, its item icon, progress, target and reward from RulexSMP.
- Shop, quests, upgrader and balance commands.

## Required server plugins
1. RulexSMP Core 1.1.0 (this JAR).
2. PlaceholderAPI 2.11.6 or newer.
3. BetterHud 1.14.1 or newer compatible with Paper 1.21.11.

BetterHud 1.14.1 supports Minecraft 1.21.11 and Java 21. It is a server plugin; players do not install client mods.

## Installation
1. Stop the Paper server and back up the existing `plugins/RulexSMP` folder (especially `rulexsmp.db`).
2. Replace the old RulexSMP JAR with `RulexSMP-1.1.0.jar`.
3. Put PlaceholderAPI and BetterHud into `plugins/`.
4. Upload the existing RULEX SMP V4 resource-pack ZIP into the server's `plugins/` folder and name it exactly `RULEX_SMP_Challenger_Edition_V4_1.21.11.zip`. Start the server once. RulexSMP writes the RulexSMP-themed BetterHud HUD files and PNG assets before BetterHud loads, and configures BetterHud to merge that V4 ZIP into its generated pack.
5. Check the console for `Prepared the permanent RulexSMP quest card for BetterHud.` and BetterHud resource-pack generation messages.
6. Download the generated merged ZIP from `plugins/BetterHud/build` and replace the old server resource-pack file/URL with this generated ZIP. This final pack contains both the V4 menu styling and the quest-card font/images. Do not distribute the original V4 ZIP by itself after enabling the HUD.

## BetterHud layout
The generated HUD is anchored at the upper-left corner, stays visible while a quest is active, and refreshes its progress. The card uses the same dark navy / cyan palette as the RULEX SMP resource-pack buttons. The right-side sidebar is not modified.

## Placeholders exposed by RulexSMP
- `%rulexsmp_name%`
- `%rulexsmp_progress%`
- `%rulexsmp_amount%`
- `%rulexsmp_reward%`
- `%rulexsmp_material%`
- `%rulexsmp_percent%`

## Commands
- `/balance`
- `/shop`
- `/quests`
- `/quests top`
- `/upgrader`
- `/rulesmp give <player> <coins>`
- `/rulesmp set <player> <coins>`
- `/rulesmp reload`

Build with `mvn -B clean package`. Output: `target/RulexSMP-1.1.0.jar`.
