package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.CalculatorMonitorBlockEntity;
import de.scc.calculator.network.MonitorWalls;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

/**
 * World renderer for the calculator monitor face, ported from SCC 1.6.5.
 *
 * <p>The wall background/scale comes from {@link MonitorWalls}; the job and its
 * animation state ({@code shownProgress}, {@code doneFlash}, {@code shownJob})
 * live on the BlockEntity, exactly like the original.</p>
 */
@Environment(EnvType.CLIENT)
public final class CalculatorMonitorRenderer implements BlockEntityRenderer<CalculatorMonitorBlockEntity> {
    private static final float FACE = 0.503F;
    private static final float UNIT = 0.015625F;
    private static final float EASE = 2.5F;
    private static final long COUNT_FLASH = 700L;
    private static final long SHEEN = 2700L;
    private static final long STUCK_BEAT = 1500L;
    /** SccGui.FLASH_TO is not part of the port palette yet. */
    static final int FLASH_TO = 0xFFFFFFFF;

    private final Font font;
    private final ItemRenderer items;
    private final BlockRenderDispatcher blocks;

    public CalculatorMonitorRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
        this.items = context.getItemRenderer();
        this.blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(CalculatorMonitorBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (entity == null) return;
        if (!drawFacade(entity, pose, buffers, light, overlay)) return;
        MonitorWalls.Wall wall = MonitorWalls.of(entity);
        if (wall != null && !wall.isMaster(entity.getBlockPos())) return;
        if (wall == null && entity.slot() == 0 && entity.jobItem().isEmpty()) return;
        if (entity.getLevel() == null) return;
        Direction facing = facing(entity.getBlockState());
        if (facing == null) return;

        StackKey key = StackKey.decode(entity.jobItem());
        ItemStack icon = key == null ? ItemStack.EMPTY : key.display();
        if (!entity.jobItem().equals(entity.shownJob)) {
            entity.shownJob = entity.jobItem();
            entity.shownProgress.reset();
        }

        long total = Math.max(1L, entity.jobTotal());
        long done = Math.max(0L, Math.min(total, entity.jobDone()));
        String status = entity.jobStatus();
        boolean stuck = stuck(status);

        pose.pushPose();
        try {
            pose.translate(0.5F, 0.5F, 0.5F);
            rotate(pose, facing);
            pose.translate(0.0F, 0.0F, FACE);
            if (wall != null) {
                background(font, pose, buffers, wall.width(), wall.height());
                toCenter(pose, wall.width(), wall.height());
            } else {
                singleBackground(pose, buffers);
            }

            if (entity.slot() > 0 || entity.jobItem().isEmpty()) {
                pose.pushPose();
                pose.translate(-0.5F, 0.5F, 0.0F);
                pose.scale(UNIT, -UNIT, UNIT);
                if (entity.slot() > 0) {
                    small(font, "#" + entity.slot(), 13.0F, 10.0F, SccGui.MUTED, 0.4F, pose, buffers);
                }
                if (entity.jobItem().isEmpty()) {
                    small(font, Component.translatable(entity.slot() > 0
                                    ? "scc.monitor.slot.empty" : "scc.craftmon.none", entity.slot()).getString(),
                            32.0F, 30.0F, SccGui.MUTED, 0.45F, pose, buffers);
                }
                pose.popPose();
                if (entity.jobItem().isEmpty()) return;
            }

            if (!icon.isEmpty()) {
                pose.pushPose();
                pose.translate(0.0F, 0.078125F, StorageMonitorRenderer.lift(entity));
                pose.scale(0.42F, 0.42F, 0.42F * StorageMonitorRenderer.depth(entity));
                items.renderStatic(icon, ItemDisplayContext.GUI, 15728880, OverlayTexture.NO_OVERLAY,
                        pose, buffers, entity.getLevel(), 0);
                pose.popPose();
            }

            pose.translate(-0.5F, 0.5F, 0.0F);
            pose.scale(UNIT, -UNIT, UNIT);
            long now = Util.getMillis();
            String counts = SccGui.num(done) + " / " + SccGui.num(total);
            int color = stuck ? SccGui.BAD : SccGui.TEXT;
            if (!stuck) color = mix(color, FLASH_TO, entity.doneFlash.note(done, COUNT_FLASH) * 0.85F);
            small(font, counts, 32.0F, 43.0F, color, 0.5F, pose, buffers);
            String rest = stuck
                    ? Component.translatable("scc.monitor.face." + shortStatus(status)).getString()
                    : Component.translatable("scc.monitor.face.rest", SccGui.num(entity.jobLeft()),
                            entity.jobStep(), entity.jobSteps()).getString();
            small(font, rest, 32.0F, 49.0F, stuck ? SccGui.BAD : SccGui.MUTED, 0.4F, pose, buffers);

            float width = 44.0F;
            bar(font, 10.0F, 53.0F, width, 2.0F, SccGui.BAR_BG, pose, buffers);
            float fraction = Math.min(1.0F, (float) done / total);
            float shown = width * entity.shownProgress.to(fraction, EASE);
            if (shown > 0.01F) {
                pose.pushPose();
                pose.translate(0.0F, 0.0F, 0.3F);
                int fill = stuck ? SccGui.BAD : (done >= total ? SccGui.GOOD : SccGui.BAR_FILL);
                if (stuck) {
                    float beat = 0.5F + 0.5F * (float) Math.cos((Math.PI * 2)
                            * (now % STUCK_BEAT) / (double) STUCK_BEAT);
                    fill = mix(SccGui.BAD, 0xFF3A3A38, 0.55F * (1.0F - beat));
                }
                bar(font, 10.0F, 53.0F, shown, 2.0F, fill, pose, buffers);
                pose.popPose();
            }

            if (!stuck && done < total && shown > 1.0F) {
                float phase = (float) (now % SHEEN) / SHEEN;
                float glint = Math.min(shown, width * 0.22F);
                float x = 10.0F + (shown + glint) * phase - glint;
                float from = Math.max(10.0F, x);
                float to = Math.min(10.0F + shown, x + glint);
                if (to > from) {
                    pose.pushPose();
                    pose.translate(0.0F, 0.0F, 0.45F);
                    bar(font, from, 53.0F, to - from, 2.0F,
                            mix(SccGui.BAR_FILL, FLASH_TO, 0.45F), pose, buffers);
                    pose.popPose();
                }
            }
        } finally {
            pose.popPose();
        }
    }

    /** Renders a standalone facade and reports whether the monitor face is visible. */
    private boolean drawFacade(CalculatorMonitorBlockEntity entity, PoseStack pose,
                               MultiBufferSource buffers, int light, int overlay) {
        Block facade = entity.facade();
        if (entity.sccHost() != null) facade = entity.sccHost().facade();
        if (facade == null) return true;
        // Hosted parts are already covered by the Cable Bus facade renderer.
        if (entity.sccHost() == null) {
            blocks.renderSingleBlock(facade.defaultBlockState(), pose, buffers, light, overlay);
        }
        return false;
    }

    private void singleBackground(PoseStack pose, MultiBufferSource buffers) {
        pose.pushPose();
        pose.translate(-0.5F, 0.5F, -0.001F);
        pose.scale(UNIT, -UNIT, UNIT);
        Matrix4f matrix = pose.last().pose();
        String spaces = " ".repeat(12);
        for (int y = 8; y < 56; y += 8) {
            font.drawInBatch(spaces, 8.0F, y, 0, false, matrix, buffers,
                    Font.DisplayMode.NORMAL, SccGui.SCREEN_BG, 15728880);
        }
        pose.popPose();
    }

    static int mix(int from, int to, float amount) {
        if (amount <= 0.0F) return from;
        if (amount >= 1.0F) return to;
        int a = channel(from, to, 24, amount);
        int r = channel(from, to, 16, amount);
        int g = channel(from, to, 8, amount);
        int b = channel(from, to, 0, amount);
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int channel(int from, int to, int shift, float amount) {
        int left = from >> shift & 0xFF;
        int right = to >> shift & 0xFF;
        return Math.max(0, Math.min(255, Math.round(left + (right - left) * amount)));
    }

    private static boolean stuck(String status) {
        if (status == null) return false;
        return switch (status) {
            case "waiting_materials", "waiting_machine", "failed" -> true;
            default -> false;
        };
    }

    private static String shortStatus(String status) {
        if (status == null) return "nomachine";
        return switch (status) {
            case "waiting_materials" -> "missing";
            case "failed" -> "nocrafter";
            default -> "nomachine";
        };
    }

    static float fitScale(Font font, String text, float scale, float limit) {
        int width = font.width(text);
        return width > 0 && width * scale > limit ? Math.max(scale * 0.7F, limit / width) : scale;
    }

    static void small(Font font, String text, float x, float y, int color, float scale,
                      PoseStack pose, MultiBufferSource buffers) {
        float limit = 48.0F;
        scale = fitScale(font, text, scale, limit);
        float width = font.width(text) * scale;
        if (width > limit) {
            text = font.plainSubstrByWidth(text, (int) (limit / scale));
            width = font.width(text) * scale;
        }
        pose.pushPose();
        pose.translate(x - width / 2.0F, y, 0.2F);
        pose.scale(scale, scale, 1.0F);
        font.drawInBatch(text, 0.0F, 0.0F, color, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, 15728880);
        pose.popPose();
    }

    static void bar(Font font, float x, float y, float width, float height, int color,
                    PoseStack pose, MultiBufferSource buffers) {
        if (width <= 0.0F) return;
        int count = Math.max(1, (int) Math.ceil(width / 4.0F));
        float scaleX = width / (count * font.width(" "));
        float scaleY = height / 8.0F;
        pose.pushPose();
        pose.translate(x, y, 0.1F);
        pose.scale(scaleX, scaleY, 1.0F);
        font.drawInBatch(" ".repeat(count), 0.0F, 0.0F, 0, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, color, 15728880);
        pose.popPose();
    }

    static float angleOf(Direction direction) {
        return switch (direction) {
            case SOUTH -> 0.0F;
            case WEST -> 270.0F;
            case EAST -> 90.0F;
            default -> 180.0F;
        };
    }

    /** Port of the original PanelPose rotate, including the UP/DOWN tilts. */
    static void rotate(PoseStack pose, Direction facing) {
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

    @Nullable
    static Direction facing(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                ? state.getValue(BlockStateProperties.FACING) : null;
    }

    static void background(Font font, PoseStack pose, MultiBufferSource buffers,
                           int width, int height) {
        pose.pushPose();
        pose.translate(-0.5F, 0.5F, -0.001F);
        pose.scale(UNIT, -UNIT, UNIT);
        rect(font, 7.0F, 7.0F, 64 * width - 7, 64 * height - 7,
                0xFF000000 | SccGui.SCREEN_BG & 0xFFFFFF, pose, buffers);
        pose.popPose();
    }

    static void toCenter(PoseStack pose, int width, int height) {
        pose.translate(width / 2.0F - 0.5F, -(height / 2.0F - 0.5F), 0.0F);
        float min = Math.min(width, height);
        pose.scale(min, min, min);
    }

    static void rect(Font font, float x1, float y1, float x2, float y2, int color,
                     PoseStack pose, MultiBufferSource buffers) {
        if (x2 <= x1 || y2 <= y1) return;
        float space = font.width(" ");
        float scaleX = (x2 - x1) / (space + 2.0F);
        float scaleY = (y2 - y1) / 10.0F;
        pose.pushPose();
        pose.translate(x1 + scaleX, y1 + scaleY, 0.0F);
        pose.scale(scaleX, scaleY, 1.0F);
        font.drawInBatch(" ", 0.0F, 0.0F, 0, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, color, 15728880);
        pose.popPose();
    }

    @Override
    public int getViewDistance() {
        return 32;
    }
}
