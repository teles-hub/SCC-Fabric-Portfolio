package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Directional Interface block. It keeps nine template slots stocked from the
 * network and exposes nine buffer slots (items, fluids, souls) to neighbours.
 */
public final class InterfaceBlock extends HorizontalDirectionalBlock implements EntityBlock, SccFacadeFaces {
    public static final MapCodec<InterfaceBlock> CODEC = simpleCodec(InterfaceBlock::new);

    public InterfaceBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends HorizontalDirectionalBlock> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                                     @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof InterfaceBlockEntity entity) {
            entity.setPlacedBy(player.getUUID());
        }
    }

    @Override public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean moved) {
        super.onPlace(state, level, pos, oldState, moved);
        SccNetworkCache.invalidate(level);
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock())) {
            if (level.getBlockEntity(pos) instanceof InterfaceBlockEntity entity) {
                entity.dropContents(level, pos);
            }
            SccNetworkCache.invalidate(level);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        InterfaceBlockEntity entity = find(level, pos, hit.getDirection());
        if (entity == null) return InteractionResult.PASS;
        if (entity.sccHost() != null) entity.sccHost().setLastMenuSide(entity.sccHostSide());
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new InterfaceMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.interface.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    /** Resolves the Interface from a standalone block or a Cable Bus hosted part. */
    @Nullable
    public static InterfaceBlockEntity find(Level level, BlockPos pos, @Nullable Direction side) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof InterfaceBlockEntity iface) return iface;
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (side != null && bus.part(side) instanceof InterfaceBlockEntity iface) return iface;
            for (BlockEntity part : bus.parts()) {
                if (part instanceof InterfaceBlockEntity iface) return iface;
            }
        }
        return null;
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new InterfaceBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.INTERFACE.get()) return null;
        return (world, pos, blockState, entity) -> {
            if (entity instanceof InterfaceBlockEntity iface) {
                InterfaceBlockEntity.serverTick(world, pos, blockState, iface);
            }
        };
    }

    /**
     * A standalone Interface returns its buffer to the network in
     * {@link #onRemove}. A hosted part has no world block of its own, so the
     * bus removal path asks for drops instead; only then are buffer contents
     * added here, which keeps both paths from duplicating items.
     */
    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        if (!(params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof InterfaceBlockEntity iface)
                || iface.sccHost() == null) return drops;
        for (int slot = 0; slot < InterfaceBlockEntity.SLOTS; slot++) {
            ItemStack prototype = iface.buffer().prototype(slot);
            if (prototype.isEmpty()) continue;
            int left = iface.held(slot);
            int chunk = Math.max(1, prototype.getMaxStackSize());
            while (left > 0) {
                int moved = Math.min(chunk, left);
                drops.add(prototype.copyWithCount(moved));
                left -= moved;
            }
        }
        // The hosted part has no onRemove of its own: its queued overflow must
        // travel with the drops or it would vanish with the cable bus.
        drops.addAll(iface.queuedContents());
        return drops;
    }
}
