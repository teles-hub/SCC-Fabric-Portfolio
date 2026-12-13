package de.scc.calculator.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.client.BlockDesignClient;
import de.scc.calculator.client.renderer.DesignBakedModel;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Feeds the design painted at a block position into chunk compilation.
 *
 * <p>The original used NeoForge model data to hand the position to the block
 * model. Fabric 1.21.1 has no equivalent, so the position is captured for the
 * duration of {@code renderBatched} (one block at a time, possibly on several
 * chunk threads) and the model lookup is redirected to a
 * {@link DesignBakedModel} only when that position carries a design.</p>
 */
@Environment(EnvType.CLIENT)
@Mixin(BlockRenderDispatcher.class)
public abstract class BlockDesignRenderMixin {
    private static final ThreadLocal<BlockPos> SCC_RENDER_POS = new ThreadLocal<>();

    @Inject(method = "renderBatched", at = @At("HEAD"))
    private void scc_capturePos(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack poseStack,
                                VertexConsumer consumer, boolean checkSides, RandomSource random, CallbackInfo ci) {
        SCC_RENDER_POS.set(pos);
    }

    @Inject(method = "renderBatched", at = @At("RETURN"))
    private void scc_releasePos(BlockState state, BlockPos pos, BlockAndTintGetter level, PoseStack poseStack,
                                VertexConsumer consumer, boolean checkSides, RandomSource random, CallbackInfo ci) {
        SCC_RENDER_POS.remove();
    }

    @Redirect(method = "renderBatched",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;getBlockModel(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/resources/model/BakedModel;"))
    private BakedModel scc_designModel(BlockRenderDispatcher dispatcher, BlockState state) {
        BakedModel model = dispatcher.getBlockModel(state);
        BlockPos pos = SCC_RENDER_POS.get();
        if (pos == null) return model;
        String design = BlockDesignClient.at(pos, state);
        return design == null ? model : new DesignBakedModel(model, design);
    }
}
