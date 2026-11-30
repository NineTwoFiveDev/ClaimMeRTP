package dev.ninetwofive.claimmertp;

import dev.ninetwofive.claimmertp.claim.ClaimProviderHolder;
import dev.ninetwofive.claimmertp.command.AdminCommand;
import dev.ninetwofive.claimmertp.command.RtpCommand;
import dev.ninetwofive.claimmertp.config.ConfigManager;
import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.economy.EconomyServices;
import dev.ninetwofive.claimmertp.gui.BiomeSelectorGui;
import dev.ninetwofive.claimmertp.hook.PlaceholderApiHook;
import dev.ninetwofive.claimmertp.listener.PlayerStateListener;
import dev.ninetwofive.claimmertp.platform.ServerPlatform;
import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import dev.ninetwofive.claimmertp.scheduler.TaskSchedulers;
import dev.ninetwofive.claimmertp.search.LocationCache;
import dev.ninetwofive.claimmertp.search.LocationFinder;
import dev.ninetwofive.claimmertp.search.RtpSearchService;
import dev.ninetwofive.claimmertp.search.SearchQueue;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.sign.RtpSignListener;
import dev.ninetwofive.claimmertp.teleport.CooldownManager;
import dev.ninetwofive.claimmertp.teleport.CooldownStorage;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import dev.ninetwofive.claimmertp.teleport.WarmupManager;
import dev.ninetwofive.claimmertp.util.Biomes;
import dev.ninetwofive.claimmertp.zone.ZoneListener;
import dev.ninetwofive.claimmertp.zone.ZoneManager;
import dev.ninetwofive.claimmertp.zone.ZoneStorage;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;

/**
 * ClaimMeRTP entry point.
 *
 * <p>Owns the long-lived services (scheduler, configuration, messages) and exposes them to the
 * rest of the plugin, and registers the commands, listeners and placeholders.</p>
 */
public final class ClaimMeRTPPlugin extends JavaPlugin {

    /** NineTwoFiveBanking plugin name, as declared in {@code plugin.yml}. */
    public static final String BANKING = "NineTwoFiveBanking";

    private ServerPlatform platform;
    private TaskScheduler scheduler;
    private ConfigManager configs;
    private Messages messages;
    private volatile RtpSettings settings;
    private ClaimProviderHolder claims;
    private LocationFinder finder;
    private RtpSearchService search;
    private CooldownManager cooldowns;
    private CooldownStorage cooldownStorage;
    private WarmupManager warmups;
    private TeleportService teleports;
    private BiomeSelectorGui biomeSelector;
    private ZoneManager zones;
    private Runnable unregisterPlaceholders;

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
        startTeleportServices();
        startInteractions();
        registerCommands();
        registerPlaceholders();
        getLogger().info("Enabled on " + platform.displayName() + " (" + getServer().getVersion() + ").");
    }

    @Override
    public void onDisable() {
        if (unregisterPlaceholders != null) {
            unregisterPlaceholders.run();
            unregisterPlaceholders = null;
        }
        if (teleports != null) {
            teleports.shutdown();
        }
        saveCooldownsNow();
        if (zones != null) {
            zones.saveNow();
        }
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
        teleports = null;
        warmups = null;
        biomeSelector = null;
        zones = null;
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

    /**
     * Returns the teleport service: the entry point for running an RTP.
     *
     * @return the teleport service
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull TeleportService teleports() {
        return requireEnabled(teleports);
    }

    /**
     * Returns the biome selector GUI.
     *
     * @return the biome selector
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull BiomeSelectorGui biomeSelector() {
        return requireEnabled(biomeSelector);
    }

    /**
     * Returns the RTP zone manager.
     *
     * @return the zones
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull ZoneManager zones() {
        return requireEnabled(zones);
    }

    /**
     * Returns the warmup manager, for move / damage listeners.
     *
     * @return the warmup manager
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull WarmupManager warmups() {
        return requireEnabled(warmups);
    }

    /**
     * Returns the cooldown manager.
     *
     * @return the cooldown manager
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull CooldownManager cooldowns() {
        return requireEnabled(cooldowns);
    }

    private void startTeleportServices() {
        cooldowns = new CooldownManager();
        cooldownStorage = new CooldownStorage(getDataFolder().toPath().resolve(CooldownStorage.FILE_NAME));
        if (settings.cooldown().persist()) {
            try {
                cooldowns.load(cooldownStorage.load(message -> getLogger().warning(message)));
            } catch (IOException error) {
                getLogger().log(Level.WARNING, "Could not read " + CooldownStorage.FILE_NAME + "; starting with no cooldowns", error);
            }
        }
        scheduler.runAsyncTimer(this::saveCooldownsIfDirty, Duration.ofSeconds(30), Duration.ofSeconds(30));
        warmups = new WarmupManager(scheduler, messages, () -> settings().warmup());
        teleports = new TeleportService(scheduler, this::settings, messages, search, warmups, cooldowns,
                () -> EconomyServices.detect(getServer()), getLogger());
    }

    private void startInteractions() {
        PluginManager plugins = getServer().getPluginManager();
        biomeSelector = new BiomeSelectorGui(getServer(), scheduler, this::settings, messages, teleports, Biomes::exists);
        plugins.registerEvents(biomeSelector, this);
        plugins.registerEvents(new RtpSignListener(this, scheduler, this::settings, messages, teleports, Biomes::exists),
                this);

        zones = new ZoneManager(new ZoneStorage(getDataFolder().toPath().resolve(ZoneStorage.FILE_NAME)), scheduler,
                getLogger());
        try {
            zones.load(message -> getLogger().warning(message));
        } catch (IOException error) {
            getLogger().log(Level.WARNING, "Could not read " + ZoneStorage.FILE_NAME + "; starting with no zones", error);
        }
        plugins.registerEvents(new ZoneListener(getServer(), this::settings, messages, teleports, zones, Biomes::exists),
                this);
        getLogger().info("Loaded " + zones.zones().size() + " RTP zone(s).");
    }

    private void registerCommands() {
        bind("rtp", new RtpCommand(getServer(), this::settings, messages, teleports, biomeSelector, Biomes::exists));
        bind("claimrtpadmin", new AdminCommand(this, Biomes::exists));
        getServer().getPluginManager().registerEvents(new PlayerStateListener(teleports, warmups, zones), this);
    }

    private void bind(@NotNull String name, @NotNull TabExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Command /" + name + " is missing from plugin.yml; it won't work.");
            return;
        }
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    private void registerPlaceholders() {
        if (!getServer().getPluginManager().isPluginEnabled(PlaceholderApiHook.PLUGIN_NAME)
                || !configs.config().getBoolean("placeholderapi.register-expansion", true)) {
            return;
        }
        // Goes through PlaceholderApiHook so no PlaceholderAPI class is loaded when it's absent.
        unregisterPlaceholders = PlaceholderApiHook.registerExpansion(this);
        if (unregisterPlaceholders != null) {
            getLogger().info("Registered %claimmertp_*% placeholders.");
        } else {
            getLogger().warning("PlaceholderAPI refused the %claimmertp_*% expansion.");
        }
    }

    /**
     * Returns the active claim provider's name, for diagnostics.
     *
     * @return the name
     * @throws IllegalStateException if the plugin is not enabled
     */
    public @NotNull String claimProviderName() {
        ClaimProviderHolder holder = requireEnabled(claims);
        return holder.name() + (holder.isActive() ? "" : " (inactive)");
    }

    /** Runs on an async thread. */
    private void saveCooldownsIfDirty() {
        RtpSettings current = settings;
        if (current == null || !current.cooldown().persist() || !cooldowns.takeDirty()) {
            return;
        }
        try {
            cooldownStorage.save(cooldowns.snapshot());
        } catch (IOException error) {
            getLogger().log(Level.WARNING, "Could not save " + CooldownStorage.FILE_NAME, error);
        }
    }

    private void saveCooldownsNow() {
        RtpSettings current = settings;
        if (cooldowns == null || cooldownStorage == null || current == null || !current.cooldown().persist()) {
            return;
        }
        try {
            cooldownStorage.save(cooldowns.snapshot());
        } catch (IOException error) {
            getLogger().log(Level.WARNING, "Could not save " + CooldownStorage.FILE_NAME + " on shutdown", error);
        }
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

        logSoftDependency(plugins, BANKING, "RTP is free");
        if (!plugins.isPluginEnabled(BANKING) && settings().economy().enabled()) {
            getLogger().warning("economy.enabled is true in config.yml but NineTwoFiveBanking is not installed: "
                    + "players can use /rtp for free.");
        }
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
