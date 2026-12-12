package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import com.mojang.math.Axis;
import de.scc.calculator.client.StorageSymbols;
import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.SccStorageBlockEntity;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderType.CompositeState;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Map;

/**
 * Faithful port of the original {@code StorageFillRenderer} (SCC 1.7.1).
 *
 * <p>Draws the storage gauge (mask, outline, lock glyph, partial fill and
 * surface sheen) on every non-occluded horizontal face of a storage block.
 * The geometry, colours and light values are unchanged.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code CableFacadeRenderer} is {@link SccFacadeRenderer} here. Because
 *       the Fabric port has no xray mode, the fill is skipped whenever a facade
 *       is set, which is the original's behaviour with xray off
 *       ({@code CableFacadeRenderer.hidden}). With xray on the original would
 *       still draw the fill over an outline-only facade; that mode does not
 *       exist in this port.</li>
 *   <li>{@code SccStorageBlockEntity.shownFill} is not part of the Fabric block
 *       entity, so the smoothed value is kept per block position inside this
 *       renderer (one renderer instance is shared by every storage block). The
 *       original easing helper ({@code shownFill.to(target, 2.5F)}) is
 *       approximated by a per-frame lerp; it is frame-rate dependent instead of
 *       time based.</li>
 *   <li>The original {@code Types} subclass only existed to reach the protected
 *       {@code RenderType} members. In 1.21.1 {@code RenderType.create} and the
 *       needed shards are public, so the type is built inline and the class is
 *       flattened. The name became {@code scc:storage_fill} (1.21.1 requires a
 *       namespaced location).</li>
 *   <li>Fabric has no hook to add a custom type to the vanilla fixed buffers
 *       ({@code RenderBuffers} is not extensible in 1.21.1), so the type is not
 *       registered up front. The vertices are still batched by the block entity
 *       buffer source and are flushed explicitly with
 *       {@code endBatch(fillType())} at the end of this renderer, instead of
 *       riding the end-of-frame flush of a fixed buffer.</li>
 *   <li>The unused {@code drawBar} helper and its constants are not ported
 *       (nothing called them in the original), and the unused {@code Font}
 *       parameter of {@code rect} is dropped.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public class StorageFillRenderer implements BlockEntityRenderer<SccStorageBlockEntity> {
    private static final float FACE = 0.52F;
    private static final float CORE_FACE = 0.3325F;
    private static final float UNIT = 0.015625F;
    private static final float EASE = 2.5F;

    private static final int FULL_LIGHT = 15728880;

    private static final RenderType FILL = RenderType.create(
            "scc:storage_fill",
            DefaultVertexFormat.POSITION_COLOR_LIGHTMAP,
            Mode.QUADS,
            1536,
            false,
            false,
            CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_TEXT_BACKGROUND_SHADER)
                    .setTextureState(RenderStateShard.NO_TEXTURE)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .createCompositeState(false));

    private final SccFacadeRenderer<SccStorageBlockEntity> facade;
    private final Map<BlockPos, Float> shownFill = new HashMap<>();

    public StorageFillRenderer(BlockEntityRendererProvider.Context context) {
        this.facade = new SccFacadeRenderer<>(context);
    }

    @Override
    public void render(SccStorageBlockEntity entity, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        this.facade.render(entity, partialTick, poseStack, buffers, packedLight, packedOverlay);
        if (entity.facade() != null) return;
        Level level = entity.getLevel();
        if (level == null) return;

        long total = entity.fillTotal();
        long used = Math.max(0L, entity.fillUsed());
        float target = total <= 0L
                ? (used > 0L ? 1.0F : 0.0F)
                : (float) Math.min(1.0, (double) used / total);

        BlockPos pos = entity.getBlockPos();
        Float previous = this.shownFill.get(pos);
        float shown = previous == null ? target : previous + (target - previous) * (1.0F - (float) Math.exp(-EASE * 0.05F));
        if (Math.abs(target - shown) < 0.001F) shown = target;
        if (shown <= 0.0F && target <= 0.0F) {
            this.shownFill.remove(pos);
        } else {
            this.shownFill.put(pos, shown);
        }
        if (shown <= 0.001F) return;

        for (Direction side : Plane.HORIZONTAL) {
            BlockPos neighbour = pos.relative(side);
            if (level.getBlockState(neighbour).isSolidRender(level, neighbour)) continue;

            poseStack.pushPose();
            try {
                poseStack.translate(0.5F, 0.5F, 0.5F);
                poseStack.mulPose(Axis.YP.rotationDegrees(angleOf(side)));
                poseStack.translate(0.0F, 0.0F, de.scc.calculator.client.SccThemeLoader.flat() ? FACE : CORE_FACE);
                poseStack.translate(-0.5F, 0.5F, 0.0F);
                poseStack.scale(UNIT, -UNIT, UNIT);
                drawSymbol(poseStack, buffers, entity.kind(), shown);
            } finally {
                poseStack.popPose();
            }
        }

        if (buffers instanceof MultiBufferSource.BufferSource source) {
            source.endBatch(FILL);
        }
    }

    private static void drawSymbol(PoseStack poseStack, MultiBufferSource buffers,
                                   SccStorageBlock.Kind kind, float fill) {
        String[] mask = StorageSymbols.mask(kind);
        StorageSymbols.Colours colours = StorageSymbols.colours(kind);
        int first = -1;
        int last = -1;

        for (int row = 0; row < mask.length; row++) {
            if (mask[row].indexOf('I') >= 0) {
                if (first < 0) first = row;
                last = row;
            }
        }
        if (first < 0) return;

        float level = fill * (last - first + 1);
        for (int row = 0; row < mask.length; row++) {
            String line = mask[row];
            float rowFill = Math.max(0.0F, Math.min(1.0F, level - (last - row)));
            float y = (4 + row) * 4.0F;
            int column = 0;

            while (column < line.length()) {
                char glyph = line.charAt(column);
                if (glyph != 'I' && glyph != 'O' && glyph != 'L') {
                    column++;
                    continue;
                }
                int start = column;
                while (column < line.length() && line.charAt(column) == glyph) column++;

                float x = (3 + start) * 4.0F;
                float width = (column - start) * 4.0F;
                if (glyph == 'O') {
                    rect(poseStack, buffers, x, y, width, 4.0F, colours.line(), FULL_LIGHT, 0.2F);
                } else if (glyph == 'L') {
                    rect(poseStack, buffers, x, y, width, 4.0F, StorageSymbols.lock(kind, row), FULL_LIGHT, 0.2F);
                } else if (rowFill <= 0.0F) {
                    rect(poseStack, buffers, x, y, width, 4.0F, colours.empty(), FULL_LIGHT, 0.2F);
                } else {
                    float filled = 4.0F * rowFill;
                    if (rowFill < 1.0F) {
                        rect(poseStack, buffers, x, y, width, 4.0F - filled, colours.empty(), FULL_LIGHT, 0.2F);
                    }

                    boolean leading = level - (last - row) < 1.5F && fill < 1.0F;
                    float sheen = leading ? Math.min(1.0F, filled) : 0.0F;
                    if (sheen > 0.0F) {
                        rect(poseStack, buffers, x, y + 4.0F - filled, width, sheen, colours.surface(), FULL_LIGHT, 0.2F);
                    }

                    rect(poseStack, buffers, x, y + 4.0F - filled + sheen, width, filled - sheen,
                            colours.fill(), FULL_LIGHT, 0.2F);
                }
            }
        }
    }

    private static void rect(PoseStack poseStack, MultiBufferSource buffers, float x, float y,
                             float width, float height, int colour, int light, float z) {
        if (width <= 0.0F || height <= 0.0F) return;

        Matrix4f pose = poseStack.last().pose();
        VertexConsumer consumer = buffers.getBuffer(FILL);
        consumer.addVertex(pose, x, y + height, z).setColor(colour).setLight(light);
        consumer.addVertex(pose, x + width, y + height, z).setColor(colour).setLight(light);
        consumer.addVertex(pose, x + width, y, z).setColor(colour).setLight(light);
        consumer.addVertex(pose, x, y, z).setColor(colour).setLight(light);
    }

    /** The gauge render type, for the client render-buffer wiring. */
    public static RenderType fillType() {
        return FILL;
    }

    private static float angleOf(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0.0F;
            case WEST -> 270.0F;
            case EAST -> 90.0F;
            default -> 180.0F;
        };
    }
}
