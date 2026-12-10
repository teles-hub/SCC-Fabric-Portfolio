package de.scc.calculator.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat.Mode;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.network.payload.LocateResultPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Font.DisplayMode;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource.BufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderStateShard.LineStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.RenderType.CompositeState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * World marker overlay for locate results, ported from SCC 1.6.5
 * {@code LocateOverlay}.
 *
 * <p>The NeoForge {@code @EventBusSubscriber} + {@code RenderLevelStageEvent}
 * ({@code Stage.AFTER_TRANSLUCENT_BLOCKS}) hook became
 * {@link #render(WorldRenderContext)}, registered on
 * {@code WorldRenderEvents.AFTER_TRANSLUCENT} in {@link PlatformClientEvents}.
 * The same place wires {@code LocateResultPayload.clientHandler = LocateOverlay::receive},
 * exactly like the original {@code SccClientSetup}. The original
 * {@code NetworkTerminalScreen} check is {@link SccNetworkTerminalScreen}.</p>
 */
public final class LocateOverlay {
   private static final long SHOW_MILLIS = 20000L;
   private static final long FADE_MILLIS = 3000L;
   private static final List<LocateOverlay.Spot> SPOTS = new ArrayList<>();
   private static long shownAt;

   public static void closeAll() {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.player != null && minecraft.player.containerMenu != minecraft.player.inventoryMenu) {
         minecraft.player.closeContainer();
      } else {
         minecraft.setScreen(null);
      }
   }

   private LocateOverlay() {
   }

   public static void receive(LocateResultPayload payload) {
      Minecraft minecraft = Minecraft.getInstance();
      SPOTS.clear();

      for (int index = 0; index < payload.positions().size(); index++) {
         SPOTS.add(new LocateOverlay.Spot(payload.dims().get(index), payload.positions().get(index), payload.counts().get(index)));
      }

      shownAt = Util.getMillis();
      if (minecraft.player != null) {
         boolean search = payload.key().startsWith("search:");
         StackKey key = search ? null : StackKey.decode(payload.key());
         Component name = search
            ? Component.literal("\"" + payload.key().substring("search:".length()) + "\"")
            : (key == null ? Component.literal("?") : key.display().getHoverName());
         if (payload.positions().isEmpty()) {
            minecraft.player.displayClientMessage(Component.translatable("scc.msg.locate.none", name), false);
         } else {
            if (minecraft.screen instanceof SccNetworkTerminalScreen<?>) {
               minecraft.player.closeContainer();
            }

            minecraft.player
               .displayClientMessage(
                  Component.translatable("scc.msg.locate.head", name, SccGui.num(payload.total()), payload.places()).withStyle(ChatFormatting.AQUA),
                  false
               );
            String dimension = minecraft.level == null ? "" : minecraft.level.dimension().location().toString();
            ArrayList<Integer> order = new ArrayList<>();

            for (int index = 0; index < payload.positions().size(); index++) {
               order.add(index);
            }

            Vec3 playerPos = minecraft.player.position();
            order.sort((left, right) -> {
               boolean leftHere = payload.dims().get(left).equals(dimension);
               boolean rightHere = payload.dims().get(right).equals(dimension);
               if (leftHere != rightHere) {
                  return leftHere ? -1 : 1;
               } else {
                  return Double.compare(payload.positions().get(left).distToCenterSqr(playerPos), payload.positions().get(right).distToCenterSqr(playerPos));
               }
            });
            int shown = 0;

            for (int index : order) {
               if (shown++ >= 5) {
                  break;
               }

               BlockPos pos = payload.positions().get(index);
               ResourceLocation blockId = ResourceLocation.tryParse(payload.blocks().get(index));
               MutableComponent blockName = blockId != null && BuiltInRegistries.BLOCK.containsKey(blockId)
                  ? BuiltInRegistries.BLOCK.get(blockId).getName()
                  : Component.literal(payload.blocks().get(index));
               boolean otherDim = !payload.dims().get(index).equals(dimension);
               minecraft.player
                  .displayClientMessage(
                     Component.translatable(
                           otherDim ? "scc.msg.locate.line.dim" : "scc.msg.locate.line",
                           SccGui.num(payload.counts().get(index)), blockName, pos.getX(), pos.getY(), pos.getZ(), payload.dims().get(index)
                        )
                        .withStyle(ChatFormatting.GRAY),
                     false
                  );
            }
         }
      }
   }

   public static void mark(String dimension, BlockPos pos) {
      SPOTS.clear();
      SPOTS.add(new LocateOverlay.Spot(dimension, pos.immutable(), -1L));
      shownAt = Util.getMillis();
   }

   public static void render(WorldRenderContext context) {
      if (SPOTS.isEmpty()) {
         return;
      }

      long elapsed = Util.getMillis() - shownAt;
      if (elapsed > SHOW_MILLIS) {
         SPOTS.clear();
         return;
      }

      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level == null) {
         return;
      }

      String dimension = minecraft.level.dimension().location().toString();
      float fade = elapsed > SHOW_MILLIS - FADE_MILLIS ? (float)(SHOW_MILLIS - elapsed) / (float)FADE_MILLIS : 1.0F;
      float pulse = 0.75F + 0.25F * (float)Math.sin(elapsed / 250.0);
      float alpha = Math.max(0.0F, Math.min(1.0F, fade * pulse));
      Vec3 cameraPos = context.camera().getPosition();
      PoseStack pose = context.matrixStack();
      BufferSource buffers = minecraft.renderBuffers().bufferSource();
      Font font = minecraft.font;
      pose.pushPose();
      pose.translate(-cameraPos.x, -cameraPos.y, -cameraPos.z);
      VertexConsumer lines = buffers.getBuffer(LocateOverlay.Types.SEE_THROUGH_LINES);
      long maxCount = 1L;

      for (LocateOverlay.Spot spot : SPOTS) {
         maxCount = Math.max(maxCount, spot.count());
      }

      for (LocateOverlay.Spot spot : SPOTS) {
         if (spot.dim().equals(dimension)) {
            float weight = SPOTS.size() < 2 ? 0.0F : (float)Math.sqrt((double)spot.count() / maxCount);
            LevelRenderer.renderLineBox(pose, lines, new AABB(spot.pos()).inflate(0.01), 0.39F + 0.61F * weight, 0.78F, 0.94F - 0.76F * weight, alpha);
         }
      }

      buffers.endBatch(LocateOverlay.Types.SEE_THROUGH_LINES);

      for (LocateOverlay.Spot spot : SPOTS) {
         if (spot.dim().equals(dimension) && spot.count() >= 0L) {
            String text = SccGui.shortNumber(spot.count());
            double distance = Math.sqrt(spot.pos().distToCenterSqr(cameraPos));
            float scale = 0.025F * (float)Math.max(1.0, Math.min(6.0, distance / 8.0));
            pose.pushPose();
            pose.translate(spot.pos().getX() + 0.5, spot.pos().getY() + 1.35, spot.pos().getZ() + 0.5);
            pose.mulPose(context.camera().rotation());
            pose.scale(scale, -scale, scale);
            int color = Math.max(8, (int)(alpha * 255.0F));
            font.drawInBatch(
               text,
               -font.width(text) / 2.0F,
               0.0F,
               color << 24 | 10478840,
               false,
               pose.last().pose(),
               buffers,
               DisplayMode.SEE_THROUGH,
               (int)(alpha * 96.0F) << 24,
               15728880
            );
            pose.popPose();
         }
      }

      buffers.endBatch();
      pose.popPose();
   }

   private record Spot(String dim, BlockPos pos, long count) {
   }

   private static final class Types extends RenderType {
      static final RenderType SEE_THROUGH_LINES = create(
         "scc_locate_lines",
         DefaultVertexFormat.POSITION_COLOR_NORMAL,
         Mode.LINES,
         1536,
         false,
         false,
         CompositeState.builder()
            .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
            .setLineState(new LineStateShard(OptionalDouble.of(3.0)))
            .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
            .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
            .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
            .setWriteMaskState(RenderStateShard.COLOR_WRITE)
            .setCullState(RenderStateShard.NO_CULL)
            .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
            .createCompositeState(false)
      );

      private Types(String name, VertexFormat format, Mode mode, int bufferSize, boolean affectsCrumbling,
                    boolean sortOnUpload, Runnable setup, Runnable clear) {
         super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setup, clear);
      }
   }
}
