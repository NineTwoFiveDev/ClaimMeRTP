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
 * @param warmup         warmup rules
 * @param cooldown       cooldown rules
 * @param economy        cost rules
 * @param teleport       arrival effects
 * @param biomeSelector  biome targeting
 * @param signs          RTP signs
 * @param zones          RTP zones
 */
public record RtpSettings(boolean debug, @NotNull Map<String, WorldSettings> worlds,
                          @NotNull Optional<String> fallbackWorld, @NotNull SearchSettings search,
                          @NotNull SafetySettings safety, @NotNull ClaimSettings claims,
                          @NotNull WarmupSettings warmup, @NotNull CooldownSettings cooldown,
                          @NotNull EconomySettings economy, @NotNull TeleportSettings teleport,
                          @NotNull BiomeSelectorSettings biomeSelector, @NotNull SignSettings signs,
                          @NotNull ZoneSettings zones) {

    /**
     * Copies the world map.
     */
    public RtpSettings {
        worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        Objects.requireNonNull(fallbackWorld, "fallbackWorld");
        Objects.requireNonNull(search, "search");
        Objects.requireNonNull(safety, "safety");
        Objects.requireNonNull(claims, "claims");
        Objects.requireNonNull(warmup, "warmup");
        Objects.requireNonNull(cooldown, "cooldown");
        Objects.requireNonNull(economy, "economy");
        Objects.requireNonNull(teleport, "teleport");
        Objects.requireNonNull(biomeSelector, "biomeSelector");
        Objects.requireNonNull(signs, "signs");
        Objects.requireNonNull(zones, "zones");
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
                parser.search(root), parser.safety(root, tagResolver), parser.claims(root),
                parser.warmup(root), parser.cooldown(root), parser.economy(root), parser.teleport(root),
                parser.biomeSelector(root), parser.signs(root), parser.zones(root));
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

        @NotNull WarmupSettings warmup(@NotNull Section root) {
            String p = "warmup.";
            return new WarmupSettings(root.getBoolean(p + "enabled", true),
                    intBetween(root, p + "seconds", 5, 0, 300),
                    root.getBoolean(p + "cancel-on-move", true),
                    doubleBetween(root, p + "move-tolerance", 0.5, 0.0, 16.0),
                    root.getBoolean(p + "cancel-on-damage", true),
                    root.getBoolean(p + "boss-bar", true),
                    root.getBoolean(p + "action-bar", true));
        }

        @NotNull CooldownSettings cooldown(@NotNull Section root) {
            String p = "cooldown.";
            Map<String, Integer> groups = new LinkedHashMap<>();
            Section section = root.getSection(p + "groups");
            if (section != null) {
                for (Object key : section.getKeys()) {
                    String name = String.valueOf(key).toLowerCase(Locale.ROOT);
                    Object value = section.get(Route.from(key));
                    if (value instanceof Number number && number.intValue() >= 0) {
                        groups.put(name, number.intValue());
                    } else {
                        warnings.accept(p + "groups." + key + " must be a whole number of seconds; skipped");
                    }
                }
            }
            return new CooldownSettings(root.getBoolean(p + "enabled", true),
                    intBetween(root, p + "seconds", 300, 0, 31_536_000),
                    root.getBoolean(p + "only-on-success", true),
                    root.getBoolean(p + "persist", true), groups);
        }

        @NotNull EconomySettings economy(@NotNull Section root) {
            String p = "economy.";
            return new EconomySettings(root.getBoolean(p + "enabled", false),
                    doubleBetween(root, p + "cost", 100.0, 0.0, Double.MAX_VALUE),
                    root.getBoolean(p + "refund-on-failure", true),
                    root.getBoolean(p + "charge-upfront", true));
        }

        @NotNull TeleportSettings teleport(@NotNull Section root) {
            String p = "teleport.";
            String rawSound = root.getString(p + "sound.key", "minecraft:entity.enderman.teleport");
            NamespacedKey sound = rawSound == null ? null : NamespacedKey.fromString(rawSound.trim().toLowerCase(Locale.ROOT));
            if (sound == null) {
                warnings.accept(p + "sound.key '" + rawSound + "' is not a valid key; using the enderman sound");
                sound = NamespacedKey.minecraft("entity.enderman.teleport");
            }
            return new TeleportSettings(intBetween(root, p + "invulnerability-seconds", 3, 0, 60),
                    root.getBoolean(p + "reset-fall-distance", true),
                    intBetween(root, p + "preload-radius", 1, 0, 3),
                    root.getBoolean(p + "sound.enabled", true), sound,
                    (float) doubleBetween(root, p + "sound.volume", 1.0, 0.0, 10.0),
                    (float) doubleBetween(root, p + "sound.pitch", 1.0, 0.5, 2.0),
                    root.getBoolean(p + "title.enabled", true),
                    intBetween(root, p + "title.fade-in-ms", 250, 0, 10_000),
                    intBetween(root, p + "title.stay-ms", 1500, 0, 30_000),
                    intBetween(root, p + "title.fade-out-ms", 500, 0, 10_000));
        }

        @NotNull BiomeSelectorSettings biomeSelector(@NotNull Section root) {
            String p = "biome-selector.";
            Map<NamespacedKey, Material> biomes = new LinkedHashMap<>();
            Section section = root.getSection(p + "biomes");
            if (section != null) {
                for (Object key : section.getKeys()) {
                    NamespacedKey biome = biomeKey(String.valueOf(key));
                    if (biome == null) {
                        warnings.accept(p + "biomes: invalid biome '" + key + "'; skipped");
                        continue;
                    }
                    Object value = section.get(Route.from(key));
                    Material icon = value == null ? null : Material.matchMaterial(String.valueOf(value));
                    if (icon == null || icon.name().endsWith("AIR")) {
                        warnings.accept(p + "biomes." + key + ": unknown icon '" + value + "'; using GRASS_BLOCK");
                        icon = Material.GRASS_BLOCK;
                    }
                    biomes.put(biome, icon);
                }
            }
            int rows = intBetween(root, p + "rows", 3, 1, 6);
            if (biomes.size() > rows * 9) {
                int needed = Math.min(6, (biomes.size() + 8) / 9);
                if (needed > rows) {
                    warnings.accept(p + "rows: " + biomes.size() + " biomes need " + needed + " rows; using " + needed);
                    rows = needed;
                }
            }
            return new BiomeSelectorSettings(root.getBoolean(p + "enabled", true), rows, biomes);
        }

        @NotNull SignSettings signs(@NotNull Section root) {
            String p = "signs.";
            String tag = root.getString(p + "create-tag", "[rtp]");
            if (tag == null || tag.isBlank()) {
                warnings.accept(p + "create-tag must not be empty; using [rtp]");
                tag = "[rtp]";
            }
            List<String> lines = root.isList(p + "lines") ? root.getStringList(p + "lines")
                    : List.of("<dark_aqua><bold>[RTP]", "<gray><world>", "<gray><biome>", "<green>Click to teleport");
            if (lines.size() > 4) {
                warnings.accept(p + "lines: a sign has 4 lines; extra lines are ignored");
                lines = lines.subList(0, 4);
            }
            return new SignSettings(root.getBoolean(p + "enabled", true), tag.trim(), lines,
                    root.getBoolean(p + "apply-warmup", true),
                    root.getBoolean(p + "apply-cooldown", true),
                    root.getBoolean(p + "apply-cost", true));
        }

        @NotNull ZoneSettings zones(@NotNull Section root) {
            String p = "zones.";
            return new ZoneSettings(root.getBoolean(p + "enabled", true),
                    intBetween(root, p + "trigger-cooldown-seconds", 3, 0, 300),
                    root.getBoolean(p + "apply-warmup", false),
                    root.getBoolean(p + "apply-cooldown", true),
                    root.getBoolean(p + "apply-cost", true));
        }

        private double doubleBetween(@NotNull Section section, @NotNull String route, double def, double min,
                                     double max) {
            double value = section.getDouble(route, def);
            if (Double.isNaN(value) || value < min || value > max) {
                double clamped = Double.isNaN(value) ? def : Math.clamp(value, min, max);
                warnings.accept(route + " must be between " + min + " and " + max + "; using " + clamped);
                return clamped;
            }
            return value;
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
