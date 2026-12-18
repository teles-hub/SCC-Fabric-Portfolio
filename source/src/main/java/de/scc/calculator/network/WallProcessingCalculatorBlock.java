package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SimpleWaterloggedBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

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

    public WallProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties, tier);
        registerDefaultState(SccPanelProps.defaults(SccCableLinks.withDefaults(
                defaultBlockState().setValue(WATERLOGGED, false))));
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(WATERLOGGED);
        SccPanelProps.add(builder, false);
        SccCableLinks.addProperties(builder);
        super.createBlockStateDefinition(builder);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return SccWallPanel.place(defaultBlockState(), context)
                .setValue(FACING, context.getClickedFace().getOpposite());
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                                LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        BlockState updated = SccCableLinks.update(state, direction, level, neighborPos);
        return super.updateShape(updated, direction, neighborState, level, pos, neighborPos);
    }

    @Override protected FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context) {
        // Original WallPanel.shape: plate on the facing side plus neck and core.
        return SccWallPanel.shape(state);
    }

    @Override protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return SccWallPanel.occlusion(state);
    }

    @Override protected int getLightBlock(BlockState state, BlockGetter level, BlockPos pos) {
        return SccFacadeShell.lightBlock(state, state.getValue(WATERLOGGED) ? level.getMaxLightLevel() : 0);
    }

    @Override protected boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return SccFacadeShell.skylight(state, !state.getValue(WATERLOGGED));
    }

    @Override public BlockState getAppearance(BlockState state, net.minecraft.world.level.BlockAndTintGetter world,
                                             BlockPos pos, Direction side, @Nullable BlockState sourceState,
                                             @Nullable BlockPos sourcePos) {
        return SccWallPanel.appearance(state, world, pos);
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        SccWallPanel.addDrops(drops, params);
        return drops;
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        if (state.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
    }
}
