package dev.ninetwofive.claimmertp.teleport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CooldownStorageTest {

    @TempDir
    Path dir;

    @Test
    void missingFileIsEmpty() throws IOException {
        assertTrue(new CooldownStorage(dir.resolve("none.properties")).load(m -> { }).isEmpty());
    }

    @Test
    void roundTrip() throws IOException {
        Path file = dir.resolve("sub").resolve(CooldownStorage.FILE_NAME);
        CooldownStorage storage = new CooldownStorage(file);
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        storage.save(Map.of(a, 1_000L, b, 2_000L));
        assertTrue(Files.isRegularFile(file));
        assertFalse(Files.exists(file.resolveSibling(CooldownStorage.FILE_NAME + ".tmp")));
        assertEquals(Map.of(a, 1_000L, b, 2_000L), storage.load(m -> { }));

        storage.save(Map.of(a, 5L));
        assertEquals(Map.of(a, 5L), storage.load(m -> { }), "save replaces the file");
    }

    @Test
    void skipsMalformedLines() throws IOException {
        Path file = dir.resolve(CooldownStorage.FILE_NAME);
        UUID good = UUID.randomUUID();
        Files.writeString(file, good + "=42\nnot-a-uuid=1\n" + UUID.randomUUID() + "=soon\n", StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        assertEquals(Map.of(good, 42L), new CooldownStorage(file).load(warnings::add));
        assertEquals(2, warnings.size());
    }
}
