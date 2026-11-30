package dev.ninetwofive.claimmertp.command;

import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Parses {@code /rtp} arguments. Kept free of server calls so it can be unit tested.
 *
 * <ul>
 *   <li>{@code /rtp} teleports in the current world (or the fallback world).</li>
 *   <li>{@code /rtp <world>} or {@code /rtp <biome>} picks one; a world name wins over a biome.</li>
 *   <li>{@code /rtp <world> <biome>} picks both.</li>
 *   <li>{@code /rtp biome [world]} opens the biome selector.</li>
 *   <li>{@code /rtp cancel} cancels a running RTP.</li>
 * </ul>
 *
 * <p>The keywords only apply when no world has the same name.</p>
 */
public final class RtpArguments {

    /** Keywords that open the biome selector. */
    public static final Set<String> GUI_KEYWORDS = Set.of("biome", "biomes", "gui");
    /** Keyword that cancels a running RTP. */
    public static final String CANCEL_KEYWORD = "cancel";

    /** A parsed command. */
    public sealed interface Parsed permits Teleport, OpenSelector, Cancel, Usage {
    }

    /**
     * Run an RTP.
     *
     * @param world world name, or {@code null} for the current world
     * @param biome biome text, or {@code null} for any
     */
    public record Teleport(@Nullable String world, @Nullable String biome) implements Parsed {
    }

    /**
     * Open the biome selector.
     *
     * @param world world name, or {@code null} for the current world
     */
    public record OpenSelector(@Nullable String world) implements Parsed {
    }

    /** Cancel the running RTP. */
    public record Cancel() implements Parsed {
    }

    /** The arguments don't make sense; show usage. */
    public record Usage() implements Parsed {
    }

    private RtpArguments() {
    }

    /**
     * Parses arguments.
     *
     * @param args    the arguments
     * @param isWorld whether a name is a loaded world
     * @param isBiome whether a text names a biome on the server
     * @return the parsed command
     */
    public static @NotNull Parsed parse(@NotNull String[] args, @NotNull Predicate<String> isWorld,
                                        @NotNull Predicate<String> isBiome) {
        if (args.length == 0) {
            return new Teleport(null, null);
        }
        String first = args[0];
        String keyword = first.toLowerCase(Locale.ROOT);
        boolean firstIsWorld = isWorld.test(first);
        if (!firstIsWorld && keyword.equals(CANCEL_KEYWORD)) {
            return args.length == 1 ? new Cancel() : new Usage();
        }
        if (!firstIsWorld && GUI_KEYWORDS.contains(keyword)) {
            return switch (args.length) {
                case 1 -> new OpenSelector(null);
                case 2 -> new OpenSelector(args[1]);
                default -> new Usage();
            };
        }
        return switch (args.length) {
            case 1 -> !firstIsWorld && isBiome.test(first) ? new Teleport(null, first) : new Teleport(first, null);
            case 2 -> new Teleport(first, args[1]);
            default -> new Usage();
        };
    }
}
