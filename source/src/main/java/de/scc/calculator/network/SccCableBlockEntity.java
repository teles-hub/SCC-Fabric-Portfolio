package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Lightweight network conduit node; cable geometry/state lives in SccCableBlock. */
public final class SccCableBlockEntity extends SccNetworkBlockEntity {
    public SccCableBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_CABLE.get(), pos, state);
    }

    @Override
    public BlockPos getBlockPos() {
        return worldPosition;
    }

    /**
     * Mirrors the original NetworkBlockEntity.onLoad: cable links are
     * re-derived once the block entity and its neighbours exist. Fabric has no
     * onLoad hook, but setLevel runs both on placement and on chunk load.
     */
    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (sccHost() == null && level != null && !level.isClientSide) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
        }
    }

    /**
     * The original cable had no face restriction: NetworkBlockEntity.joins
     * connects it to any adjacent conducting network part. The arm property is
     * only the rendered shape, so it must not gate the logical port.
     */
    @Override
    public boolean canConnect(Direction face) {
        return face != null && level != null && level.hasChunkAt(worldPosition);
    }

    @Override
    public void setRemoved() {
        Level current = level;
        super.setRemoved();
        if (current != null) SccNetworkCache.invalidate(current);
    }
}
