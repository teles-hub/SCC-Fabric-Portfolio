package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.registry.SccBlockEntities;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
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
 * Stellar Distributor block shell.
 *
 * <p>Fabric port of SCC 1.6.5 {@code StellarDistributorBlock}. The block only
 * carries the {@code active} state used by the model and light level; the
 * distributor logic lives in {@link StellarDistributorBlockEntity}.</p>
 */
public class StellarDistributorBlock extends Block implements EntityBlock {
    public static final MapCodec<StellarDistributorBlock> CODEC = simpleCodec(StellarDistributorBlock::new);
    public static final BooleanProperty ACTIVE = BooleanProperty.create("active");

    public StellarDistributorBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(ACTIVE, false));
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of()
                .strength(2.0F, 6.0F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .lightLevel(state -> state.getValue(ACTIVE) ? 7 : 3);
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
        return new StellarDistributorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.STELLAR_DISTRIBUTOR.get()) {
            return null;
        }
        return (world, pos, blockState, entity) -> {
            if (entity instanceof StellarDistributorBlockEntity distributor) {
                StellarDistributorBlockEntity.serverTick(world, pos, blockState, distributor);
            }
        };
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                              Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof StellarDistributorBlockEntity distributor)) {
            return InteractionResult.PASS;
        }
        if (!SccSecurity.check(player, distributor.network(), SccSecurity.Right.BUILD)) {
            return InteractionResult.CONSUME;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }

        String label = distributor.label();
        Component title = label == null || label.isEmpty()
                ? Component.translatable("scc.gui.distributor.title") : Component.literal(label);
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new StellarDistributorMenu(containerId, inventory, pos), title);
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        SccNetworkCache.invalidate(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean movedByPiston) {
        if (!state.is(replacement.getBlock())
                && !(replacement.getBlock() instanceof StellarDistributorBlock)
                && level.getBlockEntity(pos) instanceof StellarDistributorBlockEntity distributor) {
            distributor.dropContents(level, pos);
        }
        super.onRemove(state, level, pos, replacement, movedByPiston);
    }
}
