package dev.ninetwofive.claimmertp.zone;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes {@code zones.yml}. Saves are atomic (write a temp file, then move) and serialised,
 * so a crash mid-save never leaves a half-written file.
 */
public final class ZoneStorage {

    /** File name inside the plugin's data folder. */
    public static final String FILE_NAME = "zones.yml";

    private static final String ROOT = "zones";

    private final Path file;

    /**
     * Creates storage for a file.
     *
     * @param file the {@code zones.yml} path
     */
    public ZoneStorage(@NotNull Path file) {
        this.file = Objects.requireNonNull(file, "file");
    }

    /**
     * Loads all zones. Broken entries are skipped with a warning.
     *
     * @param warnings receives one message per skipped entry
     * @return the zones, empty if the file does not exist
     * @throws IOException if the file can't be read or parsed
     */
    public @NotNull List<RtpZone> load(@NotNull Consumer<String> warnings) throws IOException {
        List<RtpZone> zones = new ArrayList<>();
        if (!Files.isRegularFile(file)) {
            return zones;
        }
        YamlDocument doc;
        try (InputStream in = Files.newInputStream(file)) {
            doc = YamlDocument.create(in);
        }
        Section root = doc.getSection(ROOT);
        if (root == null) {
            return zones;
        }
        for (Object key : root.getKeys()) {
            String name = String.valueOf(key);
            Section zone = root.getSection(name);
            if (zone == null) {
                warnings.accept(FILE_NAME + ": zone '" + name + "' is not a section; skipped");
                continue;
            }
            String world = zone.getString("world");
            String target = zone.getString("target-world");
            if (world == null || target == null || !zone.isInt("min.x") || !zone.isInt("max.x")
                    || !zone.isInt("min.y") || !zone.isInt("max.y") || !zone.isInt("min.z") || !zone.isInt("max.z")) {
                warnings.accept(FILE_NAME + ": zone '" + name + "' is missing world, target-world or bounds; skipped");
                continue;
            }
            try {
                zones.add(new RtpZone(RtpZone.normalise(name), world,
                        zone.getInt("min.x"), zone.getInt("min.y"), zone.getInt("min.z"),
                        zone.getInt("max.x"), zone.getInt("max.y"), zone.getInt("max.z"),
                        target, zone.getString("biome")));
            } catch (IllegalArgumentException error) {
                warnings.accept(FILE_NAME + ": " + error.getMessage() + "; skipped");
            }
        }
        return zones;
    }

    /**
     * Writes all zones, replacing the file.
     *
     * @param zones the zones
     * @throws IOException if the file can't be written
     */
    public synchronized void save(@NotNull Collection<RtpZone> zones) throws IOException {
        YamlDocument doc = YamlDocument.create(InputStream.nullInputStream());
        doc.set(ROOT, new java.util.LinkedHashMap<>());
        for (RtpZone zone : zones) {
            String p = ROOT + "." + zone.name() + ".";
            doc.set(p + "world", zone.world());
            doc.set(p + "min.x", zone.minX());
            doc.set(p + "min.y", zone.minY());
            doc.set(p + "min.z", zone.minZ());
            doc.set(p + "max.x", zone.maxX());
            doc.set(p + "max.y", zone.maxY());
            doc.set(p + "max.z", zone.maxZ());
            doc.set(p + "target-world", zone.targetWorld());
            if (zone.biome() != null) {
                doc.set(p + "biome", zone.biome());
            }
        }
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
            writer.write("# RTP zones. Managed by /claimrtpadmin zone; edit only while the server is stopped.\n");
            writer.write(doc.dump());
        }
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException error) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
