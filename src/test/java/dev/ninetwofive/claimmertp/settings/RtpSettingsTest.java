package dev.ninetwofive.claimmertp.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.Test;

class RtpSettingsTest {

    private final List<String> warnings = new ArrayList<>();

    private RtpSettings parse(InputStream in) throws IOException {
        return RtpSettings.parse(YamlDocument.create(in), key -> null, warnings::add);
    }

    private RtpSettings parse(String yaml) throws IOException {
        return parse(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void bundledConfigParses() throws IOException {
        RtpSettings s;
        try (InputStream in = Objects.requireNonNull(getClass().getResourceAsStream("/config.yml"))) {
            s = parse(in);
        }
        // Tags can't be resolved without a server; that's the only expected warning.
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("#minecraft:leaves"));

        WorldSettings world = s.enabledWorld("WORLD").orElseThrow();
        assertEquals(500, world.minRadius());
        assertEquals(5000, world.maxRadius());
        assertEquals(SearchShape.CIRCLE, world.shape());
        assertTrue(world.cooldownSeconds().isEmpty());
        assertTrue(s.enabledWorld("world_nether").isEmpty(), "nether is disabled by default");
        assertEquals(120, s.world("world_nether").orElseThrow().maxY().getAsInt());
        assertEquals("world", s.fallbackWorld().orElseThrow());

        assertEquals(8, s.search().attemptsPerBatch());
        assertEquals(120, s.search().maxAttempts());
        assertEquals(250, s.search().biomeMaxAttempts());
        assertEquals(2, s.claims().bufferChunks());
        assertFalse(s.safety().unsafeBlocks().matches(Material.STONE));
        assertTrue(s.safety().unsafeBlocks().matches(Material.MAGMA_BLOCK));
        assertTrue(s.safety().unsafeGround().matches(Material.WATER));
        assertTrue(s.safety().minY().isEmpty());
        assertTrue(s.safety().maxY().isEmpty());
        assertTrue(s.safety().blacklistedBiomes().contains(NamespacedKey.minecraft("deep_dark")));

        assertTrue(s.biomeSelector().enabled());
        assertEquals(3, s.biomeSelector().rows());
        assertEquals(12, s.biomeSelector().biomes().size());
        assertEquals(NamespacedKey.minecraft("plains"), s.biomeSelector().biomes().keySet().iterator().next());
        assertEquals(Material.SAND, s.biomeSelector().biomes().get(NamespacedKey.minecraft("desert")));
        assertEquals("[rtp]", s.signs().createTag());
        assertEquals(4, s.signs().lines().size());
        assertTrue(s.signs().applyWarmup());
        assertEquals(3, s.zones().triggerCooldownSeconds());
        assertFalse(s.zones().applyWarmup());
        assertTrue(s.zones().applyCost());

        assertTrue(s.warmup().isActive());
        assertEquals(5, s.warmup().seconds());
        assertEquals(0.5, s.warmup().moveTolerance());
        assertEquals(300, s.cooldown().seconds());
        assertEquals(java.util.Map.of("vip", 120, "mvp", 30), s.cooldown().groups());
        assertFalse(s.economy().enabled());
        assertEquals(100.0, s.economy().cost());
        assertTrue(s.economy().chargeUpfront());
        assertEquals(3, s.teleport().invulnerabilitySeconds());
        assertEquals(NamespacedKey.minecraft("entity.enderman.teleport"), s.teleport().sound());
        assertEquals(1500, s.teleport().titleStayMs());
    }

    @Test
    void clampsAndReportsBadValues() throws IOException {
        RtpSettings s = parse("""
                worlds:
                  w:
                    min-radius: 1000
                    max-radius: 100
                    shape: hexagon
                search:
                  attempts-per-batch: 0
                  backoff-multiplier: 0.5
                  initial-backoff-ticks: 10
                  max-backoff-ticks: 2
                safety:
                  hazard-radius: 50
                  min-y: 100
                  max-y: 50
                  unsafe-blocks: [NOT_A_BLOCK, LAVA]
                claimme:
                  buffer-chunks: 99
                """);
        WorldSettings w = s.world("w").orElseThrow();
        assertEquals(1016, w.maxRadius());
        assertEquals(SearchShape.CIRCLE, w.shape());
        assertEquals(1, s.search().attemptsPerBatch());
        assertEquals(1.5, s.search().backoffMultiplier());
        assertEquals(10, s.search().maxBackoffTicks());
        assertEquals(SafetySettings.MAX_HAZARD_RADIUS, s.safety().hazardRadius());
        assertTrue(s.safety().minY().isEmpty());
        assertTrue(s.safety().unsafeBlocks().matches(Material.LAVA));
        assertFalse(s.safety().unsafeBlocks().matches(Material.STONE));
        assertEquals(ClaimSettings.MAX_BUFFER_CHUNKS, s.claims().bufferChunks());
        assertEquals(9, warnings.size(), String.join("\n", warnings));
    }

    @Test
    void missingWorldsDisablesEverything() throws IOException {
        RtpSettings s = parse("debug: true\n");
        assertTrue(s.worlds().isEmpty());
        assertTrue(s.debug());
        assertTrue(s.fallbackWorld().isEmpty());
        assertEquals(1, warnings.size());
    }

    @Test
    void phaseFourSectionsAreValidated() throws IOException {
        StringBuilder yaml = new StringBuilder("""
                biome-selector:
                  rows: 1
                  biomes:
                    'not a biome!': STONE
                    minecraft:plains: NOT_A_MATERIAL
                """);
        for (int i = 0; i < 10; i++) {
            yaml.append("    minecraft:biome_").append(i).append(": STONE\n");
        }
        yaml.append("""
                signs:
                  create-tag: '  '
                  lines: [a, b, c, d, e]
                zones:
                  trigger-cooldown-seconds: 9999
                """);
        RtpSettings s = parse(yaml.toString());
        assertEquals(11, s.biomeSelector().biomes().size());
        assertEquals(Material.GRASS_BLOCK, s.biomeSelector().biomes().get(NamespacedKey.minecraft("plains")));
        assertEquals(2, s.biomeSelector().rows(), "rows grow to fit the biomes");
        assertEquals("[rtp]", s.signs().createTag());
        assertEquals(List.of("a", "b", "c", "d"), s.signs().lines());
        assertEquals(300, s.zones().triggerCooldownSeconds());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("not a biome!")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("NOT_A_MATERIAL")), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("rows")), warnings.toString());
    }
}
