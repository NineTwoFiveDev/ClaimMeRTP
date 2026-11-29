package dev.ninetwofive.claimmertp.claim;

/**
 * A chunk position within a world ({@code blockX >> 4}, {@code blockZ >> 4}).
 *
 * @param x chunk X
 * @param z chunk Z
 */
public record ChunkPos(int x, int z) {

    /**
     * Returns the chunk containing a block coordinate.
     *
     * @param blockX block X
     * @param blockZ block Z
     * @return the chunk
     */
    public static ChunkPos ofBlock(int blockX, int blockZ) {
        return new ChunkPos(blockX >> 4, blockZ >> 4);
    }
}
