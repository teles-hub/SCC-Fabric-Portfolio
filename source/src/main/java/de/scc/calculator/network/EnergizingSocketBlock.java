package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the Energizing Socket. It accepts energy-capable items in its
 * eight slots, charges them from the SCC network and feeds an energy-capable
 * block above. The menu exposes the slots; cables feed the buffer through the
 * input-only energy endpoint registered by the integration owner.
 */
public final class EnergizingSocketBlock extends Block implements EntityBlock {
    public static final MapCodec<EnergizingSocketBlock> CODEC = simpleCodec(EnergizingSocketBlock::new);

    public EnergizingSocketBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    @Override public boolean propagatesSkylightDown(BlockState state, BlockGetter level, BlockPos pos) {
        return false;
    }

    @Override protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level,
                                                          BlockPos pos, Player player, InteractionHand hand,
                                                          BlockHitResult hit) {
        EnergizingSocketBlockEntity socket = EnergizingSocketBlockEntity.at(level, pos);
        if (socket == null) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (!EnergizingSocketBlockEntity.chargeable(stack)) {
            return stack.getItem() instanceof BlockItem
                    ? ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION
                    : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            ItemStack single = stack.copyWithCount(1);
            boolean inserted = false;
            for (int slot = 0; slot < EnergizingSocketBlockEntity.SLOTS && !inserted; slot++) {
                inserted = socket.rods().insertItem(slot, single, false).isEmpty();
            }
            if (inserted) {
                if (!player.getAbilities().instabuild) stack.shrink(1);
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.BLOCKS, 0.7F, 1.4F);
                return ItemInteractionResult.SUCCESS;
            }
            player.displayClientMessage(Component.translatable("scc.socket.full")
                    .withStyle(ChatFormatting.GRAY), true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        if (EnergizingSocketBlockEntity.at(level, pos) == null) return InteractionResult.PASS;
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new EnergizingSocketMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.socket.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    @Override public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level.getBlockEntity(pos) instanceof EnergizingSocketBlockEntity socket) {
            socket.dropRods(level, pos);
        }
        super.onRemove(state, level, pos, newState, moved);
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergizingSocketBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.SCC_ENERGIZING_SOCKET.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof EnergizingSocketBlockEntity socket) {
                EnergizingSocketBlockEntity.serverTick(tickLevel, tickPos, tickState, socket);
            }
        };
    }
}
