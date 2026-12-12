package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Cable-mounted calculator monitor; opens {@link CalculatorMonitorMenu}. */
public final class CalculatorMonitorBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final MapCodec<CalculatorMonitorBlock> CODEC = simpleCodec(CalculatorMonitorBlock::new);

    public CalculatorMonitorBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(SccPanelProps.defaults(defaultBlockState()
                .setValue(BlockStateProperties.FACING, Direction.NORTH)
                .setValue(BlockStateProperties.WATERLOGGED, false)));
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.FACING, BlockStateProperties.WATERLOGGED);
        SccPanelProps.add(builder, true);
    }

    @Nullable @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return MonitorBlocks.place(this, context);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                              LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return MonitorBlocks.update(state, direction, neighborState, level, pos);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                           CollisionContext context) {
        return MonitorBlocks.shape(state);
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED)
                ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos,
                                 BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        SccNetworkCache.invalidate(level);
        MonitorWalls.changed();
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos,
                                  BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) {
            SccNetworkCache.invalidate(level);
            MonitorWalls.changed();
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return MonitorBlocks.withBlockEntityData(new ArrayList<>(super.getDrops(state, params)), params);
    }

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
