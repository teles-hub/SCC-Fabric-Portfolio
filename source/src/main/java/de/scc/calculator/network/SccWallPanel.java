package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/** Fabric geometry helper for the original six-way cable-mounted panel. */
public final class SccWallPanel {
    private static final VoxelShape NORTH = Block.box(2, 2, 0, 14, 14, 2);
    private static final VoxelShape SOUTH = Block.box(2, 2, 14, 14, 14, 16);
    private static final VoxelShape WEST = Block.box(0, 2, 2, 2, 14, 14);
    private static final VoxelShape EAST = Block.box(14, 2, 2, 16, 14, 14);
    private static final VoxelShape UP = Block.box(2, 14, 2, 14, 16, 14);
    private static final VoxelShape DOWN = Block.box(2, 0, 2, 14, 2, 14);
    private static final VoxelShape NECK_NORTH = Block.box(6, 6, 2, 10, 10, 6);
    private static final VoxelShape NECK_SOUTH = Block.box(6, 6, 10, 10, 10, 14);
    private static final VoxelShape NECK_WEST = Block.box(2, 6, 6, 6, 10, 10);
    private static final VoxelShape NECK_EAST = Block.box(10, 6, 6, 14, 10, 10);
    private static final VoxelShape NECK_UP = Block.box(6, 10, 6, 10, 14, 10);
    private static final VoxelShape NECK_DOWN = Block.box(6, 2, 6, 10, 6, 10);
    private static final VoxelShape[] SHAPES = new VoxelShape[6 * 64];

    private SccWallPanel() { }

    /**
     * Original {@code WallPanel.shape}: core, plate and neck on the facing side,
     * plus one arm per linked neighbour. The neck is always part of the panel;
     * {@code NECK} only records that the part is hosted on a cable.
     */
    public static VoxelShape shape(BlockState state) {
        if (SccFacadeShell.covered(state)) return Shapes.block();
        Direction facing = state.getValue(BlockStateProperties.FACING);
        int mask = SccCableLinks.armMask(state);
        int index = facing.get3DDataValue() * 64 + mask;
        VoxelShape shape = SHAPES[index];
        if (shape == null) {
            SHAPES[index] = shape = SccCableLinks.withArms(
                    Shapes.or(SccCableLinks.HUB, plate(facing), neck(facing)), mask);
        }
        return shape;
    }

    public static VoxelShape plate(Direction direction) {
        return switch (direction) {
            case SOUTH -> SOUTH; case WEST -> WEST; case EAST -> EAST;
            case UP -> UP; case DOWN -> DOWN; default -> NORTH;
        };
    }

    public static VoxelShape neck(Direction direction) {
        return switch (direction) {
            case SOUTH -> NECK_SOUTH; case WEST -> NECK_WEST; case EAST -> NECK_EAST;
            case UP -> NECK_UP; case DOWN -> NECK_DOWN; default -> NECK_NORTH;
        };
    }

    public static DirectionProperty facingOf(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                ? BlockStateProperties.FACING : BlockStateProperties.HORIZONTAL_FACING;
    }

    public static Direction facingFor(BlockState state, BlockPlaceContext context) {
        Direction clicked = context.getClickedFace();
        if (facingOf(state) == BlockStateProperties.FACING) return clicked;
        return clicked.getAxis().isHorizontal() ? clicked : context.getHorizontalDirection().getOpposite();
    }

    /** Original {@code WallPanel.place}: facing, cable arms and waterlogging. */
    public static BlockState place(BlockState state, BlockPlaceContext context) {
        state = state.setValue(facingOf(state), facingFor(state, context));
        state = SccCableLinks.place(state, context);
        return state.setValue(BlockStateProperties.WATERLOGGED,
                context.getLevel().getFluidState(context.getClickedPos()).getType() == Fluids.WATER);
    }

    public static int lightBlock(BlockState state, int original) {
        return SccFacadeShell.lightBlock(state, original);
    }

    public static VoxelShape occlusion(BlockState state) {
        return SccFacadeShell.occlusion(state, Shapes.empty());
    }

    /** Original {@code WallPanel.addDrops}: facade plus the cable the part sits on. */
    public static void addDrops(List<ItemStack> drops, LootParams.Builder params) {
        SccFacadeShell.addDrops(drops, params);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY)
                instanceof SccNetworkBlockEntity entity && entity.onCable()) {
            drops.add(new ItemStack(de.scc.calculator.registry.SccNetworkBlocks.CABLE.get()));
        }
    }

    public static BlockState appearance(BlockState state, BlockGetter world, BlockPos pos) {
        return SccFacadeShell.appearance(state, world, pos);
    }
}
