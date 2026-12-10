package de.scc.calculator.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import de.scc.calculator.network.ItemCollectorBlockEntity;
import de.scc.calculator.network.StellarDistributorBlockEntity;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * World-space range box shown while a collector or distributor screen is open.
 *
 * <p>Fabric port of SCC 1.6.5 {@code CollectorOverlay}. The NeoForge
 * {@code @EventBusSubscriber} + {@code RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS}
 * hook became {@link #render(WorldRenderContext)}, registered on
 * {@code WorldRenderEvents.AFTER_TRANSLUCENT} in {@link PlatformClientEvents}.
 * The pose stack is translated by the camera position exactly like the
 * original, and the line box still uses vanilla {@link RenderType#lines()}.</p>
 */
public final class CollectorOverlay {
    @Nullable
    private static BlockPos open;
    @Nullable
    private static BlockPos held;
    private static final long BREATH = 2000L;
    private static final float BREATH_LOW = 0.55F;

    private CollectorOverlay() {
    }

    public static void open(BlockPos pos) {
        open = pos.immutable();
    }

    public static void closed() {
        open = null;
    }

    public static void toggle() {
        held = held != null ? null : open;
    }

    public static void pin(BlockPos pos) {
        held = pos.immutable();
    }

    public static boolean pinned() {
        return held != null;
    }

    public static void render(WorldRenderContext context) {
        BlockPos pos = open != null ? open : held;
        if (pos == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        BlockEntity entity = minecraft.level.getBlockEntity(pos);
        float red = 0.39F;
        float green = 0.78F;
        float blue = 0.94F;
        int range;
        if (entity instanceof ItemCollectorBlockEntity collector) {
            range = collector.range();
        } else {
            if (!(entity instanceof StellarDistributorBlockEntity distributor)) {
                held = null;
                return;
            }

            range = distributor.range();
            if (range <= 0) {
                return;
            }

            red = 1.0F;
            green = 0.78F;
            blue = 0.18F;
        }

        AABB box = new AABB(pos).inflate(range);
        Vec3 camera = context.camera().getPosition();
        PoseStack pose = context.matrixStack();
        BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer lines = buffers.getBuffer(RenderType.lines());
        long now = Util.getMillis();
        float breathe = 0.5F + 0.5F * (float) Math.cos((Math.PI * 2) * (now % BREATH) / (double) BREATH);
        float alpha = 0.9F * (BREATH_LOW + 0.45F * breathe);
        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        LevelRenderer.renderLineBox(pose, lines, box, red, green, blue, alpha);
        pose.popPose();
        buffers.endBatch(RenderType.lines());
    }
}
