package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import de.scc.calculator.platform.registry.PlatformMenuHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Chisel Calculator block: the network-facing shell of the chisel station.
 *
 * <p>It reuses the Processing Calculator chassis (facing/active state, drops
 * that keep the block entity data) but owns its block entity, menu and item
 * capability. Right-clicking opens the station screen; the actual chiseling
 * happens in {@link ChiselCalculatorBlockEntity}.</p>
 */
public class ChiselCalculatorBlock extends ProcessingCalculatorBlock {
    public static final MapCodec<ChiselCalculatorBlock> CODEC = simpleCodec(ChiselCalculatorBlock::new);

    public ChiselCalculatorBlock(BlockBehaviour.Properties properties) {
        super(properties, SccTier.BASIC);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected BlockEntityType<?> blockEntityType() {
        return ChiselCalculatorRegistry.CHISEL_CALCULATOR_BE.get();
    }

    @Override protected ProcessingCalculatorBlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new ChiselCalculatorBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                              Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
        ProcessingCalculatorBlockEntity calculator =
                ProcessingCalculatorBlockEntity.findAt(level, pos, hit.getDirection());
        if (!(calculator instanceof ChiselCalculatorBlockEntity chisel)) return InteractionResult.PASS;
        if (chisel.sccHost() != null) chisel.sccHost().setLastMenuSide(chisel.sccHostSide());
        chisel.detect();
        SimpleMenuProvider provider = new SimpleMenuProvider(
                (containerId, inventory, user) -> new ChiselCalculatorMenu(containerId, inventory, pos),
                Component.translatable("block.scc.chisel_calculator"));
        PlatformMenuHelper.openBlockMenu(serverPlayer, provider, pos);
        return InteractionResult.CONSUME;
    }
}
