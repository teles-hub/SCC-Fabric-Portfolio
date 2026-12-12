package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Fabric port of the SCC Processing Calculator device family.
 *
 * <p>The block is the network-facing shell: it keeps the original facing and
 * active state, opens the processor configuration menu and forwards ticking to
 * the shared block entity. One block class serves every tier; the tier is a
 * constructor value and the block entity derives it from the placed block.</p>
 */
public class ProcessingCalculatorBlock extends Block implements EntityBlock {
    public static final MapCodec<ProcessingCalculatorBlock> CODEC =
            simpleCodec(properties -> new ProcessingCalculatorBlock(properties, SccTier.BASIC));
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private final SccTier tier;

    public ProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties);
        this.tier = tier == null ? SccTier.BASIC : tier;
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(ACTIVE, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL);
    }

    public static BlockBehaviour.Properties panelProperties() {
        return deviceProperties().noOcclusion();
    }

    public SccTier tier() {
        return tier;
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace().getOpposite());
    }

    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    protected BlockEntityType<?> blockEntityType() {
        return ProcessingCalculatorRegistry.PROCESSING_BE.get();
    }

    protected ProcessingCalculatorBlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new ProcessingCalculatorMachineBlockEntity(pos, state);
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return createBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != blockEntityType()) return null;
        return (world, pos, blockState, entity) -> {
            if (entity instanceof ProcessingCalculatorMachineBlockEntity calculator) {
                ProcessingCalculatorMachineBlockEntity.serverTick(world, pos, blockState, calculator);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          net.minecraft.world.entity.player.Player player,
                                                          BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        ProcessingCalculatorBlockEntity calculator =
                ProcessingCalculatorBlockEntity.findAt(level, pos, hit.getDirection());
        if (calculator == null) return InteractionResult.PASS;
        SccAdvancements.machineFound(serverPlayer, calculator);
        if (calculator.sccHost() != null) calculator.sccHost().setLastMenuSide(calculator.sccHostSide());
        if (calculator instanceof ProcessingCalculatorMachineBlockEntity machine) machine.detect();
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new ProcessingCalculatorMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.processor.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    @Override protected boolean isSignalSource(BlockState state) { return true; }

    @Override protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        if (!(level instanceof Level world)) return 0;
        ProcessingCalculatorBlockEntity calculator = ProcessingCalculatorBlockEntity.findAt(world, pos);
        return calculator == null ? 0 : calculator.redstonePower();
    }

    @Override protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor,
                                              BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighbor, neighborPos, movedByPiston);
        if (!level.isClientSide
                && ProcessingCalculatorBlockEntity.findAt(level, pos) instanceof ProcessingCalculatorMachineBlockEntity calculator) {
            calculator.detect();
        }
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        SccNetworkCache.invalidate(level);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) SccNetworkCache.invalidate(level);
        super.onRemove(state, level, pos, newState, moved);
    }

    /** Keeps machine configuration when the block is broken and placed again. */
    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        BlockEntity entity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (!(entity instanceof ProcessingCalculatorBlockEntity calculator)) return drops;
        Level level = calculator.getLevel();
        if (level == null) return drops;
        CompoundTag data = calculator.saveWithoutMetadata(level.registryAccess());
        BlockEntityType<?> type = calculator.getType();
        for (ItemStack stack : drops) {
            if (!stack.isEmpty() && stack.is(asItem())) BlockItem.setBlockEntityData(stack, type, data);
        }
        return drops;
    }
}
