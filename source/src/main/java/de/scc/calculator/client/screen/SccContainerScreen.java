package de.scc.calculator.client.screen;

import de.scc.calculator.client.SccFonts;
import de.scc.calculator.client.UiHooks;
import de.scc.calculator.network.ModuleSlots;
import de.scc.calculator.network.SccTier;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;

public abstract class SccContainerScreen<T extends AbstractContainerMenu> extends AbstractContainerScreen<T> implements ViewerAreas.Extra {
   protected static final int GRAB_H = 15;
   private static final int SNAP = 7;
   private boolean dragging;
   private double grabX;
   private double grabY;
   private long openedAt;
   protected static final int RAIL_BTN = 16;
   protected static final int RAIL_STEP = 18;
   protected static final int RAIL_W = 22;
   protected static final int RAIL_GAP = 2;
   private final List<SccButton> railButtons = new ArrayList<>();
   private static final int PIN = 13;
   protected static final int PIN_RESERVE = 17;
   protected static final int GRIP = 6;
   private boolean sizing;
   private double sizeFromX;
   private double sizeFromY;
   private int sizeFrom;
   private int sizeWant;

   protected SccContainerScreen(T var1, Inventory var2, Component var3) {
      super(var1, var2, var3);
   }

   protected SccContainerScreen(T var1, Inventory var2, Component var3, int var4, int var5) {
      super(var1, var2, var3);
      this.imageWidth = var4;
      this.imageHeight = var5;
   }

   protected String windowKey() {
      return this.getClass().getSimpleName();
   }

   public float sccScale() {
      return 1.0F;
   }

   protected int scaledW() {
      return this.imageWidth;
   }

   protected int scaledH() {
      return this.imageHeight;
   }

   protected boolean ownGrip() {
      return false;
   }

   protected double vx(double var1) {
      return var1;
   }

   protected double vy(double var1) {
      return var1;
   }

   public int screenX(int var1) {
      return var1;
   }

   public int screenY(int var1) {
      return var1;
   }

   protected void renderLabels(GuiGraphics var1, int var2, int var3) {
      this.drawTitle(var1);
   }

   protected void drawTitle(GuiGraphics var1) {
      String var2 = this.title.getString();
      int var3 = this.imageWidth - this.titleLabelX * 2;
      String var4 = this.starFrame() ? this.frameBadge() : null;
      if (var4 != null && !var4.isEmpty()) {
         var3 -= this.font.width(var4) + 6;
      }

      int var5 = this.font.width(var2);
      if (var5 <= var3) {
         var1.drawString(this.font, var2, this.titleLabelX, this.titleLabelY, SccGui.ACCENT, false);
      } else {
         float var6 = Math.max(0.7F, (float)var3 / var5);
         int var7 = (int)(var3 / var6);
         if (this.font.width(var2) > var7) {
            var2 = this.font.plainSubstrByWidth(var2, var7 - this.font.width("...")) + "...";
         }

         var1.pose().pushPose();
         var1.pose().translate(this.titleLabelX, this.titleLabelY + 9.0F * (1.0F - var6), 0.0F);
         var1.pose().scale(var6, var6, 1.0F);
         var1.drawString(this.font, var2, 0, 0, SccGui.ACCENT, false);
         var1.pose().popPose();
      }
   }

   protected void init() {
      this.font = SccFonts.font();
      super.init();
      this.railButtons.clear();
      if (this.inventoryLabelY == 72 && this.imageHeight != 166) {
         this.inventoryLabelY = this.imageHeight - 94;
      }

      this.openedAt = Util.getMillis();
      this.leftPos = this.clampX(this.leftPos);
      this.topPos = this.clampY(this.topPos);
      if (SccWindows.pinned(this.windowKey())) {
         int[] var1 = SccWindows.offset(this.windowKey());
         if (var1[0] != 0 || var1[1] != 0) {
            this.leftPos = this.clampX(this.leftPos + var1[0]);
            this.topPos = this.clampY(this.topPos + var1[1]);
         }
      }
   }

   protected int leftGutter() {
      return this.hasRail() ? 24 : 0;
   }

   protected boolean hasRail() {
      return false;
   }

   protected boolean starFrame() {
      return this.getClass().getName().startsWith("de.scc.calculator.");
   }

   protected int frameRgb() {
      return SccGui.ACCENT & 16777215;
   }

   protected String frameBadge() {
      return null;
   }

   protected static int tierRgb(SccTier var0) {
      return var0 == SccTier.BASIC ? 14722618 : var0.color() & 16777215;
   }

   protected static String tierName(SccTier var0) {
      return Component.translatable("scc.tier." + var0.getSerializedName()).getString();
   }

   protected int railLeft() {
      return this.leftPos - 2 - 22;
   }

   protected SccButton rail(SccButton var1) {
      var1.bounds(this.railLeft() + 3, this.topPos + 3 + this.railButtons.size() * 18, 16, 16);
      this.railButtons.add(var1);
      return var1;
   }

   protected void clearRail() {
      this.railButtons.clear();
   }

   protected void railGap() {
      this.railButtons.add(null);
   }

   private int railHeight() {
      int var1 = this.railButtons.size();

      while (var1 > 0 && this.railButtons.get(var1 - 1) == null) {
         var1--;
      }

      return var1 == 0 ? 0 : var1 * 18 + 4;
   }

   public void renderBackground(GuiGraphics var1, int var2, int var3, float var4) {
      super.renderBackground(var1, var2, var3, var4);
      if (this.starFrame()) {
         int var5 = this.frameRgb();
         StarFx.frame(var1, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, var5);
         StarFx.badge(var1, this.font, this.frameBadge(), this.leftPos + this.imageWidth - 8, this.topPos + 4, var5);
      }

      int var6 = this.railHeight();
      if (var6 > 0) {
         SccGui.rail(var1, this.railLeft(), this.topPos, 22, var6);
      }
   }

   @Override
   public List<Rect2i> sccExtraAreas() {
      ArrayList var1 = new ArrayList(4);
      int var2 = this.railHeight();
      if (var2 > 0) {
         var1.add(new Rect2i(this.railLeft(), this.topPos, 22, var2));
      }

      this.sccPopupAreas(var1);
      return var1;
   }

   protected void sccPopupAreas(List<Rect2i> var1) {
   }

   private int clampX(int var1) {
      int var2 = Math.min(this.leftGutter(), Math.max(0, this.width - this.imageWidth));
      int var3 = Math.max(var2, this.width - this.imageWidth);
      return Math.max(var2, Math.min(var3, var1));
   }

   private int clampY(int var1) {
      int var2 = Math.max(0, this.height - this.imageHeight);
      return Math.max(0, Math.min(var2, var1));
   }

   protected boolean overHeader(double var1, double var3) {
      return var1 >= this.leftPos && var1 < this.leftPos + this.imageWidth && var3 >= this.topPos && var3 < this.topPos + 15;
   }

   protected int pinX() {
      return this.leftPos + this.imageWidth - 13 - 2;
   }

   protected int pinY() {
      return this.topPos + 1;
   }

   private boolean overPin(double var1, double var3) {
      return var1 >= this.pinX() && var1 < this.pinX() + 13 && var3 >= this.pinY() && var3 < this.pinY() + 13;
   }

   private void togglePin() {
      SccButton.clickSound();
      String var1 = this.windowKey();
      SccWindows.pin(var1, !SccWindows.pinned(var1));
      SccWindows.commit();
      this.rebuildWidgets();
   }

   protected int gripX() {
      return this.leftPos + this.imageWidth - 6;
   }

   protected int gripY() {
      return this.topPos + this.imageHeight - 6;
   }

   protected boolean overGrip(double var1, double var3) {
      return var1 >= this.gripX() && var1 < this.gripX() + 6 && var3 >= this.gripY() && var3 < this.gripY() + 6;
   }

   public int wantedGuiScale() {
      return SccGuiScale.wanted(SccWindows.guiScale(this.windowKey()), this.imageWidth, this.imageHeight);
   }

   protected void beginSizing(double var1, double var3) {
      this.sizing = true;
      this.sizeFromX = var1;
      this.sizeFromY = var3;
      this.sizeFrom = SccGuiScale.current();
      this.sizeWant = this.sizeFrom;
   }

   private void sizeTo(double var1, double var3) {
      double var5 = (var1 - this.sizeFromX + (var3 - this.sizeFromY)) / 2.0;
      this.sizeWant = SccGuiScale.clamp(this.sizeFrom + (int)Math.round(var5 / 50.0));
   }

   private void endSizing() {
      this.sizing = false;
      if (this.sizeWant != SccGuiScale.current()) {
         SccButton.clickSound();
         SccWindows.guiScale(this.windowKey(), this.sizeWant);
         SccWindows.commit();
      }
   }

   protected void renderSizeGrip(GuiGraphics var1, int var2, int var3) {
      boolean var4 = this.sizing || this.hoveredSlot == null && this.overGrip(var2, var3);
      this.renderGripDots(var1, var2, var3, var4 ? SccGui.ACCENT : SccGui.BORDER);
      if (var4) {
         if (this.sizing) {
            float var5 = (float)this.sizeWant / Math.max(1, SccGuiScale.current());
            this.renderSizePreview(
               var1, this.leftPos, this.topPos, Math.round(this.imageWidth * var5), Math.round(this.imageHeight * var5), "x" + this.sizeWant
            );
         } else {
            SccGui.tooltip(var1, this.font, Component.translatable("scc.gui.window.size", new Object[]{SccGuiScale.current(), SccGuiScale.max()}), var2, var3);
         }
      }
   }

   protected void renderSizePreview(GuiGraphics var1, int var2, int var3, int var4, int var5, String var6) {
      int var7 = SccGui.ACCENT;
      var1.fill(var2, var3, var2 + var4, var3 + 1, var7);
      var1.fill(var2, var3 + var5 - 1, var2 + var4, var3 + var5, var7);
      var1.fill(var2, var3, var2 + 1, var3 + var5, var7);
      var1.fill(var2 + var4 - 1, var3, var2 + var4, var3 + var5, var7);
      if (var6 != null && !var6.isEmpty()) {
         int var8 = this.font.width(var6);
         var1.fill(var2 + var4 - var8 - 7, var3 + var5 - 13, var2 + var4 - 2, var3 + var5 - 2, SccGui.PLATE_BG);
         var1.drawString(this.font, var6, var2 + var4 - var8 - 4, var3 + var5 - 11, var7, false);
      }
   }

   protected void renderGripDots(GuiGraphics var1, int var2, int var3, int var4) {
      for (int var5 = 0; var5 < 2; var5++) {
         for (int var6 = 0; var6 <= var5; var6++) {
            int var7 = this.gripX() + 6 - 2 - var6 * 3;
            int var8 = this.gripY() + 6 - 2 - (var5 - var6) * 3;
            var1.fill(var7, var8, var7 + 2, var8 + 2, var4);
         }
      }
   }

   public final void render(GuiGraphics var1, int var2, int var3, float var4) {
      SccGui.resetBatch();
      if (UiHooks.hoverX >= 0) {
         var2 = UiHooks.hoverX;
         var3 = UiHooks.hoverY;
      }

      boolean var5 = ModuleSlotClient.busy(this);
      this.sccRender(var1, var5 ? -10000 : var2, var5 ? -10000 : var3, var4);
      boolean var6 = var5 || this.modalOpen();
      this.renderChrome(var1, var6 ? -10000 : var2, var6 ? -10000 : var3);
      if (ViewerAreas.dragScreen == this) {
         SccGui.dropTargets(var1, ViewerAreas.dragTargets, var2, var3);
      }

      if (this.menu instanceof ModuleSlots.Menu) {
         int var7 = this.moduleSlotUnder(var2, var3);
         ModuleSlotClient.render(this, this.menu, var1, var2, var3, var7, this.ownModuleTip(var7));
      }

      WindowFade.render(var1, this.openedAt, this.leftPos, this.topPos, this.imageWidth, this.imageHeight + this.inventoryOverhang());
      int var8 = this.railHeight();
      if (var8 > 0) {
         WindowFade.render(var1, this.openedAt, this.railLeft(), this.topPos, 22, var8);
      }
   }

   protected int inventoryOverhang() {
      return 0;
   }

   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      super.render(var1, var2, var3, var4);
   }

   private void renderChrome(GuiGraphics var1, int var2, int var3) {
      if (this.dragging || this.overHeader(var2, var3)) {
         var1.fill(
            this.leftPos + 1, this.topPos + 1, this.leftPos + this.imageWidth - 1, this.topPos + 15 - 1, this.dragging ? SccGui.ROW_HOVER : SccGui.ROW_ALT
         );
      }

      this.renderPin(var1, var2, var3);
      if (!this.ownGrip()) {
         this.renderSizeGrip(var1, var2, var3);
      }
   }

   protected void renderPin(GuiGraphics var1, int var2, int var3) {
      boolean var4 = SccWindows.pinned(this.windowKey());
      boolean var5 = this.overPin(var2, var3);
      if (var4 || this.dragging || this.overHeader(var2, var3)) {
         if (var5) {
            var1.fill(this.pinX() - 1, this.pinY() - 1, this.pinX() + 13 + 1, this.pinY() + 13 + 1, SccGui.ROW_HOVER);
         }

         int var6 = var4 ? SccGui.ACCENT : (var5 ? SccGui.TEXT : SccGui.MUTED);
         SccGui.glyph(var1, "pin_big", this.pinX(), this.pinY(), 13, 13, var6);
         if (var5) {
            SccGui.tooltip(var1, this.font, Component.translatable(var4 ? "scc.gui.window.unpin" : "scc.gui.window.pin"), var2, var3);
         }
      }
   }

   public final boolean mouseClicked(double var1, double var3, int var5) {
      return this.menu instanceof ModuleSlots.Menu && ModuleSlotClient.mouseClicked(this, this.menu, this.moduleSlotUnder(var1, var3), var1, var3, var5)
         ? true
         : this.sccMouseClicked(var1, var3, var5);
   }

   protected int moduleVirtualAt(double var1, double var3) {
      return Integer.MIN_VALUE;
   }

   protected boolean ownModuleTip(int var1) {
      return false;
   }

   protected int moduleSlotUnder(double var1, double var3) {
      return ModuleSlotClient.slotUnder(this.menu, this.hoveredSlot, this.moduleVirtualAt(var1, var3));
   }

   public boolean keyPressed(int var1, int var2, int var3) {
      return ModuleSlotClient.keyPressed(this, var1, var2, var3) ? true : super.keyPressed(var1, var2, var3);
   }

   public boolean charTyped(char var1, int var2) {
      return ModuleSlotClient.charTyped(this, var1, var2) ? true : super.charTyped(var1, var2);
   }

   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      if (var5 == 0 && this.overPin(var1, var3)) {
         this.togglePin();
         return true;
      }

      if (!this.ownGrip() && var5 == 0 && this.hoveredSlot == null && this.overGrip(var1, var3)) {
         this.beginSizing(var1, var3);
         return true;
      }

      if (this.overHeader(var1, var3)) {
         if (var5 == 1) {
            SccButton.clickSound();
            SccWindows.reset(this.windowKey());
            SccWindows.commit();
            this.rebuildWidgets();
            return true;
         }

         if (var5 == 0) {
            this.dragging = true;
            this.grabX = var1 - this.leftPos;
            this.grabY = var3 - this.topPos;
            return true;
         }
      }

      return super.mouseClicked(var1, var3, var5);
   }

   public final boolean mouseDragged(double var1, double var3, int var5, double var6, double var8) {
      return ModuleSlotClient.mouseDragged(this, var1, var3, var5, var6, var8) ? true : this.sccMouseDragged(var1, var3, var5, var6, var8);
   }

   protected boolean sccMouseDragged(double var1, double var3, int var5, double var6, double var8) {
      if (this.sizing && var5 == 0) {
         this.sizeTo(var1, var3);
         return true;
      } else if (this.dragging && var5 == 0) {
         this.moveTo(var1 - this.grabX, var3 - this.grabY);
         return true;
      } else {
         return super.mouseDragged(var1, var3, var5, var6, var8);
      }
   }

   public final boolean mouseReleased(double var1, double var3, int var5) {
      return ModuleSlotClient.mouseReleased(this, var1, var3, var5) ? true : this.sccMouseReleased(var1, var3, var5);
   }

   protected boolean modalOpen() {
      return false;
   }

   protected boolean sccMouseReleased(double var1, double var3, int var5) {
      if (this.sizing && var5 == 0) {
         this.endSizing();
         return true;
      } else if (this.dragging && var5 == 0) {
         this.dragging = false;
         SccWindows.commit();
         return true;
      } else {
         return super.mouseReleased(var1, var3, var5);
      }
   }

   public final boolean mouseScrolled(double var1, double var3, double var5, double var7) {
      return ModuleSlotClient.mouseScrolled(this, var1, var3, var7) ? true : this.sccMouseScrolled(var1, var3, var5, var7);
   }

   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      return super.mouseScrolled(var1, var3, var5, var7);
   }

   private static int snap(int var0, int var1, int var2) {
      if (Math.abs(var0 - var1) <= 7) {
         return var1;
      } else if (var0 <= 7) {
         return 0;
      } else {
         return var0 >= var2 - 7 ? var2 : var0;
      }
   }

   private void moveTo(double var1, double var3) {
      int var5 = (this.width - this.imageWidth) / 2;
      int var6 = (this.height - this.imageHeight) / 2;
      int var7 = this.clampX(snap((int)Math.round(var1), var5, Math.max(0, this.width - this.imageWidth)));
      int var8 = this.clampY(snap((int)Math.round(var3), var6, Math.max(0, this.height - this.imageHeight)));
      int[] var9 = SccWindows.offset(this.windowKey());
      if (var9[0] != var7 - var5 || var9[1] != var8 - var6 || !SccWindows.pinned(this.windowKey())) {
         SccWindows.set(this.windowKey(), var7 - var5, var8 - var6);
         SccWindows.pin(this.windowKey(), true);
         this.rebuildWidgets();
      }
   }
}
