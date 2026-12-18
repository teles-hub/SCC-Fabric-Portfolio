package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Endpoint of the Toggle Bus. The part itself remains a valid network node so
 * links stay structural, but it stops conducting while its block is powered.
 *
 * <p>Hosted parts do not receive neighbour updates themselves, so the ticker
 * mirrors the redstone state onto the part state kept by the Cable Bus.</p>
 */
public final class ToggleBusBlockEntity extends SccNetworkBlockEntity
        implements SccCableBusParts.ConductivePart {
    public ToggleBusBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.TOGGLE_BUS.get(), pos, state);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ToggleBusBlockEntity toggle) {
        if (level.isClientSide) return;
        BlockState current = toggle.getBlockState();
        if (!current.hasProperty(ToggleBusBlock.POWERED)) return;
        boolean powered = level.hasNeighborSignal(toggle.worldPosition);
        if (powered == current.getValue(ToggleBusBlock.POWERED)) return;
        BlockState updated = current.setValue(ToggleBusBlock.POWERED, powered);
        if (toggle.sccHost() != null && toggle.sccHostSide() != null) {
            toggle.sccHost().updatePartState(toggle.sccHostSide(), updated);
        } else {
            level.setBlock(toggle.worldPosition, updated, 3);
        }
        SccNetworkCache.invalidate(level);
    }

    @Override
    public boolean conducts() {
        BlockState state = getBlockState();
        return !state.hasProperty(ToggleBusBlock.POWERED) || !state.getValue(ToggleBusBlock.POWERED);
    }

    @Override
    public BlockPos getBlockPos() {
        return worldPosition;
    }
}
