# RulexSMP Core 1.2.0 — Winter Update

Paper 1.21.11 / Java 21.

This branch prepares the 1.2.0 release track. The full hybrid economy and winter-event feature work is tracked in [WINTER_UPDATE_PLAN.md](../WINTER_UPDATE_PLAN.md).

## Data safety
Keep the existing `plugins/RulexSMP/rulexsmp.db` file. Do not delete the plugin data folder or reset the survival world. Back up the database, plugin folder, and world folders before any production upgrade.

## Existing features retained
- SQLite-backed balances and quest progress.
- Server shop, quests, upgrader and balance commands.
- BetterHud quest-card integration and PlaceholderAPI placeholders.

## Build
```bash
mvn -B clean package
```
Output: `target/RulexSMP-1.2.0.jar`.

The build/version metadata is not proof that the full Winter Update features are implemented. Use the staging and delivery gates in the plan before deploying.
