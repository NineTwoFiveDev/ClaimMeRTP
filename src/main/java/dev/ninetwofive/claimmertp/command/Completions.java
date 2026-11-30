package dev.ninetwofive.claimmertp.command;

import dev.ninetwofive.claimmertp.settings.RtpSettings;
import dev.ninetwofive.claimmertp.util.Biomes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import org.bukkit.Server;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;

/**
 * Tab-completion helpers.
 */
final class Completions {

    private Completions() {
    }

    /** Filters options by a typed prefix, ignoring case, keeping order. */
    static @NotNull List<String> matching(@NotNull String typed, @NotNull Collection<String> options) {
        String prefix = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                out.add(option);
            }
        }
        return out;
    }

    /** Loaded worlds that are enabled for RTP. */
    static @NotNull List<String> enabledWorlds(@NotNull Server server, @NotNull RtpSettings settings) {
        return server.getWorlds().stream()
                .map(World::getName)
                .filter(name -> settings.enabledWorld(name).isPresent())
                .toList();
    }

    /** Biomes that may be targeted: the selector's list first, then every other allowed server biome. */
    static @NotNull List<String> biomes(@NotNull RtpSettings settings) {
        if (!settings.biomeSelector().enabled()) {
            return List.of();
        }
        return Stream.concat(settings.biomeSelector().biomes().keySet().stream(), Biomes.keys().stream())
                .distinct()
                .filter(key -> !settings.safety().blacklistedBiomes().contains(key))
                .map(Biomes::shortName)
                .toList();
    }
}
