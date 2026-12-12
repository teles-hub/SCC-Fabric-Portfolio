package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Wall-mounted Advanced Processing Calculator. */
public class WallAdvancedProcessingCalculatorBlock extends WallProcessingCalculatorBlock {
    public static final MapCodec<WallAdvancedProcessingCalculatorBlock> CODEC =
            simpleCodec(properties -> new WallAdvancedProcessingCalculatorBlock(properties, SccTier.BASIC));

    public WallAdvancedProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties, tier);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected BlockEntityType<?> blockEntityType() {
        return ProcessingCalculatorRegistry.ADVANCED_BE.get();
    }

    @Override protected ProcessingCalculatorBlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new AdvancedProcessingCalculatorBlockEntity(pos, state);
    }
}
