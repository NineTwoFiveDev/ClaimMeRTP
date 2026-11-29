package dev.ninetwofive.claimmertp.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.util.Set;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class RtpArgumentsTest {

    private final Set<String> worlds = Set.of("world", "world_nether", "cancel");
    private final Predicate<String> isWorld = worlds::contains;
    private final Predicate<String> isBiome = Set.of("desert", "minecraft:plains")::contains;

    private RtpArguments.Parsed parse(String... args) {
        return RtpArguments.parse(args, isWorld, isBiome);
    }

    @Test
    void plainAndWorldAndBiome() {
        assertEquals(new RtpArguments.Teleport(null, null), parse());
        assertEquals(new RtpArguments.Teleport("world_nether", null), parse("world_nether"));
        assertEquals(new RtpArguments.Teleport(null, "desert"), parse("desert"));
        assertEquals(new RtpArguments.Teleport("typo", null), parse("typo"), "unknown text reports a missing world");
        assertEquals(new RtpArguments.Teleport("world", "desert"), parse("world", "desert"));
        assertInstanceOf(RtpArguments.Usage.class, parse("a", "b", "c"));
    }

    @Test
    void keywords() {
        assertEquals(new RtpArguments.OpenSelector(null), parse("biome"));
        assertEquals(new RtpArguments.OpenSelector("world"), parse("GUI", "world"));
        assertInstanceOf(RtpArguments.Usage.class, parse("biome", "world", "x"));
        assertEquals(new RtpArguments.Teleport("cancel", null), parse("cancel"), "a world named cancel wins");
    }

    @Test
    void cancelWhenNoWorldHasTheName() {
        RtpArguments.Parsed parsed = RtpArguments.parse(new String[]{"Cancel"}, name -> false, name -> false);
        assertInstanceOf(RtpArguments.Cancel.class, parsed);
        assertInstanceOf(RtpArguments.Usage.class,
                RtpArguments.parse(new String[]{"cancel", "now"}, name -> false, name -> false));
    }
}
