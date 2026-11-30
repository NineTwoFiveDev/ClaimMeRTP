package dev.ninetwofive.claimmertp.zone;

import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Holds RTP zones and admins' corner selections.
 *
 * <p>Zones are kept in an immutable snapshot that is swapped on every change, so the move listener can
 * read it from any region thread without locks. Changes are saved to {@code zones.yml} asynchronously.</p>
 */
public final class ZoneManager {

    /** Result of {@link #create}. */
    public enum CreateResult {
        /** The zone was created. */
        CREATED,
        /** The name isn't valid. */
        INVALID_NAME,
        /** A zone with that name exists. */
        EXISTS,
        /** The admin hasn't set both corners. */
        SELECTION_INCOMPLETE,
        /** The two corners are in different worlds. */
        DIFFERENT_WORLDS
    }

    /**
     * One corner of a selection.
     *
     * @param world world name
     * @param x     block X
     * @param y     block Y
     * @param z     block Z
     */
    public record Corner(@NotNull String world, int x, int y, int z) {

        /**
         * Creates a corner from a location's block.
         *
         * @param location the location; its world must be set
         * @return the corner
         */
        public static @NotNull Corner of(@NotNull Location location) {
            World world = Objects.requireNonNull(location.getWorld(), "location world");
            return new Corner(world.getName(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
        }
    }

    /**
     * An admin's two corners.
     *
     * @param first  corner one, or {@code null}
     * @param second corner two, or {@code null}
     */
    public record Selection(@Nullable Corner first, @Nullable Corner second) {
    }

    private record Snapshot(@NotNull Map<String, RtpZone> byName, @NotNull Map<String, List<RtpZone>> byWorld) {

        static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of());

        static @NotNull Snapshot of(@NotNull Collection<RtpZone> zones) {
            Map<String, RtpZone> byName = new LinkedHashMap<>();
            zones.stream().sorted(Comparator.comparing(RtpZone::name)).forEach(zone -> byName.put(zone.name(), zone));
            Map<String, List<RtpZone>> byWorld = new HashMap<>();
            for (RtpZone zone : byName.values()) {
                byWorld.computeIfAbsent(zone.world().toLowerCase(Locale.ROOT), w -> new ArrayList<>()).add(zone);
            }
            byWorld.replaceAll((world, list) -> List.copyOf(list));
            return new Snapshot(java.util.Collections.unmodifiableMap(byName), Map.copyOf(byWorld));
        }
    }

    private final ZoneStorage storage;
    private final TaskScheduler scheduler;
    private final Logger logger;
    private final Map<UUID, Selection> selections = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();
    private volatile Snapshot snapshot = Snapshot.EMPTY;

    /**
     * Creates the manager. Call {@link #load} before use.
     *
     * @param storage   the zone file
     * @param scheduler the scheduler, for async saves
     * @param logger    the plugin logger
     */
    public ZoneManager(@NotNull ZoneStorage storage, @NotNull TaskScheduler scheduler, @NotNull Logger logger) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Loads zones from disk, replacing those in memory. On failure the current zones stay.
     *
     * @param warnings receives one message per skipped entry
     * @throws IOException if the file can't be read
     */
    public void load(@NotNull Consumer<String> warnings) throws IOException {
        List<RtpZone> loaded = storage.load(warnings);
        synchronized (writeLock) {
            snapshot = Snapshot.of(loaded);
        }
    }

    /**
     * Returns all zones, sorted by name.
     *
     * @return the zones
     */
    public @NotNull Collection<RtpZone> zones() {
        return snapshot.byName().values();
    }

    /**
     * Looks up a zone.
     *
     * @param name the name, any case
     * @return the zone
     */
    public @NotNull Optional<RtpZone> zone(@NotNull String name) {
        return Optional.ofNullable(snapshot.byName().get(RtpZone.normalise(name)));
    }

    /**
     * Returns the first zone, by name, that contains a block.
     *
     * @param world world name
     * @param x     block X
     * @param y     block Y
     * @param z     block Z
     * @return the zone, or {@code null}
     */
    public @Nullable RtpZone zoneAt(@NotNull String world, int x, int y, int z) {
        List<RtpZone> candidates = snapshot.byWorld().get(world.toLowerCase(Locale.ROOT));
        if (candidates == null) {
            return null;
        }
        for (RtpZone zone : candidates) {
            if (zone.contains(world, x, y, z)) {
                return zone;
            }
        }
        return null;
    }

    /**
     * Returns whether any zone exists in a world. Lets the move listener skip work cheaply.
     *
     * @param world world name
     * @return {@code true} if the world has zones
     */
    public boolean hasZones(@NotNull String world) {
        return snapshot.byWorld().containsKey(world.toLowerCase(Locale.ROOT));
    }

    /**
     * Creates a zone from an admin's selection and saves.
     *
     * @param admin       the admin whose selection to use
     * @param rawName     the typed name
     * @param targetWorld world to teleport into
     * @param biome       biome key, or {@code null}
     * @return the result
     */
    public @NotNull CreateResult create(@NotNull UUID admin, @NotNull String rawName, @NotNull String targetWorld,
                                        @Nullable String biome) {
        String name = RtpZone.normalise(rawName);
        if (!RtpZone.isValidName(name)) {
            return CreateResult.INVALID_NAME;
        }
        Selection selection = selections.get(admin);
        if (selection == null || selection.first() == null || selection.second() == null) {
            return CreateResult.SELECTION_INCOMPLETE;
        }
        Corner a = selection.first();
        Corner b = selection.second();
        if (!a.world().equalsIgnoreCase(b.world())) {
            return CreateResult.DIFFERENT_WORLDS;
        }
        synchronized (writeLock) {
            if (snapshot.byName().containsKey(name)) {
                return CreateResult.EXISTS;
            }
            List<RtpZone> zones = new ArrayList<>(snapshot.byName().values());
            zones.add(new RtpZone(name, a.world(), a.x(), a.y(), a.z(), b.x(), b.y(), b.z(), targetWorld, biome));
            snapshot = Snapshot.of(zones);
        }
        saveAsync();
        return CreateResult.CREATED;
    }

    /**
     * Removes a zone and saves.
     *
     * @param rawName the name, any case
     * @return {@code true} if it existed
     */
    public boolean remove(@NotNull String rawName) {
        String name = RtpZone.normalise(rawName);
        synchronized (writeLock) {
            if (!snapshot.byName().containsKey(name)) {
                return false;
            }
            List<RtpZone> zones = new ArrayList<>(snapshot.byName().values());
            zones.removeIf(zone -> zone.name().equals(name));
            snapshot = Snapshot.of(zones);
        }
        saveAsync();
        return true;
    }

    /**
     * Sets an admin's first corner.
     *
     * @param admin    the admin
     * @param location the corner
     */
    public void setFirst(@NotNull UUID admin, @NotNull Location location) {
        Corner corner = Corner.of(location);
        selections.compute(admin, (id, old) -> new Selection(corner, old == null ? null : old.second()));
    }

    /**
     * Sets an admin's second corner.
     *
     * @param admin    the admin
     * @param location the corner
     */
    public void setSecond(@NotNull UUID admin, @NotNull Location location) {
        Corner corner = Corner.of(location);
        selections.compute(admin, (id, old) -> new Selection(old == null ? null : old.first(), corner));
    }

    /**
     * Returns an admin's selection.
     *
     * @param admin the admin
     * @return the selection, possibly with missing corners
     */
    public @NotNull Selection selection(@NotNull UUID admin) {
        return selections.getOrDefault(admin, new Selection(null, null));
    }

    /**
     * Forgets an admin's selection, for example when they log out.
     *
     * @param admin the admin
     */
    public void clearSelection(@NotNull UUID admin) {
        selections.remove(admin);
    }

    /**
     * Writes the current zones on the calling thread. Used on shutdown.
     */
    public void saveNow() {
        try {
            storage.save(zones());
        } catch (IOException error) {
            logger.log(Level.WARNING, "Could not save " + ZoneStorage.FILE_NAME, error);
        }
    }

    private void saveAsync() {
        // Reads the snapshot when the task runs, so the last queued save always writes the newest zones.
        scheduler.runAsync(this::saveNow);
    }
}
