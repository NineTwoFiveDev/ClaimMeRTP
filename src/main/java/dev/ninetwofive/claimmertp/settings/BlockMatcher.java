package dev.ninetwofive.claimmertp.settings;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A set of block types configured as {@link Material} names or block tags ({@code #minecraft:leaves}).
 *
 * <p>Item-only names are accepted but can never match a block. Tags are expanded to their materials
 * when the matcher is built, so {@link #matches(Material)} is a
 * single {@link EnumSet} lookup and is safe to call from any thread.</p>
 */
public final class BlockMatcher {

    private static final BlockMatcher EMPTY = new BlockMatcher(EnumSet.noneOf(Material.class));

    private final Set<Material> materials;

    private BlockMatcher(@NotNull Set<Material> materials) {
        this.materials = materials;
    }

    /**
     * Returns a matcher that matches nothing.
     *
     * @return the empty matcher
     */
    public static @NotNull BlockMatcher empty() {
        return EMPTY;
    }

    /**
     * Builds a matcher from configured entries.
     *
     * @param entries     material names (case-insensitive) or tags prefixed with {@code #}
     * @param tagResolver looks up a block tag by key; returns {@code null} if unknown
     * @param warnings    receives a message for every entry that could not be resolved
     * @return the matcher
     */
    public static @NotNull BlockMatcher parse(@NotNull Collection<String> entries,
                                              @NotNull Function<NamespacedKey, @Nullable Tag<Material>> tagResolver,
                                              @NotNull Consumer<String> warnings) {
        EnumSet<Material> out = EnumSet.noneOf(Material.class);
        for (String raw : entries) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String entry = raw.trim();
            if (entry.startsWith("#")) {
                NamespacedKey key = NamespacedKey.fromString(entry.substring(1).toLowerCase(Locale.ROOT));
                Tag<Material> tag = key == null ? null : tagResolver.apply(key);
                if (tag == null) {
                    warnings.accept("Unknown block tag '" + entry + "'");
                    continue;
                }
                out.addAll(tag.getValues());
                continue;
            }
            Material material = Material.matchMaterial(entry);
            if (material == null) {
                warnings.accept("Unknown block '" + entry + "'");
                continue;
            }
            out.add(material);
        }
        return out.isEmpty() ? EMPTY : new BlockMatcher(out);
    }

    /**
     * Returns whether a block type is in this set.
     *
     * @param material the block type
     * @return {@code true} if it matches
     */
    public boolean matches(@NotNull Material material) {
        return materials.contains(Objects.requireNonNull(material, "material"));
    }

    /**
     * Returns the matched materials, sorted by name, for diagnostics.
     *
     * @return the materials
     */
    public @NotNull List<Material> materials() {
        List<Material> list = new ArrayList<>(materials);
        list.sort((a, b) -> a.name().compareTo(b.name()));
        return List.copyOf(list);
    }
}
