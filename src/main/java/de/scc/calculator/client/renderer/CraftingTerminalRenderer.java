package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.SccThemeLoader;
import de.scc.calculator.network.SccCraftingTerminalBlockEntity;
import de.scc.calculator.network.SccWallCraftingTerminalBlock;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of the original {@code CraftingTerminalRenderer} (SCC 1.7.1).
 *
 * <p>Draws the 3x3 grid (or the ghost refill pattern) of a crafting terminal on
 * its panel face, using the same layout constants, light values and item-scale
 * normalisation as the original.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code PanelPose} is folded into the private {@link #facing} and
 *       {@link #rotate} helpers; both {@code FACING} (wall terminal) and
 *       {@code HORIZONTAL_FACING} (floor terminal) are still honoured.</li>
 *   <li>{@code CableFacadeRenderer} is {@link SccFacadeRenderer} here. The
 *       original {@code hidden()} only hides the panel when a facade is set and
 *       xray is off; this port draws the facade as a solid block per frame and
 *       no renderer consumes {@code FacadeTracker.xray()}, so the panel is
 *       skipped whenever a facade is present (the original's xray-off
 *       behaviour).</li>
 *   <li>{@code Minecraft.getInstance()} singletons are replaced by
 *       {@link BlockEntityRendererProvider.Context#getItemRenderer()} and the
 *       entity's own level.</li>
 *   <li>{@code CraftingTerminalBlockEntity.gridAt} is the inherited
 *       {@code CraftingContainer.getItem}; {@code patternAt},
 *       {@code hasGridItems} and {@code hasPattern} already exist on the ported
 *       block entity.</li>
 *   <li>The original {@code FLAT_Z} constant was never read; it is omitted.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public final class CraftingTerminalRenderer implements BlockEntityRenderer<SccCraftingTerminalBlockEntity> {
    private static final float STEP = 0.1875F;
    private static final float FILL = 0.85F;
    private static final float GHOST_FILL = 0.7F;
    private static final float FACE_BLOCK = 0.375F;
    private static final float FACE_PANEL = 0.4875F;
    private static final float FACE_FLAT = 0.5F;
    private static final float GAP = 0.004F;
    private static final float MAX_NORM = 1.6F;
    private static final int SCREEN_LIGHT = 7;
    private static final int GHOST_LIGHT = 2;
    private static final int GHOST_DIM = 5;
    private static final float WALL_SCALE = 0.75F;

    private final ItemRenderer items;
    private final SccFacadeRenderer<SccCraftingTerminalBlockEntity> facade;

    public CraftingTerminalRenderer(BlockEntityRendererProvider.Context context) {
        this.items = context.getItemRenderer();
        this.facade = new SccFacadeRenderer<>(context);
    }

    @Override
    public void render(SccCraftingTerminalBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (entity == null) return;
        facade.render(entity, partialTick, pose, buffers, packedLight, packedOverlay);
        if (entity.facade() != null) return;

        boolean grid = entity.hasGridItems();
        if (!grid && !entity.hasPattern()) return;
        Level level = entity.getLevel();
        if (level == null) return;
        BlockState state = entity.getBlockState();
        Direction facing = facing(state);
        if (facing == null) return;

        pose.pushPose();
        try {
            pose.translate(0.5F, 0.5F, 0.5F);
            rotate(pose, facing);
            boolean wall = state.getBlock() instanceof SccWallCraftingTerminalBlock;
            pose.translate(0.0F, 0.0F,
                    (wall ? FACE_PANEL : (SccThemeLoader.flat() ? FACE_FLAT : FACE_BLOCK)) + GAP);
            float step = STEP * (wall ? WALL_SCALE : 1.0F);
            float fill = step * (grid ? FILL : GHOST_FILL);
            int light = panelLight(level, entity.getBlockPos(), facing, grid);

            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack;
                if (grid) {
                    stack = entity.getItem(slot);
                } else {
                    StackKey key = entity.patternAt(slot);
                    stack = key == null ? ItemStack.EMPTY : key.display();
                }
                if (stack.isEmpty()) continue;
                float x = (slot % 3 - 1) * step;
                float y = (1 - slot / 3) * step;
                BakedModel model = items.getModel(stack, level, null, 0);
                float scale = fill * normalise(model);
                pose.pushPose();
                pose.translate(x, y, 0.0F);
                pose.scale(scale, scale, scale * 0.001F);
                items.renderStatic(stack, ItemDisplayContext.GUI, light, OverlayTexture.NO_OVERLAY,
                        pose, buffers, level, 0);
                pose.popPose();
            }
        } finally {
            pose.popPose();
        }
    }

    private static float normalise(BakedModel model) {
        float scale = model.getTransforms().getTransform(ItemDisplayContext.GUI).scale.x;
        return scale > 0.01F ? Mth.clamp(1.0F / scale, 1.0F, MAX_NORM) : 1.0F;
    }

    private static int panelLight(Level level, BlockPos pos, Direction facing, boolean grid) {
        int packed = LevelRenderer.getLightColor(level, pos.relative(facing));
        int block = LightTexture.block(packed);
        int sky = LightTexture.sky(packed);
        return grid
                ? LightTexture.pack(Math.max(block, SCREEN_LIGHT), sky)
                : LightTexture.pack(Math.max(block - GHOST_DIM, GHOST_LIGHT), Math.max(sky - GHOST_DIM, 0));
    }

    private static float angleOf(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0.0F;
            case WEST -> 270.0F;
            case EAST -> 90.0F;
            default -> 180.0F;
        };
    }

    /** Port of the original {@code PanelPose.rotate}, including the UP/DOWN tilts. */
    private static void rotate(PoseStack pose, Direction facing) {
        if (facing == Direction.UP) {
            pose.mulPose(Axis.XP.rotationDegrees(90.0F));
            pose.mulPose(Axis.YP.rotationDegrees(angleOf(Direction.NORTH)));
        } else if (facing == Direction.DOWN) {
            pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
            pose.mulPose(Axis.YP.rotationDegrees(angleOf(Direction.NORTH)));
        } else {
            pose.mulPose(Axis.YP.rotationDegrees(angleOf(facing)));
        }
    }

    /** Port of the original {@code PanelPose.facing}: wall panels use FACING, floor terminals HORIZONTAL_FACING. */
    @Nullable
    private static Direction facing(BlockState state) {
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return state.getValue(BlockStateProperties.FACING);
        }
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? state.getValue(BlockStateProperties.HORIZONTAL_FACING) : null;
    }

    @Override
    public int getViewDistance() {
        return 24;
    }
}
