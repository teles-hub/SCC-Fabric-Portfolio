package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Breaking Calculator block. One class serves every tier; the tier is read
 * back from the block id by {@link BreakingGrade#of(Block)}.
 */
public class BreakingCalculatorBlock extends Block implements EntityBlock {
    public static final MapCodec<BreakingCalculatorBlock> CODEC =
            simpleCodec(properties -> new BreakingCalculatorBlock(properties, BreakingGrade.BASIC));
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private final BreakingGrade grade;

    public BreakingCalculatorBlock(BlockBehaviour.Properties properties) {
        this(properties, BreakingGrade.BASIC);
    }

    public BreakingCalculatorBlock(BlockBehaviour.Properties properties, BreakingGrade grade) {
        super(properties);
        this.grade = grade == null ? BreakingGrade.BASIC : grade;
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(ACTIVE, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL);
    }

    public BreakingGrade grade() {
        return grade;
    }

    @Override protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BreakingCalculatorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != BreakingCalculatorRegistry.BREAKING_BE.get()) return null;
        return (world, pos, blockState, entity) -> {
            if (entity instanceof BreakingCalculatorBlockEntity calculator) {
                BreakingCalculatorBlockEntity.serverTick(world, pos, blockState, calculator);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        BreakingCalculatorBlockEntity calculator =
                BreakingCalculatorBlockEntity.findAt(level, pos, hit.getDirection());
        if (calculator == null) return InteractionResult.PASS;
        if (calculator.sccHost() != null) calculator.sccHost().setLastMenuSide(calculator.sccHostSide());
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new BreakingCalculatorMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.breaking.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) {
            if (BreakingCalculatorBlockEntity.findAt(level, pos) instanceof BreakingCalculatorBlockEntity calculator) {
                calculator.dropTool(level, pos);
            }
            SccNetworkCache.invalidate(level);
        }
        super.onRemove(state, level, pos, newState, moved);
    }
}
