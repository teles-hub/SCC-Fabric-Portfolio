package de.scc.calculator.client.guide;

import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.client.SccFonts;
import de.scc.calculator.client.screen.LogicEditorScreen;
import de.scc.calculator.client.screen.LogicPreview;
import de.scc.calculator.client.screen.SccButton;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.LogicTemplates;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 in-game guide screen.
 *
 * <p>Panel geometry, sidebar paging, content scrolling, table column
 * distribution, recipe grids, chapter links, keyboard/mouse navigation and
 * tooltips mirror the original.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>{@code LogicEditorScreen}/{@code LogicPreview}/{@code LogicTemplates}
 *    are ported, so {@link Guide.Kind#PLAN} parts draw their template preview
 *    like the original (GuideScreen.java:379-384).</li>
 *    <li>{@code StarForgeBlock}/{@code SccRegistry.STAR_FORGE} are not ported
 *    (original GuideScreen.java:11,432), so star-forging recipes are not drawn;
 *    {@link GuideRecipes} only returns vanilla crafting recipes.</li>
 * </ul>
 */
public class GuideScreen extends Screen {
   private static final int WANT_W = 352;
   private static final int WANT_H = 220;
   private static final int HEADER = 15;
   private static final int SIDE_W = 118;
   private static final int SIDE_ROW = 15;
   private static final int LINE = 10;
   private static final int ICON = 18;
   @Nullable
   private final Screen parent;
   private int left;
   private int top;
   private int panelW;
   private int panelH;
   private int chapter;
   private int scroll;
   @Nullable
   private String pendingHead;
   private int sideScroll;
   @Nullable
   private int[][] cols;
   private int colsChapter = -1;
   private int colsWidth = -1;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<GuideScreen.Hot> hots = new ArrayList<>();
   private static final int GRID_H = 60;
   private static final int PLAN_H = 110;
   private static final int FORGE_H = 24;

   public GuideScreen(@Nullable Screen var1) {
      super(Component.translatable("scc.guide.title"));
      this.parent = var1;
   }

   public GuideScreen at(String var1) {
      List<Guide.Chapter> var2 = Guide.chapters();

      for (int var3 = 0; var3 < var2.size(); var3++) {
         if (var2.get(var3).id().equals(var1)) {
            this.chapter = var3;
         }
      }

      return this;
   }

   public GuideScreen at(String var1, @Nullable String var2) {
      this.at(var1);
      this.pendingHead = var2 != null && !var2.isEmpty() ? var2 : null;
      return this;
   }

   private void scrollToHead(String var1) {
      String var2 = "." + var1;
      int var3 = this.contentWidth();
      int var4 = 0;

      for (Guide.Part var6 : this.chapters().get(this.chapter).parts()) {
         if (var6.kind() == Guide.Kind.HEAD && var6.key().endsWith(var2)) {
            this.scroll = Math.min(var4, this.maxScroll());
            return;
         }

         var4 += this.heightOf(var6, var3);
      }
   }

   @Override
   protected void init() {
      this.font = SccFonts.font();
      this.panelW = Math.min(this.width - 12, 352);
      this.panelH = Math.min(this.height - 12, 220);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.buttons.clear();
      this.buttons
         .add(
            new SccButton("<", () -> this.go(-1))
               .bounds(this.left + this.panelW - 46, this.top + this.panelH - 17, 18, 13)
               .icon("arrow_left")
               .tooltip(Component.translatable("scc.guide.prev").getString())
         );
      this.buttons
         .add(
            new SccButton(">", () -> this.go(1))
               .bounds(this.left + this.panelW - 26, this.top + this.panelH - 17, 18, 13)
               .icon("arrow_right")
               .tooltip(Component.translatable("scc.guide.next").getString())
         );
      if (this.pendingHead != null) {
         this.scrollToHead(this.pendingHead);
         this.pendingHead = null;
      }
   }

   private List<Guide.Chapter> chapters() {
      return Guide.chapters();
   }

   private void go(int var1) {
      int var2 = this.chapters().size();
      this.select((this.chapter + var1 % var2 + var2) % var2);
   }

   private void select(int var1) {
      this.chapter = var1;
      this.scroll = 0;
      int var2 = this.sideRows();
      if (this.chapter < this.sideScroll) {
         this.sideScroll = this.chapter;
      }

      if (this.chapter >= this.sideScroll + var2) {
         this.sideScroll = this.chapter - var2 + 1;
      }
   }

   private int sideRows() {
      return (this.panelH - 15 - 6) / 15;
   }

   private int contentLeft() {
      return this.left + 118 + 10;
   }

   private int contentTop() {
      return this.top + 15 + 5;
   }

   private int contentWidth() {
      return this.panelW - 118 - 24;
   }

   private int contentHeight() {
      return this.panelH - 15 - 26;
   }

   private int heightOf(Guide.Part var1, int var2) {
      return switch (var1.kind()) {
         case HEAD -> 15;
         case TEXT -> this.font.split(var1.text(), var2).size() * 10 + 3;
         case BULLET -> this.font.split(var1.text(), var2 - 8).size() * 10 + 2;
         case NOTE -> this.font.split(var1.text(), var2 - 10).size() * 10 + 8;
         case ITEM -> Math.max(20, 10 + this.font.split(var1.text(), var2 - 18 - 4).size() * 10) + 5;
         case HEADROW -> 13;
         case ROW -> 11;
         case GAP -> 6;
         case RECIPE -> {
            GuideRecipes.Shown var3 = GuideRecipes.of(var1.icon());
            yield var3 == null ? 0 : 60;
         }
         case LINK -> 13;
         case PLAN -> 126;
      };
   }

   private int totalHeight() {
      int var1 = this.contentWidth();
      int var2 = 0;

      for (Guide.Part var4 : this.chapters().get(this.chapter).parts()) {
         var2 += this.heightOf(var4, var1);
      }

      return var2;
   }

   private int maxScroll() {
      return Math.max(0, this.totalHeight() - this.contentHeight());
   }

   private int[][] tableColumns(List<Guide.Part> var1, int var2) {
      if (this.chapter == this.colsChapter && var2 == this.colsWidth && this.cols != null) {
         return this.cols;
      }

      int[][] var3 = new int[var1.size()][];
      int var4 = 0;

      while (var4 < var1.size()) {
         if (!isRow(var1.get(var4))) {
            var4++;
         } else {
            int var5 = var4;
            int var6 = 0;

            while (var5 < var1.size() && isRow(var1.get(var5))) {
               var6 = Math.max(var6, var1.get(var5).cells().size());
               var5++;
            }

            int[] var7 = new int[Math.max(1, var6)];

            for (int var8 = var4; var8 < var5; var8++) {
               List<String> var9 = var1.get(var8).cells();

               for (int var10 = 0; var10 < var9.size(); var10++) {
                  var7[var10] = Math.max(var7[var10], this.font.width(cell(var9.get(var10))) + 8);
               }
            }

            int var13 = 0;

            for (int var12 : var7) {
               var13 += var12;
            }

            if (var13 < var2) {
               int var15 = (var2 - var13) / var7.length;

               for (int var19 = 0; var19 < var7.length; var19++) {
                  var7[var19] += var15;
               }
            } else if (var13 > var2 && var13 > 0) {
               for (int var16 = 0; var16 < var7.length; var16++) {
                  var7[var16] = var7[var16] * var2 / var13;
               }
            }

            for (int var17 = var4; var17 < var5; var17++) {
               var3[var17] = var7;
            }

            var4 = var5;
         }
      }

      this.colsChapter = this.chapter;
      this.colsWidth = var2;
      this.cols = var3;
      return var3;
   }

   private static boolean isRow(Guide.Part var0) {
      return var0.kind() == Guide.Kind.HEADROW || var0.kind() == Guide.Kind.ROW;
   }

   @Override
   public void render(GuiGraphics var1, int var2, int var3, float var4) {
      this.renderBackground(var1, var2, var3, var4);
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      SccGui.header(var1, this.left + 1, this.top + 1, this.panelW - 2, 14);
      Guide.Chapter var5 = this.chapters().get(this.chapter);
      var1.drawString(this.font, Component.translatable("scc.guide.title").getString(), this.left + 6, this.top + 4, SccGui.ACCENT, false);
      SccGui.rightAligned(var1, this.font, var5.title().getString(), this.left + this.panelW - 6, this.top + 4, SccGui.MUTED);
      this.drawSidebar(var1, var2, var3);
      var1.fill(this.left + 118 + 5, this.top + 15 + 2, this.left + 118 + 6, this.top + this.panelH - 4, SccGui.BORDER);
      ItemStack var6 = this.drawContent(var1, var5, var2, var3);
      this.drawScrollbar(var1);
      String var7 = this.chapter + 1 + " / " + this.chapters().size();
      var1.drawString(this.font, var7, this.contentLeft(), this.top + this.panelH - 14, SccGui.MUTED, false);
      SccButton.renderAll(this.buttons, var1, this.font, var2, var3);

      for (SccButton var9 : this.buttons) {
         if (var9.tooltip != null && var9.isOver(var2, var3)) {
            SccGui.tooltip(var1, this.font, Component.literal(var9.tooltip), var2, var3);
         }
      }

      if (var6 != null && !var6.isEmpty()) {
         var1.renderTooltip(this.font, SccGui.itemTooltip(this.minecraft, var6), SccGui.tooltipImage(var6), var2, var3);
      }
   }

   private void drawSidebar(GuiGraphics var1, int var2, int var3) {
      List<Guide.Chapter> var4 = this.chapters();
      int var5 = this.sideRows();
      int var6 = this.top + 15 + 3;

      for (int var7 = 0; var7 < var5 && var7 + this.sideScroll < var4.size(); var7++) {
         int var8 = var7 + this.sideScroll;
         Guide.Chapter var9 = var4.get(var8);
         int var10 = var6 + var7 * 15;
         boolean var11 = var8 == this.chapter;
         boolean var12 = var2 >= this.left + 3 && var2 < this.left + 3 + 118 && var3 >= var10 && var3 < var10 + 15 - 1;
         if (var11) {
            var1.fill(this.left + 3, var10, this.left + 3 + 118, var10 + 15 - 1, SccGui.ROW_HOVER);
            var1.fill(this.left + 3, var10, this.left + 4, var10 + 15 - 1, SccGui.ACCENT);
         } else if (var12) {
            var1.fill(this.left + 3, var10, this.left + 3 + 118, var10 + 15 - 1, SccGui.ROW_ALT);
         }

         var1.renderFakeItem(var9.icon(), this.left + 6, var10 - 1);
         SccGui.fitted(var1, this.font, var9.title().getString(), this.left + 25, var10 + 3, 92, var11 ? SccGui.TEXT : SccGui.MUTED);
      }
   }

   @Nullable
   private ItemStack drawContent(GuiGraphics var1, Guide.Chapter var2, int var3, int var4) {
      int var5 = this.contentLeft();
      int var6 = this.contentWidth();
      int var7 = this.contentTop();
      int var8 = var7 + this.contentHeight();
      List<Guide.Part> var9 = var2.parts();
      int[][] var10 = this.tableColumns(var9, var6);
      var1.enableScissor(var5 - 2, var7, var5 + var6 + 8, var8);
      this.hots.clear();
      ItemStack var11 = null;
      int var12 = var7 - this.scroll;

      for (int var13 = 0; var13 < var9.size(); var13++) {
         Guide.Part var14 = var9.get(var13);
         int var15 = this.heightOf(var14, var6);
         if (var12 + var15 >= var7 - 24 && var12 <= var8 + 24) {
            ItemStack var16 = this.drawPart(var1, var14, var5, var12, var6, var10[var13], var3, var4, var7, var8);
            if (var16 != null) {
               var11 = var16;
            }
         }

         var12 += var15;
      }

      var1.disableScissor();
      return var11;
   }

   @Nullable
   private ItemStack drawPart(GuiGraphics var1, Guide.Part var2, int var3, int var4, int var5, @Nullable int[] var6, int var7, int var8, int var9, int var10) {
      switch (var2.kind()) {
         case HEAD:
            var1.drawString(this.font, var2.text().getString(), var3, var4, SccGui.ACCENT, false);
            SccGui.hLine(var1, var3, var4 + 10 + 1, var5, SccGui.BORDER);
            break;
         case TEXT:
            SccGui.wrapped(var1, this.font, var2.text(), var3, var4, var5, 99, SccGui.TEXT);
            break;
         case BULLET:
            var1.fill(var3 + 1, var4 + 3, var3 + 4, var4 + 6, SccGui.ACCENT);
            SccGui.wrapped(var1, this.font, var2.text(), var3 + 8, var4, var5 - 8, 99, SccGui.TEXT);
            break;
         case NOTE:
            int var13 = this.font.split(var2.text(), var5 - 10).size();
            var1.fill(var3, var4, var3 + 1, var4 + var13 * 10 + 4, SccGui.WARN);
            var1.fill(var3 + 1, var4, var3 + var5, var4 + var13 * 10 + 4, SccGui.ROW_ALT);
            SccGui.wrapped(var1, this.font, var2.text(), var3 + 6, var4 + 2, var5 - 10, 99, SccGui.MUTED);
            break;
         case ITEM:
            SccGui.slot(var1, var3, var4);
            var1.renderFakeItem(var2.icon(), var3 + 1, var4 + 1);
            String var12 = var2.icon().getHoverName().getString();
            var1.drawString(this.font, var12, var3 + 18 + 4, var4 + 1, SccGui.GOOD, false);
            SccGui.wrapped(var1, this.font, var2.text(), var3 + 18 + 4, var4 + 1 + 10, var5 - 18 - 4, 99, SccGui.TEXT);
            return this.hot(var2.icon(), var3, var4, var7, var8, var9, var10);
         case HEADROW:
            this.drawRow(var1, var2, var3, var4, var6, SccGui.ACCENT, SccGui.ACCENT);
            SccGui.hLine(var1, var3, var4 + 10, var5, SccGui.BORDER);
            break;
         case ROW:
            this.drawRow(var1, var2, var3, var4, var6, SccGui.TEXT, SccGui.MUTED);
         case GAP:
         default:
            break;
         case RECIPE:
            return this.drawRecipe(var1, var2, var3, var4, var7, var8, var9, var10);
         case LINK:
            this.drawLink(var1, var2, var3, var4, var7, var8, var9, var10);
            break;
         case PLAN:
            var1.drawString(this.font, Component.translatable("scc.logic.tpl." + var2.key()).getString(), var3, var4 + 1, -868018, false);
            int planWidth = Math.min(var5, 300);
            LogicPreview.draw(var1, this.font, LogicTemplates.build(var2.key(), LogicEditorScreen::text),
                    var3, var4 + 10 + 2, planWidth, 110, var2.key().hashCode());
      }

      return null;
   }

   @Nullable
   private ItemStack hot(ItemStack var1, int var2, int var3, int var4, int var5, int var6, int var7) {
      if (var1.isEmpty()) {
         return null;
      }

      int var8 = Math.max(var3, var6);
      int var9 = Math.min(var3 + 18, var7);
      if (var9 <= var8) {
         return null;
      }

      this.hots.add(new GuideScreen.Hot(var2, var8, var2 + 18, var9, var1, ""));
      return var4 >= var2 && var4 < var2 + 18 && var5 >= var8 && var5 < var9 ? var1 : null;
   }

   @Nullable
   private ItemStack drawRecipe(GuiGraphics var1, Guide.Part var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      GuideRecipes.Shown var9 = GuideRecipes.of(var2.icon());
      if (var9 == null) {
         return null;
      }

      ItemStack var10 = null;
      int var11 = var3 + 4;
      int var12 = var4 + 2;

      for (int var20 = 0; var20 < 9; var20++) {
         int var22 = var11 + var20 % 3 * 18;
         int var23 = var12 + var20 / 3 * 18;
         ItemStack var19 = this.recipeSlot(var1, var9.at(var20), var22, var23, var5, var6, var7, var8);
         if (var19 != null) {
            var10 = var19;
         }
      }

      SccGui.arrow(var1, var11 + 60, var12 + 27, 18, SccGui.MUTED);
      int var13 = var11 + 84;
      int var14 = var12 + 18;
      String var15 = Blocks.CRAFTING_TABLE.getName().getString();
      ItemStack var21 = this.recipeSlot(var1, var9.result(), var13, var14, var5, var6, var7, var8);
      if (var21 != null) {
         var10 = var21;
      }

      SccGui.clipped(var1, this.font, var15, var13 + 24, var14 + 5, var3 + this.contentWidth() - var13 - 24, SccGui.MUTED);
      return var10;
   }

   @Nullable
   private ItemStack recipeSlot(GuiGraphics var1, ItemStack var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      SccGui.slot(var1, var3, var4);
      if (var2.isEmpty()) {
         return null;
      }

      var1.renderFakeItem(var2, var3 + 1, var4 + 1);
      if (var2.getCount() > 1) {
         SccGui.count(var1, this.font, var3, var4, String.valueOf(var2.getCount()));
      }

      return this.hot(var2, var3, var4, var5, var6, var7, var8);
   }

   private void drawLink(GuiGraphics var1, Guide.Part var2, int var3, int var4, int var5, int var6, int var7, int var8) {
      String var9 = "» " + Component.translatable("scc.guide.chapter." + var2.key()).getString();
      int var10 = this.font.width(var9);
      boolean var11 = var5 >= var3 && var5 < var3 + var10 && var6 >= var4 && var6 < var4 + 10 && var6 >= var7 && var6 < var8;
      var1.drawString(this.font, var9, var3, var4 + 1, var11 ? SccGui.TEXT : SccGui.ACCENT, false);
      if (var11) {
         SccGui.hLine(var1, var3, var4 + 10, var10, SccGui.ACCENT);
      }

      int var12 = Math.max(var4, var7);
      int var13 = Math.min(var4 + 10, var8);
      if (var13 > var12) {
         this.hots.add(new GuideScreen.Hot(var3, var12, var3 + var10, var13, ItemStack.EMPTY, var2.key()));
      }
   }

   private void drawRow(GuiGraphics var1, Guide.Part var2, int var3, int var4, @Nullable int[] var5, int var6, int var7) {
      if (var5 != null) {
         int var8 = var3;
         List<String> var9 = var2.cells();

         for (int var10 = 0; var10 < var9.size() && var10 < var5.length; var10++) {
            SccGui.clipped(var1, this.font, cell(var9.get(var10)), var8, var4, var5[var10] - 4, var10 == 0 ? var6 : var7);
            var8 += var5[var10];
         }
      }
   }

   private static String cell(String var0) {
      String var1 = var0.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
      if (var1.isEmpty()) {
         return var0;
      }

      String var2 = "scc.guide.cell." + var1;
      return I18n.exists(var2) ? I18n.get(var2, new Object[0]) : var0;
   }

   private void drawScrollbar(GuiGraphics var1) {
      int var2 = this.maxScroll();
      if (var2 > 0) {
         int var3 = this.contentTop();
         int var4 = this.contentHeight();
         int var5 = Math.max(12, var4 * var4 / Math.max(1, this.totalHeight()));
         int var6 = var3 + (var4 - var5) * this.scroll / var2;
         int var7 = this.left + this.panelW - 8;
         var1.fill(var7, var3, var7 + 3, var3 + var4, SccGui.SCROLL_THUMB);
         var1.fill(var7, var6, var7 + 3, var6 + var5, SccGui.BORDER);
         var1.fill(var7, var6, var7 + 1, var6 + var5, SccGui.ACCENT);
      }
   }

   @Override
   public boolean mouseClicked(double var1, double var3, int var5) {
      for (SccButton var7 : this.buttons) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      for (GuideScreen.Hot var12 : this.hots) {
         if (var12.over(var1, var3)) {
            if (!var12.chapter().isEmpty()) {
               List<Guide.Chapter> var8 = this.chapters();

               for (int var9 = 0; var9 < var8.size(); var9++) {
                  if (var8.get(var9).id().equals(var12.chapter())) {
                     this.select(var9);
                  }
               }

               return true;
            }

            if (RecipeViewers.any() && RecipeViewers.showRecipes(var12.stack(), var5 == 1)) {
               return true;
            }
         }
      }

      int var11 = this.sideRows();
      int var13 = this.top + 15 + 3;
      if (var1 >= this.left + 3 && var1 < this.left + 3 + 118) {
         for (int var14 = 0; var14 < var11 && var14 + this.sideScroll < this.chapters().size(); var14++) {
            int var15 = var13 + var14 * 15;
            if (var3 >= var15 && var3 < var15 + 15 - 1) {
               this.select(var14 + this.sideScroll);
               return true;
            }
         }
      }

      return super.mouseClicked(var1, var3, var5);
   }

   @Override
   public boolean mouseScrolled(double var1, double var3, double var5, double var7) {
      if (var1 < this.left + 118 + 5) {
         int var9 = Math.max(0, this.chapters().size() - this.sideRows());
         this.sideScroll = Math.max(0, Math.min(var9, this.sideScroll - (int)Math.signum(var7)));
         return true;
      } else {
         this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)Math.signum(var7) * 16));
         return true;
      }
   }

   @Override
   public boolean keyPressed(int var1, int var2, int var3) {
      switch (var1) {
         case 262:
            this.go(1);
            return true;
         case 263:
            this.go(-1);
            return true;
         case 264:
            this.scroll = Math.min(this.maxScroll(), this.scroll + 16);
            return true;
         case 265:
            this.scroll = Math.max(0, this.scroll - 16);
            return true;
         case 266:
            this.scroll = Math.max(0, this.scroll - this.contentHeight());
            return true;
         case 267:
            this.scroll = Math.min(this.maxScroll(), this.scroll + this.contentHeight());
            return true;
         default:
            return super.keyPressed(var1, var2, var3);
      }
   }

   @Override
   public void onClose() {
      if (this.minecraft != null && this.parent != null) {
         this.minecraft.setScreen(this.parent);
      } else {
         super.onClose();
      }
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private record Hot(int x0, int y0, int x1, int y1, ItemStack stack, String chapter) {
      boolean over(double var1, double var3) {
         return var1 >= this.x0 && var1 < this.x1 && var3 >= this.y0 && var3 < this.y1;
      }
   }
}
