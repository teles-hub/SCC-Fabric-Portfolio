package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Fabric port of the Job Accelerator block entity.
 *
 * <p>Each accelerator adds {@value #PERCENT} % to the network job speed, up to
 * {@value #MAX_ACCELERATORS}. The speed factor is published through
 * {@link #speedFactor(Level, BlockPos)} for the craft scheduler to consume; the
 * block's active state mirrors whether any connected terminal has live jobs.</p>
 */
public final class JobAcceleratorBlockEntity extends SccNetworkBlockEntity {
    public static final int MAX_ACCELERATORS = 8;
    public static final int PERCENT = 25;
    private static final int INTERVAL = 20;

    public JobAcceleratorBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_JOB_ACCELERATOR.get(), pos, state);
    }

    @Override
    public boolean canConnect(net.minecraft.core.Direction face) {
        if (face == null) return false;
        BlockState state = getBlockState();
        return state.hasProperty(JobAcceleratorBlock.propertyFor(face))
                && state.getValue(JobAcceleratorBlock.propertyFor(face));
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  JobAcceleratorBlockEntity accelerator) {
        if (level.isClientSide) return;
        if ((level.getGameTime() + pos.asLong()) % INTERVAL != 0L) return;
        SccNetworkView view = SccNetworkCache.view(level, pos);
        int count = countAccelerators(level, view);
        boolean active = count > 0 && hasActiveJobs(level, view);
        setActive(level, pos, state, accelerator, active);
    }

    /** Speed multiplier for the network at {@code pos}: 1.0 plus 25 % per accelerator. */
    public static double speedFactor(Level level, BlockPos pos) {
        if (level == null || pos == null) return 1.0D;
        int count = countAccelerators(level, SccNetworkCache.view(level, pos));
        return 1.0D + count * PERCENT / 100.0D;
    }

    /** Bonus in percent, matching the original {@code jobSpeedPercent()} contract. */
    public static int speedPercent(Level level, BlockPos pos) {
        if (level == null || pos == null) return 0;
        return Math.min(MAX_ACCELERATORS, countAccelerators(level, SccNetworkCache.view(level, pos))) * PERCENT;
    }

    private static int countAccelerators(Level level, SccNetworkView view) {
        int count = 0;
        for (BlockPos node : view.nodes()) {
            if (count >= MAX_ACCELERATORS) break;
            BlockEntity entity = level.getBlockEntity(node);
            if (entity instanceof JobAcceleratorBlockEntity) count++;
            else if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (part instanceof JobAcceleratorBlockEntity && count < MAX_ACCELERATORS) count++;
                }
            }
        }
        return count;
    }

    private static boolean hasActiveJobs(Level level, SccNetworkView view) {
        for (BlockPos terminalPos : view.terminals()) {
            SccTerminalBlockEntity terminal = terminalAt(level, terminalPos);
            if (terminal == null) continue;
            for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                if (!job.terminal()) return true;
            }
        }
        return false;
    }

    private static SccTerminalBlockEntity terminalAt(Level level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccTerminalBlockEntity terminal) return terminal;
        if (entity instanceof SccCableBusBlockEntity bus) {
            for (BlockEntity part : bus.parts()) {
                if (part instanceof SccTerminalBlockEntity terminal) return terminal;
            }
        }
        return null;
    }

    private static void setActive(Level level, BlockPos pos, BlockState state,
                                  JobAcceleratorBlockEntity accelerator, boolean active) {
        if (!state.hasProperty(JobAcceleratorBlock.ACTIVE)) return;
        if (state.getValue(JobAcceleratorBlock.ACTIVE) == active) return;
        BlockState updated = state.setValue(JobAcceleratorBlock.ACTIVE, active);
        if (accelerator.sccHost() != null && accelerator.sccHostSide() != null) {
            accelerator.sccHost().updatePartState(accelerator.sccHostSide(), updated);
        } else {
            level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
        }
    }
}
