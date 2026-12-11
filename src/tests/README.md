# NSM regression checks

From the repository root, run the guild recruiter checks (Java 25 and the project's Fabric dependencies required):

```powershell
.\gradlew.bat --offline recruiterRegressionTest
```

These offline checks cover selected-profile isolation, missing/private data, combined filters, custom tab rows,
settings and key persistence, legacy settings migration, visible-level scans without HTTP requests, early level rejection,
guild membership, fresh required profile lookups, API failures, cancellation,
and source checks against sending game commands or chat. HTTP responses are fixtures; no real API key is used.
The actual tab layout, clipboard, and live API behavior still require an in-game smoke test.

Run from the extracted `src/` directory:

```sh
./tests/run_pure_java_tests.sh
```

Requirements: `javac`, `java` (Java 21 or newer); Python 3 for the minion JSON audit.

The shell runner builds and runs **seven pure-Java regression suites** testing:

- Party Finder join, party-chat `!pt` request, automatic transfer cancellation rules,
  manual-command exemption, false positives, timeouts, and state cleanup.
- Daily tasks, default selection, manual updates, local-state persistence mapping,
  UTC vs Eastern reset transitions (including summer/winter DST), 24-hour cooldowns,
  and the **30-minute** dungeon goal.
- Observed dungeon seconds, pauses, disconnects, clock changes, and 30-minute cap.
- Harvest attempts vs confirmed server block changes, age rollback, timeouts,
  duplicate updates, and pending-state cleanup.
- Bazaar instant buy/sell choices, Bazaar tax, minion output and modifiers,
  upgrade-material cost, missing prices, and payback uncertainty.

`tests/check_minion_data.py` separately audits the shipped minion definitions,
production times, drop quantities, and upgrade recipes.

## Scope / limitations

The uploaded source ZIP does **not** include the project's Gradle build files,
Minecraft dependency jars, or an executable test server. Consequently these tests
compile the standalone business logic, not the entire Fabric mod. Integration of
Minecraft packet types, the actual Hypixel chat payloads, MoulConfig screen,
minion GUI slots, and live SkyBlock mechanics still needs an in-game smoke test.

The minion overlay intentionally provides an after-tax *estimated market value*,
not guaranteed profit. It does not model the player's real sale execution price,
Mayor perks, fuel cost and duration, compaction, offline storage caps, NPC selling,
hopper overflow revenue, or all special minion modifiers. Missing Bazaar prices
invalidate calculated upgrade ROI instead of silently being treated as zero.

The daily dungeon timer observes client presence in the Catacombs, accumulates
seconds across sessions, and caps the total at 1,800 seconds each UTC day.
It is an approximation of official daily Catacombs XP bonus activity, not an
assertion that Hypixel awarded the bonus. Manual +/-1m correction is available.

The normal Experimentation Table charge follows a rolling 24-hour renewal;
only the optional Bits-paid additional experiments use UTC midnight.

All daily checklist actions are user-driven; the mod does not complete any
SkyBlock gameplay automatically. Party Safety continues to cancel suspicious
outgoing automatic party transfer packets; as with any modification to
client/server behavior, this is at the player's discretion under Hypixel's
rules, and not a guarantee of server-side permission.

> This README was AI-generated.
