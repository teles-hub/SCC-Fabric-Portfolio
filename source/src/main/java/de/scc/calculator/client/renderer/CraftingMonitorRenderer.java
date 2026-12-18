package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.CraftingMonitorBlockEntity;
import de.scc.calculator.network.MonitorSlots;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * World renderer for the crafting monitor face, ported from SCC 1.7.1.
 *
 * <p>The port's craft jobs expose a step summary instead of the original item
 * outstanding counts, so progress falls back to the step fraction. Status
 * strings also come from {@code SccCraftJobQueue.Status} and are mapped onto
 * the original reason translations.</p>
 */
@Environment(EnvType.CLIENT)
public final class CraftingMonitorRenderer implements BlockEntityRenderer<CraftingMonitorBlockEntity> {
    private static final float FACE = 0.503F;
    private static final float UNIT = 0.015625F;
    private static final long STUCK_BEAT = 1500L;

    private final Font font;
    private final ItemRenderer items;
    private final BlockRenderDispatcher blocks;
    /** Parsed job lines per monitor: the string only changes on a block-entity sync. */
    private final Map<CraftingMonitorBlockEntity, Parsed> parsed = new WeakHashMap<>();
    private static final String PAD = " ".repeat(12);

    private record Parsed(String lines, List<Job> jobs) { }

    public CraftingMonitorRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
        this.items = context.getItemRenderer();
        this.blocks = context.getBlockRenderDispatcher();
    }

    private List<Job> jobs(CraftingMonitorBlockEntity entity) {
        Parsed cached = parsed.get(entity);
        if (cached != null && cached.lines().equals(entity.lines())) return cached.jobs();
        List<Job> jobs = parse(entity.lines());
        parsed.put(entity, new Parsed(entity.lines(), jobs));
        return jobs;
    }

    private static List<Job> parse(String lines) {
        List<Job> jobs = new ArrayList<>();
        if (lines.isEmpty()) return jobs;
        for (String line : lines.split("\n")) {
            String[] fields = line.split("\t");
            if (fields.length < 5) continue;
            StackKey key = StackKey.decode(fields[0]);
            ItemStack icon = key == null ? ItemStack.EMPTY : key.display();
            try {
                jobs.add(new Job(icon, icon.isEmpty() ? "?" : icon.getHoverName().getString(),
                        Long.parseLong(fields[1]), Integer.parseInt(fields[2]),
                        Integer.parseInt(fields[3]), fields[4],
                        fields.length > 5 ? Long.parseLong(fields[5]) : -1L));
            } catch (NumberFormatException ignored) {
                // Skip malformed lines like the original.
            }
        }
        return jobs;
    }

    @Override
    public void render(CraftingMonitorBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (entity == null) return;
        if (!drawFacade(entity, pose, buffers, light, overlay)) return;
        MonitorWalls.Wall wall = MonitorWalls.of(entity);
        if (wall != null && !wall.isMaster(entity.getBlockPos())) return;
        Direction facing = CalculatorMonitorRenderer.facing(entity.getBlockState());
        if (facing == null) return;
        int width = wall == null ? 1 : wall.width();
        int height = wall == null ? 1 : wall.height();
        List<Job> jobs = jobs(entity);

        pose.pushPose();
        try {
            pose.translate(0.5F, 0.5F, 0.5F);
            CalculatorMonitorRenderer.rotate(pose, facing);
            pose.translate(0.0F, 0.0F, FACE);
            if (wall != null) {
                CalculatorMonitorRenderer.background(font, pose, buffers, width, height);
            } else {
                pose.pushPose();
                pose.translate(-0.5F, 0.5F, -0.001F);
                pose.scale(UNIT, -UNIT, UNIT);
                var matrix = pose.last().pose();
                String spaces = PAD;
                for (int y = 8; y < 56; y += 8) {
                    font.drawInBatch(spaces, 8.0F, y, 0, false, matrix, buffers,
                            Font.DisplayMode.NORMAL, SccGui.SCREEN_BG, 15728880);
                }
                pose.popPose();
            }

            if (jobs.size() < 2 || wall == null) {
                if (jobs.size() >= 2) {
                    compactList(entity, jobs, pose, buffers);
                    return;
                }
                if (wall != null) CalculatorMonitorRenderer.toCenter(pose, width, height);
                if (jobs.isEmpty()) {
                    pose.pushPose();
                    pose.translate(-0.5F, 0.5F, 0.0F);
                    pose.scale(UNIT, -UNIT, UNIT);
                    if (entity.slot() > 0) {
                        text(font, "#" + entity.slot(), 10.0F, 9.0F, SccGui.MUTED, 0.4F, false, pose, buffers);
                    }
                    text(font, entity.slot() > 0
                                    ? Component.translatable("scc.monitor.slot.empty", entity.slot()).getString()
                                    : Component.translatable("scc.craftmon.none").getString(),
                            32.0F, 32.0F, SccGui.MUTED, 0.5F, true, pose, buffers);
                    pose.popPose();
                    return;
                }
                single(entity, jobs.get(0), pose, buffers);
                return;
            }
            bigList(entity, jobs, width, height, pose, buffers);
        } finally {
            pose.popPose();
        }
    }

    private boolean drawFacade(CraftingMonitorBlockEntity entity, PoseStack pose,
                               MultiBufferSource buffers, int light, int overlay) {
        Block facade = entity.facade();
        if (entity.sccHost() != null) facade = entity.sccHost().facade();
        if (facade == null) return true;
        if (entity.sccHost() == null) {
            blocks.renderSingleBlock(facade.defaultBlockState(), pose, buffers, light, overlay);
        }
        return false;
    }

    private void single(CraftingMonitorBlockEntity entity, Job job, PoseStack pose,
                        MultiBufferSource buffers) {
        boolean stuck = job.stuck();
        if (!job.icon().isEmpty()) {
            pose.pushPose();
            pose.translate(0.0F, 0.09375F, StorageMonitorRenderer.lift(entity));
            pose.scale(0.42F, 0.42F, 0.42F * StorageMonitorRenderer.depth(entity));
            items.renderStatic(job.icon(), ItemDisplayContext.GUI, 15728880,
                    OverlayTexture.NO_OVERLAY, pose, buffers, entity.getLevel(), 0);
            pose.popPose();
        }

        pose.pushPose();
        pose.translate(-0.5F, 0.5F, 0.0F);
        pose.scale(UNIT, -UNIT, UNIT);
        if (entity.slot() > 0) {
            text(font, "#" + entity.slot(), 10.0F, 9.0F, SccGui.MUTED, 0.4F, false, pose, buffers);
        }
        long done = Math.max(0L, job.done());
        text(font, SccGui.num(done) + " / " + SccGui.num(job.count()), 32.0F, 42.0F,
                stuck ? beat() : SccGui.TEXT, 0.5F, true, pose, buffers);
        String detail = stuck
                ? Component.translatable("scc.msg.job.reason." + reasonKey(job.status())).getString()
                : job.step() + "/" + job.steps();
        text(font, detail, 32.0F, 48.0F, stuck ? SccGui.BAD : SccGui.MUTED, 0.4F, true, pose, buffers);
        CalculatorMonitorRenderer.rect(font, 10.0F, 53.0F, 54.0F, 55.0F, SccGui.BAR_BG, pose, buffers);
        float progress = 44.0F * job.progress();
        if (progress > 0.05F) {
            pose.pushPose();
            pose.translate(0.0F, 0.0F, 0.3F);
            CalculatorMonitorRenderer.rect(font, 10.0F, 53.0F, 10.0F + progress, 55.0F,
                    stuck ? beat() : SccGui.BAR_FILL, pose, buffers);
            pose.popPose();
        }
        pose.popPose();
    }

    private void compactList(CraftingMonitorBlockEntity entity, List<Job> jobs, PoseStack pose,
                             MultiBufferSource buffers) {
        float y = 8.0F;
        for (Job job : jobs) {
            if (!job.icon().isEmpty()) {
                pose.pushPose();
                pose.translate(-0.359375F, 0.5F - (y + 4.0F) * UNIT, StorageMonitorRenderer.lift(entity));
                pose.scale(0.13F, 0.13F, 0.13F * StorageMonitorRenderer.depth(entity));
                items.renderStatic(job.icon(), ItemDisplayContext.GUI, 15728880,
                        OverlayTexture.NO_OVERLAY, pose, buffers, entity.getLevel(), 0);
                pose.popPose();
            }
            pose.pushPose();
            pose.translate(-0.5F, 0.5F, 0.0F);
            pose.scale(UNIT, -UNIT, UNIT);
            String line = job.count() + "x  " + job.step() + "/" + job.steps();
            text(font, line, 15.0F, y + 1.5F, job.stuck() ? beat() : SccGui.TEXT, 0.42F, false, pose, buffers);
            pose.popPose();
            y += 8.0F;
            if (y > 48.0F) break;
        }
    }

    private void bigList(CraftingMonitorBlockEntity entity, List<Job> jobs, int width, int height,
                         PoseStack pose, MultiBufferSource buffers) {
        float scale = MonitorSlots.scale(width, height);
        int rows = MonitorSlots.rows(width, height);
        int columns = MonitorSlots.columns(width, height);
        float span = 64.0F * width / scale;
        float stride = (span - 16.0F) / columns;
        int rowHeight = 16;
        for (int index = 0; index < jobs.size() && index < rows * columns; index++) {
            Job job = jobs.get(index);
            float x = 8.0F + index / rows * stride;
            float y = 8.0F + index % rows * rowHeight;
            if (!job.icon().isEmpty()) {
                pose.pushPose();
                pose.translate(-0.5F + (x + 6.0F) * UNIT * scale,
                        0.5F - (y + 7.0F) * UNIT * scale, StorageMonitorRenderer.lift(entity));
                float iconScale = 0.171875F * scale;
                pose.scale(iconScale, iconScale, iconScale * StorageMonitorRenderer.depth(entity));
                items.renderStatic(job.icon(), ItemDisplayContext.GUI, 15728880,
                        OverlayTexture.NO_OVERLAY, pose, buffers, entity.getLevel(), 0);
                pose.popPose();
            }

            pose.pushPose();
            pose.translate(-0.5F, 0.5F, 0.0F);
            pose.scale(UNIT * scale, -UNIT * scale, UNIT);
            boolean stuck = job.stuck();
            float textX = x + 14.0F;
            float textWidth = stride - 18.0F;
            String name = SccGui.num(job.count()) + "x " + job.name();
            clip(font, name, textX, y + 1.0F, textWidth, stuck ? beat() : SccGui.TEXT, 0.5F, pose, buffers);
            String detail = stuck
                    ? Component.translatable("scc.msg.job.reason." + reasonKey(job.status())).getString()
                    : job.step() + "/" + job.steps();
            clip(font, detail, textX, y + 6.5F, textWidth * 0.4F,
                    stuck ? SccGui.BAD : SccGui.MUTED, 0.42F, pose, buffers);
            float barX = textX + textWidth * 0.42F;
            float barWidth = textWidth * 0.58F;
            CalculatorMonitorRenderer.rect(font, barX, y + 7.5F, barX + barWidth, y + 9.5F,
                    SccGui.BAR_BG, pose, buffers);
            float filled = barWidth * job.progress();
            if (filled > 0.05F) {
                pose.pushPose();
                pose.translate(0.0F, 0.0F, 0.3F);
                CalculatorMonitorRenderer.rect(font, barX, y + 7.5F, barX + filled, y + 9.5F,
                        stuck ? beat() : SccGui.BAR_FILL, pose, buffers);
                pose.popPose();
            }
            pose.popPose();
        }
    }

    private static int beat() {
        float wave = 0.5F + 0.5F * (float) Math.cos((Math.PI * 2) * (Util.getMillis() % STUCK_BEAT)
                / (double) STUCK_BEAT);
        return CalculatorMonitorRenderer.mix(SccGui.BAD, 0xFF3A3A38, 0.45F * (1.0F - wave));
    }

    private static void clip(Font font, String text, float x, float y, float width, int color,
                             float scale, PoseStack pose, MultiBufferSource buffers) {
        if (width <= 2.0F) return;
        scale = CalculatorMonitorRenderer.fitScale(font, text, scale, width);
        if (font.width(text) * scale > width) {
            text = font.plainSubstrByWidth(text, (int) (width / scale));
        }
        pose.pushPose();
        pose.translate(x, y, 0.2F);
        pose.scale(scale, scale, 1.0F);
        font.drawInBatch(text, 0.0F, 0.0F, color, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, 15728880);
        pose.popPose();
    }

    private static void text(Font font, String text, float x, float y, int color, float scale,
                             boolean center, PoseStack pose, MultiBufferSource buffers) {
        float limit = 46.0F;
        scale = CalculatorMonitorRenderer.fitScale(font, text, scale, limit);
        float width = font.width(text) * scale;
        if (width > limit) {
            text = font.plainSubstrByWidth(text, (int) (limit / scale));
            width = font.width(text) * scale;
        }
        pose.pushPose();
        pose.translate(center ? x - width / 2.0F : x, y, 0.2F);
        pose.scale(scale, scale, 1.0F);
        font.drawInBatch(text, 0.0F, 0.0F, color, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, 0, 15728880);
        pose.popPose();
    }

    private static String reasonKey(String status) {
        if (status == null) return "start";
        return switch (status) {
            case "running" -> "crafting";
            case "waiting_machine" -> "locked";
            case "waiting_materials" -> "missing";
            case "completed" -> "done";
            case "cancelled" -> "cancelled";
            case "failed" -> "stalled";
            default -> "start";
        };
    }

    @Override
    public int getViewDistance() {
        return 32;
    }

    private record Job(ItemStack icon, String name, long count, int step, int steps,
                       String status, long done) {
        boolean stuck() {
            if (status == null) return false;
            return switch (status) {
                case "waiting_materials", "waiting_machine", "failed" -> true;
                default -> false;
            };
        }

        /** The port has no item-level outstanding count; use the step fraction. */
        float progress() {
            return steps > 0 ? Math.min(1.0F, Math.max(0, step - 1) / (float) steps) : 0.0F;
        }
    }
}
