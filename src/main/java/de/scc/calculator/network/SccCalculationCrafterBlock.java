package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the 1.6.5 Calculation Crafter.
 *
 * <p>It is a network machine endpoint, not a GUI block: right-clicking reports
 * the tier and the connected network. The actual crafting-table operation is
 * executed by {@link SccCalculationCrafterProcessor} through the same durable
 * scheduler used by furnaces and Cobblemon pots.</p>
 */
public final class SccCalculationCrafterBlock extends Block implements EntityBlock {
    public static final MapCodec<SccCalculationCrafterBlock> CODEC =
            simpleCodec(SccCalculationCrafterBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    private final SccTier tier;

    public SccCalculationCrafterBlock(BlockBehaviour.Properties properties) {
        this(properties, SccTier.BASIC);
    }

    public SccCalculationCrafterBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties);
        this.tier = tier == null ? SccTier.BASIC : tier;
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, false));
    }

    public SccTier tier() {
        return tier;
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SccCalculationCrafterBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.SCC_CALCULATION_CRAFTER.get()) return null;
        return (tickLevel, tickPos, tickState, blockEntity) -> {
            if (blockEntity instanceof SccCalculationCrafterBlockEntity crafter) {
                SccCalculationCrafterBlockEntity.serverTick(tickLevel, tickPos, tickState, crafter);
            }
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof SccCalculationCrafterBlockEntity crafter)) {
            return InteractionResult.PASS;
        }
        SccNetworkView network = SccNetworkCache.view(level, pos);
        player.displayClientMessage(Component.translatable("scc.msg.crafter.info",
                tier.id(), crafter.capacity(), crafter.speed(),
                network == null ? 0 : network.nodeCount(),
                network == null ? 0 : network.storageCount()), false);
        long remaining = crafter.remainingTicks();
        if (remaining > 0L) {
            player.displayClientMessage(Component.translatable("scc.msg.crafter.job",
                    remaining, crafter.completed(), "working"), false);
        }
        return InteractionResult.CONSUME;
    }
}
