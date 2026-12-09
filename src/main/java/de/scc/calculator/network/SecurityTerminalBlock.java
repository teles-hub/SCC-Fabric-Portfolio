package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Six-direction wall-mounted Security Terminal. It opens the ownership/ACL
 * editor for the network; only players with manage rights may open it.
 */
public final class SecurityTerminalBlock extends SccWallPanelBlock {
    public static final MapCodec<SecurityTerminalBlock> CODEC = simpleCodec(SecurityTerminalBlock::new);

    public SecurityTerminalBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    public static BlockBehaviour.Properties deviceProperties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F).sound(SoundType.METAL).noOcclusion();
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    /**
     * Cable Bus parts live at the bus position, so the vanilla wall-panel
     * support check would look behind the bus instead of at it. Accept the bus
     * (and a plain cable) as support and keep the face the player clicked.
     */
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
            Direction facing = context.getClickedFace();
            return defaultBlockState()
                    .setValue(BlockStateProperties.FACING, facing)
                    .setValue(NECK, bus.hasCable())
                    .setValue(BlockStateProperties.WATERLOGGED,
                            level.getFluidState(pos).getType() == net.minecraft.world.level.material.Fluids.WATER);
        }
        return super.getStateForPlacement(context);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SecurityTerminalBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        SecurityTerminalBlockEntity terminal = SecurityTerminalBlockEntity.find(level, pos, hit.getDirection());
        if (terminal == null) return InteractionResult.PASS;
        if (!terminal.mayManage(serverPlayer)) {
            serverPlayer.displayClientMessage(Component.translatable("scc.msg.security.notowner"), true);
            return InteractionResult.CONSUME;
        }
        if (terminal.sccHost() != null) terminal.sccHost().setLastMenuSide(terminal.sccHostSide());
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new SecurityTerminalMenu(containerId, inventory, pos),
                Component.translatable("scc.gui.security.title"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }

    /** Keeps the ownership list when the terminal is broken and placed again. */
    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        List<ItemStack> drops = new ArrayList<>(super.getDrops(state, params));
        SccFacadeShell.addDrops(drops, params);
        BlockEntity entity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (!(entity instanceof SecurityTerminalBlockEntity terminal)) return drops;
        Level level = terminal.getLevel();
        if (level == null) return drops;
        CompoundTag data = terminal.saveWithoutMetadata(level.registryAccess());
        for (ItemStack stack : drops) {
            if (!stack.isEmpty() && stack.is(asItem())) {
                BlockItem.setBlockEntityData(stack, SccBlockEntities.SECURITY_TERMINAL.get(), data);
            }
        }
        return drops;
    }
}
