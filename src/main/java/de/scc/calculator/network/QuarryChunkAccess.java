package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Conservative Fabric chunk policy for Star Quarry.
 *
 * <p>The NeoForge ticket controller is intentionally not emulated. A quarry may
 * inspect or mutate a position only when its chunk is already loaded. This
 * helper never requests a ticket, creates a chunk, or changes ticket state.</p>
 */
public final class QuarryChunkAccess {
    private QuarryChunkAccess() { }

    public static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return level != null && pos != null && level.hasChunkAt(pos);
    }

    public static boolean isLoaded(ServerLevel level, long packedChunk) {
        if (level == null) return false;
        return level.getChunkSource().hasChunk(ChunkPos.getX(packedChunk), ChunkPos.getZ(packedChunk));
    }

    public static boolean mayProcess(ServerLevel level, BlockPos quarry, BlockPos target) {
        if (level == null || quarry == null || target == null) return false;
        if (!level.hasChunkAt(quarry) || !level.hasChunkAt(target)) return false;
        return level.getChunkSource().hasChunk(target.getX() >> 4, target.getZ() >> 4);
    }
}
