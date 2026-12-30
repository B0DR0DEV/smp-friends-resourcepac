# RulexSMP — Winter Update 1.2

Status: implementation plan / safety gate  
Target: Paper 1.21.11, Java 21  
Base: existing RulexSMP 1.1.0  
World policy: preserve existing worlds and player progress

## Product direction

Hybrid SMP: player-driven trading and a seasonal winter event. The server economy should reward gathering, building, exploration and player interaction rather than make the admin shop the only source of value.

## Non-negotiable migration rules

- Do not delete, rename or recreate the existing world folders.
- Do not delete or replace `plugins/RulexSMP/rulexsmp.db`.
- Keep the existing `players` and `quest_progress` tables and their data.
- Add new SQLite tables only with `CREATE TABLE IF NOT EXISTS`.
- Never run a destructive reset or database migration automatically.
- Preserve the existing command names and permissions.
- Test on a full staging copy of the server before production rollout.

## Release scope

### 1. Economy foundation

- Keep the existing coin balance and `/balance` command.
- Add safe player-to-player transfer with explicit confirmation, online-player validation, positive bounded amounts, self-transfer prevention and atomic database updates.
- Add transaction history so transfers can be audited.
- Do not add real-money trading, paid random rewards or gambling mechanics.

### 2. Winter event

- Add a configurable event switch and start/end timestamps.
- Add a small set of repeatable and one-time winter quests with clearly displayed rewards.
- Add a winter event currency/reward track only if it can be stored separately without changing existing coin balances.
- Event rewards should be deterministic gameplay rewards, not paid loot boxes.
- Event can be disabled without removing player data.

### 3. Player market (foundation, not forced full auction house)

- First release should provide a secure listing workflow only after the economy transfer layer is tested.
- Listings must store seller UUID, item serialization, price, creation time and status.
- Prevent listing invalid/empty items and prevent item duplication on failed transactions.
- Expiration and cancellation must return the item safely.
- Keep market feature disabled by default until the staging tests pass.

### 4. Presentation

- Update scoreboard and messages to show RulexSMP identity, balance and winter event status without flooding chat.
- Keep the current resource-pack delivery configuration intact.
- BetterHud quest card remains optional and must not be required for core gameplay.
- Use restrained winter visuals: dark navy, ice-cyan and warm gold; avoid excessive particles.

## Existing code risks to resolve before release

- `onEnable` currently reads `settings.sidebar-update-ticks` into both `sidebarTicks` and `updateTicks`; the first variable is unused.
- Existing balance and quest writes are asynchronous while some quest claim writes are synchronous; introduce a single, consistent persistence strategy before adding multi-step economy transactions.
- `/rulesmp reload` reloads the config but does not visibly rebuild all runtime state; new event state must refresh safely.
- BetterHud files are generated at startup; confirm compatibility on the actual server rather than assuming generated files mean the client HUD works.

## Release checklist

- [ ] Build with Java 21 and the configured Paper 1.21.11 API.
- [ ] Run plugin startup on a staging server.
- [ ] Verify existing balances and quest progress survive upgrade from 1.1.0.
- [ ] Verify old commands and menus still work.
- [ ] Test transfer edge cases and concurrent requests.
- [ ] Test winter event enable/disable and date boundaries.
- [ ] Test restart/reload persistence.
- [ ] Confirm world folders and player data are unchanged.
- [ ] Publish a release artifact only after successful CI and staging verification.

## Deployment procedure

1. Stop the staging server cleanly.
2. Copy the full server directory and database to a separate backup location.
3. Install the candidate JAR only on staging.
4. Start and inspect console logs; run the test checklist.
5. Promote the exact tested JAR to production during a maintenance window.
6. Keep the previous JAR and backup available for rollback.
