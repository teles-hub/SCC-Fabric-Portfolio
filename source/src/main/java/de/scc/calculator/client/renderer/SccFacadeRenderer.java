package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.client.FacadeTracker;
import de.scc.calculator.network.SccNetworkBlockEntity;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Renders the selected full-block facade over standalone SCC network parts.
 *
 * <p>Fabric has no baked-model wrapper equivalent to the original
 * {@code FacadeBakedModel}, so the facade is drawn from the block entity
 * renderer instead of replacing the host model. The drawn model is still the
 * facade block's own model, and {@code renderBatched(checkSides = true)} culls
 * the faces its neighbours already hide - the same {@code skipRendering} pass
 * the original model data performed. While the wrench x-ray view is active the
 * solid facade is skipped and only its outline is drawn, like the original
 * {@code CableFacadeRenderer}.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccFacadeRenderer<T extends SccNetworkBlockEntity> implements BlockEntityRenderer<T> {
    private final BlockRenderDispatcher renderer;

    public SccFacadeRenderer(BlockEntityRendererProvider.Context context) {
        this.renderer = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(T entity, float partialTick, PoseStack poseStack, MultiBufferSource buffers,
                       int packedLight, int packedOverlay) {
        Block facade = entity.facade();
        if (facade == null) return;
        // A hosted part shares the bus shell: SccCableBusRenderer draws the
        // facade and its outline once for every face.
        if (entity.sccHost() != null) return;
        BlockPos pos = entity.getBlockPos();
        Level level = entity.getLevel();
        if (FacadeTracker.xray()) {
            if (level != null) outline(facade.defaultBlockState(), level, pos, poseStack, buffers);
            return;
        }
        renderSolid(renderer, facade, pos, level, poseStack, buffers, packedLight, packedOverlay);
    }

    /** One random source for the render thread: renderBatched only uses it for quad jitter. */
    private static final net.minecraft.util.RandomSource RANDOM =
            net.minecraft.util.RandomSource.create();

    /** Draws a full-block facade, culling faces its neighbours already hide. */
    static void renderSolid(BlockRenderDispatcher renderer, Block facade, BlockPos pos, Level level,
                            PoseStack poseStack, MultiBufferSource buffers,
                            int packedLight, int packedOverlay) {
        BlockState appearance = facade.defaultBlockState();
        if (appearance.getRenderShape() != RenderShape.MODEL) return;
        if (level == null) {
            renderer.renderSingleBlock(appearance, poseStack, buffers, packedLight, packedOverlay);
            return;
        }
        renderer.renderBatched(appearance, pos, level, poseStack,
                buffers.getBuffer(ItemBlockRenderTypes.getRenderType(appearance, false)),
                true, RANDOM);
    }

    /** Original {@code CableFacadeRenderer.outline}: the facade seen through the wrench. */
    static void outline(BlockState appearance, Level level, BlockPos pos,
                        PoseStack poseStack, MultiBufferSource buffers) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer == null) return;
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        if (camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > 1024.0) return;
        int color;
        try {
            color = appearance.getMapColor(level, pos).col;
        } catch (RuntimeException broken) {
            color = 10135220;
        }
        float red = Math.max((color >> 16 & 0xFF) / 255.0F, 0.25F);
        float green = Math.max((color >> 8 & 0xFF) / 255.0F, 0.25F);
        float blue = Math.max((color & 0xFF) / 255.0F, 0.25F);
        LevelRenderer.renderLineBox(poseStack, buffers.getBuffer(RenderType.lines()),
                0.001, 0.001, 0.001, 0.999, 0.999, 0.999, red, green, blue, 0.55F);
    }
}
