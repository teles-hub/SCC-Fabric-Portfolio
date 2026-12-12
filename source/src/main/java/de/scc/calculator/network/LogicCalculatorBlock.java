package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.network.payload.LogicPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC Logic Calculator block.
 *
 * <p>Keeps the original facing state, the owner assignment on placement, the
 * editor opening path and the six-sided redstone output. The NeoForge
 * {@code EntityBlock}/{@code FacadeFaces} hooks map onto Fabric's
 * {@link EntityBlock} and the port's {@link SccFacadeFaces}.</p>
 */
public class LogicCalculatorBlock extends Block implements EntityBlock, SccFacadeFaces {
    public static final MapCodec<LogicCalculatorBlock> CODEC = simpleCodec(LogicCalculatorBlock::new);

    public LogicCalculatorBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.NORTH));
    }

    @Override protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HorizontalDirectionalBlock.FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(HorizontalDirectionalBlock.FACING,
                context.getHorizontalDirection().getOpposite());
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LogicCalculatorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != LogicCalculatorRegistry.LOGIC_CALCULATOR_BE.get()) {
            return null;
        }
        return (world, pos, blockState, entity) -> {
            if (entity instanceof LogicCalculatorBlockEntity calculator) {
                LogicCalculatorBlockEntity.serverTick(world, pos, blockState, calculator);
            }
        };
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                                      @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof LogicCalculatorBlockEntity calculator) {
            calculator.setOwner(player.getUUID());
        }
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (level.getBlockEntity(pos) instanceof LogicCalculatorBlockEntity calculator) {
            if (player instanceof ServerPlayer serverPlayer) {
                LogicPayload.open(serverPlayer, calculator);
            }
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return level.getBlockEntity(pos) instanceof LogicCalculatorBlockEntity calculator
                ? calculator.signal(direction.getOpposite()) : 0;
    }

    @Override protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return getSignal(state, level, pos, direction);
    }
}
