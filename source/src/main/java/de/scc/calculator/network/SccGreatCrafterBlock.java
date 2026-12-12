package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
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
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Big/Huge Calculation Crafter core. The block is only a shell: the entity
 * surveys the lattice ring and corner spires, and exposes the multiplied
 * capacity while {@code formed} is true.
 */
public final class SccGreatCrafterBlock extends Block implements EntityBlock, SccMultiblock.Core {
    public static final MapCodec<SccGreatCrafterBlock> CODEC = simpleCodec(SccGreatCrafterBlock::new);
    public static final BooleanProperty ACTIVE = SccCalculationCrafterBlock.ACTIVE;
    public static final BooleanProperty FORMED = SccMultiblock.FORMED;
    private static final VoxelShape FORMED_SHAPE = Shapes.or(
            Block.box(0.0, 0.0, 0.0, 16.0, 6.0, 16.0),
            Block.box(3.0, 6.0, 3.0, 13.0, 12.0, 13.0));

    private final int size;
    private final SccTier tier;

    public SccGreatCrafterBlock(BlockBehaviour.Properties properties) {
        this(properties, SccTier.BASIC, 3);
    }

    public SccGreatCrafterBlock(BlockBehaviour.Properties properties, SccTier tier, int size) {
        super(properties);
        this.size = size == 5 ? 5 : 3;
        this.tier = tier == null ? SccTier.BASIC : tier;
        registerDefaultState(stateDefinition.any().setValue(ACTIVE, false).setValue(FORMED, false));
    }

    public static BlockBehaviour.Properties deviceProperties(int light) {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL)
                .noOcclusion().lightLevel(state -> light);
    }

    public SccTier tier() { return tier; }

    @Override public int multiblockSize() { return size; }

    @Override public boolean isDeck(Block block) { return block instanceof SccMultiblockDeckBlock; }

    @Override public boolean isPillar(Block block) { return block instanceof SccMultiblockPillarBlock; }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ACTIVE);
        builder.add(FORMED);
    }

    @Override public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FORMED) ? FORMED_SHAPE : Shapes.block();
    }

    @Override public VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Shapes.empty();
    }

    @Nullable
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SccGreatCrafterBlockEntity(pos, state);
    }

    @Nullable
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != SccBlockEntities.GREAT_CRAFTER.get()) return null;
        return (tickLevel, tickPos, tickState, blockEntity) -> {
            if (blockEntity instanceof SccGreatCrafterBlockEntity crafter) {
                SccGreatCrafterBlockEntity.serverTick(tickLevel, tickPos, tickState, crafter);
            }
        };
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                         Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof SccGreatCrafterBlockEntity crafter)) {
            return InteractionResult.PASS;
        }
        if (!SccSecurity.check(player, SccNetworkCache.view(level, pos), SccSecurity.Right.BUILD)) {
            return InteractionResult.CONSUME;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            MenuProvider provider = new SimpleMenuProvider(
                    (id, inventory, p) -> new SccGreatCrafterMenu(id, inventory, pos),
                    Component.translatable(getDescriptionId()));
            PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        }
        return InteractionResult.CONSUME;
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        boolean sameCore = newState.getBlock() instanceof SccGreatCrafterBlock other && other.size == size;
        if (!sameCore && !level.isClientSide) SccMultiblock.unform(level, pos, this);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
