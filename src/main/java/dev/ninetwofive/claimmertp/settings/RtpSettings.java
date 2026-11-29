package dev.ninetwofive.claimmertp.settings;

import dev.dejvokep.boostedyaml.block.implementation.Section;
import dev.dejvokep.boostedyaml.route.Route;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An immutable, validated snapshot of the parts of {@code config.yml} the search engine uses.
 *
 * <p>Built once per load or reload with {@link #parse}. Out-of-range values are clamped and reported
 * through the warning callback instead of failing the load, so one typo never disables the plugin.
 * Because the snapshot is immutable it can be read from any thread; a reload swaps in a new one.</p>
 *
 * @param debug          whether diagnostic logging is on
 * @param worlds         world settings keyed by lower-case world name, in file order
 * @param fallbackWorld  world used when /rtp is run from a disabled world, or empty
 * @param search         search pacing
 * @param safety         terrain rules
 * @param claims         ClaimMe rules
 */
public record RtpSettings(boolean debug, @NotNull Map<String, WorldSettings> worlds,
                          @NotNull Optional<String> fallbackWorld, @NotNull SearchSettings search,
                          @NotNull SafetySettings safety, @NotNull ClaimSettings claims) {

    /**
     * Copies the world map.
     */
    public RtpSettings {
        worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        Objects.requireNonNull(fallbackWorld, "fallbackWorld");
        Objects.requireNonNull(search, "search");
        Objects.requireNonNull(safety, "safety");
        Objects.requireNonNull(claims, "claims");
    }

    /**
     * Looks up a world's settings by name, ignoring case.
     *
     * @param worldName the world name
     * @return the settings, or empty if the world is not configured
     */
    public @NotNull Optional<WorldSettings> world(@NotNull String worldName) {
        return Optional.ofNullable(worlds.get(worldName.toLowerCase(Locale.ROOT)));
    }

    /**
     * Returns the settings for a world only if it is enabled.
     *
     * @param worldName the world name
     * @return the settings, or empty if the world is missing or disabled
     */
    public @NotNull Optional<WorldSettings> enabledWorld(@NotNull String worldName) {
        return world(worldName).filter(WorldSettings::enabled);
    }

    /**
     * Parses a configuration document.
     *
     * @param root        the loaded {@code config.yml}
     * @param tagResolver resolves block tags such as {@code minecraft:leaves}
     * @param warnings    receives one message per clamped or unknown value
     * @return the snapshot
     */
    public static @NotNull RtpSettings parse(@NotNull Section root,
                                             @NotNull Function<NamespacedKey, @Nullable Tag<Material>> tagResolver,
                                             @NotNull Consumer<String> warnings) {
        Parser parser = new Parser(warnings);
        Map<String, WorldSettings> worlds = parser.worlds(root.getSection("worlds"));
        String fallback = root.getString("fallback-world", "");
        Optional<String> fallbackWorld = fallback == null || fallback.isBlank()
                ? Optional.empty() : Optional.of(fallback.trim());
        return new RtpSettings(root.getBoolean("debug", false), worlds, fallbackWorld,
                parser.search(root), parser.safety(root, tagResolver), parser.claims(root));
    }

    /** Reads sections with defaults, clamping and reporting bad values. */
    private static final class Parser {

        private final Consumer<String> warnings;

        private Parser(@NotNull Consumer<String> warnings) {
            this.warnings = warnings;
        }

        @NotNull Map<String, WorldSettings> worlds(@Nullable Section section) {
            Map<String, WorldSettings> out = new LinkedHashMap<>();
            if (section == null) {
                warnings.accept("'worlds' section is missing; /rtp is disabled in every world");
                return out;
            }
            for (Object key : section.getKeys()) {
                String name = String.valueOf(key);
                Section world = section.getSection(Route.from(key));
                if (world == null) {
                    warnings.accept("worlds." + name + " is not a section; skipped");
                    continue;
                }
                String path = "worlds." + name + ".";
                int min = intAtLeast(world, "min-radius", 500, 0, path);
                int max = intAtLeast(world, "max-radius", 5000, 1, path);
                if (max <= min) {
                    warnings.accept(path + "max-radius (" + max + ") must be greater than min-radius (" + min
                            + "); using " + (min + 16));
                    max = min + 16;
                }
                SearchShape shape = enumValue(world, "shape", SearchShape.CIRCLE, path);
                int cooldown = world.getInt("cooldown-seconds", -1);
                double cost = world.getDouble("cost", -1.0);
                OptionalInt maxY = world.contains("max-y") && world.isInt("max-y")
                        ? OptionalInt.of(world.getInt("max-y")) : OptionalInt.empty();
                out.put(name.toLowerCase(Locale.ROOT), new WorldSettings(name,
                        world.getBoolean("enabled", true),
                        world.getBoolean("use-world-spawn", true),
                        world.getInt("center-x", 0),
                        world.getInt("center-z", 0),
                        min, max, shape,
                        intAtLeast(world, "world-border-margin", 32, 0, path),
                        cooldown < 0 ? OptionalInt.empty() : OptionalInt.of(cooldown),
                        cost < 0 ? OptionalDouble.empty() : OptionalDouble.of(cost),
                        maxY));
            }
            return out;
        }

        @NotNull SearchSettings search(@NotNull Section root) {
            String p = "search.";
            int perBatch = intBetween(root, p + "attempts-per-batch", 8, 1, 64);
            int maxAttempts = intBetween(root, p + "max-attempts", 120, 1, 10_000);
            int biomeAttempts = intBetween(root, "biome-selector.max-attempts", 250, 1, 10_000);
            long initial = intBetween(root, p + "initial-backoff-ticks", 1, 1, 200);
            double multiplier = root.getDouble(p + "backoff-multiplier", 1.5);
            if (Double.isNaN(multiplier) || multiplier < 1.0 || multiplier > 10.0) {
                warnings.accept(p + "backoff-multiplier must be between 1.0 and 10.0; using 1.5");
                multiplier = 1.5;
            }
            long maxBackoff = intBetween(root, p + "max-backoff-ticks", 20, 1, 1200);
            if (maxBackoff < initial) {
                warnings.accept(p + "max-backoff-ticks is below initial-backoff-ticks; using " + initial);
                maxBackoff = initial;
            }
            return new SearchSettings(perBatch, maxAttempts, biomeAttempts, initial, multiplier, maxBackoff,
                    intBetween(root, p + "max-concurrent-searches", 6, 1, 256),
                    intBetween(root, p + "max-queue-size", 50, 0, 10_000),
                    root.getBoolean(p + "generated-chunks-only", false),
                    root.getBoolean(p + "location-cache.enabled", true),
                    intBetween(root, p + "location-cache.size-per-world", 5, 1, 100),
                    intBetween(root, p + "location-cache.refill-interval-seconds", 30, 1, 3600));
        }

        @NotNull SafetySettings safety(@NotNull Section root,
                                       @NotNull Function<NamespacedKey, @Nullable Tag<Material>> tagResolver) {
            String p = "safety.";
            Consumer<String> prefixed = message -> warnings.accept(p + "unsafe lists: " + message);
            BlockMatcher unsafe = BlockMatcher.parse(root.getStringList(p + "unsafe-blocks"), tagResolver, prefixed);
            BlockMatcher ground = BlockMatcher.parse(root.getStringList(p + "unsafe-ground"), tagResolver, prefixed);
            Set<NamespacedKey> blacklist = new LinkedHashSet<>();
            for (String raw : root.getStringList(p + "blacklisted-biomes")) {
                NamespacedKey key = biomeKey(raw);
                if (key == null) {
                    warnings.accept(p + "blacklisted-biomes: invalid biome '" + raw + "'");
                } else {
                    blacklist.add(key);
                }
            }
            OptionalInt minY = autoOrInt(root, p + "min-y");
            OptionalInt maxY = autoOrInt(root, p + "max-y");
            if (minY.isPresent() && maxY.isPresent() && maxY.getAsInt() <= minY.getAsInt()) {
                warnings.accept(p + "max-y must be above min-y; using the world's limits");
                minY = OptionalInt.empty();
                maxY = OptionalInt.empty();
            }
            return new SafetySettings(root.getBoolean(p + "avoid-water-biomes", true),
                    intBetween(root, p + "hazard-radius", 1, 0, SafetySettings.MAX_HAZARD_RADIUS),
                    unsafe, ground,
                    intBetween(root, p + "required-headroom", 2, 2, 16),
                    intBetween(root, p + "ceiling-world-clearance", 2, 0, 32),
                    minY, maxY, blacklist);
        }

        @NotNull ClaimSettings claims(@NotNull Section root) {
            String p = "claimme.";
            return new ClaimSettings(root.getBoolean(p + "enabled", true),
                    intBetween(root, p + "buffer-chunks", 2, 0, ClaimSettings.MAX_BUFFER_CHUNKS),
                    root.getBoolean(p + "avoid-own-claims", false),
                    root.getBoolean(p + "frontier-nudge.enabled", false),
                    intBetween(root, p + "frontier-nudge.weight-percent", 40, 0, 100),
                    intBetween(root, p + "frontier-nudge.distance-chunks", 4, 0, ClaimSettings.MAX_BUFFER_CHUNKS));
        }

        private @NotNull OptionalInt autoOrInt(@NotNull Section section, @NotNull String route) {
            if (!section.contains(route)) {
                return OptionalInt.empty();
            }
            if (section.isInt(route)) {
                return OptionalInt.of(section.getInt(route));
            }
            String value = section.getString(route, "auto");
            if (value == null || !value.trim().equalsIgnoreCase("auto")) {
                warnings.accept(route + " must be a whole number or 'auto'; using 'auto'");
            }
            return OptionalInt.empty();
        }

        private int intAtLeast(@NotNull Section section, @NotNull String route, int def, int min, @NotNull String path) {
            int value = section.getInt(route, def);
            if (value < min) {
                warnings.accept(path + route + " must be at least " + min + "; using " + min);
                return min;
            }
            return value;
        }

        private int intBetween(@NotNull Section section, @NotNull String route, int def, int min, int max) {
            int value = section.getInt(route, def);
            if (value < min || value > max) {
                int clamped = Math.clamp(value, min, max);
                warnings.accept(route + " must be between " + min + " and " + max + "; using " + clamped);
                return clamped;
            }
            return value;
        }

        private <E extends Enum<E>> @NotNull E enumValue(@NotNull Section section, @NotNull String route,
                                                         @NotNull E def, @NotNull String path) {
            String raw = section.getString(route, def.name());
            if (raw == null) {
                return def;
            }
            try {
                return Enum.valueOf(def.getDeclaringClass(), raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                List<String> options = new ArrayList<>();
                for (E constant : def.getDeclaringClass().getEnumConstants()) {
                    options.add(constant.name());
                }
                warnings.accept(path + route + " must be one of " + options + "; using " + def.name());
                return def;
            }
        }
    }

    /**
     * Parses a biome name such as {@code deep_dark} or {@code minecraft:deep_dark}.
     *
     * @param raw the configured name
     * @return the key, or {@code null} if invalid
     */
    public static @Nullable NamespacedKey biomeKey(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return NamespacedKey.fromString(raw.trim().toLowerCase(Locale.ROOT));
    }
}
