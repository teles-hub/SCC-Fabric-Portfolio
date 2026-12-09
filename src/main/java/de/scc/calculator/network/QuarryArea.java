package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/**
 * Immutable quarry work area and deterministic traversal.
 *
 * <p>This is the Fabric-side extraction of the original StarQuarry area
 * algorithm. It deliberately contains no chunk-loading policy: callers may
 * only visit positions in chunks that are already loaded.</p>
 */
public record QuarryArea(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int layers) {
    public static final int TILED_FROM = 97;

    public QuarryArea {
        if (minX > maxX || minY > maxY || minZ > maxZ || layers < 1) {
            throw new IllegalArgumentException("Invalid quarry area bounds or layer count");
        }
    }

    public static QuarryArea from(BlockPos core, Direction back, int[] fields,
                                  int minBuildY, int maxBuildY, int layers) {
        if (core == null || back == null || !back.getAxis().isHorizontal() || fields == null || fields.length != 6) {
            throw new IllegalArgumentException("Quarry area requires a core, horizontal orientation and six fields");
        }
        Direction right = back.getClockWise();
        int width = Math.max(1, fields[0]);
        int length = Math.max(1, fields[1]);
        int depth = Math.max(1, fields[2]);
        BlockPos start = core.relative(back, fields[3]).relative(right, fields[4]).above(fields[5]);
        BlockPos end = start.relative(back, length - 1).relative(right, width - 1);
        int top = start.getY();
        int bottom = top - depth + 1;
        if (minBuildY != Integer.MIN_VALUE) {
            // Keep the whole column inside the world. Clamping only the top and
            // the bottom separately leaves an area entirely below the floor
            // when the configured height is very negative, and the quarry then
            // walks void air until it reports the area as complete.
            top = Math.max(minBuildY, Math.min(top, maxBuildY));
            bottom = Math.max(minBuildY, Math.min(bottom, top));
        }
        return new QuarryArea(Math.min(start.getX(), end.getX()), bottom,
                Math.min(start.getZ(), end.getZ()), Math.max(start.getX(), end.getX()),
                top, Math.max(start.getZ(), end.getZ()), layers);
    }

    public int sizeX() { return maxX - minX + 1; }
    public int sizeY() { return maxY - minY + 1; }
    public int sizeZ() { return maxZ - minZ + 1; }
    public long volume() { return (long) sizeX() * sizeY() * sizeZ(); }
    public boolean tiled() { return sizeX() >= TILED_FROM || sizeZ() >= TILED_FROM; }
    /** Number of real Y slots in the traversal (never padded with air). */
    public long slots() { return sizeY(); }
    public long total() { return slots() * sizeX() * sizeZ(); }

    /**
     * Returns the position at a deterministic serpentine cursor. Each (x, z)
     * column is walked from {@code maxY} down to {@code minY} before the next
     * column is selected, so every cursor below {@link #total()} is a solid
     * in-bounds position and no air slots are counted as work.
     */
    public BlockPos at(long cursor) {
        if (cursor < 0 || cursor >= total()) return null;
        long columnIndex = cursor / sizeY();
        int yOffset = (int) (cursor % sizeY());
        if (tiled()) {
            Tile tile = tile(cursor, slots());
            long local = columnIndex - (tile.base() / sizeY());
            long row = local / tile.width();
            int xColumn = (int) (local % tile.width());
            int zRow = (int) row;
            if ((zRow & 1) == 1) xColumn = tile.width() - 1 - xColumn;
            return new BlockPos(tile.x0() + xColumn, maxY - yOffset, tile.z0() + zRow);
        }
        int zRow = (int) (columnIndex / sizeX());
        int xColumn = (int) (columnIndex % sizeX());
        if ((zRow & 1) == 1) xColumn = sizeX() - 1 - xColumn;
        return new BlockPos(minX + xColumn, maxY - yOffset, minZ + zRow);
    }

    /** Finds the chunk-aligned tile containing a cursor in the tiled traversal. */
    public Tile tile(long cursor, long tileSlots) {
        int width = sizeX();
        long slots = Math.max(1L, tileSlots);
        long column = Math.max(0L, cursor / slots);
        long zTileIndex = column / width;
        int z0 = Math.max(minZ, ((minZ + (int) Math.min(zTileIndex, sizeZ() - 1)) >> 4) << 4);
        int depth = Math.min(maxZ, (z0 & -16) + 15) - z0 + 1;
        long zBaseColumns = (long) width * (z0 - minZ);
        long xTileIndex = Math.max(0L, (column - zBaseColumns) / depth);
        int x0 = Math.max(minX, ((minX + (int) Math.min(xTileIndex, width - 1)) >> 4) << 4);
        int tileWidth = Math.min(maxX, (x0 & -16) + 15) - x0 + 1;
        long base = slots * (zBaseColumns + (long) depth * (x0 - minX));
        return new Tile(x0, z0, tileWidth, depth, base, slots * tileWidth * depth);
    }

    public Tile tileOfChunk(long packedChunk, long tileSlots) {
        int x0 = Math.max(minX, ChunkPos.getX(packedChunk) << 4);
        int z0 = Math.max(minZ, ChunkPos.getZ(packedChunk) << 4);
        int width = Math.min(maxX, (x0 & -16) + 15) - x0 + 1;
        int depth = Math.min(maxZ, (z0 & -16) + 15) - z0 + 1;
        long base = tileSlots * sizeX() * (z0 - minZ) + tileSlots * depth * (x0 - minX);
        return new Tile(x0, z0, width, depth, base, tileSlots * width * depth);
    }

    public boolean contains(BlockPos pos) {
        return pos != null && pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    public AABB box() { return new AABB(minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1); }

    public record Tile(int x0, int z0, int width, int depth, long base, long size) {
        public long chunk() { return ChunkPos.asLong(x0 >> 4, z0 >> 4); }
        public long end() { return base + size; }
    }
}
