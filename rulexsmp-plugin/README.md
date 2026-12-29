# RulexSMP

Paper plugin for Minecraft 1.21.11 / Java 21.

## Features
- SQLite-backed player coin balances.
- Sidebar with RULEX SMP branding, player name and balance.
- Rotating quest progress in the action bar.
- Configurable quest definitions and shop catalog.
- /balance, /shop, /quests, /quests top.
- /rulesmp give, /rulesmp set, /rulesmp reload.
- Purchase checks for funds and inventory capacity.

## Build
`mvn clean package`

Output: `target/RulexSMP-1.0.0.jar`

## Install
Put the JAR in the Paper server's `plugins` folder and restart. Edit `plugins/RulexSMP/config.yml` to tune shop prices and quests.

Note: the shop and quest menu use vanilla inventory GUI. The scoreboard uses the standard Minecraft sidebar (not true rounded panels; that requires a client-side mod/resource-pack support).


CI build is configured in the repository root workflow.
