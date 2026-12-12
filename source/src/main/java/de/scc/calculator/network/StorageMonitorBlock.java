package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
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

/** Cable-mounted storage monitor: drawer-like item/fluid/energy display. */
public final class StorageMonitorBlock extends Block implements EntityBlock, SimpleWaterloggedBlock {
    public static final MapCodec<StorageMonitorBlock> CODEC = simpleCodec(StorageMonitorBlock::new);

    public StorageMonitorBlock(BlockBehaviour.Properties properties) {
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
        return new StorageMonitorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != MonitorBlocks.STORAGE_MONITOR_BE.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof StorageMonitorBlockEntity monitor) {
                StorageMonitorBlockEntity.serverTick(tickLevel, tickPos, tickState, monitor);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos,
                hit == null ? null : hit.getDirection());
        if (!(part instanceof StorageMonitorBlockEntity monitor)) return InteractionResult.PASS;
        StorageMonitorBlockEntity master = (StorageMonitorBlockEntity) MonitorWalls.master(monitor);
        if (player.isShiftKeyDown()) {
            master.setWatched(null);
            return InteractionResult.CONSUME;
        }
        return master.handOut(player, 1) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                        BlockPos pos, Player player, InteractionHand hand,
                                                        BlockHitResult hit) {
        if (stack.isEmpty()) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos, hit.getDirection());
        if (!(part instanceof StorageMonitorBlockEntity monitor)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        StorageMonitorBlockEntity master = (StorageMonitorBlockEntity) MonitorWalls.master(monitor);
        boolean stored = master.takeIn(player, hand, player.isShiftKeyDown());
        level.playSound(null, pos,
                (stored ? SccSounds.ITEM_STORED : SccSounds.UI_CLICK).get(),
                SoundSource.BLOCKS, 0.45F, 1.0F);
        if (!stored && master.watchedKey() == null) master.setWatched(StackKey.of(stack));
        return ItemInteractionResult.CONSUME;
    }
}
