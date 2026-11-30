# ClaimMeRTP

Claim-safe, hazard-safe random teleport for [ClaimMe](https://github.com/NineTwoFiveDev) servers.
Runs on **Paper**, **Purpur** and **Folia** (Minecraft 1.21.4 and newer, matching ClaimMe; Java 21).

## Building

```bash
./gradlew build          # shaded jar in build/libs/ClaimMeRTP-<version>.jar
./gradlew runServer      # local Paper test server with the plugin installed
./gradlew runFolia       # local Folia test server with the plugin installed
```

BoostedYAML (and its SnakeYAML Engine dependency) is shaded and relocated to
`dev.ninetwofive.claimmertp.libs`. Paper API, ClaimMe (public `ClaimMeApi` from release V1.1.0, via JitPack) and
PlaceholderAPI are `compileOnly`. NineTwoFiveBanking's public API (1.0.0, commit 96f6eaf) is copied into
`src/bankingApi` and is also compile-only; the installed plugin provides it at runtime. If NineTwoFiveBanking is
missing while `economy.enabled` is on, /rtp is free and a warning is logged.

## Threading rules

All scheduled or thread-sensitive work goes through
`dev.ninetwofive.claimmertp.scheduler.TaskScheduler`. Never call `Bukkit.getScheduler()` or
Folia's schedulers directly. Pick the context by what the code touches:

| Context  | Use for                                   | Paper        | Folia                       |
|----------|-------------------------------------------|--------------|-----------------------------|
| global   | server-wide bookkeeping                   | main thread  | global region               |
| region   | blocks / chunks at a location             | main thread  | region owning the location  |
| entity   | reading or changing an entity or player   | main thread  | entity's own scheduler      |
| async    | I/O, maths; never world state             | async pool   | async scheduler             |

Teleports use `TaskScheduler#teleport`, which calls Paper's `teleportAsync` from the entity's
owning thread.

## How a location is found

`RtpSearchService` tries the per-world cache first (re-checking the spot's terrain and claims), then
hands the request to `SearchQueue` (limits concurrent searches and queues the rest), which runs
`LocationFinder`:

1. World spawn and border are read once on the global thread.
2. On an async thread, `attempts-per-batch` columns are drawn uniformly over the ring and checked against
   ClaimMe (in-memory, no I/O). Claim-blocked columns are dropped, or nudged outward to the claim
   frontier when `frontier-nudge` is on.
3. Each survivor's chunk is loaded with `getChunkAtAsync`, and `SafetyValidator` checks the column on the
   thread that owns that region: a few dozen block reads.
4. An empty batch waits an exponential backoff before the next one, up to `max-attempts` or 60 seconds.

Only step 3 runs on a region thread, so a heavily claimed world makes searches slower, never ticks.

## What one /rtp does (Phase 3)

`TeleportService#request(player, options)` checks the world, an RTP already in progress, the cooldown
and the cost on the player's thread, charges upfront if configured, then starts the search **and** the
warmup together, so search time hides behind the countdown. When both finish it charges (if not upfront),
preloads neighbouring chunks, teleports with `teleportAsync`, resets fall damage, starts arrival
protection, plays the sound/title/message and starts the cooldown. Any failure refunds as configured.
`PlayerStateListener` feeds moves, teleports and damage into the warmup, cancels damage during
arrival protection (attacking ends it early) and cancels the RTP on death or quit.

## Biome selector, signs and zones (Phase 4)

- **Biome selector.** `BiomeSelectorGui#open(player, world)` shows one icon per biome in
  `biome-selector.biomes` that exists on the server and isn't blacklisted. Clicking one runs a normal
  RTP (warmup, cooldown, cost) restricted to that biome. Needs `claimmertp.biome`. `/rtp biome`
  opens it.
- **Signs.** An admin with `claimmertp.admin.sign` writes `[rtp]` on line 1, a world on line 2 (blank =
  this world) and an optional biome on line 3. The sign is restyled with `signs.lines`, waxed, and its
  target stored in the sign's persistent data. Right-clicking needs `claimmertp.sign.use`. Only sign
  admins can break an RTP sign or a block touching it; fire, explosions and pistons can't.
- **Zones.** Boxes stored in `zones.yml`. Walking from outside into a zone starts an RTP to its target
  world (and biome). `ZoneManager` holds per-admin corner selections and create / remove,  used by
  `/claimrtpadmin zone`. Zone warmup is off by default because walking would
  cancel it.

Signs, zones and the GUI all go through `RtpTargets` for world and biome checks, so they follow the same
rules as `/rtp`.

`./gradlew test` covers settings parsing, candidate sampling, claim buffers and nudging, the queue,
cooldown rules and persistence, world / biome resolution, `/rtp` argument parsing, and zones
(bounds, manager, storage).
The terrain validator needs a live server, so try it with `./gradlew runServer` or `runFolia`.

## Commands, permissions and placeholders (Phase 5)

| Command | Permission | What it does |
| --- | --- | --- |
| `/rtp` | `claimmertp.use` | RTP in this world, or `fallback-world` if this one is disabled |
| `/rtp <world>` | `claimmertp.world.<name>` or `claimmertp.world.*` | RTP into another enabled world |
| `/rtp [world] <biome>` | `claimmertp.biome` | RTP into a biome, e.g. `/rtp desert` |
| `/rtp biome [world]` | `claimmertp.biome` | open the biome selector |
| `/rtp cancel` | `claimmertp.use` | cancel your RTP (refunds as configured) |
| `/crtpa reload` | `claimmertp.admin.reload` | reload config.yml and messages.yml |
| `/crtpa send <player> [world] [biome]` | `claimmertp.admin.send` | RTP someone, with no warmup, cooldown or cost |
| `/crtpa sign` | `claimmertp.admin.sign` | how to make an RTP sign |
| `/crtpa zone pos1\|pos2\|create\|remove\|list` | `claimmertp.admin.zone` | manage RTP zones |
| `/crtpa debug` | `claimmertp.admin.debug` | queue, cache, claim and economy status |

A world name always wins over the `biome` / `cancel` keywords and over a biome of the same name.

PlaceholderAPI (`placeholderapi.register-expansion`): `%claimmertp_cooldown%`, `_cooldown_seconds`,
`_on_cooldown`, `_cost`, `_cost_raw`, `_in_progress`, `_world_enabled`, `_queue_running`, `_queue_waiting`.

## Project layout

All five phases are in place.

```
ClaimMeRTP/
├── build.gradle.kts                         ✓ Shadow + relocation, run-paper tasks
├── settings.gradle.kts                      ✓ repositories
├── gradle.properties                        ✓ group / version
├── gradlew, gradlew.bat, gradle/wrapper/    ✓ Gradle 9.9.3 wrapper
└── src/main/
    ├── resources/
    │   ├── plugin.yml                       ✓ folia-supported, soft-depends, commands, permissions
    │   ├── config.yml                       ✓ BoostedYAML, versioned
    │   └── messages.yml                     ✓ MiniMessage, versioned
    └── java/dev/ninetwofive/claimmertp/
        ├── ClaimMeRTPPlugin.java            ✓ bootstrap, service wiring
        ├── platform/
        │   └── ServerPlatform.java          ✓ Paper / Folia detection
        ├── scheduler/
        │   ├── TaskScheduler.java           ✓ global / region / entity / async contract
        │   ├── ScheduledTask.java           ✓ cancellable handle
        │   ├── PaperTaskScheduler.java      ✓ BukkitScheduler-backed
        │   ├── FoliaTaskScheduler.java      ✓ regionized-scheduler-backed
        │   ├── TaskSchedulers.java          ✓ factory
        │   └── EntityRetiredException.java  ✓
        ├── config/
        │   ├── ConfigManager.java           ✓ load / auto-update / reload
        │   ├── Messages.java                ✓ MiniMessage rendering + <prefix>
        │   └── PlaceholderProcessor.java    ✓
        ├── settings/                        ✓ Phase 2  immutable, validated config snapshot
        │   ├── RtpSettings.java             ✓ parse + clamp + warnings
        │   ├── WorldSettings.java, SearchSettings.java, SafetySettings.java, ClaimSettings.java  ✓
        │   ├── SearchShape.java             ✓
        │   └── BlockMatcher.java            ✓ materials + #tags
        ├── hook/
        │   ├── PlaceholderApiHook.java      ✓ message placeholder expansion
        │   └── ClaimMeRtpExpansion.java     ✓ %claimmertp_*% placeholders
        ├── claim/                           ✓ Phase 2
        │   ├── ClaimProvider.java           ✓ claim lookup abstraction
        │   ├── ClaimMeClaimProvider.java    ✓ ClaimMe public API adapter (only class touching ClaimMe)
        │   ├── ClaimProviders.java          ✓ safe detection
        │   ├── ClaimProviderHolder.java     ✓ follows ClaimMe enable / disable at runtime
        │   ├── NoopClaimProvider.java       ✓ ClaimMe absent / disabled
        │   ├── ClaimBufferEvaluator.java    ✓ buffer radius + frontier nudge
        │   └── ChunkPos.java                ✓
        ├── search/                          ✓ Phase 2
        │   ├── SearchRequest.java, SearchResult.java, SearchSource.java  ✓
        │   ├── CandidateGenerator.java      ✓ uniform ring / square sampling, border-aware
        │   ├── LocationFinder.java          ✓ bounded, batched, backoff, async chunk loads
        │   ├── SearchQueue.java             ✓ concurrency limit + FIFO queue + one per player
        │   ├── LocationCache.java           ✓ pre-computed safe spots per world
        │   ├── RtpSearchService.java        ✓ cache → queue → finder entry point
        │   └── WorldContext.java, BlockColumn.java, LocationSearch.java  ✓
        ├── safety/                          ✓ Phase 2
        │   ├── SafetyValidator.java         ✓ ground / headroom / hazards / ceilings / biomes
        │   ├── SafetyVerdict.java           ✓
        │   └── RejectionReason.java         ✓
        ├── teleport/                        ✓ Phase 3
        │   ├── TeleportService.java         ✓ checks → cost → search + warmup → teleport → arrival → cooldown
        │   ├── WarmupManager.java           ✓ entity-scheduler countdown, boss bar, action bar, move/damage hooks
        │   ├── CooldownManager.java         ✓ per-world and permission-group cooldowns
        │   ├── CooldownStorage.java         ✓ atomic cooldowns.properties persistence
        │   ├── RtpTargets.java              ✓ shared world / biome resolution
        │   └── RtpOptions.java, RtpOutcome.java, WarmupCancelReason.java  ✓
        ├── economy/                         ✓ Phase 3
        │   ├── EconomyService.java          ✓ charge / refund abstraction
        │   ├── BankingEconomy.java          ✓ NineTwoFiveBanking adapter (only class touching its API)
        │   ├── EconomyServices.java, NoEconomy.java  ✓
        ├── util/
        │   ├── Text.java                    ✓ biome display names
        │   └── Biomes.java                  ✓ biome registry lookup
        ├── gui/                             ✓ Phase 4
        │   ├── BiomeSelectorGui.java        ✓ biome menu + click / drag handling
        │   └── BiomeSelectorMenu.java       ✓ InventoryHolder (slot → biome)
        ├── sign/                            ✓ Phase 4
        │   └── RtpSignListener.java         ✓ create, use, protect (break / fire / explosions / pistons)
        ├── zone/                            ✓ Phase 4
        │   ├── RtpZone.java                 ✓ inclusive block box + target
        │   ├── ZoneManager.java             ✓ lock-free snapshot, corner selections, async saves
        │   ├── ZoneStorage.java             ✓ atomic zones.yml
        │   └── ZoneListener.java            ✓ walk-in trigger with per-player cooldown
        ├── command/                         ✓ Phase 5
        │   ├── RtpCommand.java              ✓ /rtp [world] [biome] | biome [world] | cancel
        │   ├── RtpArguments.java            ✓ pure argument parser
        │   ├── AdminCommand.java            ✓ reload / send / sign / zone / debug
        │   └── Targets.java, Completions.java  ✓
        └── listener/                        ✓ Phase 5
            └── PlayerStateListener.java     ✓ warmup cancel, arrival protection, quit / death cleanup
```
