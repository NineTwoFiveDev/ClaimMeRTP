package dev.ninetwofive.claimmertp.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.dvs.versioning.BasicVersioning;
import dev.dejvokep.boostedyaml.route.Route;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Set;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Loads and reloads {@code config.yml} and {@code messages.yml} with BoostedYAML.
 *
 * <p>Both files are updated in place on load: options added in a newer plugin version are merged
 * into the user's file with their comments, while the user's values and comments are kept. The
 * {@code config-version} / {@code messages-version} keys drive this and must not be edited by hand.</p>
 *
 * <p>User-defined maps (the world list, cooldown groups and the biome selector list) are excluded
 * from merging, so entries a server owner deleted are not added back on the next start.</p>
 *
 * <p>Loading performs file I/O. {@link #reload()} may be called from an async thread; the new
 * documents replace the old ones atomically, so readers always see a complete pair.</p>
 */
public final class ConfigManager {

    /** Resource and file name of the main configuration. */
    public static final String CONFIG_FILE = "config.yml";
    /** Resource and file name of the message catalogue. */
    public static final String MESSAGES_FILE = "messages.yml";

    private static final String CONFIG_VERSION_KEY = "config-version";
    private static final String MESSAGES_VERSION_KEY = "messages-version";

    /** Sections that belong to the server owner and must never be re-populated from defaults. */
    private static final Set<Route> USER_OWNED_CONFIG_SECTIONS = Set.of(
            Route.fromString("worlds"),
            Route.fromString("cooldown.groups"),
            Route.fromString("biome-selector.biomes")
    );

    private final Plugin plugin;
    private volatile Snapshot snapshot;

    /**
     * Creates a manager for a plugin. Nothing is read until {@link #reload()} is called.
     *
     * @param plugin the owning plugin
     */
    public ConfigManager(@NotNull Plugin plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    /**
     * Loads (or reloads) both files from disk, creating them from the bundled defaults if missing.
     *
     * @throws IOException if either file cannot be read, parsed or written
     */
    public void reload() throws IOException {
        File folder = plugin.getDataFolder();
        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("Could not create data folder " + folder.getAbsolutePath());
        }
        YamlDocument config = load(new File(folder, CONFIG_FILE), CONFIG_FILE, configUpdater());
        YamlDocument messages = load(new File(folder, MESSAGES_FILE), MESSAGES_FILE, messagesUpdater());
        this.snapshot = new Snapshot(config, messages);
    }

    /**
     * Returns the loaded {@code config.yml}.
     *
     * @return the configuration document
     * @throws IllegalStateException if {@link #reload()} has not completed successfully yet
     */
    public @NotNull YamlDocument config() {
        return requireLoaded().config();
    }

    /**
     * Returns the loaded {@code messages.yml}.
     *
     * @return the messages document
     * @throws IllegalStateException if {@link #reload()} has not completed successfully yet
     */
    public @NotNull YamlDocument messages() {
        return requireLoaded().messages();
    }

    /**
     * Returns whether {@code debug} is enabled in {@code config.yml}.
     *
     * @return {@code true} if debug logging is on; {@code false} if off or not yet loaded
     */
    public boolean isDebug() {
        Snapshot current = snapshot;
        return current != null && current.config().getBoolean("debug", false);
    }

    private @NotNull Snapshot requireLoaded() {
        Snapshot current = snapshot;
        if (current == null) {
            throw new IllegalStateException("Configuration has not been loaded");
        }
        return current;
    }

    private @NotNull YamlDocument load(@NotNull File file, @NotNull String resource,
                                       @NotNull UpdaterSettings updater) throws IOException {
        try (InputStream defaults = plugin.getResource(resource)) {
            if (defaults == null) {
                throw new IOException("Bundled resource " + resource + " is missing from the plugin jar");
            }
            return YamlDocument.create(file, defaults,
                    GeneralSettings.DEFAULT,
                    LoaderSettings.builder().setAutoUpdate(true).build(),
                    DumperSettings.DEFAULT,
                    updater);
        }
    }

    private static @NotNull UpdaterSettings configUpdater() {
        return UpdaterSettings.builder()
                .setVersioning(new BasicVersioning(CONFIG_VERSION_KEY))
                .setOptionSorting(UpdaterSettings.OptionSorting.SORT_BY_DEFAULTS)
                .addIgnoredRoutes(USER_OWNED_CONFIG_SECTIONS)
                .build();
    }

    private static @NotNull UpdaterSettings messagesUpdater() {
        return UpdaterSettings.builder()
                .setVersioning(new BasicVersioning(MESSAGES_VERSION_KEY))
                .setOptionSorting(UpdaterSettings.OptionSorting.SORT_BY_DEFAULTS)
                .build();
    }

    private record Snapshot(@NotNull YamlDocument config, @NotNull YamlDocument messages) {
    }
}
