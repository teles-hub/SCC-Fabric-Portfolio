package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Craft report panel, ported from SCC 1.6.5 {@code client.screen.ReportScreen}.
 *
 * <p>The only platform adaptation is {@code TerminalStock}: the original
 * imported it from {@code de.scc.calculator.client}, the port keeps it in this
 * package. Everything else is the original layout, colours, scroll, clipboard
 * copy, tooltips and interactions on top of the port's {@code CraftSim.Row}/
 * {@code CraftSim.report}/{@code CraftSim.diagnose}.</p>
 */
public class ReportScreen extends SccPanelScreen {
   @Nullable
   private final Screen parent;
   private final String heading;
   private final StackKey subject;
   private final List<CraftSim.Row> rows;
   private final List<SccButton> buttons = new ArrayList<>();
   private int scroll;
   private boolean copied;
   private static final int LINE = 10;
   private static final int ICON = 18;
   private static final int INDENT = 10;
   private static final int TOP_PAD = 20;
   private static final int BOTTOM_PAD = 26;
   private static final int TEXT_LEFT = 8;

   public ReportScreen(@Nullable Screen var1, StackKey var2, List<CraftSim.Row> var3) {
      super(Component.literal(RecipeUtil.nameOf(var2)));
      this.parent = var1;
      this.subject = var2;
      this.heading = RecipeUtil.nameOf(var2);
      this.rows = List.copyOf(var3);
   }

   @Nullable
   public Screen parentScreen() {
      return this.parent;
   }

   public static void open(@Nullable Screen var0, StackKey var1, Map<StackKey, Long> var2) {
      Minecraft.getInstance().setScreen(new ReportScreen(var0, var1, CraftSim.report(var1, var2)));
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 440);
      this.panelH = Math.min(this.height - 20, 280);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      this.buttons.add(new SccButton(Component.translatable("scc.gui.report.copy").getString(), () -> {
         if (this.minecraft != null) {
            this.minecraft.keyboardHandler.setClipboard(String.join("\n", CraftSim.diagnose(this.subject, TerminalStockOrEmpty())));
         }

         this.copied = true;
      }).bounds(this.left + 6, this.top + this.panelH - 20, 90, 15).icon("copy").tooltip(Component.translatable("scc.gui.report.copy.tip").getString()));
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15)
               .icon("close")
         );
   }

   private static Map<StackKey, Long> TerminalStockOrEmpty() {
      try {
         return TerminalStock.current();
      } catch (Throwable var1) {
         return Map.of();
      }
   }

   private int colorOf(CraftSim.Tone var1) {
      return switch (var1) {
         case TITLE -> SccGui.TEXT;
         case MUTED -> SccGui.MUTED;
         case GOOD -> SccGui.GOOD;
         case BAD -> SccGui.BAD;
         case WARN -> SccGui.WARN;
         case ACCENT -> SccGui.ACCENT;
         default -> SccGui.TEXT;
      };
   }

   private int perRow(int var1) {
      return Math.max(1, (this.panelW - 8 - var1 * 10 - 14) / 18);
   }

   private int heightOf(CraftSim.Row var1) {
      if (!var1.icons().isEmpty()) {
         int var2 = this.perRow(var1.indent());
         int var3 = (var1.icons().size() + var2 - 1) / var2;
         return var3 * 18 + 2;
      } else {
         return var1.icon() != null ? 18 : 10;
      }
   }

   private int totalHeight() {
      int var1 = 0;

      for (CraftSim.Row var3 : this.rows) {
         var1 += this.heightOf(var3);
      }

      return var1;
   }

   private int viewHeight() {
      return this.panelH - 20 - 26;
   }

   private int maxScroll() {
      return Math.max(0, this.totalHeight() - this.viewHeight());
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(var1, this.left + 1, this.top + 1, this.panelW - 2, 14);
      var1.drawString(this.font, this.font.plainSubstrByWidth(this.heading, this.panelW - 12), this.left + 6, this.top + 4, SccGui.ACCENT, false);
      int var5 = this.top + 20;
      int var6 = this.top + this.panelH - 26;
      var1.enableScissor(this.left + 2, var5, this.left + this.panelW - 2, var6);
      StackKey var7 = null;
      int var8 = var5 - this.scroll;

      for (CraftSim.Row var10 : this.rows) {
         int var11 = this.heightOf(var10);
         if (var8 + var11 >= var5 - 20 && var8 <= var6 + 20) {
            StackKey var12 = this.drawRow(var1, var10, var8, var2, var3, var5, var6);
            if (var12 != null) {
               var7 = var12;
            }
         }

         var8 += var11;
      }

      var1.disableScissor();
      if (this.maxScroll() > 0) {
         int var13 = var6 - var5;
         int var15 = Math.max(12, var13 * this.viewHeight() / Math.max(1, this.totalHeight()));
         int var17 = var5 + (var13 - var15) * this.scroll / this.maxScroll();
         var1.fill(this.left + this.panelW - 5, var5, this.left + this.panelW - 3, var6, SccGui.SCROLL_THUMB);
         var1.fill(this.left + this.panelW - 5, var17, this.left + this.panelW - 3, var17 + var15, SccGui.BORDER);
      }

      if (this.copied) {
         var1.drawString(
            this.font, Component.translatable("scc.gui.report.copied").getString(), this.left + 100, this.top + this.panelH - 17, SccGui.GOOD, false
         );
      }

      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);

      for (SccButton var16 : this.buttons) {
         if (var16.tooltip != null && var16.isOver(var2, var3)) {
            SccGui.tooltip(var1, this.font, var16.tooltip, var2, var3);
         }
      }

      if (var7 != null) {
         var1.renderTooltip(this.font, SccGui.itemTooltip(this.minecraft, var7.display()), SccGui.tooltipImage(var7.display()), var2, var3);
      }
   }

   @Nullable
   private StackKey drawRow(GuiGraphics var1, CraftSim.Row var2, int var3, int var4, int var5, int var6, int var7) {
      int var8 = this.left + 8 + var2.indent() * 10;
      StackKey var9 = null;
      if (!var2.icons().isEmpty()) {
         int var14 = this.perRow(var2.indent());

         for (int var15 = 0; var15 < var2.icons().size(); var15++) {
            int var16 = var8 + var15 % var14 * 18;
            int var13 = var3 + var15 / var14 * 18;
            SccGui.slot(var1, var16, var13);
            var1.renderItem(var2.icons().get(var15).display(), var16 + 1, var13 + 1);
            if (inside(var4, var5, var16, var13, 18, 18, var6, var7)) {
               var9 = var2.icons().get(var15);
            }
         }

         return var9;
      } else {
         int var10 = var8;
         if (var2.icon() != null) {
            SccGui.slot(var1, var8, var3);
            var1.renderItem(var2.icon().display(), var8 + 1, var3 + 1);
            if (inside(var4, var5, var8, var3, 18, 18, var6, var7)) {
               var9 = var2.icon();
            }

            var10 += 22;
         }

         int var11 = this.colorOf(var2.tone());
         int var12 = var2.icon() != null ? var3 + 5 : var3;
         var1.drawString(this.font, this.font.plainSubstrByWidth(var2.text(), this.left + this.panelW - 10 - var10), var10, var12, var11, false);
         return var9;
      }
   }

   private static boolean inside(int var0, int var1, int var2, int var3, int var4, int var5, int var6, int var7) {
      return var0 >= var2 && var0 < var2 + var4 && var1 >= var3 && var1 < var3 + var5 && var1 >= var6 && var1 < var7;
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)Math.signum(var7) * 16));
      return true;
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      for (SccButton var7 : this.buttons) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      return super.sccMouseClicked(var1, var3, var5);
   }

   public void onClose() {
      if (this.minecraft != null) {
         this.minecraft.setScreen(this.parent);
      } else {
         super.onClose();
      }
   }

   public boolean isPauseScreen() {
      return false;
   }
}
