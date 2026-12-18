package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fabric port of the original {@code CableLinks} and {@code CableWiring} state
 * helpers: the six cable-arm properties shared by cable-mounted parts, the
 * facade cover flag and the arm geometry.
 */
public final class SccCableLinks {
    public static final VoxelShape HUB = Block.box(6, 6, 6, 10, 10, 10);
    /** Indexed by {@link Direction#get3DDataValue()}: DOWN, UP, NORTH, SOUTH, WEST, EAST. */
    public static final VoxelShape[] ARMS = new VoxelShape[6];
    private static final Map<VoxelShape, VoxelShape[]> CACHE = new ConcurrentHashMap<>();

    static {
        ARMS[Direction.DOWN.get3DDataValue()] = Block.box(6, 0, 6, 10, 6, 10);
        ARMS[Direction.UP.get3DDataValue()] = Block.box(6, 10, 6, 10, 16, 10);
        ARMS[Direction.NORTH.get3DDataValue()] = Block.box(6, 6, 0, 10, 10, 6);
        ARMS[Direction.SOUTH.get3DDataValue()] = Block.box(6, 6, 10, 10, 10, 16);
        ARMS[Direction.WEST.get3DDataValue()] = Block.box(0, 6, 6, 6, 10, 10);
        ARMS[Direction.EAST.get3DDataValue()] = Block.box(10, 6, 6, 16, 10, 10);
    }

    private SccCableLinks() { }

    public static void addProperties(StateDefinition.Builder<Block, BlockState> builder) {
        for (Direction direction : Direction.values()) builder.add(SccCableBlock.propertyFor(direction));
        SccFacadeShell.add(builder);
    }

    public static BlockState withDefaults(BlockState state) {
        for (Direction direction : Direction.values()) {
            state = state.setValue(SccCableBlock.propertyFor(direction), false);
        }
        return SccFacadeShell.off(state);
    }

    /** Original {@code CableWiring.off}: every arm and the cover cleared. */
    public static BlockState off(BlockState state) {
        return withDefaults(state);
    }

    /** Original {@code CableWiring.connects}: the neighbour joins on the face toward us. */
    public static boolean connects(LevelAccessor level, BlockPos pos, Direction directionTowardNeighbor) {
        return SccCableBusBlock.hasNetworkPort(level, pos, directionTowardNeighbor.getOpposite());
    }

    /** Original {@code CableWiring.place}: every arm follows its neighbour, no exclusion. */
    public static BlockState place(BlockState state, BlockPlaceContext context) {
        for (Direction direction : Direction.values()) {
            state = state.setValue(SccCableBlock.propertyFor(direction),
                    connects(context.getLevel(), context.getClickedPos().relative(direction), direction));
        }
        return state;
    }

    /** Original {@code CableWiring.update}. */
    public static BlockState update(BlockState state, Direction direction, LevelAccessor level,
                                    BlockPos neighborPos) {
        return state.setValue(SccCableBlock.propertyFor(direction),
                connects(level, neighborPos, direction));
    }

    private static boolean linked(LevelAccessor level, BlockPos pos, Direction direction,
                                  @Nullable Direction excluded) {
        return direction != excluded && connects(level, pos, direction);
    }

    public static BlockState withLinks(BlockState state, LevelAccessor level, BlockPos pos,
                                       @Nullable Direction excluded) {
        for (Direction direction : Direction.values()) {
            state = state.setValue(SccCableBlock.propertyFor(direction),
                    linked(level, pos.relative(direction), direction, excluded));
        }
        return state;
    }

    public static BlockState update(BlockState state, Direction direction, LevelAccessor level,
                                    BlockPos neighborPos, @Nullable Direction excluded) {
        return state.setValue(SccCableBlock.propertyFor(direction),
                linked(level, neighborPos, direction, excluded));
    }

    /** Original {@code CableLinks.refresh}: re-derive the arms and write only on change. */
    public static void refresh(BlockState state, ServerLevel level, BlockPos pos,
                               @Nullable Direction excluded) {
        BlockState updated = withLinks(state, level, pos, excluded);
        if (updated != state) level.setBlock(pos, updated, 2);
    }

    public static boolean applies(BlockState state) {
        return state.hasProperty(SccCableBlock.NORTH);
    }

    public static int armMask(BlockState state) {
        int mask = 0;
        for (Direction direction : Direction.values()) {
            if (state.hasProperty(SccCableBlock.propertyFor(direction))
                    && state.getValue(SccCableBlock.propertyFor(direction))) {
                mask |= 1 << direction.get3DDataValue();
            }
        }
        return mask;
    }

    public static VoxelShape withArms(VoxelShape base, int mask) {
        VoxelShape shape = base;
        for (Direction direction : Direction.values()) {
            if ((mask & 1 << direction.get3DDataValue()) != 0) {
                shape = Shapes.or(shape, ARMS[direction.get3DDataValue()]);
            }
        }
        return shape.optimize();
    }

    /** Original {@code CableLinks.shape}: a covered part is a full block, else base plus arms. */
    public static VoxelShape shape(VoxelShape base, BlockState state) {
        if (SccFacadeShell.covered(state)) return SccFacadeShell.shape(state, base);
        int mask = armMask(state);
        VoxelShape[] cache = CACHE.computeIfAbsent(base, ignored -> new VoxelShape[64]);
        VoxelShape shape = cache[mask];
        if (shape == null) cache[mask] = shape = withArms(base, mask);
        return shape;
    }

    public static VoxelShape arm(Direction direction) {
        return ARMS[direction.get3DDataValue()];
    }
}
