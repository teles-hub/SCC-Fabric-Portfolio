package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.core.Direction;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Minimal wired terminal node. Its client view is opened from the focused-block shortcut. */
public final class SccTerminalBlock extends Block implements EntityBlock {
    public static final MapCodec<SccTerminalBlock> CODEC = simpleCodec(SccTerminalBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public SccTerminalBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            MenuProvider menuProvider = menuProviderAt(level, pos,
                    hit == null ? null : hit.getDirection());
            if (menuProvider != null) {
                if (menuProvider instanceof SccTerminalBlockEntity terminal) {
                    SccAdvancements.terminalOpened(serverPlayer, terminal.network());
                    if (terminal.sccHost() != null) terminal.sccHost().setLastMenuSide(terminal.sccHostSide());
                }
                TerminalMenuOpenData data = new TerminalMenuOpenData(pos, level.dimension(), false, false,
                        SccTerminalLayouts.rowsOf(serverPlayer), SccTerminalLayouts.colsOf(serverPlayer));
                PlatformMenuHelper.openExtendedMenu(serverPlayer,
                        new SimpleMenuProvider((id, inventory, user) ->
                                new SccTerminalMenu(id, inventory, data), menuProvider.getDisplayName()), data);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /**
     * Resolves the terminal menu provider at a position. A terminal hosted on a
     * Cable Bus has no world BlockEntity of its own: the bus is returned by
     * {@code level.getBlockEntity(pos)}, so its parts are searched by the
     * clicked face first, then by the face of the last opened menu.
     */
    @Nullable
    public static MenuProvider menuProviderAt(Level level, BlockPos pos, @Nullable Direction side) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof MenuProvider provider) return provider;
        if (!(entity instanceof SccCableBusBlockEntity bus)) return null;
        if (side != null && bus.part(side) instanceof SccTerminalBlockEntity terminal) return terminal;
        if (bus.part(bus.lastMenuSide()) instanceof SccTerminalBlockEntity terminal) return terminal;
        for (BlockEntity part : bus.parts()) {
            if (part instanceof SccTerminalBlockEntity terminal) return terminal;
        }
        return null;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SccTerminalBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.SCC_TERMINAL.get()) return null;
        return (tickLevel, tickPos, tickState, blockEntity) -> {
            if (blockEntity instanceof SccTerminalBlockEntity terminal) {
                SccTerminalBlockEntity.serverTick(tickLevel, tickPos, tickState, terminal);
            }
        };
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        SccNetworkCache.invalidate(level);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock())) SccNetworkCache.invalidate(level);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** Keeps order book, craft queue, operation journal and upgrade state in the dropped item. */
    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        BlockEntity entity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (!(entity instanceof SccTerminalBlockEntity terminal)) return drops;
        Level level = terminal.getLevel();
        if (level == null) return drops;
        CompoundTag data = terminal.saveWithoutMetadata(level.registryAccess());
        for (ItemStack stack : drops) {
            if (!stack.isEmpty() && stack.is(asItem())) {
                BlockItem.setBlockEntityData(stack, SccBlockEntities.SCC_TERMINAL.get(), data);
            }
        }
        return drops;
    }
}
