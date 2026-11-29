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
        │   ├── PlaceholderProcessor.java    ✓
        │   ├── RtpSettings.java               Phase 2  typed, immutable config snapshot
        │   └── WorldSettings.java             Phase 2
        ├── hook/
        │   ├── PlaceholderApiHook.java      ✓ message placeholder expansion
        │   ├── PlaceholderExpansion.java      Phase 5  %claimmertp_*% placeholders
        │   └── VaultHook.java                 Phase 3
        ├── claim/
        │   ├── ClaimProvider.java             Phase 2  claim lookup abstraction
        │   ├── ClaimMeClaimProvider.java      Phase 2  first-party ClaimMe adapter
        │   ├── NoopClaimProvider.java         Phase 2  ClaimMe absent / disabled
        │   └── ClaimBufferEvaluator.java      Phase 2  buffer radius + frontier nudge
        ├── search/
        │   ├── SearchRequest.java             Phase 2
        │   ├── SearchResult.java              Phase 2
        │   ├── CandidateGenerator.java        Phase 2  ring / square sampling
        │   ├── LocationFinder.java            Phase 2  bounded, batched, backoff
        │   ├── SearchQueue.java               Phase 2  concurrency limit + queue
        │   └── LocationCache.java             Phase 2  pre-computed safe spots
        ├── safety/
        │   ├── SafetyValidator.java           Phase 2  ground / headroom / hazards / ceiling
        │   ├── BiomeEvaluator.java            Phase 2
        │   └── RejectionReason.java           Phase 2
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
