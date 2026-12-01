package dev.ninetwofive.claimmertp.command;

import dev.ninetwofive.claimmertp.ClaimMeRTPPlugin;
import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.economy.EconomyServices;
import dev.ninetwofive.claimmertp.search.SearchQueue;
import dev.ninetwofive.claimmertp.search.SearchSource;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.teleport.RtpOptions;
import dev.ninetwofive.claimmertp.teleport.RtpOutcome;
import dev.ninetwofive.claimmertp.zone.RtpZone;
import dev.ninetwofive.claimmertp.zone.ZoneManager;
import dev.ninetwofive.claimmertp.zone.ZoneManager.Corner;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Predicate;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * {@code /claimrtpadmin}: reload, send, sign, zone and debug.
 *
 * <p>Runs on the sender's thread (the global thread for the console on Folia). Everything it calls is
 * thread-safe: teleports move to the target player's thread, zone changes save asynchronously.</p>
 */
public final class AdminCommand implements TabExecutor {

    private static final String PERMISSION = "claimmertp.admin.";
    private static final List<String> SUBCOMMANDS = List.of("help", "reload", "send", "sign", "zone", "debug");
    private static final List<String> ZONE_ACTIONS = List.of("pos1", "pos2", "create", "remove", "list");

    private final ClaimMeRTPPlugin plugin;
    private final Server server;
    private final Messages messages;
    private final Targets targets;

    /**
     * Creates the command.
     *
     * @param plugin      the plugin, for its services
     * @param biomeExists whether the server knows a biome
     */
    public AdminCommand(@NotNull ClaimMeRTPPlugin plugin, @NotNull Predicate<NamespacedKey> biomeExists) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.server = plugin.getServer();
        this.messages = plugin.messages();
        this.targets = new Targets(server, messages, biomeExists);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        TagResolver labelTag = Placeholder.unparsed("label", label);
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        if (!SUBCOMMANDS.contains(sub)) {
            messages.send(sender, "general.unknown-subcommand", labelTag);
            return true;
        }
        if (!sub.equals("help") && !sender.hasPermission(PERMISSION + sub)) {
            messages.send(sender, "general.no-permission");
            return true;
        }
        String[] rest = Arrays.copyOfRange(args, Math.min(1, args.length), args.length);
        switch (sub) {
            case "reload" -> reload(sender);
            case "send" -> send(sender, rest, labelTag);
            case "sign" -> sendLines(sender, "admin.sign-help",
                    Placeholder.unparsed("tag", plugin.settings().signs().createTag()));
            case "zone" -> zone(sender, rest, labelTag);
            case "debug" -> debug(sender);
            default -> sendLines(sender, "admin.help", labelTag);
        }
        return true;
    }

    private void reload(@NotNull CommandSender sender) {
        long start = System.nanoTime();
        try {
            plugin.reloadConfiguration();
        } catch (IOException | RuntimeException error) {
            plugin.getLogger().log(Level.WARNING, "Reload failed", error);
            messages.send(sender, "general.reload-failed",
                    Placeholder.unparsed("error", String.valueOf(error.getMessage())));
            return;
        }
        long millis = (System.nanoTime() - start) / 1_000_000L;
        messages.send(sender, "general.reloaded", Placeholder.unparsed("time", Long.toString(millis)));
    }

    private void send(@NotNull CommandSender sender, @NotNull String[] args, @NotNull TagResolver labelTag) {
        if (args.length < 1 || args.length > 3) {
            messages.send(sender, "admin.send-usage", labelTag);
            return;
        }
        Player target = server.getPlayerExact(args[0]);
        if (target == null) {
            messages.send(sender, "general.player-not-found", Placeholder.unparsed("player", args[0]));
            return;
        }
        RtpSettings snapshot = plugin.settings();
        World world = targets.world(snapshot, sender, args.length >= 2 ? args[1] : null, target.getWorld(), null);
        if (world == null) {
            return;
        }
        Set<NamespacedKey> biomes = targets.biomes(snapshot, sender, args.length == 3 ? args[2] : null);
        if (biomes == null) {
            return;
        }
        String name = target.getName();
        messages.send(sender, "admin.sent", Placeholder.unparsed("player", name));
        plugin.teleports().request(target, new RtpOptions(world, biomes, SearchSource.ADMIN, false, false, false))
                .thenAccept(outcome -> {
                    if (outcome != RtpOutcome.TELEPORTED) {
                        messages.send(sender, "admin.send-failed", Placeholder.unparsed("player", name),
                                Placeholder.unparsed("reason", outcome.name().toLowerCase(Locale.ROOT).replace('_', ' ')));
                    }
                });
    }

    private void zone(@NotNull CommandSender sender, @NotNull String[] args, @NotNull TagResolver labelTag) {
        ZoneManager zones = plugin.zones();
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "pos1", "pos2" -> {
                if (!(sender instanceof Player player)) {
                    messages.send(sender, "general.players-only");
                    return;
                }
                if (action.equals("pos1")) {
                    zones.setFirst(player.getUniqueId(), player.getLocation());
                } else {
                    zones.setSecond(player.getUniqueId(), player.getLocation());
                }
                Corner corner = Corner.of(player.getLocation());
                messages.send(player, "zone.corner-set", Placeholder.unparsed("corner", action.substring(3)),
                        Placeholder.unparsed("x", Integer.toString(corner.x())),
                        Placeholder.unparsed("y", Integer.toString(corner.y())),
                        Placeholder.unparsed("z", Integer.toString(corner.z())),
                        Placeholder.unparsed("world", corner.world()));
            }
            case "create" -> createZone(sender, args, labelTag, zones);
            case "remove" -> {
                if (args.length != 2) {
                    messages.send(sender, "zone.usage", labelTag);
                    return;
                }
                String name = RtpZone.normalise(args[1]);
                messages.send(sender, zones.remove(name) ? "zone.removed" : "zone.not-found",
                        Placeholder.unparsed("zone", name));
            }
            case "list" -> listZones(sender, zones);
            default -> messages.send(sender, "zone.usage", labelTag);
        }
    }

    private void createZone(@NotNull CommandSender sender, @NotNull String[] args, @NotNull TagResolver labelTag,
                            @NotNull ZoneManager zones) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.players-only");
            return;
        }
        if (args.length < 2 || args.length > 4) {
            messages.send(sender, "zone.usage", labelTag);
            return;
        }
        String name = RtpZone.normalise(args[1]);
        ZoneManager.Selection selection = zones.selection(player.getUniqueId());
        if (selection.first() == null || selection.second() == null) {
            messages.send(player, "zone.selection-incomplete", labelTag);
            return;
        }
        RtpSettings snapshot = plugin.settings();
        String worldName = args.length >= 3 ? args[2] : selection.first().world();
        World target = targets.world(snapshot, player, worldName, player.getWorld(), null);
        if (target == null) {
            return;
        }
        Set<NamespacedKey> biomes = targets.biomes(snapshot, player, args.length == 4 ? args[3] : null);
        if (biomes == null) {
            return;
        }
        String biome = biomes.isEmpty() ? null : biomes.iterator().next().asString();
        ZoneManager.CreateResult result = zones.create(player.getUniqueId(), name, target.getName(), biome);
        TagResolver zoneTag = Placeholder.unparsed("zone", name);
        switch (result) {
            case CREATED -> messages.send(player, "zone.created", zoneTag);
            case EXISTS -> messages.send(player, "zone.exists", zoneTag);
            case INVALID_NAME -> messages.send(player, "zone.invalid-name", zoneTag);
            case DIFFERENT_WORLDS -> messages.send(player, "zone.different-worlds");
            case SELECTION_INCOMPLETE -> messages.send(player, "zone.selection-incomplete", labelTag);
        }
    }

    private void listZones(@NotNull CommandSender sender, @NotNull ZoneManager zones) {
        List<RtpZone> all = List.copyOf(zones.zones());
        if (all.isEmpty()) {
            messages.send(sender, "zone.list-empty");
            return;
        }
        messages.send(sender, "zone.list-header", Placeholder.unparsed("count", Integer.toString(all.size())));
        String any = plainAny();
        for (RtpZone zone : all) {
            messages.send(sender, "zone.list-entry",
                    Placeholder.unparsed("zone", zone.name()),
                    Placeholder.unparsed("world", zone.world()),
                    Placeholder.unparsed("min", zone.minX() + " " + zone.minY() + " " + zone.minZ()),
                    Placeholder.unparsed("max", zone.maxX() + " " + zone.maxY() + " " + zone.maxZ()),
                    Placeholder.unparsed("target", zone.targetWorld()),
                    Placeholder.unparsed("biome", zone.biome() == null ? any : zone.biome()));
        }
    }

    private @NotNull String plainAny() {
        Component rendered = messages.render("biome.any");
        return rendered == null ? "any" : PlainTextComponentSerializer.plainText().serialize(rendered);
    }

    private void debug(@NotNull CommandSender sender) {
        RtpSettings snapshot = plugin.settings();
        SearchQueue queue = plugin.search().queue();
        StringJoiner cache = new StringJoiner(", ");
        for (World world : server.getWorlds()) {
            if (snapshot.enabledWorld(world.getName()).isPresent()) {
                cache.add(world.getName() + " " + plugin.search().cache().size(world.getUID()));
            }
        }
        long busy = server.getOnlinePlayers().stream()
                .filter(player -> plugin.teleports().isBusy(player.getUniqueId()))
                .count();
        sendLines(sender, "admin.debug",
                Placeholder.unparsed("platform", plugin.platform().displayName()),
                Placeholder.unparsed("claims", plugin.claimProviderName()),
                Placeholder.unparsed("economy", EconomyServices.detect(server).isAvailable() ? "NineTwoFiveBanking" : "none"),
                Placeholder.unparsed("running", Integer.toString(queue.runningCount())),
                Placeholder.unparsed("queued", Integer.toString(queue.waitingCount())),
                Placeholder.unparsed("cache", cache.length() == 0 ? "-" : cache.toString()),
                Placeholder.unparsed("zones", Integer.toString(plugin.zones().zones().size())),
                Placeholder.unparsed("busy", Long.toString(busy)));
    }

    private void sendLines(@NotNull CommandSender sender, @NotNull String route, @NotNull TagResolver... resolvers) {
        messages.renderLines(sender, route, resolvers).forEach(sender::sendMessage);
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> allowed = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.equals("help") || sender.hasPermission(PERMISSION + sub)) {
                    allowed.add(sub);
                }
            }
            return Completions.matching(args[0], allowed);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (!SUBCOMMANDS.contains(sub) || sub.equals("help") || !sender.hasPermission(PERMISSION + sub)) {
            return List.of();
        }
        RtpSettings snapshot = plugin.settings();
        if (sub.equals("send")) {
            return switch (args.length) {
                case 2 -> Completions.matching(args[1], server.getOnlinePlayers().stream().map(Player::getName).toList());
                case 3 -> Completions.matching(args[2], Completions.enabledWorlds(server, snapshot));
                case 4 -> Completions.matching(args[3], Completions.biomes(snapshot));
                default -> List.of();
            };
        }
        if (sub.equals("zone")) {
            if (args.length == 2) {
                return Completions.matching(args[1], ZONE_ACTIONS);
            }
            String action = args[1].toLowerCase(Locale.ROOT);
            if (action.equals("remove") && args.length == 3) {
                return Completions.matching(args[2], plugin.zones().zones().stream().map(RtpZone::name).toList());
            }
            if (action.equals("create")) {
                return switch (args.length) {
                    case 4 -> Completions.matching(args[3], Completions.enabledWorlds(server, snapshot));
                    case 5 -> Completions.matching(args[4], Completions.biomes(snapshot));
                    default -> List.of();
                };
            }
        }
        return List.of();
    }
}
