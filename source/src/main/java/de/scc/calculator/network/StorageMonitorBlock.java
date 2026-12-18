package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** Cable-mounted storage monitor: drawer-like item/fluid/energy display. */
public final class StorageMonitorBlock extends SccMonitorBlock {
    public static final MapCodec<StorageMonitorBlock> CODEC = simpleCodec(StorageMonitorBlock::new);

    public StorageMonitorBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StorageMonitorBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != MonitorBlocks.STORAGE_MONITOR_BE.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof StorageMonitorBlockEntity monitor) {
                StorageMonitorBlockEntity.serverTick(tickLevel, tickPos, tickState, monitor);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos,
                hit == null ? null : hit.getDirection());
        if (!(part instanceof StorageMonitorBlockEntity monitor)) return InteractionResult.PASS;
        StorageMonitorBlockEntity master = (StorageMonitorBlockEntity) MonitorWalls.master(monitor);
        if (player.isShiftKeyDown()) {
            master.setWatched(null);
            return InteractionResult.CONSUME;
        }
        return master.handOut(player, 1) ? InteractionResult.CONSUME : InteractionResult.PASS;
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                        BlockPos pos, Player player, InteractionHand hand,
                                                        BlockHitResult hit) {
        if (stack.isEmpty()) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        SccNetworkBlockEntity part = MonitorBlocks.partAt(level, pos, hit.getDirection());
        if (!(part instanceof StorageMonitorBlockEntity monitor)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        StorageMonitorBlockEntity master = (StorageMonitorBlockEntity) MonitorWalls.master(monitor);
        boolean stored = master.takeIn(player, hand, player.isShiftKeyDown());
        level.playSound(null, pos,
                (stored ? SccSounds.ITEM_STORED : SccSounds.UI_CLICK).get(),
                SoundSource.BLOCKS, 0.45F, 1.0F);
        if (!stored && master.watchedKey() == null) master.setWatched(StackKey.of(stack));
        return ItemInteractionResult.CONSUME;
    }
}
