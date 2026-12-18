package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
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
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric Star Quarry block shell. It preserves facing/active state, owner and
 * tier initialization; destructive work runs only through the registered engine
 * and is gated by live network power and protection checks.
 */
public final class StarQuarryBlock extends Block implements EntityBlock {
    public static final MapCodec<StarQuarryBlock> CODEC = simpleCodec(StarQuarryBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private final SccTier tier;

    public StarQuarryBlock(BlockBehaviour.Properties properties) {
        this(properties, SccTier.BASIC);
    }

    public StarQuarryBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties);
        this.tier = tier == null ? SccTier.BASIC : tier;
        registerDefaultState(defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(ACTIVE, false));
    }

    public SccTier tier() { return tier; }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(4.0F, 8.0F)
                .sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.HORIZONTAL_FACING, ACTIVE);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
                context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(BlockStateProperties.HORIZONTAL_FACING,
                rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state,
                            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof StarQuarryBlockEntity quarry) {
            quarry.setOwner(player);
            quarry.setTier(tier);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof StarQuarryBlockEntity quarry)) {
            return InteractionResult.PASS;
        }
        // Original StarQuarryBlock.useWithoutItem: network BUILD before the menu,
        // then the owner/ACL gate (mayEdit) with the security denied message.
        if (!SccSecurity.check(player, quarry.network(), SccSecurity.Right.BUILD)) {
            return InteractionResult.CONSUME;
        }
        if (quarry.ownerName().isEmpty()) quarry.setOwner(player);
        if (!quarry.mayEdit(player)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "scc.msg.security.denied",
                    net.minecraft.network.chat.Component.translatable("scc.right.build")), true);
            return InteractionResult.CONSUME;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            PlatformMenuHelper.openBlockMenu(serverPlayer, quarry, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StarQuarryBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                    BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.STAR_QUARRY.get()) return null;
        return (world, pos, currentState, blockEntity) ->
                StarQuarryBlockEntity.serverTick(world, pos, currentState, (StarQuarryBlockEntity) blockEntity);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) { return true; }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof StarQuarryBlockEntity quarry
                ? quarry.comparatorLevel() : 0;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        SccNetworkCache.invalidate(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement,
                            boolean movedByPiston) {
        if (!TierUpgrades.swapping(level, pos)
                && !state.is(replacement.getBlock())
                && level.getBlockEntity(pos) instanceof StarQuarryBlockEntity quarry) {
            quarry.dropContents(level, pos);
        }
        super.onRemove(state, level, pos, replacement, movedByPiston);
    }
}
