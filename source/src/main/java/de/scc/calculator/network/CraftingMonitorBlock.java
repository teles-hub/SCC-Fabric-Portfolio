package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Cable-mounted crafting monitor: lists the network's running craft jobs. */
public final class CraftingMonitorBlock extends SccMonitorBlock {
    public static final MapCodec<CraftingMonitorBlock> CODEC = simpleCodec(CraftingMonitorBlock::new);

    public CraftingMonitorBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CraftingMonitorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != MonitorBlocks.CRAFTING_MONITOR_BE.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof CraftingMonitorBlockEntity monitor) {
                CraftingMonitorBlockEntity.serverTick(tickLevel, tickPos, tickState, monitor);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos,
                hit == null ? null : hit.getDirection());
        if (!(part instanceof CraftingMonitorBlockEntity monitor)) return InteractionResult.PASS;
        CraftingMonitorBlockEntity master = (CraftingMonitorBlockEntity) MonitorWalls.master(monitor);
        if (player.isShiftKeyDown()) {
            MonitorSlotGesture.cycle(master, level, pos, player);
        } else if (player instanceof ServerPlayer serverPlayer) {
            JobDetails.openMonitor(serverPlayer, master);
        } else {
            master.report(player);
        }
        return InteractionResult.CONSUME;
    }
}
