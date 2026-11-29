package dev.ninetwofive.claimmertp.teleport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.ninetwofive.claimmertp.settings.RtpSettings;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.junit.jupiter.api.Test;

class RtpTargetsTest {

    private static World world(String name) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "World(" + name + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static RtpSettings settings(String yaml) throws IOException {
        return RtpSettings.parse(YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))),
                key -> null, warning -> { });
    }

    private final World overworld = world("world");
    private final World nether = world("world_nether");
    private final World lobby = world("lobby");
    private final Map<String, World> loaded = Map.of("world", overworld, "world_nether", nether, "lobby", lobby);

    @Test
    void resolvesRequestedCurrentAndFallbackWorlds() throws IOException {
        RtpSettings s = settings("""
                worlds:
                  world: {enabled: true}
                  world_nether: {enabled: false}
                fallback-world: world
                """);
        assertSame(overworld, RtpTargets.resolveWorld(s, loaded::get, "world", lobby).orElseThrow());
        assertTrue(RtpTargets.resolveWorld(s, loaded::get, "world_nether", overworld).isEmpty());
        assertTrue(RtpTargets.resolveWorld(s, loaded::get, "missing", overworld).isEmpty());
        assertSame(overworld, RtpTargets.resolveWorld(s, loaded::get, null, overworld).orElseThrow());
        assertSame(overworld, RtpTargets.resolveWorld(s, loaded::get, " ", lobby).orElseThrow(), "falls back");
    }

    @Test
    void checksBiomes() throws IOException {
        NamespacedKey plains = NamespacedKey.minecraft("plains");
        NamespacedKey deepDark = NamespacedKey.minecraft("deep_dark");
        RtpSettings s = settings("safety: {blacklisted-biomes: ['minecraft:deep_dark']}");
        assertEquals(RtpTargets.BiomeCheck.OK, RtpTargets.checkBiome(s, plains, key -> true));
        assertEquals(RtpTargets.BiomeCheck.UNKNOWN, RtpTargets.checkBiome(s, plains, key -> false));
        assertEquals(RtpTargets.BiomeCheck.BLACKLISTED, RtpTargets.checkBiome(s, deepDark, key -> true));
        RtpSettings off = settings("biome-selector: {enabled: false}");
        assertEquals(RtpTargets.BiomeCheck.DISABLED, RtpTargets.checkBiome(off, plains, key -> true));
        assertEquals("biome.disabled", RtpTargets.messageRoute(RtpTargets.BiomeCheck.DISABLED));
    }
}
