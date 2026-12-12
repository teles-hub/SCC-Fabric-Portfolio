package de.scc.calculator.client.screen;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.Arrays;
import java.util.List;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Faithful port of the original {@code ItemBatch}.
 *
 * <p>Fabric adaptation: {@code TerminalBlockEntity.Entry} is the port's
 * {@link TerminalSnapshotPayload.Entry}, whose kind flags and {@code display()}
 * stack replace the original fluid/chemical/source/item accessors.</p>
 */
final class ItemBatch {
   private static final int MAX = 512;
   private static final int[] GROUP = new int[512];
   private static final BakedModel[] MODEL = new BakedModel[512];
   private static final ItemStack[] STACK = new ItemStack[512];
   private static final boolean[] FADED = new boolean[512];
   private static final int[] X = new int[512];
   private static final int[] Y = new int[512];

   private ItemBatch() {
   }

   static boolean faded(TerminalSnapshotPayload.Entry var0) {
      return !isFluid(var0) && !isSource(var0) && var0.count() <= 0L;
   }

   static void render(GuiGraphics var0, List<TerminalSnapshotPayload.Entry> var1, int var2, int var3, int var4, int var5, int var6) {
      boolean var7 = SccGui.sourceSprite() != null;
      if (var3 > 512) {
         for (int var11 = 0; var11 < var3; var11++) {
            TerminalSnapshotPayload.Entry var12 = var1.get(var2 + var11);
            if (!isFluid(var12) && !isChemical(var12) && (!isSource(var12) || !var7)) {
               boolean var10 = faded(var12);
               if (var10) {
                  var0.setColor(1.0F, 1.0F, 1.0F, 0.45F);
               }

               var0.renderItem(var12.display(), var4 + var11 % var6 * 18 + 1, var5 + var11 / var6 * 18 + 1);
               if (var10) {
                  var0.setColor(1.0F, 1.0F, 1.0F, 1.0F);
               }
            }
         }
      } else {
         for (int var8 = 0; var8 < var3; var8++) {
            TerminalSnapshotPayload.Entry var9 = var1.get(var2 + var8);
            STACK[var8] = !isFluid(var9) && !isChemical(var9) && (!isSource(var9) || !var7) ? var9.display() : ItemStack.EMPTY;
            FADED[var8] = faded(var9);
            X[var8] = var4 + var8 % var6 * 18 + 1;
            Y[var8] = var5 + var8 / var6 * 18 + 1;
         }

         draw(var0, var3);
      }
   }

   static void renderColumn(GuiGraphics var0, List<ItemStack> var1, int var2, int var3, int var4) {
      int var5 = Math.min(var1.size(), 512);

      for (int var6 = 0; var6 < var5; var6++) {
         STACK[var6] = (ItemStack)var1.get(var6);
         FADED[var6] = false;
         X[var6] = var2;
         Y[var6] = var3 + var6 * var4;
      }

      draw(var0, var5);
   }

   private static boolean isFluid(TerminalSnapshotPayload.Entry var0) {
      return var0.kind() == TerminalSnapshotPayload.KIND_FLUID;
   }

   private static boolean isChemical(TerminalSnapshotPayload.Entry var0) {
      return var0.kind() == TerminalSnapshotPayload.KIND_CHEMICAL;
   }

   private static boolean isSource(TerminalSnapshotPayload.Entry var0) {
      return var0.kind() == TerminalSnapshotPayload.KIND_SOURCE;
   }

   private static void draw(GuiGraphics var0, int var1) {
      Minecraft var2 = Minecraft.getInstance();
      int var3 = 0;

      for (int var4 = 0; var4 < var1; var4++) {
         ItemStack var5 = STACK[var4];
         if (var5.isEmpty()) {
            GROUP[var4] = -1;
         } else {
            BakedModel var6 = var2.getItemRenderer().getModel(var5, var2.level, var2.player, 0);
            MODEL[var4] = var6;
            GROUP[var4] = (var6.usesBlockLight() ? 0 : 2) | (FADED[var4] ? 1 : 0);
            var3 |= 1 << GROUP[var4];
         }
      }

      try {
         for (int var11 = 0; var11 < 4; var11++) {
            if ((var3 & 1 << var11) != 0) {
               boolean var12 = (var11 & 2) != 0;
               boolean var13 = (var11 & 1) != 0;
               if (var12) {
                  Lighting.setupForFlatItems();
               }

               if (var13) {
                  var0.setColor(1.0F, 1.0F, 1.0F, 0.45F);
               }

               for (int var7 = 0; var7 < var1; var7++) {
                  if (GROUP[var7] == var11) {
                     draw(var0, var2, STACK[var7], MODEL[var7], X[var7], Y[var7]);
                  }
               }

               var0.flush();
               if (var13) {
                  var0.setColor(1.0F, 1.0F, 1.0F, 1.0F);
               }

               if (var12) {
                  Lighting.setupFor3DItems();
               }
            }
         }
      } finally {
         Arrays.fill(MODEL, 0, var1, null);
         Arrays.fill(STACK, 0, var1, null);
      }
   }

   private static void draw(GuiGraphics var0, Minecraft var1, ItemStack var2, BakedModel var3, int var4, int var5) {
      PoseStack var6 = var0.pose();
      var6.pushPose();
      var6.translate(var4 + 8, var5 + 8, 150.0F);

      try {
         var6.scale(16.0F, -16.0F, 16.0F);
         var1.getItemRenderer().render(var2, ItemDisplayContext.GUI, false, var6, var0.bufferSource(), 15728880, OverlayTexture.NO_OVERLAY, var3);
      } catch (Throwable var9) {
         CrashReport var8 = CrashReport.forThrowable(var9, "Rendering item");
         var8.addCategory("Item being rendered").setDetail("Item Type", () -> String.valueOf(var2.getItem()));
         throw new ReportedException(var8);
      }

      var6.popPose();
   }
}
