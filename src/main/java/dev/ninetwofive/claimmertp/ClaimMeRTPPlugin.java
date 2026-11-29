package dev.ninetwofive.claimmertp;

import dev.ninetwofive.claimmertp.claim.ClaimProviderHolder;
import dev.ninetwofive.claimmertp.config.ConfigManager;
import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.hook.PlaceholderApiHook;
import dev.ninetwofive.claimmertp.platform.ServerPlatform;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.scheduler.TaskSchedulers;
import dev.ninetwofive.claimmertp.search.LocationCache;
import dev.ninetwofive.claimmertp.search.LocationFinder;
import dev.ninetwofive.claimmertp.search.RtpSearchService;
import dev.ninetwofive.claimmertp.search.SearchQueue;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/**
 * ClaimMeRTP entry point.
 *
 * <p>Owns the long-lived services (scheduler, configuration, messages) and exposes them to the
 * rest of the plugin. Feature modules (search engine, warmups, GUIs, commands) are registered here
 * as they are added.</p>
 */
public final class ClaimMeRTPPlugin extends JavaPlugin {

    /** Vault plugin name, as declared in {@code plugin.yml}. */
    public static final String VAULT = "Vault";

    private ServerPlatform platform;
    private TaskScheduler scheduler;
    private ConfigManager configs;
    private Messages messages;
    private volatile RtpSettings settings;
    private ClaimProviderHolder claims;
    private LocationFinder finder;
    private RtpSearchService search;

    @Override
    public void onEnable() {
        if (!ServerPlatform.isPaperCompatible()) {
            getLogger().severe("ClaimMeRTP requires Paper, Purpur or Folia. Spigot/CraftBukkit is not supported.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        platform = ServerPlatform.detect();
        scheduler = TaskSchedulers.create(this, platform);
        configs = new ConfigManager(this);
        messages = new Messages(configs, getLogger());

        try {
            configs.reload();
            settings = parseSettings();
        } catch (IOException | RuntimeException error) {
            getLogger().log(Level.SEVERE, "Could not load config.yml / messages.yml. Disabling ClaimMeRTP.", error);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        hookIntegrations();
        startSearchEngine();
        getLogger().info("Enabled on " + platform.displayName() + " (" + getServer().getVersion() + ").");
    }

    @Override
    public void onDisable() {
        if (search != null) {
            search.cache().stop();
            search.queue().clear();
        }
        if (finder != null) {
            finder.shutdown();
        }
        if (scheduler != null) {
            scheduler.cancelAll();
        }
        search = null;
        finder = null;
    }

    /**
     * Reloads {@code config.yml} and {@code messages.yml} from disk.
     *
     * @throws IOException if either file cannot be read or parsed; the previous values stay active
     */
    public void reloadConfiguration() throws IOException {
        configs.reload();
        RtpSettings parsed = parseSettings();
        settings = parsed;
        messages.onReload();
        if (search != null) {
            search.cache().clear();
            search.cache().start();
        }
    }

    /**
     * Returns the current parsed settings snapshot. A reload replaces it atomically.
     *
     * @return the settings
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull RtpSettings settings() {
        return requireEnabled(settings);
    }

    /**
     * Returns the location search service (cache, queue and finder).
     *
     * @return the search service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull RtpSearchService search() {
        return requireEnabled(search);
    }

    /**
     * Returns the scheduler every component must use for timed or thread-sensitive work.
     *
     * @return the platform scheduler
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull TaskScheduler scheduler() {
        return requireEnabled(scheduler);
    }

    /**
     * Returns the configuration manager.
     *
     * @return the configuration manager
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ConfigManager configs() {
        return requireEnabled(configs);
    }

    /**
     * Returns the message renderer.
     *
     * @return the message renderer
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull Messages messages() {
        return requireEnabled(messages);
    }

    /**
     * Returns the detected server platform.
     *
     * @return the platform
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ServerPlatform platform() {
        return requireEnabled(platform);
    }

    private @NotNull RtpSettings parseSettings() {
        List<String> warnings = new ArrayList<>();
        RtpSettings parsed = RtpSettings.parse(configs.config(),
                key -> getServer().getTag(Tag.REGISTRY_BLOCKS, key, Material.class), warnings::add);
        for (String warning : warnings) {
            getLogger().warning("config.yml: " + warning);
        }
        return parsed;
    }

    private void startSearchEngine() {
        claims = new ClaimProviderHolder(this);
        getServer().getPluginManager().registerEvents(claims, this);
        finder = new LocationFinder(getServer(), scheduler, this::settings, claims, getLogger());
        SearchQueue queue = new SearchQueue(finder, () -> settings().search());
        LocationCache cache = new LocationCache(getServer(), scheduler, this::settings, claims, queue);
        search = new RtpSearchService(finder, queue, cache);
        cache.start();
        getLogger().info("Claim provider: " + claims.name() + (claims.isActive() ? "" : " (claim avoidance off)") + ".");
    }

    private void hookIntegrations() {
        PluginManager plugins = getServer().getPluginManager();

        if (plugins.isPluginEnabled(PlaceholderApiHook.PLUGIN_NAME)) {
            messages.setPlaceholderProcessor(new PlaceholderApiHook(),
                    () -> configs.config().getBoolean("placeholderapi.parse-in-messages", true));
            getLogger().info("Hooked into PlaceholderAPI.");
        }

        logSoftDependency(plugins, VAULT, "RTP costs are disabled");
    }

    private void logSoftDependency(@NotNull PluginManager plugins, @NotNull String name, @NotNull String whenMissing) {
        if (plugins.isPluginEnabled(name)) {
            getLogger().info("Found " + name + ".");
        } else {
            getLogger().info(name + " not found: " + whenMissing + ".");
        }
    }

    private static <T> @NotNull T requireEnabled(T value) {
        if (value == null) {
            throw new IllegalStateException("ClaimMeRTP is not enabled");
        }
        return value;
    }
}
