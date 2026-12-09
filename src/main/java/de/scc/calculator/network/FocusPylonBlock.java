package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Fabric port of the Focus Pylon, a corner part of the Star Forge / Stellar
 * Cradle multiblock. The core machine owns formation; {@link #setFormed} is the
 * shared entry point it uses, and the block keeps the exact shape and state
 * contract from SCC 1.6.5.
 */
public final class FocusPylonBlock extends Block {
    public static final MapCodec<FocusPylonBlock> CODEC = simpleCodec(FocusPylonBlock::new);
    public static final BooleanProperty FORMED = BooleanProperty.create("formed");
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(2, 0, 2, 14, 3, 14),
            Block.box(4, 3, 4, 12, 5, 12),
            Block.box(5, 5, 5, 11, 13.5, 11),
            Block.box(6, 13.5, 6, 10, 16, 10));

    public FocusPylonBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FORMED, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL)
                .noOcclusion().lightLevel(state -> 5);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FORMED);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    public static boolean isFormed(BlockState state) {
        return state.hasProperty(FORMED) && state.getValue(FORMED);
    }

    /** Called by the core machine when the surrounding multiblock is complete. */
    public static void setFormed(Level level, BlockPos pos, boolean formed) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(FORMED) || state.getValue(FORMED) == formed) return;
        level.setBlock(pos, state.setValue(FORMED, formed), 3);
        SccNetworkCache.invalidate(level);
    }
}
