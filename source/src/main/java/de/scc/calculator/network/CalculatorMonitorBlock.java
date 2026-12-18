package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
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

/** Cable-mounted calculator monitor; opens {@link CalculatorMonitorMenu}. */
public final class CalculatorMonitorBlock extends SccMonitorBlock {
    public static final MapCodec<CalculatorMonitorBlock> CODEC = simpleCodec(CalculatorMonitorBlock::new);

    public CalculatorMonitorBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CalculatorMonitorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != MonitorBlocks.CALCULATOR_MONITOR_BE.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof CalculatorMonitorBlockEntity monitor) {
                CalculatorMonitorBlockEntity.serverTick(tickLevel, tickPos, tickState, monitor);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos,
                hit == null ? null : hit.getDirection());
        if (!(part instanceof CalculatorMonitorBlockEntity monitor)) return InteractionResult.PASS;
        if (player.isShiftKeyDown()) {
            MonitorSlotGesture.cycle((CalculatorMonitorBlockEntity) MonitorWalls.master(monitor),
                    level, pos, player);
            return InteractionResult.CONSUME;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            SimpleMenuProvider provider = new SimpleMenuProvider(
                    (containerId, inventory, user) ->
                            new CalculatorMonitorMenu(containerId, inventory, pos),
                    Component.translatable("scc.gui.monitor.title"));
            PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        }
        return InteractionResult.CONSUME;
    }
}
