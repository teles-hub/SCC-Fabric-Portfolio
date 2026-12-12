package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Calculation Crafter block entity.
 *
 * <p>The machine has no physical inventory. All operation state lives in the
 * dimension's {@link SccCalculationCrafterLedger}; this block entity only
 * exposes the tier capabilities and drives the decorative active model.</p>
 */
public class SccCalculationCrafterBlockEntity extends BlockEntity {
    private static final int ACTIVE_REFRESH_TICKS = 10;

    public SccCalculationCrafterBlockEntity(BlockPos pos, BlockState state) {
        this(SccBlockEntities.SCC_CALCULATION_CRAFTER.get(), pos, state);
    }

    /** Shared constructor for the multiblock Great Crafter block entity. */
    protected SccCalculationCrafterBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public SccTier tier() {
        Block block = getBlockState().getBlock();
        return block instanceof SccCalculationCrafterBlock crafter ? crafter.tier() : SccTier.BASIC;
    }

    public int capacity() {
        return tier().parallelJobs;
    }

    public int speed() {
        return tier().ticksPerOperation;
    }

    public long remainingTicks() {
        Level level = getLevel();
        if (level == null) return 0L;
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        return ledger == null ? 0L : ledger.remainingTicks(machineKey(worldPosition), level.getGameTime());
    }

    public long completed() {
        Level level = getLevel();
        if (level == null) return 0L;
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        return ledger == null ? 0L : ledger.completed(machineKey(worldPosition));
    }

    public int busySlots() {
        Level level = getLevel();
        if (level == null) return 0;
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        return ledger == null ? 0 : ledger.busyCount(machineKey(worldPosition));
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  SccCalculationCrafterBlockEntity crafter) {
        if (level == null || level.isClientSide || level.getGameTime() % ACTIVE_REFRESH_TICKS != 0L) return;
        SccCalculationCrafterLedger ledger = SccCalculationCrafterLedger.peek(level);
        boolean active = ledger != null && ledger.hasBusy(machineKey(pos));
        if (state.getValue(SccCalculationCrafterBlock.ACTIVE) != active) {
            level.setBlock(pos, state.setValue(SccCalculationCrafterBlock.ACTIVE, active),
                    Block.UPDATE_CLIENTS);
        }
    }

    static String machineKey(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}
