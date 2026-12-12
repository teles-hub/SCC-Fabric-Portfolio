package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.registry.SccBlockEntities;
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
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Fabric port of the Item Collector: a network node that vacuums nearby item
 * entities into the attached SCC storage.
 */
public final class ItemCollectorBlock extends Block implements EntityBlock, SimpleWaterloggedBlock, SccFacadeFaces {
    public static final MapCodec<ItemCollectorBlock> CODEC = simpleCodec(ItemCollectorBlock::new);
    public static final BooleanProperty NORTH = SccCableBlock.NORTH;
    public static final BooleanProperty EAST = SccCableBlock.EAST;
    public static final BooleanProperty SOUTH = SccCableBlock.SOUTH;
    public static final BooleanProperty WEST = SccCableBlock.WEST;
    public static final BooleanProperty UP = SccCableBlock.UP;
    public static final BooleanProperty DOWN = SccCableBlock.DOWN;
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    public static final BooleanProperty COVERED = SccFacadeShell.COVERED;
    /** Working flag read by {@code StarFx.active}, matching {@code NetworkBlockEntity.ACTIVE}. */
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final VoxelShape BODY = Block.box(3, 3, 3, 13, 13, 13);
    /** Same glow window as the original {@code NetworkBlockEntity.GLOW_TICKS}. */
    private static final int GLOW_TICKS = 25;
    private static final Map<ItemCollectorBlockEntity, Integer> GLOW = new WeakHashMap<>();

    public ItemCollectorBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false)
                .setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false)
                .setValue(WEST, false).setValue(UP, false).setValue(DOWN, false)
                .setValue(COVERED, false).setValue(ACTIVE, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(0.6F, 1.5F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, EAST, SOUTH, WEST, UP, DOWN, WATERLOGGED, COVERED, ACTIVE);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState().setValue(WATERLOGGED,
                context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER);
        for (Direction direction : DIRECTIONS) {
            state = state.setValue(propertyFor(direction), SccCableBusBlock.hasNetworkPort(
                    context.getLevel(), context.getClickedPos().relative(direction), direction.getOpposite()));
        }
        return state;
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                                 LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        boolean linked = SccCableBusBlock.hasNetworkPort(level, neighborPos, direction.getOpposite());
        BlockState updated = state.setValue(propertyFor(direction), linked);
        if (level instanceof Level world) SccNetworkCache.invalidate(world);
        return super.updateShape(updated, direction, neighbor, level, pos, neighborPos);
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        SccNetworkCache.invalidate(level);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) SccNetworkCache.invalidate(level);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SccFacadeShell.shape(state, BODY);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown() && level.getBlockEntity(pos) instanceof SccNetworkBlockEntity network
                && network.facade() != null) {
            if (!level.isClientSide) {
                Block.popResource(level, pos, SccFacadeItem.of(network.facade()));
                network.setFacade(null);
            }
            return InteractionResult.CONSUME;
        }
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        if (!(level.getBlockEntity(pos) instanceof ItemCollectorBlockEntity)) return InteractionResult.PASS;
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new ItemCollectorMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.collector.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ItemCollectorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.SCC_ITEM_COLLECTOR.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (!(entity instanceof ItemCollectorBlockEntity collector)) return;
            long collected = collector.collected();
            ItemCollectorBlockEntity.serverTick(tickLevel, tickPos, tickState, collector);
            int glow = collector.collected() > collected
                    ? GLOW_TICKS : Math.max(0, GLOW.getOrDefault(collector, 0) - 1);
            if (glow > 0) GLOW.put(collector, glow); else GLOW.remove(collector);
            boolean active = glow > 0;
            if (!tickState.hasProperty(ACTIVE) || tickState.getValue(ACTIVE) == active) return;
            BlockState updated = tickState.setValue(ACTIVE, active);
            if (collector.sccHost() != null && collector.sccHostSide() != null) {
                collector.sccHost().updatePartState(collector.sccHostSide(), updated);
            } else {
                tickLevel.setBlock(tickPos, updated, 2);
            }
        };
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        SccFacadeShell.addDrops(drops, params);
        return drops;
    }

    public static BooleanProperty propertyFor(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }
}
