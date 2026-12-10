package de.scc.calculator.client.screen;

import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.ConstructorTurn;
import de.scc.calculator.network.DestructorBlockEntity;
import de.scc.calculator.network.DestructorMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.ChatFormatting;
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
 * Destructor configuration screen, ported faithfully from SCC 1.6.5
 * ({@code DestructorScreen}, 462 decompiled lines): 176x204 layout, breaking
 * stage animation, tool slot, nine filter slots with tag marks, status line,
 * interval/turn controls, whitelist/blacklist rail button, tooltips, scrolling
 * and mouse handling are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code FrontTurn} became {@link ConstructorTurn} (the port's helper for
 *       the six-way facing of Constructor/Destructor blocks).</li>
 *   <li>{@code ConnectorFilterPayload} does not exist in this port. Filter
 *       writes go through the {@link DestructorMenu} button ids: right-click
 *       clear uses {@link DestructorMenu#ACTION_FILTER_CLEAR}, setting a
 *       concrete item uses {@link DestructorMenu#ACTION_FILTER_ITEM} (item id
 *       packed into the button id, like the Transfer Calculator menu), the
 *       whitelist/blacklist toggle uses {@link DestructorMenu#ACTION_LIST} and
 *       scroll-to-cycle-tag uses {@link DestructorMenu#ACTION_TAG}. The client
 *       BlockEntity is still updated first so the stage reacts immediately.</li>
 *   <li>{@code ItemFilter}'s static helpers became {@link ConstructorFilter},
 *       the filter type the Destructor BlockEntity actually stores.</li>
 * </ul>
 *
 * <p>No visual or interaction branch was omitted.</p>
 */
public class DestructorScreen extends SccContainerScreen<DestructorMenu> implements ViewerAreas.Ghost {
   private static final int SLOTS = 9;
   private static final int SLOT_X = 8;
   private static final int EVERY_Y = 66;
   private static final int TEXT_X = 8;
   private final List<SccButton> buttons = new ArrayList<>();
   @Nullable
   private SccButton listButton;
   @Nullable
   private SccButton turnButton;

   public DestructorScreen(DestructorMenu var1, Inventory var2, Component var3) {
      super(var1, var2, var3);
      this.imageWidth = 176;
      this.imageHeight = 204;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private DestructorBlockEntity be() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof DestructorBlockEntity var1 ? var1 : null;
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
         DestructorBlockEntity var1x = this.be();
         boolean var2x = var1x != null && var1x.filter().blacklist();
         this.send(DestructorMenu.ACTION_LIST);
         if (var1x != null) {
            var1x.filter().setBlacklist(!var2x);
         }

         this.syncButtons(var1x);
      });
      this.listButton = var1;
      this.buttons.add(this.rail(var1));
      this.syncButtons(this.be());
      MutableComponent var2 = Component.translatable("scc.gui.constructor.every.tip");
      int var3 = this.topPos + 66;
      int var4 = this.leftPos + this.imageWidth - 8 - 30;
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton("-1", () -> this.every(-(hasShiftDown() ? 10 : 1))), "minus", Component.translatable("scc.gui.constructor.every.less"), var2
               )
               .bounds(var4, var3, 14, 14)
         );
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton("+1", () -> this.every(hasShiftDown() ? 10 : 1)), "plus", Component.translatable("scc.gui.constructor.every.more"), var2
               )
               .bounds(var4 + 16, var3, 14, 14)
         );
      SccButton var5 = new SccButton("Turn", () -> this.send(hasShiftDown() ? 11 : 10));
      var5.icon("cycle");
      this.turnButton = var5;
      this.buttons.add(var5.bounds(var4 - 18, var3, 14, 14));
      this.syncTurn();
   }

   private void syncTurn() {
      if (this.turnButton != null) {
         this.turnButton
            .describe(
               Component.translatable("scc.gui.turn.title"),
               Component.translatable("scc.gui.turn.state", new Object[]{ConstructorTurn.side(this.facing())}),
               Component.translatable("scc.gui.turn.tip")
            );
      }
   }

   private Direction facing() {
      DestructorBlockEntity var1 = this.be();
      return var1 == null ? Direction.NORTH : ConstructorTurn.of(var1.getBlockState());
   }

   private void syncButtons(@Nullable DestructorBlockEntity var1) {
      if (this.listButton != null) {
         SccSettings.filterList(this.listButton, var1 != null && var1.filter().blacklist(), "scc.gui.destructor.filter.tip");
      }
   }

   private void every(int var1) {
      DestructorBlockEntity var2 = this.be();
      if (var2 != null) {
         int var3 = Math.max(1, Math.min(100, var2.every() + var1));
         var2.setEvery(var3);
         this.send(2000 + var3);
      }
   }

   private void send(int var1) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, var1);
      }
   }

   private void setEntry(int var1, @Nullable String var2) {
      DestructorBlockEntity var3 = this.be();
      if (var3 != null) {
         var3.filter().set(var1, var2);
      }

      if (var2 == null) {
         this.send(DestructorMenu.ACTION_FILTER_CLEAR + var1);
      } else {
         Item var4 = ConstructorFilter.iconOf(var2);
         if (var4 != null) {
            this.send(DestructorMenu.filterItem(var1, var4));
         }
      }
   }

   private void cycleTag(int var1, int var2) {
      this.send(DestructorMenu.tagButton(var1, var2 > 0));
   }

   protected void renderBg(GuiGraphics var1, float var2, int var3, int var4) {
      SccGui.panel(var1, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(var1, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      this.stage(var1, this.be(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 44);
      SccGui.slotGrid(var1, this.leftPos + 8, this.topPos + 84, 9, 1);
      SccGui.inset(var1, this.leftPos + 7, this.topPos + 107 - 3, this.imageWidth - 14, 14);
      SccGui.slotsAround(var1, this.leftPos + 8, this.topPos + 122, 9, 3);
      SccGui.slotsAround(var1, this.leftPos + 8, this.topPos + 122 + 58, 9, 1);
   }

   private static boolean working(@Nullable DestructorBlockEntity var0) {
      return var0 != null && ("working".equals(var0.status()) || StarFx.active(var0));
   }

   private void stage(GuiGraphics var1, @Nullable DestructorBlockEntity var2, int var3, int var4, int var5, int var6) {
      int var7 = this.frameRgb();
      StarFx.stage(var1, var3, var4, var5, var6, var7, this.menu.pos().asLong());
      boolean var8 = working(var2);
      float var9 = StarFx.time();
      int var10 = this.leftPos + 14 + 8;
      int var11 = this.topPos + 32 + 8;
      StarFx.disc(var1, var10, var11, 13, -1072687582);
      StarFx.ring(var1, var10, var11, 13, StarFx.argb(var7, 0.35F));
      if (var8) {
         float var12 = var9 * 0.012F % 1.0F;
         StarFx.arc(var1, var10, var11, 13, var12, var12 + 0.3F, var7, 0.9F);
      }

      SccGui.slotAround(var1, this.leftPos + 14, this.topPos + 32);
      ItemStack var34 = ItemStack.EMPTY;
      if (var2 != null && !var2.filter().blacklist()) {
         for (int var13 = 0; var13 < 9 && var34.isEmpty(); var13++) {
            String var14 = var2.filter().entry(var13);
            Item var15 = var14 != null && !ConstructorFilter.denied(var14) ? ConstructorFilter.iconOf(var14) : null;
            if (var15 != null) {
               var34 = new ItemStack(var15);
            }
         }
      }

      if (var34.isEmpty()) {
         var34 = new ItemStack(Items.STONE);
      }

      int var35 = var3 + var5 / 2 + 6;
      int var36 = var4 + var6 / 2 - 1;
      int var37 = var36 + 16;
      int var16 = Math.max(20, var2 == null ? 20 : var2.every());
      long var17 = (long)(var9 / var16);
      float var19 = var8 ? var9 % var16 / var16 : 0.0F;
      StarFx.glow(var1, var35, var36, 24, var7, var8 ? 0.8F : 0.3F);
      var1.fill(var35 - 20, var37 + 1, var35 + 20, var37 + 3, -13879737);
      var1.fill(var35 - 20, var37 + 1, var35 + 20, var37 + 2, StarFx.argb(var7, 0.7F));
      boolean var20 = var19 < 0.5F;
      if (var8 && var20) {
         StarFx.pulseBeam(var1, var10 + 14, var11, var35 - 17, var36, var7, 0.9F, 0.08F, true);
      }

      float var21;
      if (!var8 || var19 < 0.5F) {
         var21 = 2.0F;
      } else if (var19 < 0.62F) {
         var21 = 2.0F * (1.0F - (var19 - 0.5F) / 0.12F);
      } else if (var19 < 0.82F) {
         var21 = 0.0F;
      } else {
         var21 = 2.0F * (var19 - 0.82F) / 0.18F;
      }

      float var22 = var8 && var19 > 0.3F && var19 < 0.5F ? (float)Math.sin(var9 * 2.7F) * 0.8F : 0.0F;
      if (var21 > 0.0F) {
         StarFx.itemAt(var1, var34, var35 + var22, var36, var21);
      } else {
         StarFx.corners(var1, var35 - 17, var36 - 17, 34, 34, 6, StarFx.argb(var7, 0.35F));
      }

      if (var8 && var19 < 0.5F) {
         Random var23 = new Random(this.menu.pos().asLong() ^ var17 * 31L);
         int var24 = (int)(var19 / 0.5F * 7.0F);

         for (int var25 = 0; var25 < var24; var25++) {
            int var26 = var35 - 12 + var23.nextInt(24);
            int var27 = var36 - 12 + var23.nextInt(24);
            int var28 = 4 + var23.nextInt(6);
            int var29 = var23.nextBoolean() ? 1 : -1;
            int var30 = var23.nextBoolean() ? 1 : -1;

            for (int var31 = 0; var31 < var28; var31++) {
               var1.fill(var26, var27, var26 + 1, var27 + 1, -1073741824);
               if (var23.nextBoolean()) {
                  var26 += var29;
               } else {
                  var27 += var30;
               }
            }
         }
      }

      if (var8 && var19 >= 0.5F && var19 < 0.9F) {
         float var38 = (var19 - 0.5F) / 0.4F;
         Random var40 = new Random(var17 * 7L + 3L);

         for (int var41 = 0; var41 < 22; var41++) {
            double var43 = var40.nextDouble() * Math.PI * 2.0;
            float var46 = 10.0F + var40.nextFloat() * 18.0F;
            int var48 = var35 + (int)Math.round(Math.cos(var43) * var46 * var38);
            int var49 = var36 + (int)Math.round(Math.sin(var43) * var46 * var38 * 0.8 + 10.0F * var38 * var38);
            boolean var50 = var41 % 3 == 0;
            int var32 = var50 ? 10129280 : (var41 % 3 == 1 ? 16777215 : var7);
            int var33 = var50 ? 2 : 1;
            var1.fill(var48, var49, var48 + var33, var49 + var33, StarFx.argb(var32, 1.0F - var38));
         }
      }

      long var39 = var2 == null ? 0L : var2.broken();
      String var42 = SccGui.shortNumber(var39);
      int var44 = var3 + var5 - 6;
      var1.pose().pushPose();
      var1.pose().translate(var44 - this.font.width(var42) * 1.5F, var4 + 9, 0.0F);
      var1.pose().scale(1.5F, 1.5F, 1.0F);
      var1.drawString(this.font, var42, 0, 0, 0xFF000000 | var7, false);
      var1.pose().popPose();
      String var45 = Component.translatable("scc.gui.destructor.broken").getString();
      int var47 = Math.min(this.font.width(var45), 40);
      SccGui.clipped(var1, this.font, var45, var44 - var47, var4 + 25, 40, -5984574);
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      super.sccRender(var1, var2, var3, var4);
      DestructorBlockEntity var5 = this.be();
      this.syncButtons(var5);
      this.syncTurn();
      SccGui.clipped(
         var1,
         this.font,
         Component.translatable("scc.gui.constructor.every", new Object[]{var5 == null ? 10 : var5.every()}).getString(),
         this.leftPos + 8,
         this.topPos + 66 + 3,
         this.imageWidth - 8 - 8 - 52,
         SccGui.TEXT
      );
      int var6 = this.topPos + 84;

      for (int var7 = 0; var7 < 9; var7++) {
         String var8 = var5 == null ? null : var5.filter().entry(var7);
         if (var8 != null) {
            Item var9 = ConstructorFilter.iconOf(var8);
            if (var9 != null) {
               int var10 = this.leftPos + 8 + var7 * 18;
               boolean var11 = ConstructorFilter.tagOf(var8) != null;
               if (var11) {
                  var1.setColor(1.0F, 1.0F, 1.0F, 0.75F);
               }

               var1.renderItem(new ItemStack(var9), var10 + 1, var6 + 1);
               var1.setColor(1.0F, 1.0F, 1.0F, 1.0F);
               if (var11) {
                  var1.pose().pushPose();
                  var1.pose().translate(0.0F, 0.0F, 232.0F);
                  var1.fill(var10 + 9, var6 + 9, var10 + 17, var6 + 17, SccGui.ITEM_SHADE);
                  var1.drawString(this.font, "#", var10 + 11, var6 + 10, SccGui.ACCENT, false);
                  var1.pose().popPose();
               }
            }
         }
      }

      String var12 = var5 != null && !var5.status().isEmpty() ? var5.status() : "idle";
      MutableComponent var13 = var12.equals("idle")
         ? Component.translatable("scc.gui.destructor.status.idle.facing", new Object[]{ConstructorTurn.side(this.facing())})
         : Component.translatable("scc.gui.destructor.status." + var12);
      StarFx.statusDot(var1, this.leftPos + 10, this.topPos + 107 + 1, colourOf(var12) & 16777215, "working".equals(var12));
      SccGui.clipped(var1, this.font, var13.getString(), this.leftPos + 19, this.topPos + 107, this.imageWidth - 27, colourOf(var12));
      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);
      if (!SccButton.renderTooltips(this.buttons, var1, this.font, var2, var3)) {
         int var14 = this.slotAt(var2, var3);
         if (var14 >= 0) {
            SccGui.tooltip(var1, this.font, this.slotLines(var5 == null ? null : var5.filter().entry(var14)), var2, var3);
         } else if (this.overTool(var2, var3) && (var5 == null || var5.tool().isEmpty()) && this.menu.getCarried().isEmpty()) {
            SccGui.tooltip(var1, this.font, Component.translatable("scc.gui.destructor.tool.tip"), var2, var3);
         } else {
            this.renderTooltip(var1, var2, var3);
         }
      }
   }

   private List<Component> slotLines(@Nullable String var1) {
      ArrayList<Component> var2 = new ArrayList<>(3);
      if (var1 == null) {
         var2.add(Component.translatable("scc.gui.destructor.slot.tip"));
         return var2;
      }

      String var3 = ConstructorFilter.tagOf(var1);
      Item var4 = ConstructorFilter.iconOf(var1);
      if (var3 != null) {
         var2.add(Component.literal("#" + var3).withStyle(ChatFormatting.AQUA));
      } else if (var4 != null) {
         var2.add(new ItemStack(var4).getHoverName());
      }

      if (var4 != null) {
         var2.add(Component.translatable("scc.gui.connector.filter.scroll").withStyle(ChatFormatting.DARK_GRAY));
      }

      var2.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
      return var2;
   }

   private static int colourOf(String var0) {
      return switch (var0) {
         case "working" -> SccGui.GOOD;
         case "full", "tool", "protected", "offline" -> SccGui.BAD;
         case "spent", "redstone", "inventory", "unbreakable", "own" -> SccGui.WARN;
         default -> SccGui.MUTED;
      };
   }

   private boolean overTool(double var1, double var3) {
      int var5 = this.leftPos + 14;
      int var6 = this.topPos + 32;
      return var1 >= var5 - 1 && var1 < var5 + 17 && var3 >= var6 - 1 && var3 < var6 + 17;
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

      int var8 = this.slotAt(var1, var3);
      if (var8 < 0) {
         return super.sccMouseClicked(var1, var3, var5);
      }

      if (var5 == 1) {
         this.setEntry(var8, null);
         return true;
      }

      ItemStack var9 = this.menu.getCarried();
      if (!var9.isEmpty()) {
         this.setEntry(var8, ConstructorFilter.itemEntry(var9.getItem()));
      }

      return true;
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      int var9 = this.slotAt(var1, var3);
      if (var9 >= 0) {
         this.cycleTag(var9, var7 < 0.0 ? 1 : -1);
         return true;
      } else {
         return super.sccMouseScrolled(var1, var3, var5, var7);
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
