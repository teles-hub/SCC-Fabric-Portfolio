package de.scc.calculator.network;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/** Custom Processing Calculator: owns a per-tier custom recipe book. */
public class CustomProcessingCalculatorBlock extends ProcessingCalculatorBlock {
    public static final MapCodec<CustomProcessingCalculatorBlock> CODEC =
            simpleCodec(properties -> new CustomProcessingCalculatorBlock(properties, SccTier.BASIC));

    public CustomProcessingCalculatorBlock(BlockBehaviour.Properties properties, SccTier tier) {
        super(properties, tier);
    }

    @Override protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override protected BlockEntityType<?> blockEntityType() {
        return ProcessingCalculatorRegistry.CUSTOM_BE.get();
    }

    @Override protected ProcessingCalculatorBlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new CustomProcessingCalculatorBlockEntity(pos, state);
    }
}
