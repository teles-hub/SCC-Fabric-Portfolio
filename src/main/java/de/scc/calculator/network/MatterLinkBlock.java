package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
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
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Cable-mounted Matter Link. It bridges the SCC network with Replication matter
 * tanks; without the Replication mod it keeps the original inert behaviour and
 * reports that the mod is required when used.
 */
public final class MatterLinkBlock extends Block implements EntityBlock, SimpleWaterloggedBlock, SccFacadeFaces {
    public static final MapCodec<MatterLinkBlock> CODEC = simpleCodec(MatterLinkBlock::new);
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    public static final BooleanProperty COVERED = SccFacadeShell.COVERED;
    /** Visual working flag used by the existing matter link blockstate. */
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");
    public static final BooleanProperty NORTH = BooleanProperty.create("north");
    public static final BooleanProperty EAST = BooleanProperty.create("east");
    public static final BooleanProperty SOUTH = BooleanProperty.create("south");
    public static final BooleanProperty WEST = BooleanProperty.create("west");
    public static final BooleanProperty UP = BooleanProperty.create("up");
    public static final BooleanProperty DOWN = BooleanProperty.create("down");

    private static final Direction[] DIRECTIONS = Direction.values();
    private static final VoxelShape BODY = Block.box(3, 3, 3, 13, 13, 13);
    private static final VoxelShape[] ARMS = {
            Block.box(6, 0, 6, 10, 3, 10), Block.box(6, 13, 6, 10, 16, 10),
            Block.box(6, 6, 0, 10, 10, 3), Block.box(6, 6, 13, 10, 10, 16),
            Block.box(0, 6, 6, 3, 10, 10), Block.box(13, 6, 6, 16, 10, 10)
    };

    public MatterLinkBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(WATERLOGGED, false).setValue(COVERED, false).setValue(ACTIVE, false)
                .setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false)
                .setValue(WEST, false).setValue(UP, false).setValue(DOWN, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED, COVERED, ACTIVE, NORTH, EAST, SOUTH, WEST, UP, DOWN);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState state = defaultBlockState().setValue(WATERLOGGED,
                context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER);
        for (Direction direction : DIRECTIONS) {
            state = state.setValue(propertyFor(direction),
                    SccCableBusBlock.hasNetworkPort(context.getLevel(),
                            context.getClickedPos().relative(direction), direction.getOpposite()));
        }
        return state;
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        boolean linked = SccCableBusBlock.hasNetworkPort(level, neighborPos, direction.getOpposite());
        BlockState updated = state.setValue(propertyFor(direction), linked);
        if (level instanceof Level world) SccNetworkCache.invalidate(world);
        return super.updateShape(updated, direction, neighborState, level, pos, neighborPos);
    }

    @Override public FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                        CollisionContext context) {
        VoxelShape shape = BODY;
        for (Direction direction : DIRECTIONS) {
            if (state.getValue(propertyFor(direction))) shape = Shapes.or(shape, ARMS[direction.get3DDataValue()]);
        }
        return SccFacadeShell.shape(state, shape);
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        SccFacadeShell.addDrops(drops, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof MatterLinkBlockEntity link) {
            drops.addAll(link.contents());
            CompoundTag kept = link.preservedData();
            if (!kept.isEmpty()) {
                // Attach what has no item form (matter remainders and the
                // Replication queue) to the link item itself; BlockItem merges
                // it back into the block entity when the link is placed.
                for (ItemStack drop : drops) {
                    if (drop.is(asItem())) {
                        BlockItem.setBlockEntityData(drop, SccBlockEntities.MATTER_LINK.get(), kept);
                        break;
                    }
                }
            }
        }
        return drops;
    }

    @Override protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return SccFacadeShell.lightBlock(state, super.getLightBlock(state, level, pos));
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return SccFacadeShell.skylight(state, super.propagatesSkylightDown(state, level, pos));
    }

    @Override protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SccFacadeShell.occlusion(state, super.getOcclusionShape(state, level, pos));
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        SccNetworkCache.invalidate(level);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) SccNetworkCache.invalidate(level);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          net.minecraft.world.entity.player.Player player,
                                                          BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        MatterLinkBlockEntity link = MatterLinkBlockEntity.find(level, pos, hit.getDirection());
        if (link == null) return InteractionResult.PASS;
        for (Component line : link.status()) player.sendSystemMessage(line);
        return InteractionResult.CONSUME;
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MatterLinkBlockEntity(pos, state);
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
