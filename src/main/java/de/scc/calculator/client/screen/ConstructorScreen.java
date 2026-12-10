package de.scc.calculator.client.screen;

import de.scc.calculator.network.ConstructorBlockEntity;
import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.ConstructorMenu;
import de.scc.calculator.network.ConstructorTurn;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Constructor configuration screen, ported faithfully from SCC 1.6.5
 * ({@code ConstructorScreen}, 404 decompiled lines): 176x190 layout, stage
 * animation, nine filter ghost slots, mode/order rail buttons, interval
 * controls, turn button, tooltips and keyboard/mouse handling are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code FrontTurn} became {@link ConstructorTurn} (the port's helper for
 *       the six-way facing of Constructor/Destructor blocks).</li>
 *   <li>{@code ConnectorFilterPayload} does not exist in this port. Filter
 *       writes go through the menu's button ids instead: clearing uses
 *       {@link ConstructorMenu#ACTION_FILTER_CLEAR}, and setting a concrete
 *       item uses {@link ConstructorMenu#ACTION_FILTER_ITEM} (the item id is
 *       packed into the button id, the same pattern as the Transfer Calculator
 *       menu). The client BlockEntity is still updated first so the stage
 *       reacts immediately.</li>
 *   <li>{@code ItemFilter}'s static helpers became {@link ConstructorFilter},
 *       the filter type the Constructor BlockEntity actually stores.</li>
 * </ul>
 *
 * <p>No visual or interaction branch was omitted.</p>
 */
public class ConstructorScreen extends SccContainerScreen<ConstructorMenu> implements ViewerAreas.Ghost {
   private static final int SLOTS = 9;
   private static final int SLOT_X = 8;
   private final List<SccButton> buttons = new ArrayList<>();
   @Nullable
   private SccButton modeButton;
   @Nullable
   private SccButton orderButton;
   @Nullable
   private SccButton turnButton;
   private static final int EVERY_Y = 66;

   public ConstructorScreen(ConstructorMenu var1, Inventory var2, Component var3) {
      super(var1, var2, var3);
      this.imageWidth = 176;
      this.imageHeight = 190;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private ConstructorBlockEntity be() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof ConstructorBlockEntity var1 ? var1 : null;
      } else {
         return null;
      }
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      SccButton var1 = new SccButton("", () -> {
         this.send(1);
         ConstructorBlockEntity var1x = this.be();
         if (var1x != null) {
            var1x.cycleMode();
         }
      });
      this.modeButton = var1;
      this.buttons.add(this.rail(var1));
      SccButton var2 = new SccButton("", () -> {
         this.send(2);
         ConstructorBlockEntity var1x = this.be();
         if (var1x != null) {
            var1x.cycleOrder();
         }
      });
      this.orderButton = var2;
      this.buttons.add(this.rail(var2));
      this.syncButtons(this.be());
      MutableComponent var3 = Component.translatable("scc.gui.constructor.every.tip");
      int var4 = this.topPos + 66;
      int var5 = this.leftPos + this.imageWidth - 8 - 30;
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton("-1", () -> this.every(-(hasShiftDown() ? 10 : 1))), "minus", Component.translatable("scc.gui.constructor.every.less"), var3
               )
               .bounds(var5, var4, 14, 14)
         );
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton("+1", () -> this.every(hasShiftDown() ? 10 : 1)), "plus", Component.translatable("scc.gui.constructor.every.more"), var3
               )
               .bounds(var5 + 16, var4, 14, 14)
         );
      SccButton var6 = new SccButton("Turn", () -> this.send(hasShiftDown() ? 11 : 10));
      var6.icon("cycle");
      this.turnButton = var6;
      this.buttons.add(var6.bounds(var5 - 18, var4, 14, 14));
      this.syncTurn();
   }

   private void syncTurn() {
      if (this.turnButton != null) {
         ConstructorBlockEntity var1 = this.be();
         Direction var2 = var1 == null ? Direction.NORTH : ConstructorTurn.of(var1.getBlockState());
         this.turnButton
            .describe(
               Component.translatable("scc.gui.turn.title"),
               Component.translatable("scc.gui.turn.state", new Object[]{ConstructorTurn.side(var2)}),
               Component.translatable("scc.gui.turn.tip.constructor")
            );
      }
   }

   private void syncButtons(@Nullable ConstructorBlockEntity var1) {
      if (this.modeButton != null) {
         boolean var2 = var1 != null && var1.mode() == ConstructorBlockEntity.Mode.DROP;
         this.modeButton.icon(var2 ? "drop" : "place");
         this.modeButton.label = modeLabel(var1);
         this.modeButton
            .describe(
               Component.translatable("scc.gui.constructor.mode.title"),
               Component.literal(this.modeButton.label),
               Component.translatable("scc.gui.constructor.mode.tip")
            );
      }

      if (this.orderButton != null) {
         ConstructorBlockEntity.Order var3 = var1 == null ? ConstructorBlockEntity.Order.FIRST : var1.order();

         this.orderButton.icon(switch (var3) {
            case ROUND -> "cycle";
            case RANDOM -> "order_random";
            default -> "order_first";
         });
         this.orderButton.label = orderLabel(var1);
         this.orderButton
            .describe(
               Component.translatable("scc.gui.constructor.order.title"),
               Component.literal(this.orderButton.label),
               Component.translatable("scc.gui.constructor.order.tip")
            );
      }
   }

   private void every(int var1) {
      ConstructorBlockEntity var2 = this.be();
      if (var2 != null) {
         int var3 = Math.max(1, Math.min(100, var2.every() + var1));
         var2.setEvery(var3);
         this.send(2000 + var3);
      }
   }

   private static String modeLabel(@Nullable ConstructorBlockEntity var0) {
      String var1 = var0 == null ? "place" : var0.mode().id();
      return Component.translatable("scc.gui.constructor.mode." + var1).getString();
   }

   private static String orderLabel(@Nullable ConstructorBlockEntity var0) {
      String var1 = var0 == null ? "first" : var0.order().id();
      return Component.translatable("scc.gui.constructor.order." + var1).getString();
   }

   private void send(int var1) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, var1);
      }
   }

   protected void renderBg(GuiGraphics var1, float var2, int var3, int var4) {
      SccGui.panel(var1, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(var1, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      this.stage(var1, this.be(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 44);
      SccGui.slotGrid(var1, this.leftPos + 8, this.topPos + 84, 9, 1);
      SccGui.slotsAround(var1, this.leftPos + 8, this.topPos + 108, 9, 3);
      SccGui.slotsAround(var1, this.leftPos + 8, this.topPos + 108 + 58, 9, 1);
   }

   private void stage(GuiGraphics var1, @Nullable ConstructorBlockEntity var2, int var3, int var4, int var5, int var6) {
      int var7 = this.frameRgb();
      StarFx.stage(var1, var3, var4, var5, var6, var7, this.menu.pos().asLong());
      boolean var8 = StarFx.active(var2);
      float var9 = StarFx.time();
      int var10 = Math.max(20, var2 == null ? 20 : var2.every());
      long var11 = (long)(var9 / var10);
      float var13 = var8 ? var9 % var10 / var10 : 1.0F;
      ArrayList<Integer> var14 = new ArrayList<>(9);

      for (int var15 = 0; var15 < 9; var15++) {
         String var16 = var2 == null ? null : var2.filter().entry(var15);
         if (var16 != null && ConstructorFilter.iconOf(var16) != null) {
            var14.add(var15);
         }
      }

      int var33 = -1;
      if (!var14.isEmpty()) {
         ConstructorBlockEntity.Order var34 = var2.order();

         var33 = switch (var34) {
            case ROUND -> var14.get((int)(var11 % var14.size()));
            case RANDOM -> var14.get(new Random((var11 * 977L + this.menu.pos().asLong()) * -7046029254386353131L).nextInt(var14.size()));
            default -> var14.get(0);
         };
      }

      int var35 = var3 + 6;
      int var17 = var4 + 7;

      for (int var18 = 0; var18 < 9; var18++) {
         int var19 = var35 + var18 % 3 * 11;
         int var20 = var17 + var18 / 3 * 11;
         boolean var21 = var18 == var33;
         var1.fill(var19, var20, var19 + 10, var20 + 10, var21 ? StarFx.argb(var7, var8 ? 0.45F : 0.25F) : -1609953512);
         if (!var21) {
            StarFx.corners(var1, var19, var20, 10, 10, 2, StarFx.argb(var7, 0.35F));
         }

         if (var21) {
            StarFx.corners(var1, var19 - 1, var20 - 1, 12, 12, 3, StarFx.argb(var7, 0.95F));
         }

         String var22 = var2 == null ? null : var2.filter().entry(var18);
         Item var23 = var22 == null ? null : ConstructorFilter.iconOf(var22);
         if (var23 != null) {
            StarFx.itemAt(var1, new ItemStack(var23), var19 + 5.0F, var20 + 5.0F, 0.5F);
         }
      }

      ItemStack var36 = var33 >= 0 ? new ItemStack(ConstructorFilter.iconOf(var2.filter().entry(var33))) : new ItemStack(Items.STONE);
      int var37 = var3 + var5 / 2 + 2;
      int var38 = var4 + var6 / 2 - 1;
      int var39 = var38 - 16;
      int var40 = var38 + 16;
      StarFx.glow(var1, var37, var38, 24, var7, var8 ? 0.8F : 0.3F);
      var1.fill(var37 - 20, var40 + 1, var37 + 20, var40 + 3, -13879737);
      var1.fill(var37 - 20, var40 + 1, var37 + 20, var40 + 2, StarFx.argb(var7, 0.7F));
      boolean var41 = var2 != null && var2.mode() == ConstructorBlockEntity.Mode.DROP;
      int var24 = StarFx.argb(var7, 0.45F);
      if (!var8) {
         StarFx.corners(var1, var37 - 17, var39 - 1, 34, 34, 6, var24);
         StarFx.itemAt(var1, var36, var37, var38, var41 ? 1.25F : 2.0F);
      } else if (var41) {
         float var25 = Math.min(1.0F, var13 / 0.45F);
         float var26 = var39 - 4 + (var40 - 10 - (var39 - 4)) * var25 * var25;
         if (var13 > 0.45F && var13 < 0.6F) {
            var26 -= (float)Math.sin((var13 - 0.45F) / 0.15F * Math.PI) * 4.0F;
         }

         var1.fill(var37 - 1, var4 + 2, var37 + 1, (int)var26, StarFx.argb(var7, 0.25F));
         StarFx.itemAt(var1, var36, var37, var26, 1.25F);
         if (var13 > 0.45F) {
            StarFx.sparks(var1, var37, var40, var7, (var13 - 0.45F) / 0.4F, 8, var11);
         }
      } else {
         float var42 = Math.min(1.0F, var13 / 0.7F);
         int var44 = var40 - Math.round(32.0F * var42);
         StarFx.corners(var1, var37 - 17, var39 - 1, 34, 34, 6, var24);

         for (int var27 = var39; var27 < var44; var27 += 3) {
            var1.fill(var37 - 16, var27, var37 + 16, var27 + 1, StarFx.argb(var7, 0.12F));
         }

         var1.enableScissor(var37 - 17, var44, var37 + 17, var40 + 1);
         StarFx.itemAt(var1, var36, var37, var38, 2.0F);
         var1.disableScissor();
         if (var42 < 1.0F) {
            var1.fill(var37 - 21, var44 - 1, var37 + 21, var44 + 2, StarFx.argb(var7, 0.35F));
            var1.fill(var37 - 19, var44, var37 + 19, var44 + 1, StarFx.argb(16777215, 0.95F));
            Random var45 = new Random(var11 * 31L);

            for (int var28 = 0; var28 < 6; var28++) {
               float var29 = (var13 * 3.0F + var45.nextFloat()) % 1.0F;
               int var30 = var28 % 2 == 0 ? -1 : 1;
               int var31 = var37 + var30 * (int)(34.0F - 16.0F * var29);
               int var32 = var44 + (int)((var45.nextFloat() - 0.5F) * 12.0F * (1.0F - var29));
               StarFx.px(var1, var31, var32, StarFx.argb(var28 % 3 == 0 ? 16777215 : var7, 1.0F - var29 * 0.6F));
            }
         } else {
            float var46 = 1.0F - (var13 - 0.7F) / 0.3F;
            StarFx.corners(var1, var37 - 18, var39 - 2, 36, 36, 8, StarFx.argb(16777215, 0.6F * var46));
         }
      }

      long var43 = var2 == null ? 0L : var2.placed();
      String var47 = SccGui.shortNumber(var43);
      int var48 = var3 + var5 - 6;
      var1.pose().pushPose();
      var1.pose().translate(var48 - this.font.width(var47) * 1.5F, var4 + 9, 0.0F);
      var1.pose().scale(1.5F, 1.5F, 1.0F);
      var1.drawString(this.font, var47, 0, 0, 0xFF000000 | var7, false);
      var1.pose().popPose();
      String var49 = Component.translatable("scc.gui.constructor.placed").getString();
      int var50 = Math.min(this.font.width(var49), 44);
      SccGui.clipped(var1, this.font, var49, var48 - var50, var4 + 25, 44, -5984574);
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      super.sccRender(var1, var2, var3, var4);
      ConstructorBlockEntity var5 = this.be();
      this.syncButtons(var5);
      this.syncTurn();
      SccGui.clipped(
         var1,
         this.font,
         Component.translatable("scc.gui.constructor.every", new Object[]{var5 == null ? 10 : var5.every()}).getString(),
         this.leftPos + 8,
         this.topPos + 66 + 3,
         this.imageWidth - 16 - 52,
         SccGui.TEXT
      );
      int var6 = this.topPos + 84;

      for (int var7 = 0; var7 < 9; var7++) {
         String var8 = var5 == null ? null : var5.filter().entry(var7);
         if (var8 != null) {
            Item var9 = ConstructorFilter.iconOf(var8);
            if (var9 != null) {
               var1.renderItem(new ItemStack(var9), this.leftPos + 8 + var7 * 18 + 1, var6 + 1);
            }
         }
      }

      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);
      if (!SccButton.renderTooltips(this.buttons, var1, this.font, var2, var3)) {
         if (this.slotAt(var2, var3) >= 0) {
            SccGui.tooltip(var1, this.font, Component.translatable("scc.gui.constructor.slot.tip"), var2, var3);
         }
      }
   }

   private int slotAt(double var1, double var3) {
      int var5 = this.topPos + 84;
      if (!(var3 < var5) && !(var3 >= var5 + 18)) {
         int var6 = (int)(var1 - (this.leftPos + 8));
         return var6 >= 0 && var6 < 162 ? var6 / 18 : -1;
      } else {
         return -1;
      }
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      for (SccButton var7 : this.buttons) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      int var9 = this.slotAt(var1, var3);
      if (var9 < 0) {
         for (SccButton var8 : this.buttons) {
            if (var8.click(var1, var3)) {
               return true;
            }
         }

         return super.sccMouseClicked(var1, var3, var5);
      } else {
         if (var5 == 1) {
            this.setEntry(var9, null);
            return true;
         }

         ItemStack var11 = this.menu.getCarried();
         if (!var11.isEmpty()) {
            this.setEntry(var9, ConstructorFilter.itemEntry(var11.getItem()));
         }

         return true;
      }
   }

   private void setEntry(int var1, @Nullable String var2) {
      ConstructorBlockEntity var3 = this.be();
      if (var3 != null) {
         var3.filter().set(var1, var2);
      }

      if (var2 == null) {
         this.send(ConstructorMenu.ACTION_FILTER_CLEAR + var1);
      } else {
         Item var4 = ConstructorFilter.iconOf(var2);
         if (var4 != null) {
            this.send(ConstructorMenu.filterItem(var1, var4));
         }
      }
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      ArrayList<ViewerAreas.GhostSlot> var1 = new ArrayList<>(9);
      int var2 = this.topPos + 84;

      for (int var3 = 0; var3 < 9; var3++) {
         int var4 = var3;
         var1.add(
            new ViewerAreas.GhostSlot(
               new Rect2i(this.leftPos + 8 + var3 * 18, var2, 18, 18), var2x -> this.setEntry(var4, ConstructorFilter.itemEntry(var2x.getItem()))
            )
         );
      }

      return var1;
   }
}
