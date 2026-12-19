package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.client.FacadeTracker;
import de.scc.calculator.network.SccCableBusBlock;
import de.scc.calculator.network.SccCableBusBlockEntity;
import de.scc.calculator.network.SccPanelProps;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Renders the Cable Bus composite: the solid facade (or its x-ray outline), the
 * hosted face parts and their own block entity overlays.
 *
 * <p>Fabric has no baked-model wrapper, so the transforms of the original
 * {@code CableBusModel}/{@code FacadeBakedModel} are applied to the pose here:
 * parts are inset at corners, a part on a covered face is lifted onto the
 * facade, and flipped screens are drawn through their mirrored state.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccCableBusRenderer implements BlockEntityRenderer<SccCableBusBlockEntity> {
    private static final float FACADE_LIFT = 0.03125F;
    private static final float FACADE_SHRINK = 0.009375F;
    private static final float CORNER_STEP = 0.003125F;
    private static final int VIEW_DISTANCE = 128;
    /** Direction.values() clones the enum array; cache the six facings. */
    private static final Direction[] SIDES = Direction.values();
    /** Per facing, the bit mask of the four perpendicular sides. */
    private static final int[] PERPENDICULAR = new int[6];
    /** Per facing+thickness, the cached flipped-panel offset. */
    private static final Vector3f[] OFFSETS = new Vector3f[6 * 2];

    static {
        for (Direction facing : SIDES) {
            int mask = 0;
            for (Direction direction : SIDES) {
                if (direction.getAxis() != facing.getAxis()) mask |= 1 << direction.ordinal();
            }
            PERPENDICULAR[facing.ordinal()] = mask;
        }
    }

    private final BlockRenderDispatcher blockRenderer;
    private final BlockEntityRenderDispatcher dispatcher;

    public SccCableBusRenderer(BlockEntityRendererProvider.Context context) {
        this.blockRenderer = context.getBlockRenderDispatcher();
        this.dispatcher = context.getBlockEntityRenderDispatcher();
    }

    @Override
    public void render(SccCableBusBlockEntity bus, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        Level level = bus.getLevel();
        Block facade = bus.facade();
        boolean xray = FacadeTracker.xray();
        // CableFacadeRenderer.hidden(): a solid facade hides the flipped panels.
        boolean hidden = facade != null && !xray;

        if (facade != null) {
            if (xray) {
                if (level != null) {
                    SccFacadeRenderer.outline(facade.defaultBlockState(), level, bus.getBlockPos(), pose, buffers);
                }
            } else {
                SccFacadeRenderer.renderSolid(blockRenderer, facade, bus.getBlockPos(), level,
                        pose, buffers, packedLight, packedOverlay);
            }
        }

        int sides = panelSides(bus);

        for (Direction side : SIDES) {
            BlockState state = bus.partState(side);
            if (state == null) continue;
            // Parts without a facing property (e.g. the Toggle Bus) have no
            // panel geometry: draw only their own overlay at the bus pose.
            if (!hasFacing(state)) {
                BlockEntity part = bus.part(side);
                if (part != null) {
                    renderOverlay(dispatcher, part, state, false, partialTick, pose, buffers,
                            packedLight, packedOverlay);
                }
                continue;
            }
            boolean flipped = SccPanelProps.flipped(state);
            // CableBusModel: with a solid facade only the panels pushed onto its
            // surface survive; a flipped panel sits inside the facade.
            if (hidden && flipped) continue;

            Direction facing = state.getValue(facingOf(state));
            // FacadeBakedModel.panelsOnFacade draws the raw state on a covered
            // face; CableBusModel.neckUnderArm only applies to the open model.
            BlockState drawn = flipped ? mirrored(state, facing)
                    : hidden ? state : neckUnderArm(state, bus, facing);
            float inset = cornerInset(facing, sides) + (hidden ? FACADE_SHRINK : 0.0F);

            pose.pushPose();
            try {
                if (flipped) {
                    Vector3f offset = offset(state);
                    pose.translate(offset.x(), offset.y(), offset.z());
                } else {
                    float lift = hidden ? FACADE_LIFT : 0.0F;
                    pose.translate(facing.getStepX() * lift, facing.getStepY() * lift,
                            facing.getStepZ() * lift);
                }
                if (drawn.getRenderShape() == RenderShape.MODEL) {
                    // Original CableBusModel insets only the baked panel quads;
                    // the block entity overlay stays at the un-inset pose.
                    if (inset > 0.0F) {
                        pose.pushPose();
                        inset(pose, facing, inset);
                        blockRenderer.renderSingleBlock(drawn, pose, buffers, packedLight, packedOverlay);
                        pose.popPose();
                    } else {
                        blockRenderer.renderSingleBlock(drawn, pose, buffers, packedLight, packedOverlay);
                    }
                }
                BlockEntity part = bus.part(side);
                if (part != null) {
                    renderOverlay(dispatcher, part, flipped ? drawn : state, flipped,
                            partialTick, pose, buffers, packedLight, packedOverlay);
                }
            } finally {
                pose.popPose();
            }
        }
    }

    /**
     * CableBusRenderer's part loop: the part's own renderer is drawn with the
     * mirrored state for flipped panels (temporarily, exactly like the original)
     * and facade-only renderers are skipped because the bus draws the facade.
     */
    private static void renderOverlay(BlockEntityRenderDispatcher dispatcher, BlockEntity part,
                                      BlockState drawn, boolean swapped, float partialTick,
                                      PoseStack pose, MultiBufferSource buffers,
                                      int packedLight, int packedOverlay) {
        BlockEntityRenderer<BlockEntity> renderer = dispatcher.getRenderer(part);
        if (renderer == null || renderer instanceof SccFacadeRenderer) return;
        BlockState original = part.getBlockState();
        if (swapped) part.setBlockState(drawn);
        try {
            renderer.render(part, partialTick, pose, buffers, packedLight, packedOverlay);
        } finally {
            if (swapped) part.setBlockState(original);
        }
    }

    @Override
    public boolean shouldRender(SccCableBusBlockEntity bus, Vec3 camera) {
        var pos = bus.getBlockPos();
        return camera.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                < (double) VIEW_DISTANCE * VIEW_DISTANCE;
    }

    @Override
    public int getViewDistance() {
        return VIEW_DISTANCE;
    }

    private static boolean hasFacing(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                || state.hasProperty(BlockStateProperties.HORIZONTAL_FACING);
    }

    private static DirectionProperty facingOf(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                ? BlockStateProperties.FACING : BlockStateProperties.HORIZONTAL_FACING;
    }

    /** CableBusModel.panelSides: bit per occupied facing. */
    private static int panelSides(SccCableBusBlockEntity bus) {
        int sides = 0;
        for (Direction direction : SIDES) {
            BlockState state = bus.partState(direction);
            if (state != null && hasFacing(state)) {
                sides |= 1 << state.getValue(facingOf(state)).ordinal();
            }
        }
        return sides;
    }

    /** CableBusModel.cornerInset: parts on perpendicular faces shrink the front. */
    private static float cornerInset(Direction facing, int sides) {
        int perpendicular = PERPENDICULAR[facing.ordinal()];
        return (sides & perpendicular) == 0 ? 0.0F : (facing.ordinal() + 1) * CORNER_STEP;
    }

    /** CableBusModel.neckUnderArm: the cable arm replaces the panel neck. */
    private static BlockState neckUnderArm(BlockState state, SccCableBusBlockEntity bus, Direction facing) {
        if (!state.hasProperty(SccPanelProps.NECK) || !state.getValue(SccPanelProps.NECK)) return state;
        BlockState host = bus.getBlockState();
        BooleanProperty arm = SccCableBusBlock.propertyFor(facing);
        return host.hasProperty(arm) && host.getValue(arm) ? state.setValue(SccPanelProps.NECK, false) : state;
    }

    /** CableBusModel.mirrored: draw a flipped panel from the opposite face. */
    private static BlockState mirrored(BlockState state, Direction facing) {
        DirectionProperty facingProperty = facingOf(state);
        BlockState result = state.hasProperty(SccPanelProps.FLIPPED)
                ? state.setValue(SccPanelProps.FLIPPED, false) : state;
        if (result.hasProperty(SccPanelProps.NECK)) result = result.setValue(SccPanelProps.NECK, false);
        if (facingProperty.getPossibleValues().contains(facing.getOpposite())) {
            result = result.setValue(facingProperty, facing.getOpposite());
        }
        return result;
    }

    /** CableBusModel.offset: flipped panels move back by their own thickness. */
    private static Vector3f offset(BlockState state) {
        Direction facing = state.getValue(facingOf(state));
        int thickness = SccPanelProps.thickness(state);
        // 6 facings x 2: thickness is always 2 or 3 (SccPanelProps.thickness).
        int index = facing.get3DDataValue() * 2 + (thickness == 3 ? 1 : 0);
        Vector3f offset = OFFSETS[index];
        if (offset == null) {
            float depth = 1.0F - thickness / 16.0F;
            offset = new Vector3f(facing.getStepX() * depth, facing.getStepY() * depth,
                    facing.getStepZ() * depth);
            OFFSETS[index] = offset;
        }
        return offset;
    }

    /** CableBusModel.inset: scales around the block center on the two side axes. */
    private static void inset(PoseStack pose, Direction facing, float amount) {
        if (amount <= 0.0F) return;
        float scale = 1.0F - 2.0F * amount;
        pose.translate(0.5F, 0.5F, 0.5F);
        pose.scale(facing.getAxis() == Direction.Axis.X ? 1.0F : scale,
                facing.getAxis() == Direction.Axis.Y ? 1.0F : scale,
                facing.getAxis() == Direction.Axis.Z ? 1.0F : scale);
        pose.translate(-0.5F, -0.5F, -0.5F);
    }
}
