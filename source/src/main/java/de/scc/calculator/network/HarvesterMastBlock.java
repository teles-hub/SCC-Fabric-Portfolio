package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Fabric port of the Harvester Mast. The Sky Harvester needs two masts stacked
 * above it; this block derives its own height (1 or 2) from the neighbouring
 * masts and marks the whole column as formed. The core machine owns the rest of
 * the multiblock, so {@link #setFormed} is also exposed for it.
 */
public final class HarvesterMastBlock extends Block {
    public static final MapCodec<HarvesterMastBlock> CODEC = simpleCodec(HarvesterMastBlock::new);
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    public static final int MAX_HEIGHT = 2;
    private static final VoxelShape SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    public HarvesterMastBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FORMED, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL)
                .noOcclusion().lightLevel(HarvesterMastBlock::light);
    }

    /** The original mast light: bright only while the harvester is lit/formed. */
    public static int light(BlockState state) {
        return state.hasProperty(FORMED) && state.getValue(FORMED) ? 13 : 0;
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FORMED);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /** Number of stacked masts (1 or 2) that include {@code pos}. */
    public static int height(Level level, BlockPos pos) {
        BlockPos base = pos;
        for (int step = 0; step < MAX_HEIGHT - 1; step++) {
            if (!(level.getBlockState(base.below()).getBlock() instanceof HarvesterMastBlock)) break;
            base = base.below();
        }
        int height = 0;
        while (height < MAX_HEIGHT && level.getBlockState(base.above(height)).getBlock() instanceof HarvesterMastBlock) {
            height++;
        }
        return height;
    }

    public static boolean columnFormed(Level level, BlockPos pos) {
        return height(level, pos) >= MAX_HEIGHT;
    }

    /** Called by the Sky Harvester core when the structure is complete. */
    public static void setFormed(Level level, BlockPos pos, boolean formed) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(FORMED) || state.getValue(FORMED) == formed) return;
        level.setBlock(pos, state.setValue(FORMED, formed), 3);
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        if (!level.isClientSide && columnFormed(level, pos) && !state.getValue(FORMED)) {
            level.setBlock(pos, state.setValue(FORMED, true), 3);
        }
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                                 LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        if (level instanceof Level world && !world.isClientSide) {
            boolean formed = columnFormed(world, pos);
            if (state.getValue(FORMED) != formed) return state.setValue(FORMED, formed);
        }
        return super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
}
