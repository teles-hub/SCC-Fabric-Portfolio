package de.scc.calculator.client.renderer;

import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.MonitorLook;
import de.scc.calculator.network.MonitorWalls;
import de.scc.calculator.network.StorageMonitorBlockEntity;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.Util;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * World renderer for the storage monitor face, ported from SCC 1.6.5.
 *
 * <p>NeoForge fluid extensions do not exist on Fabric. The fluid face keeps the
 * bucket item and adds the tint reported by Fabric's {@link FluidRenderHandler},
 * so the fluid is still recognizable without the still-fluid quad. Reserved
 * stock stays hidden because {@code SccConfig.showReservedSeparately} is not
 * ported.</p>
 */
@Environment(EnvType.CLIENT)
public final class StorageMonitorRenderer implements BlockEntityRenderer<StorageMonitorBlockEntity> {
    private static final float FACE = 0.503F;
    private static final float UNIT = 0.015625F;
    private static final float EASE = 2.5F;
    private static final long COUNT_FLASH = 700L;
    private static final long SHEEN = 2300L;
    static final float FLAT_Z = 0.001F;
    static final float ITEM_LIFT = 0.002F;

    private final Font font;
    private final ItemRenderer items;
    private final BlockRenderDispatcher blocks;

    static float depth(MonitorLook look) {
        return look.display3d() ? 1.0F : 0.001F;
    }

    static float lift(MonitorLook look) {
        return look.display3d() ? 0.0F : 0.002F;
    }

    public StorageMonitorRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
        this.items = context.getItemRenderer();
        this.blocks = context.getBlockRenderDispatcher();
    }

    @Override
    public void render(StorageMonitorBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        if (entity == null) return;
        if (!drawFacade(entity, pose, buffers, light, overlay)) return;
        MonitorWalls.Wall wall = MonitorWalls.of(entity);
        if (wall != null && !wall.isMaster(entity.getBlockPos())) return;
        if (wall == null && entity.watched().isEmpty() && !entity.energyMode() && !entity.fluidMode()) return;
        if (entity.getLevel() == null) return;
        Direction facing = CalculatorMonitorRenderer.facing(entity.getBlockState());
        if (facing == null) return;

        StackKey key = StackKey.decode(entity.watched());
        ItemStack icon = key == null ? ItemStack.EMPTY : key.display();

        pose.pushPose();
        try {
            pose.translate(0.5F, 0.5F, 0.5F);
            CalculatorMonitorRenderer.rotate(pose, facing);
            pose.translate(0.0F, 0.0F, FACE);
            if (wall != null) {
                CalculatorMonitorRenderer.background(font, pose, buffers, wall.width(), wall.height());
                if (entity.watched().isEmpty() && !entity.energyMode() && !entity.fluidMode()) return;
                CalculatorMonitorRenderer.toCenter(pose, wall.width(), wall.height());
            } else {
                pose.pushPose();
                pose.translate(-0.5F, 0.5F, -0.001F);
                pose.scale(UNIT, -UNIT, UNIT);
                var matrix = pose.last().pose();
                String spaces = " ".repeat(12);
                for (int y = 8; y < 56; y += 8) {
                    font.drawInBatch(spaces, 8.0F, y, 0, false, matrix, buffers,
                            Font.DisplayMode.NORMAL, SccGui.SCREEN_BG, 15728880);
                }
                pose.popPose();
            }

            if (entity.energyMode()) {
                power(entity, pose, buffers);
            } else if (entity.fluidMode()) {
                fluid(entity, pose, buffers);
            } else {
                if (!icon.isEmpty()) {
                    pose.pushPose();
                    pose.translate(0.0F, 0.09375F, lift(entity));
                    pose.scale(0.46F, 0.46F, 0.46F * depth(entity));
                    items.renderStatic(icon, ItemDisplayContext.GUI, 15728880,
                            OverlayTexture.NO_OVERLAY, pose, buffers, entity.getLevel(), 0);
                    pose.popPose();
                }
                pose.translate(-0.5F, 0.5F, 0.0F);
                pose.scale(UNIT, -UNIT, UNIT);
                long count = entity.count();
                long reserved = 0L;
                long shownCount = count;
                int color = count > 0L ? SccGui.TEXT : SccGui.BAD;
                if (count > 0L) {
                    color = CalculatorMonitorRenderer.mix(color,
                            CalculatorMonitorRenderer.FLASH_TO, entity.countFlash.note(count, COUNT_FLASH) * 0.85F);
                }
                small(font, SccGui.num(shownCount), 32.0F, reserved > 0L ? 41.0F : 44.0F,
                        color, 0.7F, pose, buffers);
                if (reserved > 0L) {
                    small(font, Component.translatable("scc.monitor.reserved",
                            SccGui.num(reserved)).getString(), 32.0F, 48.5F,
                            SccGui.RESERVED, 0.4F, pose, buffers);
                }
                if (entity.rateReady() && entity.ratePerMinute() != 0L) {
                    long rate = entity.ratePerMinute();
                    String rateText = Component.translatable(rate > 0L
                                    ? "scc.monitor.rate.up" : "scc.monitor.rate.down",
                            SccGui.num(Math.abs(rate))).getString();
                    small(font, rateText, 32.0F, 53.0F,
                            rate > 0L ? SccGui.GOOD : SccGui.WARN, 0.4F, pose, buffers);
                }
            }
        } finally {
            pose.popPose();
        }
    }

    private boolean drawFacade(StorageMonitorBlockEntity entity, PoseStack pose,
                               MultiBufferSource buffers, int light, int overlay) {
        Block facade = entity.facade();
        if (entity.sccHost() != null) facade = entity.sccHost().facade();
        if (facade == null) return true;
        if (entity.sccHost() == null) {
            blocks.renderSingleBlock(facade.defaultBlockState(), pose, buffers, light, overlay);
        }
        return false;
    }

    private void fluid(StorageMonitorBlockEntity entity, PoseStack pose,
                       MultiBufferSource buffers) {
        Fluid type = entity.watchedFluidType();
        if (type != null) {
            // Fabric has no client fluid extension: the bucket item is the
            // registry-backed stand-in for the still-fluid quad.
            Item bucket = type.getBucket();
            if (bucket != Items.AIR) {
                pose.pushPose();
                pose.translate(0.0F, 0.09375F, 0.002F);
                pose.scale(0.28F, 0.28F, 0.28F);
                items.renderStatic(new ItemStack(bucket), ItemDisplayContext.GUI, 15728880,
                        OverlayTexture.NO_OVERLAY, pose, buffers, entity.getLevel(), 0);
                pose.popPose();
            }
        }
        pose.translate(-0.5F, 0.5F, 0.0F);
        pose.scale(UNIT, -UNIT, UNIT);
        // Tint strip from the Fabric fluid handler keeps the fluid colour even
        // though only the bucket icon is drawn.
        CalculatorMonitorRenderer.rect(font, 8.0F, 40.0F, 56.0F, 41.5F,
                0xFF000000 | fluidColor(entity, type) & 0xFFFFFF, pose, buffers);
        long count = entity.count();
        int color = count > 0L ? SccGui.TEXT : SccGui.BAD;
        if (count > 0L) {
            color = CalculatorMonitorRenderer.mix(color,
                    CalculatorMonitorRenderer.FLASH_TO, entity.countFlash.note(count, COUNT_FLASH) * 0.85F);
        }
        small(font, StorageMonitorBlockEntity.fluidAmount(count), 32.0F, 44.0F, color, 0.7F, pose, buffers);
        if (entity.rateReady() && entity.ratePerMinute() != 0L) {
            long rate = entity.ratePerMinute();
            String rateText = Component.translatable(rate > 0L
                            ? "scc.monitor.rate.up" : "scc.monitor.rate.down",
                    StorageMonitorBlockEntity.fluidAmount(Math.abs(rate))).getString();
            small(font, rateText, 32.0F, 53.0F, rate > 0L ? SccGui.GOOD : SccGui.WARN, 0.4F, pose, buffers);
        }
    }

    /** Fluid tint from Fabric's render handler, with a vanilla palette fallback. */
    private static int fluidColor(StorageMonitorBlockEntity entity, @Nullable Fluid type) {
        if (type == null) return SccGui.MUTED;
        Level level = entity.getLevel();
        if (level != null) {
            FluidRenderHandler handler = FluidRenderHandlerRegistry.INSTANCE.get(type);
            if (handler != null) {
                return handler.getFluidColor(level, entity.getBlockPos(), type.defaultFluidState());
            }
        }
        if (type == Fluids.WATER) return 0x3F76E4;
        if (type == Fluids.LAVA) return 0xFF7F00;
        return SccGui.ACCENT;
    }

    private void power(StorageMonitorBlockEntity entity, PoseStack pose,
                       MultiBufferSource buffers) {
        pose.translate(-0.5F, 0.5F, 0.0F);
        pose.scale(UNIT, -UNIT, UNIT);
        long value = entity.energy();
        long max = entity.energyMax();
        long rate = entity.energyRate();
        boolean soul = entity.soulMode();
        boolean source = entity.sourceMode() || soul;
        small(font, Component.translatable(soul ? "scc.monitor.souls"
                        : (source ? "scc.monitor.source" : "scc.monitor.power")).getString(),
                32.0F, 12.0F, soul ? SccGui.BADGE_SOUL : (source ? SccGui.BADGE_SOURCE : SccGui.TEXT),
                0.4F, pose, buffers);
        small(font, SccGui.shortNumber(value) + (source ? "" : " FE"), 32.0F, 24.0F,
                value > 0L ? SccGui.TEXT : SccGui.BAD, 0.75F, pose, buffers);
        if (max > 0L) {
            small(font, Component.translatable(source ? "scc.monitor.source.of" : "scc.monitor.power.of",
                            max >= 4611686018427387903L ? "\u221e" : SccGui.shortNumber(max)).getString(),
                    32.0F, 33.0F, SccGui.MUTED, 0.35F, pose, buffers);
        }

        float fraction = max > 0L
                ? Math.min(1.0F, Math.max(0.0F, (float) ((double) value / max))) : 0.0F;
        float shown = entity.shownEnergy.to(fraction, EASE);
        bar(font, 8.0F, 41.0F, 48.0F, SccGui.BAR_BG, pose, buffers);
        float filled = 48.0F * shown;
        int color = shown < 0.2F ? SccGui.BAD : (shown < 0.5F ? SccGui.WARN : SccGui.GOOD);
        if (entity.sourceMode() && !soul && shown >= 0.5F) color = SccGui.BADGE_SOURCE;
        if (filled > 0.5F) {
            pose.pushPose();
            pose.translate(0.0F, 0.0F, 0.15F);
            bar(font, 8.0F, 41.0F, filled, color, pose, buffers);
            pose.popPose();
        }

        if (rate != 0L && filled > 2.0F) {
            long now = Util.getMillis();
            float phase = (float) (now % SHEEN) / SHEEN;
            if (rate < 0L) phase = 1.0F - phase;
            float glint = Math.min(filled, 12.0F);
            float x = 8.0F + (filled + glint) * phase - glint;
            float from = Math.max(8.0F, x);
            float to = Math.min(8.0F + filled, x + glint);
            if (to > from) {
                pose.pushPose();
                pose.translate(0.0F, 0.0F, 0.3F);
                bar(font, from, 41.0F, to - from,
                        CalculatorMonitorRenderer.mix(color, CalculatorMonitorRenderer.FLASH_TO, 0.45F),
                        pose, buffers);
                pose.popPose();
            }
        }

        String rateText = Component.translatable(rate > 0L ? "scc.monitor.power.rate.up"
                        : (rate < 0L ? "scc.monitor.power.rate.down" : "scc.monitor.power.rate.flat"),
                SccGui.shortNumber(Math.abs(rate))).getString();
        small(font, rateText, 32.0F, 50.0F, rate > 0L ? SccGui.GOOD
                : (rate < 0L ? SccGui.BAD : SccGui.WARN), 0.55F, pose, buffers);
    }

    private static void bar(Font font, float x, float y, float width, int color,
                            PoseStack pose, MultiBufferSource buffers) {
        if (width <= 0.0F) return;
        int count = Math.max(1, (int) Math.ceil(width / 4.0F));
        float scale = width / (count * font.width(" "));
        pose.pushPose();
        pose.translate(x, y, 0.2F);
        pose.scale(scale, 0.45F, 1.0F);
        font.drawInBatch(" ".repeat(count), 0.0F, 0.0F, 0, false, pose.last().pose(), buffers,
                Font.DisplayMode.NORMAL, color, 15728880);
        pose.popPose();
    }

    private static void small(Font font, String text, float x, float y, int color, float scale,
                              PoseStack pose, MultiBufferSource buffers) {
        float limit = 48.0F;
        scale = CalculatorMonitorRenderer.fitScale(font, text, scale, limit);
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

    @Override
    public int getViewDistance() {
        return 32;
    }
}
