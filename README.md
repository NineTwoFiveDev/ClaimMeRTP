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
`dev.ninetwofive.claimmertp.libs`. Paper API, ClaimMe (public `ClaimMeApi` from release V1.1.0, via JitPack), Vault and
PlaceholderAPI are `compileOnly`.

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

`./gradlew test` covers settings parsing, candidate sampling, claim buffers and nudging, and the queue.
The terrain validator needs a live server, so try it with `./gradlew runServer` or `runFolia`.

## Project layout

Files marked ✓ exist; the rest arrive in later phases.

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
        │   ├── PlaceholderExpansion.java      Phase 5  %claimmertp_*% placeholders
        │   └── VaultHook.java                 Phase 3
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
        ├── teleport/
        │   ├── WarmupManager.java             Phase 3
        │   ├── CooldownManager.java           Phase 3
        │   ├── CooldownStorage.java           Phase 3  persisted cooldowns
        │   ├── EconomyService.java            Phase 3  charge / refund
        │   └── TeleportService.java           Phase 3  orchestrates a full RTP
        ├── gui/
        │   └── BiomeSelectorGui.java          Phase 4
        ├── sign/
        │   ├── RtpSignManager.java            Phase 4
        │   └── RtpSignListener.java           Phase 4
        ├── zone/
        │   ├── RtpZone.java                   Phase 4
        │   ├── ZoneManager.java               Phase 4
        │   └── ZoneListener.java              Phase 4
        ├── command/
        │   ├── RtpCommand.java                Phase 5
        │   └── AdminCommand.java              Phase 5
        └── listener/
            ├── WarmupCancelListener.java      Phase 5  move / damage
            └── PlayerQuitListener.java        Phase 5  cleanup
```
