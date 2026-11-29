package dev.ninetwofive.claimmertp.search;

import dev.ninetwofive.claimmertp.claim.ChunkPos;
import org.jetbrains.annotations.NotNull;

/**
 * A block column (X/Z) chosen as a landing candidate.
 *
 * @param x block X
 * @param z block Z
 */
public record BlockColumn(int x, int z) {

    /**
     * Returns the chunk containing this column.
     *
     * @return the chunk
     */
    public @NotNull ChunkPos chunk() {
        return ChunkPos.ofBlock(x, z);
    }

    /**
     * Returns a column at the same position inside another chunk.
     *
     * @param chunk the target chunk
     * @return the moved column
     */
    public @NotNull BlockColumn moveTo(@NotNull ChunkPos chunk) {
        return new BlockColumn((chunk.x() << 4) | (x & 15), (chunk.z() << 4) | (z & 15));
    }
}
