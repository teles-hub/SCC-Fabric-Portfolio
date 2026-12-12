package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the original {@code FrontTurn} helper for the Constructor and
 * the Destructor. Both blocks are six-way directional, so the menu turn button
 * rotates the front face through all directions.
 */
public final class ConstructorTurn {
    private ConstructorTurn() { }

    public static boolean applies(BlockState state) {
        return (state.getBlock() instanceof ConstructorBlock || state.getBlock() instanceof DestructorBlock)
                && state.hasProperty(BlockStateProperties.FACING);
    }

    public static Direction next(Direction current, boolean back) {
        Direction[] values = Direction.values();
        int index = (current.ordinal() + (back ? values.length - 1 : 1)) % values.length;
        return values[index];
    }

    public static boolean turn(Level level, BlockPos pos, @Nullable Player player, boolean back) {
        if (level.isClientSide) return false;
        BlockState state = level.getBlockState(pos);
        if (!applies(state)) return false;
        Direction next = next(state.getValue(BlockStateProperties.FACING), back);
        level.setBlock(pos, state.setValue(BlockStateProperties.FACING, next), 3);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, 0.8F, 1.0F);
        if (player != null) {
            player.displayClientMessage(Component.translatable("scc.msg.wrench.turned", side(next)), true);
        }
        return true;
    }

    public static Component side(Direction direction) {
        return Component.translatable("scc.side." + direction.getSerializedName());
    }

    public static Direction of(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                ? state.getValue(BlockStateProperties.FACING) : Direction.NORTH;
    }

    /**
     * Resolves a machine part at {@code pos}. A part hosted on a Cable Bus shares
     * the bus position, so the world lookup returns the bus and its parts must
     * be searched as well.
     */
    @Nullable
    public static <T extends BlockEntity> T partAt(Player player, BlockPos pos, Class<T> type) {
        BlockEntity entity = player.level().getBlockEntity(pos);
        if (type.isInstance(entity)) return type.cast(entity);
        if (entity instanceof SccCableBusBlockEntity bus) {
            for (BlockEntity part : bus.parts()) {
                if (type.isInstance(part)) return type.cast(part);
            }
        }
        return null;
    }
}
