# RulexSMP 1.2 — WINTER UPDATE

## Product direction
RulexSMP is a hybrid survival SMP: player-driven economy and trading, supported by curated server shops, progression quests, and seasonal events. The existing survival world is preserved.

## Non-negotiable compatibility
- Do not reset or replace the survival world.
- Keep the existing SQLite database at `plugins/RulexSMP/rulexsmp.db`.
- Preserve the `players` and `quest_progress` tables and their current meanings.
- No automatic balance wipe, quest wipe, or migration that deletes player rows.
- Back up the world folders and the complete `plugins/RulexSMP` folder before deployment.
- Test against a copy of the live server and a copy of the current database first.

## Release scope

### Economy and market
- Keep the current server shop as a predictable baseline; do not make it the only way to trade.
- Add a player-to-player market with explicit listings, fixed asking prices, seller confirmation, expiry, and safe item return.
- Use persistent listing records and transactional balance/item handling. Never implement paid random crates, betting, or chance-based purchases.
- Add a configurable server tax only after balancing and testing.

### Winter event
- A limited-time event hub/area that can be built in the existing world without replacing it.
- Daily/weekly winter quests with clearly stated objectives and fixed rewards.
- Non-paid event presents/reward drops; rewards are deterministic or explicitly disclosed, never purchasable random chances.
- Event start/end timestamps and reward values are configurable.
- Event progress and claims must be stored persistently and protected against duplicate claims.

### Presentation
- Refine scoreboard and menu copy to one consistent RulexSMP identity.
- Keep the current dark navy/cyan visual language, with restrained winter ice/snow accents.
- Keep the current resource-pack URL and SHA-1 in sync with the final generated pack. Do not publish a pack until it has been built and tested with BetterHud.

## Current implementation findings
- Core plugin currently reports version 1.1.0.
- SQLite currently stores balances and quest progress in `players` and `quest_progress`.
- The shop is a fixed-price server catalogue; there is no player listing/escrow system yet.
- Quest progression is sequential and based on configured quest entries.
- BetterHud files are generated on startup; actual in-game rendering still needs client verification.
- `onEnable` reads `settings.sidebar-update-ticks` twice; the second value is used for the task period. Clean this up when the scoreboard update settings are revised.

## Delivery gates
1. Build on Java 21 / Paper 1.21.11.
2. Run automated build and inspect the resulting JAR.
3. Test database compatibility on a copied database.
4. Test listing creation, purchase, expiry, cancellation, inventory-full handling, disconnect/restart handling, and duplicate-click protection.
5. Test event activation, quest completion, claim persistence, event end, and restart.
6. Verify BetterHud and merged resource pack in a real client.
7. Deploy only after a manual backup and staging sign-off.

## Deployment checklist
- [ ] Stop server.
- [ ] Back up world folders and `plugins/RulexSMP`.
- [ ] Install the candidate JAR on staging, not production.
- [ ] Verify balances and quest progress against pre-upgrade records.
- [ ] Complete economy and winter-event regression tests.
- [ ] Verify resource pack download and HUD.
- [ ] Schedule production deployment and keep the previous JAR for rollback.
