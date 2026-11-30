package dev.ninetwofive.claimmertp.teleport;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * Saves cooldowns to {@code cooldowns.properties} as {@code <uuid>=<expiry epoch millis>}.
 *
 * <p>Writes go to a temporary file that is then moved into place, so a crash mid-write never leaves
 * a corrupt file. Performs blocking I/O: call it from an async thread, except during shutdown.</p>
 */
public final class CooldownStorage {

    /** File name inside the plugin's data folder. */
    public static final String FILE_NAME = "cooldowns.properties";

    private final Path file;

    /**
     * Creates storage for a file.
     *
     * @param file the properties file
     */
    public CooldownStorage(@NotNull Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    /**
     * Reads saved cooldowns. A missing file yields an empty map; malformed lines are skipped.
     *
     * @param warnings receives one message per skipped line
     * @return player → expiry
     * @throws IOException if the file exists but cannot be read
     */
    public @NotNull Map<UUID, Long> load(@NotNull Consumer<String> warnings) throws IOException {
        Map<UUID, Long> out = new HashMap<>();
        if (!Files.isRegularFile(file)) {
            return out;
        }
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        for (String key : properties.stringPropertyNames()) {
            try {
                out.put(UUID.fromString(key), Long.parseLong(properties.getProperty(key).trim()));
            } catch (IllegalArgumentException error) {
                warnings.accept(FILE_NAME + ": skipped invalid entry '" + key + "'");
            }
        }
        return out;
    }

    /**
     * Writes cooldowns, replacing the file atomically where the file system allows.
     *
     * @param cooldowns player → expiry
     * @throws IOException if the file cannot be written
     */
    public void save(@NotNull Map<UUID, Long> cooldowns) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Properties properties = new Properties();
        cooldowns.forEach((id, expiry) -> properties.setProperty(id.toString(), Long.toString(expiry)));
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            properties.store(writer, "ClaimMeRTP cooldowns: player UUID = expiry (epoch millis). Do not edit while running.");
        }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
