package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Wall-mounted Processing Calculator.
 *
 * <p>Unlike the free-standing device the panel is attached to the machine it
 * faces: {@code FACING} points at the support, matching the original
 * {@code WallPanel.place(...)} convention. The block is waterloggable and keeps
 * the same block entity type as the free-standing variant.</p>
 */
public class WallProcessingCalculatorBlock extends ProcessingCalculatorBlock implements SimpleWaterloggedBlock {
    public static final MapCodec<WallProcessingCalculatorBlock> CODEC =
            simpleCodec(properties -> new WallProcessingCalculatorBlock(properties, SccTier.BASIC));
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape[] SHAPES = {
            Block.box(2, 2, 0, 14, 14, 2),   // facing north: panel on the north face
            Block.box(2, 2, 14, 14, 14, 16), // facing south
            Block.box(0, 2, 2, 2, 14, 14),   // facing west
            Block.box(14, 2, 2, 16, 14, 14), // facing east
            Block.box(2, 14, 2, 14, 16, 14), // facing up
            Block.box(2, 0, 2, 14, 2, 14)    // facing down
    };

    public WallProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties, tier);
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
        super.createBlockStateDefinition(builder);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getClickedFace().getOpposite();
        BlockPos supportPos = context.getClickedPos().relative(facing);
        BlockState support = context.getLevel().getBlockState(supportPos);
        if (!support.isFaceSturdy(context.getLevel(), supportPos, facing.getOpposite())
                && !(support.getBlock() instanceof SccCableBlock)
                && !(context.getLevel().getBlockEntity(supportPos) instanceof NetworkNode)) {
            return null;
        }
        FluidState fluid = context.getLevel().getFluidState(context.getClickedPos());
        return defaultBlockState()
                .setValue(FACING, facing)
                .setValue(WATERLOGGED, fluid.getType() == Fluids.WATER);
    }

    @Override public boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(FACING);
        BlockPos supportPos = pos.relative(facing);
        BlockState support = level.getBlockState(supportPos);
        return support.isFaceSturdy(level, supportPos, facing.getOpposite())
                || support.getBlock() instanceof SccCableBlock
                || level.getBlockEntity(supportPos) instanceof NetworkNode;
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                                LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        if (direction == state.getValue(FACING) && !canSurvive(state, level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return super.updateShape(state, direction, neighborState, level, pos, neighborPos);
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context) {
        return switch (state.getValue(FACING)) {
            case NORTH -> SHAPES[0];
            case SOUTH -> SHAPES[1];
            case WEST -> SHAPES[2];
            case EAST -> SHAPES[3];
            case UP -> SHAPES[4];
            case DOWN -> SHAPES[5];
        };
    }

    @Override protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Override protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(WATERLOGGED) ? level.getMaxLightLevel() : 0;
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return !state.getValue(WATERLOGGED);
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
    }
}
