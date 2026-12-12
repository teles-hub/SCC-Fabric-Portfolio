package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Crafter Lattice: the deck ring around a Big/Huge Calculation Crafter. */
public final class SccMultiblockDeckBlock extends Block implements SccNetworkMember {
    public static final MapCodec<SccMultiblockDeckBlock> CODEC = simpleCodec(SccMultiblockDeckBlock::new);
    public static final BooleanProperty FORMED = SccMultiblock.FORMED;
    public static final BooleanProperty[] LINKS = new BooleanProperty[6];
    private static final VoxelShape DECK = Block.box(0.0, 0.0, 0.0, 16.0, 6.0, 16.0);

    static {
        for (Direction direction : Direction.values()) {
            LINKS[direction.ordinal()] = BooleanProperty.create("link_" + direction.getSerializedName());
        }
    }

    public SccMultiblockDeckBlock(BlockBehaviour.Properties properties) {
        super(properties);
        BlockState state = defaultBlockState().setValue(FORMED, false);
        for (BooleanProperty link : LINKS) state = state.setValue(link, false);
        registerDefaultState(state);
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL)
                .noOcclusion().lightLevel(state -> 3);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FORMED);
        builder.add(LINKS);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighborState,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return withLinks(state, level, pos);
    }

    public static BlockState withLinks(BlockState state, LevelAccessor level, BlockPos pos) {
        if (!state.hasProperty(FORMED)) return state;
        boolean formed = state.getValue(FORMED);
        for (Direction direction : Direction.values()) {
            boolean link = false;
            if (formed && level instanceof Level world) {
                BlockPos neighbor = pos.relative(direction);
                Block neighborBlock = world.getBlockState(neighbor).getBlock();
                link = world.hasChunkAt(neighbor)
                        && !(neighborBlock instanceof SccGreatCrafterBlock)
                        && !(neighborBlock instanceof SccMultiblockDeckBlock)
                        && !(neighborBlock instanceof SccMultiblockPillarBlock)
                        && SccNetworkScanner.isNode(world, neighbor);
            }
            state = state.setValue(LINKS[direction.ordinal()], link);
        }
        return state;
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FORMED) ? DECK : Shapes.block();
    }

    @Override public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (!state.getValue(FORMED)) return InteractionResult.PASS;
        BlockPos core = SccMultiblock.coreForDeck(level, pos);
        return core == null ? InteractionResult.PASS
                : level.getBlockState(core).useWithoutItem(level, player, hit.withPosition(core));
    }
}
