package dev.ninetwofive.claimmertp;

import dev.ninetwofive.claimmertp.config.ConfigManager;
import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.hook.PlaceholderApiHook;
import dev.ninetwofive.claimmertp.platform.ServerPlatform;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.scheduler.TaskSchedulers;
import java.io.IOException;
import java.util.logging.Level;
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

    /** Soft-dependency plugin names, as declared in {@code plugin.yml}. */
    public static final String CLAIMME = "ClaimMe";
    /** Vault plugin name. */
    public static final String VAULT = "Vault";

    private ServerPlatform platform;
    private TaskScheduler scheduler;
    private ConfigManager configs;
    private Messages messages;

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
        } catch (IOException | RuntimeException error) {
            getLogger().log(Level.SEVERE, "Could not load config.yml / messages.yml. Disabling ClaimMeRTP.", error);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        hookIntegrations();
        getLogger().info("Enabled on " + platform.displayName() + " (" + getServer().getVersion() + ").");
    }

    @Override
    public void onDisable() {
        if (scheduler != null) {
            scheduler.cancelAll();
        }
    }

    /**
     * Reloads {@code config.yml} and {@code messages.yml} from disk.
     *
     * @throws IOException if either file cannot be read or parsed; the previous values stay active
     */
    public void reloadConfiguration() throws IOException {
        configs.reload();
        messages.onReload();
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

    private void hookIntegrations() {
        PluginManager plugins = getServer().getPluginManager();

        if (plugins.isPluginEnabled(PlaceholderApiHook.PLUGIN_NAME)) {
            messages.setPlaceholderProcessor(new PlaceholderApiHook(),
                    () -> configs.config().getBoolean("placeholderapi.parse-in-messages", true));
            getLogger().info("Hooked into PlaceholderAPI.");
        }

        logSoftDependency(plugins, CLAIMME, "claim avoidance is disabled until ClaimMe is installed");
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
