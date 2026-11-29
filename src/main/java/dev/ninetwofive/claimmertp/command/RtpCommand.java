package dev.ninetwofive.claimmertp.command;

import dev.ninetwofive.claimmertp.config.Messages;
import dev.ninetwofive.claimmertp.gui.BiomeSelectorGui;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.teleport.RtpOptions;
import dev.ninetwofive.claimmertp.teleport.TeleportService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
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
 * {@code /rtp}. See {@link RtpArguments} for the syntax.
 *
 * <p>On Folia player commands run on the player's region thread; everything this command calls is safe
 * from any thread anyway.</p>
 */
public final class RtpCommand implements TabExecutor {

    /** Base permission. */
    public static final String USE_PERMISSION = "claimmertp.use";

    private final Server server;
    private final Supplier<RtpSettings> settings;
    private final Messages messages;
    private final TeleportService teleports;
    private final BiomeSelectorGui selector;
    private final Targets targets;

    /**
     * Creates the command.
     *
     * @param server      the server
     * @param settings    current settings
     * @param messages    message renderer
     * @param teleports   the teleport service
     * @param selector    the biome selector
     * @param biomeExists whether the server knows a biome
     */
    public RtpCommand(@NotNull Server server, @NotNull Supplier<RtpSettings> settings, @NotNull Messages messages,
                      @NotNull TeleportService teleports, @NotNull BiomeSelectorGui selector,
                      @NotNull Predicate<NamespacedKey> biomeExists) {
        this.server = Objects.requireNonNull(server, "server");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.messages = Objects.requireNonNull(messages, "messages");
        this.teleports = Objects.requireNonNull(teleports, "teleports");
        this.selector = Objects.requireNonNull(selector, "selector");
        this.targets = new Targets(server, messages, biomeExists);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label,
                             @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            messages.send(sender, "general.players-only");
            return true;
        }
        if (!player.hasPermission(USE_PERMISSION)) {
            messages.send(player, "general.no-permission");
            return true;
        }
        RtpSettings snapshot = settings.get();
        RtpArguments.Parsed parsed = RtpArguments.parse(args, name -> server.getWorld(name) != null, targets::isBiome);
        switch (parsed) {
            case RtpArguments.Usage usage -> messages.send(player, "rtp.usage", Placeholder.unparsed("label", label));
            case RtpArguments.Cancel cancel -> messages.send(player,
                    teleports.cancel(player.getUniqueId()) ? "rtp.cancelled" : "rtp.nothing-to-cancel");
            case RtpArguments.OpenSelector open -> {
                World world = targets.world(snapshot, player, open.world(), player.getWorld(), player);
                if (world != null) {
                    selector.open(player, world);
                }
            }
            case RtpArguments.Teleport teleport -> teleport(player, snapshot, teleport);
        }
        return true;
    }

    private void teleport(@NotNull Player player, @NotNull RtpSettings snapshot,
                          @NotNull RtpArguments.Teleport teleport) {
        if (teleport.biome() != null && !player.hasPermission(BiomeSelectorGui.PERMISSION)) {
            messages.send(player, "biome.no-permission");
            return;
        }
        World world = targets.world(snapshot, player, teleport.world(), player.getWorld(), player);
        if (world == null) {
            return;
        }
        Set<NamespacedKey> biomes = targets.biomes(snapshot, player, teleport.biome());
        if (biomes == null) {
            return;
        }
        teleports.request(player, RtpOptions.standard(world, biomes));
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                                @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player) || !player.hasPermission(USE_PERMISSION)) {
            return List.of();
        }
        RtpSettings snapshot = settings.get();
        boolean biomes = player.hasPermission(BiomeSelectorGui.PERMISSION) && snapshot.biomeSelector().enabled();
        List<String> worlds = Completions.enabledWorlds(server, snapshot).stream()
                .filter(name -> {
                    World world = server.getWorld(name);
                    return world != null && (world.equals(player.getWorld()) || Targets.mayTarget(player, world));
                })
                .toList();
        if (args.length == 1) {
            List<String> options = new ArrayList<>(worlds);
            options.add(RtpArguments.CANCEL_KEYWORD);
            if (biomes) {
                options.add("biome");
                options.addAll(Completions.biomes(snapshot));
            }
            return Completions.matching(args[0], options);
        }
        if (args.length == 2) {
            boolean guiKeyword = RtpArguments.GUI_KEYWORDS.contains(args[0].toLowerCase(Locale.ROOT))
                    && server.getWorld(args[0]) == null;
            if (guiKeyword) {
                return Completions.matching(args[1], worlds);
            }
            if (biomes && server.getWorld(args[0]) != null) {
                return Completions.matching(args[1], Completions.biomes(snapshot));
            }
        }
        return List.of();
    }
}
