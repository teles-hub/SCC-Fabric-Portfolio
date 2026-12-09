package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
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
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Fabric port of the Gravity Lift block.
 *
 * <p>Players pass through lift blocks while riding (jump/right-click to go up,
 * sneak to go down). The ride itself is driven client-side for smooth motion
 * and tracked server-side for power and fall-damage safety.</p>
 */
public final class GravityLiftBlock extends Block implements EntityBlock {
    public static final MapCodec<GravityLiftBlock> CODEC = simpleCodec(GravityLiftBlock::new);

    public GravityLiftBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(1.5F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                                   CollisionContext context) {
        return context instanceof EntityCollisionContext entityContext
                && entityContext.getEntity() != null
                && GravityLift.passesThrough(entityContext.getEntity(), pos)
                ? Shapes.empty() : super.getCollisionShape(state, level, pos, context);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                          Player player, BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        boolean up = !player.isShiftKeyDown();
        if (level.isClientSide) {
            GravityLift.requestLocalRide(level, pos, up);
            return InteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (level.getBlockEntity(pos) instanceof GravityLiftBlockEntity lift) {
                player.displayClientMessage(GravityLift.status(lift), true);
            }
            GravityLift.start(serverPlayer, pos, up);
        }
        return InteractionResult.CONSUME;
    }

    @Override public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                          List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.lift.tip.1").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("scc.lift.tip.2", GravityLift.MAX_DISTANCE).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.lift.tip.3", GravityLift.FE_BASE, GravityLift.FE_PER_BLOCK)
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Nullable @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GravityLiftBlockEntity(pos, state);
    }

    @Nullable @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (type != SccBlockEntities.SCC_GRAVITY_LIFT.get()) return null;
        return (tickLevel, tickPos, tickState, entity) -> {
            if (entity instanceof GravityLiftBlockEntity lift) {
                GravityLiftBlockEntity.serverTick(tickLevel, tickPos, tickState, lift);
            }
        };
    }
}
