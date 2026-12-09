package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Advanced Processing Calculator: multi-side routing and remote ports. */
public class AdvancedProcessingCalculatorBlock extends ProcessingCalculatorBlock {
    public static final MapCodec<AdvancedProcessingCalculatorBlock> CODEC =
            simpleCodec(properties -> new AdvancedProcessingCalculatorBlock(properties, SccTier.BASIC));

    public AdvancedProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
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
