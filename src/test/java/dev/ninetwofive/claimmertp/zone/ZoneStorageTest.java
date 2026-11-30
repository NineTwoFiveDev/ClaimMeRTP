package dev.ninetwofive.claimmertp.zone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZoneStorageTest {

    @TempDir
    Path dir;

    @Test
    void roundTrip() throws IOException {
        ZoneStorage storage = new ZoneStorage(dir.resolve("data").resolve(ZoneStorage.FILE_NAME));
        List<RtpZone> zones = List.of(
                new RtpZone("spawn", "world", -3, 60, -3, 3, 66, 3, "world", null),
                new RtpZone("desert", "world", 100, 0, 100, 110, 5, 110, "world_nether", "minecraft:desert"));
        storage.save(zones);
        List<String> warnings = new ArrayList<>();
        assertEquals(zones, storage.load(warnings::add));
        assertTrue(warnings.isEmpty(), warnings.toString());

        storage.save(List.of());
        assertTrue(storage.load(warnings::add).isEmpty());
    }

    @Test
    void missingFileIsEmptyAndBrokenEntriesAreSkipped() throws IOException {
        Path file = dir.resolve(ZoneStorage.FILE_NAME);
        ZoneStorage storage = new ZoneStorage(file);
        List<String> warnings = new ArrayList<>();
        assertTrue(storage.load(warnings::add).isEmpty());

        Files.writeString(file, """
                zones:
                  good:
                    world: world
                    min: {x: 0, y: 0, z: 0}
                    max: {x: 1, y: 1, z: 1}
                    target-world: world
                  no-bounds:
                    world: world
                    target-world: world
                  'bad name':
                    world: world
                    min: {x: 0, y: 0, z: 0}
                    max: {x: 1, y: 1, z: 1}
                    target-world: world
                """);
        List<RtpZone> loaded = storage.load(warnings::add);
        assertEquals(1, loaded.size());
        assertEquals("good", loaded.get(0).name());
        assertEquals(2, warnings.size(), warnings.toString());
    }
}
