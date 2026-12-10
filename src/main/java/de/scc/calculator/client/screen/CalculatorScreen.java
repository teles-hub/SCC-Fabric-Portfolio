package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.CalcNode;
import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.CalculationEngine;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Calculator screen, ported from SCC 1.6.5 {@code CalculatorScreen}.
 *
 * <p>Layout, tabs (base resources / tree + steps), row list, colours, tooltips,
 * keyboard shortcuts and mouse interactions are kept as in the original. Only
 * the Fabric-incompatible pieces were adapted:</p>
 *
 * <ul>
 *   <li>{@code SccConfig.defaultAmount}, {@code subtractInventory} and
 *       {@code autoExpandDepth} do not exist in the port's {@code SccConfig}
 *       ({@code SccConfig.java:58-60}): the original defaults (1, false, 2)
 *       are used locally and the inventory toggle is session-only.</li>
 *   <li>The unused private {@code unusedSet()} helper
 *       ({@code CalculatorScreen.java:807}) is dead code and was dropped.</li>
 * </ul>
 */
public class CalculatorScreen extends SccPanelScreen {
   private static final Set<String> COLLAPSED = new HashSet<>();
   private static final int DEFAULT_AMOUNT = 1;
   private static final int AUTO_EXPAND_DEPTH = 2;
   private static int lastMode = 0;
   @Nullable
   private final Screen parent;
   private StackKey target;
   private long amount;
   private int mode;
   private boolean subtractInventory;
   @Nullable
   private CalcResult result;
   private Map<StackKey, Long> inventory = Map.of();
   private final List<CalculatorScreen.Row> rows = new ArrayList<>();
   private final List<SccButton> buttons = new ArrayList<>();
   private final ArrayList<StackKey> history = new ArrayList<>();
   private EditBox amountBox;
   private int listX;
   private int listY;
   private int listW;
   private int listH;
   private int scroll;
   private String status = "";
   private boolean analysisWasReady;
   private static final int HEADER_H = 48;
   private static final int FOOTER_H = 44;
   private static final int ROW_H = 19;
   @Nullable
   private StackKey headTarget;
   private int headPanelW = -1;
   private String headTitle = "";
   private int headTitleWidth;

   public CalculatorScreen(StackKey target, @Nullable Screen parent) {
      super(Component.translatable("scc.gui.title"));
      this.target = target;
      this.parent = parent;
      this.amount = Math.max(1, DEFAULT_AMOUNT);
      this.mode = lastMode;
      this.subtractInventory = false;
   }

   public static void open(StackKey target, @Nullable Screen parent) {
      AnalysisManager analysis = AnalysisManager.get();
      if (!analysis.isReady()) {
         AnalysisScreen.open(parent, target);
      } else {
         Minecraft.getInstance().setScreen(new CalculatorScreen(target, parent));
      }
   }

   @Override
   protected int designW() {
      return 496;
   }

   @Override
   protected int designH() {
      return 336;
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 16, 480);
      this.panelH = Math.min(this.height - 16, 320);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.listX = this.left + 5;
      this.listY = this.top + 48;
      this.listW = this.panelW - 10;
      this.listH = this.panelH - 48 - 44;
      String previous = this.amountBox == null ? String.valueOf(this.amount) : this.amountBox.getValue();
      this.amountBox = new EditBox(this.font, this.left + 8, this.top + 26, 52, 14, Component.translatable("scc.gui.amount"));
      this.amountBox.setMaxLength(24);
      this.amountBox.setValue(previous);
      this.amountBox.setFilter(AmountMath::allowedText);
      this.amountBox.setResponder(text -> {
         long parsed = parseLong(text);
         if (parsed >= 1L && parsed != this.amount) {
            this.amount = parsed;
            this.recalculate();
         }
      });
      this.addWidget(this.amountBox);
      this.buildButtons();
      this.recalculate();
   }

   private void buildButtons() {
      this.buttons.clear();
      int rowY = this.top + 26;
      this.buttons
         .add(new SccButton("x1", () -> this.setAmount(1L)).bounds(this.left + 63, rowY, 20, 14).tooltip(Component.translatable("scc.tip.amount1").getString()));
      this.buttons.add(new SccButton("x8", () -> this.setAmount(8L)).bounds(this.left + 85, rowY, 20, 14));
      this.buttons.add(new SccButton("x64", () -> this.setAmount(64L)).bounds(this.left + 107, rowY, 24, 14));
      this.buttons
         .add(
            SccSettings.action(new SccButton("+", () -> this.setAmount(this.amount + 1L)), "plus", Component.translatable("scc.gui.calc.more"), null)
               .bounds(this.left + 133, rowY, 14, 14)
         );
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton("-", () -> this.setAmount(Math.max(1L, this.amount - 1L))), "minus", Component.translatable("scc.gui.calc.less"), null
               )
               .bounds(this.left + 149, rowY, 14, 14)
         );
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton(Component.translatable("scc.gui.pick").getString(), this::pickTarget),
                  "search",
                  Component.translatable("scc.gui.pick"),
                  Component.translatable("scc.tip.pick")
               )
               .bounds(this.left + 167, rowY, 18, 14)
         );
      SccButton baseMode = new SccButton(Component.translatable("scc.gui.mode.base").getString(), () -> this.setMode(0));
      SccButton treeMode = new SccButton(Component.translatable("scc.gui.mode.tree").getString(), () -> this.setMode(1));
      int rightEdge = this.left + this.panelW - 8;
      int modeWidth = Math.max(30, Math.min(92, (rightEdge - (this.left + 189) - 2) / 2));
      treeMode.bounds(rightEdge - modeWidth, rowY, modeWidth, 14);
      baseMode.bounds(rightEdge - modeWidth * 2 - 2, rowY, modeWidth, 14);
      baseMode.selected = this.mode == 0;
      treeMode.selected = this.mode == 1;
      baseMode.tooltip = Component.translatable("scc.tip.mode.base").getString();
      treeMode.tooltip = Component.translatable("scc.tip.mode.tree").getString();
      this.buttons.add(baseMode);
      this.buttons.add(treeMode);
      int footerY = this.top + this.panelH - 20;
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton(Component.translatable("scc.gui.copy").getString(), this::copyToClipboard),
                  "copy",
                  Component.translatable("scc.gui.copy"),
                  Component.translatable("scc.tip.copy")
               )
               .bounds(this.left + 8, footerY, 18, 14)
         );
      SccButton inventoryToggle = new SccButton(Component.translatable("scc.gui.inventory").getString(), () -> {
         this.subtractInventory = !this.subtractInventory;
         this.recalculate();
      }).bounds(this.left + 28, footerY, 18, 14);
      SccSettings.toggle(inventoryToggle, "chest", this.subtractInventory, "scc.gui.inventory", "scc.tip.inventory", inventoryToggle.label);
      this.buttons.add(inventoryToggle);
      this.buttons.add(SccSettings.action(new SccButton(Component.translatable("scc.gui.expand").getString(), () -> {
         COLLAPSED.clear();
         this.rebuildRows();
      }), "tree_expand", Component.translatable("scc.gui.expand"), null).bounds(this.left + 52, footerY, 18, 14));
      this.buttons.add(SccSettings.action(new SccButton(Component.translatable("scc.gui.collapse").getString(), () -> {
         this.collapseAll();
         this.rebuildRows();
      }), "tree_collapse", Component.translatable("scc.gui.collapse"), null).bounds(this.left + 72, footerY, 18, 14));
      this.buttons.add(SccSettings.action(new SccButton(Component.translatable("scc.gui.reset").getString(), () -> {
         CalcSettings.get().reset();
         COLLAPSED.clear();
         this.recalculate();
      }), "cycle", Component.translatable("scc.gui.reset"), Component.translatable("scc.tip.reset")).bounds(this.left + this.panelW - 8 - 18, footerY, 18, 14));
      this.buttons
         .add(
            SccSettings.action(
                  new SccButton(Component.translatable("scc.gui.analysis").getString(), this::openAnalysis),
                  "chart",
                  Component.translatable("scc.gui.analysis"),
                  Component.translatable("scc.tip.analysis")
               )
               .bounds(this.left + this.panelW - 8 - 38, footerY, 18, 14)
         );
      SccButton back = new SccButton("<", () -> {
         if (this.history.size() > 1) {
            this.history.remove(this.history.size() - 1);
            this.target = this.history.remove(this.history.size() - 1);
            this.recalculate();
         }
      }).bounds(this.left + this.panelW - 26, this.top + 6, 16, 14);
      SccSettings.action(back, "arrow_left", Component.translatable("scc.gui.calc.back"), null);
      back.active = this.history.size() > 1;
      this.buttons.add(back);
   }

   private void pickTarget() {
      if (this.minecraft != null) {
         this.minecraft.setScreen(new ItemPickerScreen(this));
      }
   }

   /** The original analysis button call ({@code CalculatorScreen.java:194}). */
   private void openAnalysis() {
      AnalysisScreen.open(this, null);
   }

   private void setAmount(long value) {
      this.amount = Math.max(1L, value);
      this.amountBox.setValue(String.valueOf(this.amount));
      this.recalculate();
   }

   private void setMode(int value) {
      this.mode = value;
      lastMode = value;
      this.scroll = 0;
      this.buildButtons();
      this.rebuildRows();
   }

   public void setTarget(StackKey target) {
      this.target = target;
      this.scroll = 0;
      COLLAPSED.clear();
      this.recalculate();
   }

   private void recalculate() {
      AnalysisManager analysis = AnalysisManager.get();
      this.inventory = this.subtractInventory ? SccGui.playerInventory() : Map.of();
      if (this.history.isEmpty() || this.history.get(this.history.size() - 1) != this.target) {
         this.history.add(this.target);
      }

      if (this.history.size() > 32) {
         this.history.remove(0);
      }

      this.analysisWasReady = analysis.isReady();
      if (analysis.isReady() && analysis.graph() != null && analysis.plan() != null && analysis.book() != null) {
         try {
            CalculationEngine engine = new CalculationEngine(analysis.book(), analysis.graph(), analysis.plan(), CalcSettings.get())
               .runnableCheck(recipe -> CraftSim.canRun(recipe, analysis.book()));
            this.result = engine.calculate(this.target, this.amount);
            this.status = "";
         } catch (Throwable error) {
            this.result = null;
            this.status = Component.translatable("scc.msg.error").getString();
            SuperCoolCalculator.LOGGER.error("[SCC] calculation failed", error);
         }

         this.prefillCollapsed();
         this.buildButtons();
         this.rebuildRows();
      } else {
         this.result = null;
         this.status = Component.translatable("scc.msg.needanalysis").getString();
         this.buildButtons();
         this.rebuildRows();
      }
   }

   private void prefillCollapsed() {
      if (this.result != null && this.result.tree() != null) {
         for (CalcNode node : this.result.tree().flatten()) {
            if (node.hasChildren() && node.depth >= AUTO_EXPAND_DEPTH) {
               COLLAPSED.add(node.key);
            }
         }
      }
   }

   private void collapseAll() {
      if (this.result != null && this.result.tree() != null) {
         for (CalcNode node : this.result.tree().flatten()) {
            if (node.hasChildren() && node.depth > 0) {
               COLLAPSED.add(node.key);
            }
         }
      }
   }

   private void rebuildRows() {
      this.rows.clear();
      if (this.result != null) {
         if (this.mode == 0) {
            CalculatorScreen.Row header = new CalculatorScreen.Row();
            header.header = true;
            header.label = Component.translatable("scc.gui.section.base", this.result.baseResources().size()).getString();
            this.rows.add(header);

            for (CalcResult.Entry entry : this.result.baseResources()) {
               CalculatorScreen.Row row = new CalculatorScreen.Row();
               row.item = entry.item();
               row.amount = entry.amount();
               row.isBase = true;
               row.color = SccGui.BASE_COLOR;
               row.label = SccGui.num(entry.amount()) + "x " + name(entry.item());
               row.right = this.rightForBase(entry.item(), entry.amount());
               row.rightColor = this.rightColorForBase(entry.item(), entry.amount());
               this.rows.add(row);
            }

            if (!this.result.leftovers().isEmpty()) {
               CalculatorScreen.Row leftoverHeader = new CalculatorScreen.Row();
               leftoverHeader.header = true;
               leftoverHeader.label = Component.translatable("scc.gui.section.leftover").getString();
               this.rows.add(leftoverHeader);
               this.result.leftovers().forEach((item, leftover) -> {
                  CalculatorScreen.Row row = new CalculatorScreen.Row();
                  row.item = item;
                  row.amount = leftover;
                  row.color = SccGui.MUTED;
                  row.label = SccGui.num(leftover) + "x " + name(item);
                  this.rows.add(row);
               });
            }
         } else {
            CalculatorScreen.Row header = new CalculatorScreen.Row();
            header.header = true;
            header.label = Component.translatable("scc.gui.section.tree").getString();
            this.rows.add(header);
            if (this.result.tree() != null) {
               this.addTreeRows(this.result.tree());
            }

            CalculatorScreen.Row stepsHeader = new CalculatorScreen.Row();
            stepsHeader.header = true;
            stepsHeader.label = Component.translatable("scc.gui.section.steps", this.result.steps().size()).getString();
            this.rows.add(stepsHeader);
            int stepNumber = 1;

            for (CalcResult.Step step : this.result.steps()) {
               CalculatorScreen.Row row = new CalculatorScreen.Row();
               row.item = step.item();
               row.amount = step.produced();
               row.recipe = step.recipe();
               row.color = SccGui.TEXT;
               row.label = stepNumber++ + ". " + SccGui.num(step.produced()) + "x " + name(step.item());
               row.right = step.recipe().typeName() + "  x" + SccGui.num(step.crafts());
               this.rows.add(row);
            }
         }

         this.clampScroll();
      }
   }

   private void addTreeRows(CalcNode node) {
      CalculatorScreen.Row row = new CalculatorScreen.Row();
      row.item = node.item;
      row.amount = node.amount;
      row.node = node;
      row.indent = node.depth;
      row.recipe = node.recipe;
      row.expandable = node.hasChildren();
      row.expanded = !COLLAPSED.contains(node.key);
      row.label = SccGui.num(node.amount) + "x " + name(node.item);
      switch (node.kind) {
         case BASE:
            row.color = SccGui.BASE_COLOR;
            row.isBase = true;
            row.right = Component.translatable("scc.gui.baseitem").getString();
            row.rightColor = SccGui.BASE_COLOR;
            break;
         case CYCLE:
            row.color = SccGui.BASE_COLOR;
            row.isBase = true;
            row.right = Component.translatable("scc.gui.cycle").getString();
            row.rightColor = SccGui.WARN;
            break;
         case LIMIT:
            row.color = SccGui.BAD;
            row.right = Component.translatable("scc.gui.limit").getString();
            row.rightColor = SccGui.BAD;
            break;
         case CRAFTED:
            row.color = SccGui.TEXT;
            String right = node.recipe == null ? "" : node.recipe.typeName();
            if (node.crafts > 1L) {
               right = right + "  x" + SccGui.num(node.crafts);
            }

            if (node.surplus() > 0L) {
               right = right + "  (+" + SccGui.num(node.surplus()) + ")";
            }

            if (node.alternatives > 1) {
               right = right + "  [" + node.alternatives + "]";
            }

            row.right = right;
      }

      if (this.subtractInventory && (node.kind == CalcNode.Kind.BASE || node.kind == CalcNode.Kind.CYCLE)) {
         row.right = this.rightForBase(node.item, node.amount);
         row.rightColor = this.rightColorForBase(node.item, node.amount);
      }

      this.rows.add(row);
      if (row.expanded) {
         for (CalcNode child : node.children) {
            this.addTreeRows(child);
         }
      }
   }

   private String rightForBase(StackKey item, long needed) {
      if (!this.subtractInventory) {
         return "";
      }

      long have = this.inventory.getOrDefault(item, 0L);
      return have >= needed
         ? Component.translatable("scc.gui.have.ok", SccGui.num(have)).getString()
         : Component.translatable("scc.gui.have.missing", SccGui.num(have), SccGui.num(needed - have)).getString();
   }

   private int rightColorForBase(StackKey item, long needed) {
      if (!this.subtractInventory) {
         return SccGui.MUTED;
      }
      return this.inventory.getOrDefault(item, 0L) >= needed ? SccGui.GOOD : SccGui.BAD;
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      boolean ready = AnalysisManager.get().isReady();
      if (ready && !this.analysisWasReady) {
         this.analysisWasReady = true;
         this.recalculate();
      } else if (!ready) {
         this.analysisWasReady = false;
      }

      this.renderBackground(graphics, mouseX, mouseY, partialTick);
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      graphics.fill(this.left + 1, this.top + 1, this.left + this.panelW - 1, this.top + HEADER_H - 2, SccGui.HEADER);
      SccGui.hLine(graphics, this.left + 1, this.top + HEADER_H - 2, this.panelW - 2, SccGui.BORDER);
      ItemStack icon = this.target.display();
      graphics.renderItem(icon, this.left + 7, this.top + 5);
      String title = this.headTitle();
      graphics.drawString(this.font, title, this.left + 28, this.top + 9, SccGui.ACCENT, false);
      String subtitle = Component.translatable("scc.gui.subtitle", SccGui.num(this.amount)).getString();
      String stacks = SccGui.stacks(this.target, this.amount);
      if (!stacks.isEmpty()) {
         subtitle = subtitle + "  (" + stacks + ")";
      }

      graphics.drawString(
         this.font, this.font.plainSubstrByWidth(subtitle, this.panelW - 200), this.left + 28 + this.headTitleWidth + 8, this.top + 9, SccGui.MUTED, false
      );
      this.amountBox.render(graphics, mouseX, mouseY, partialTick);

      for (SccButton button : this.buttons) {
         if ("tree_expand".equals(button.icon) || "tree_collapse".equals(button.icon)) {
            button.hidden = this.mode == 0;
         }
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      graphics.fill(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH, SccGui.PANEL);
      graphics.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
      int rowTop = this.listY - this.scroll;
      int hovered = this.hoveredRow(mouseX, mouseY);

      for (int index = 0; index < this.rows.size(); index++) {
         int y = rowTop + index * ROW_H;
         if (y + ROW_H >= this.listY && y <= this.listY + this.listH) {
            this.renderRow(graphics, this.rows.get(index), y, index == hovered);
         }
      }

      graphics.disableScissor();
      SccGui.panel(graphics, this.listX, this.listY, this.listW, this.listH, 0);
      this.renderScrollbar(graphics);
      this.renderFooter(graphics);
      this.renderTooltips(graphics, mouseX, mouseY);
   }

   private String headTitle() {
      if (this.target != this.headTarget || this.panelW != this.headPanelW) {
         this.headTarget = this.target;
         this.headPanelW = this.panelW;
         this.headTitle = this.font.plainSubstrByWidth(name(this.target), this.panelW - 70);
         this.headTitleWidth = this.font.width(this.headTitle);
      }

      return this.headTitle;
   }

   private void renderRow(GuiGraphics graphics, CalculatorScreen.Row row, int y, boolean hovered) {
      if (row.header) {
         graphics.fill(this.listX + 1, y, this.listX + this.listW - 1, y + ROW_H, SccGui.ROW_SELECTED);
         graphics.drawString(this.font, row.label, this.listX + 6, y + 5, SccGui.ACCENT, false);
      } else {
         if (hovered) {
            graphics.fill(this.listX + 1, y, this.listX + this.listW - 1, y + ROW_H, SccGui.ROW_HOVER);
         }

         int x = this.listX + 5 + Math.min(row.indent, 12) * 9;
         if (row.expandable) {
            graphics.drawString(this.font, row.expanded ? "-" : "+", x, y + 5, SccGui.ACCENT, false);
         }

         x += 8;
         if (row.item != null) {
            ItemStack icon = row.item.display();
            graphics.renderItem(icon, x, y + 1);
            x += 20;
         }

         int rightWidth = this.font.width(row.right);
         int labelWidth = this.listW - (x - this.listX) - rightWidth - 14;
         graphics.drawString(this.font, this.font.plainSubstrByWidth(row.label, Math.max(20, labelWidth)), x, y + 5, row.color, false);
         if (!row.right.isEmpty()) {
            graphics.drawString(this.font, row.right, this.listX + this.listW - rightWidth - 6, y + 5, row.rightColor, false);
         }
      }
   }

   private void renderScrollbar(GuiGraphics graphics) {
      int contentHeight = this.rows.size() * ROW_H;
      if (contentHeight > this.listH) {
         int x = this.listX + this.listW - 3;
         int thumb = Math.max(16, this.listH * this.listH / contentHeight);
         int thumbY = this.listY + (int)((long)(this.listH - thumb) * this.scroll / Math.max(1, contentHeight - this.listH));
         graphics.fill(x, this.listY, x + 2, this.listY + this.listH, SccGui.SCROLL_THUMB);
         graphics.fill(x, thumbY, x + 2, thumbY + thumb, SccGui.ACCENT);
      }
   }

   private void renderFooter(GuiGraphics graphics) {
      int y = this.top + this.panelH - FOOTER_H + 3;
      String summary;
      if (this.result == null) {
         summary = this.status.isEmpty() ? Component.translatable("scc.msg.nodata").getString() : this.status;
      } else if (this.result.baseResources().isEmpty()) {
         summary = Component.translatable("scc.msg.norecipe").getString();
      } else {
         long total = 0L;

         for (CalcResult.Entry entry : this.result.baseResources()) {
            total += entry.amount();
         }

         summary = Component.translatable("scc.gui.summary", this.result.baseResources().size(), SccGui.num(total), this.result.steps().size())
            .getString();
         if (this.result.truncated()) {
            summary = summary + "  " + Component.translatable("scc.gui.truncated").getString();
         }

         if (!this.result.cycles().isEmpty()) {
            summary = summary + "  " + Component.translatable("scc.gui.cycles", this.result.cycles().size()).getString();
         }
      }

      graphics.drawString(this.font, this.font.plainSubstrByWidth(summary, this.panelW - 16), this.left + 8, y, SccGui.MUTED, false);
      String hint = Component.translatable(this.mode == 0 ? "scc.gui.hint.base" : "scc.gui.hint").getString();
      graphics.drawString(this.font, this.font.plainSubstrByWidth(hint, this.panelW - 16), this.left + 8, y + 10, SccGui.MUTED, false);
   }

   private void renderTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
      if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         if (this.amountBox.isMouseOver(mouseX, mouseY)) {
            SccGui.tooltip(
               graphics,
               this.font,
               List.of(Component.translatable("scc.gui.amount.math.tip"), Component.translatable("scc.gui.amount.wheel.tip").withStyle(ChatFormatting.GRAY)),
               mouseX,
               mouseY
            );
         } else {
            int index = this.hoveredRow(mouseX, mouseY);
            if (index >= 0 && index < this.rows.size()) {
               CalculatorScreen.Row row = this.rows.get(index);
               if (row.item != null) {
                  List<Component> lines = new ArrayList<>();
                  lines.add(row.item.display().getHoverName().copy().withStyle(ChatFormatting.WHITE));
                  lines.add(Component.literal(row.item.encode()).withStyle(ChatFormatting.DARK_GRAY));
                  lines.add(Component.translatable("scc.tooltip.amount", SccGui.num(row.amount)).withStyle(ChatFormatting.GRAY));
                  String stacks = SccGui.stacks(row.item, row.amount);
                  if (!stacks.isEmpty()) {
                     lines.add(Component.literal(stacks).withStyle(ChatFormatting.DARK_GRAY));
                  }

                  if (row.recipe != null) {
                     lines.add(Component.translatable("scc.tooltip.recipe", row.recipe.typeName()).withStyle(ChatFormatting.AQUA));
                     lines.add(Component.literal(row.recipe.id()).withStyle(ChatFormatting.DARK_GRAY));
                  }

                  RecipeBook book = AnalysisManager.get().book();
                  int alternatives = book == null ? 0 : book.recipesFor(row.item).size();
                  if (alternatives > 1) {
                     lines.add(Component.translatable("scc.tooltip.alts", alternatives).withStyle(ChatFormatting.YELLOW));
                  }

                  if (CalcSettings.get().isBase(row.item)) {
                     lines.add(Component.translatable("scc.tooltip.isbase").withStyle(ChatFormatting.GOLD));
                  }

                  int options = optionsOf(row).size();
                  if (options > 1) {
                     lines.add(Component.translatable("scc.tooltip.options", options).withStyle(ChatFormatting.YELLOW));
                  }

                  lines.add(Component.empty());
                  if (this.mode == 0) {
                     lines.add(Component.translatable("scc.tooltip.help1.base").withStyle(ChatFormatting.DARK_GRAY));
                  } else if (row.expandable) {
                     lines.add(Component.translatable("scc.tooltip.help1").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  lines.add(Component.translatable("scc.tooltip.help2").withStyle(ChatFormatting.DARK_GRAY));
                  lines.add(Component.translatable("scc.tooltip.help3").withStyle(ChatFormatting.DARK_GRAY));
                  if (this.mode != 0) {
                     lines.add(Component.translatable("scc.tooltip.help4").withStyle(ChatFormatting.DARK_GRAY));
                  }

                  SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
               }
            }
         }
      }
   }

   private static List<StackKey> optionsOf(CalculatorScreen.Row row) {
      if (row.node != null && row.node.ingredientKey != null) {
         ItemGraph graph = AnalysisManager.get().graph();
         return graph == null ? List.of() : graph.optionsOf(row.node.ingredientKey);
      }
      return List.of();
   }

   private int hoveredRow(int mouseX, int mouseY) {
      if (mouseX >= this.listX && mouseX <= this.listX + this.listW && mouseY >= this.listY && mouseY <= this.listY + this.listH) {
         int offset = mouseY - this.listY + this.scroll;
         int index = offset / ROW_H;
         return index >= 0 && index < this.rows.size() ? index : -1;
      }
      return -1;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton widget : this.buttons) {
         if (widget.click(mouseX, mouseY)) {
            this.playClick();
            return true;
         }
      }

      int index = this.hoveredRow((int) mouseX, (int) mouseY);
      if (index >= 0) {
         CalculatorScreen.Row row = this.rows.get(index);
         if (row.item != null && !row.header) {
            boolean shift = hasShiftDown();
            boolean control = hasControlDown();
            List<StackKey> options = optionsOf(row);
            if (button == 2 && options.size() > 1) {
               CalcSettings.get().cycleIngredient(row.node.ingredientKey, options, row.item);
               this.recalculate();
            } else if (button == 1) {
               RecipeBook book = AnalysisManager.get().book();
               if (book != null) {
                  CalcSettings.get().cycleRecipe(row.item, book);
               }

               this.recalculate();
            } else if (shift) {
               CalcSettings.get().toggleSessionBase(row.item);
               this.recalculate();
            } else if (control) {
               this.setTarget(row.item);
            } else if (row.expandable && row.node != null) {
               if (!COLLAPSED.remove(row.node.key)) {
                  COLLAPSED.add(row.node.key);
               }

               this.rebuildRows();
            } else if (this.mode == 0) {
               this.setTarget(row.item);
            }

            this.playClick();
            return true;
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY != 0.0 && this.amountBox.isMouseOver(mouseX, mouseY)) {
         long value = parseLong(this.amountBox.getValue());
         this.setAmount(AmountMath.wheel(Math.max(0L, value), scrollY, AmountMath.wheelStep(hasShiftDown(), hasControlDown(), false), 1L, 999999999L));
         return true;
      } else if (mouseX >= this.listX && mouseX <= this.listX + this.listW && mouseY >= this.listY && mouseY <= this.listY + this.listH) {
         this.scroll = this.scroll - (int)(scrollY * (hasShiftDown() ? 95 : 38));
         this.clampScroll();
         return true;
      } else {
         return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
      }
   }

   private void clampScroll() {
      int max = Math.max(0, this.rows.size() * ROW_H - this.listH);
      if (this.scroll > max) {
         this.scroll = max;
      }

      if (this.scroll < 0) {
         this.scroll = 0;
      }
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (keyCode == 258) {
         this.setMode(this.mode == 0 ? 1 : 0);
         return true;
      } else if (keyCode == 257 || keyCode == 335) {
         long value = parseLong(this.amountBox.getValue());
         this.setAmount(value < 1L ? 1L : value);
         return true;
      } else if (keyCode == 69 && !this.amountBox.isFocused()) {
         this.onClose();
         return true;
      } else {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
   }

   @Override
   public void onClose() {
      SccConfig.save();
      this.minecraft.setScreen(this.parent);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   private void copyToClipboard() {
      if (this.result != null) {
         StringBuilder text = new StringBuilder();
         text.append("=== SCC - ").append(SccGui.num(this.amount)).append("x ").append(name(this.target)).append(" ===\n\n");
         text.append("-- base resources --\n");

         for (CalcResult.Entry entry : this.result.baseResources()) {
            text.append(String.format("%12s  %s%n", SccGui.num(entry.amount()) + "x", name(entry.item())));
         }

         if (!this.result.steps().isEmpty()) {
            text.append("\n-- build steps --\n");
            int stepNumber = 1;

            for (CalcResult.Step step : this.result.steps()) {
               text.append(
                  String.format(
                     "%3d. %10s  %-28s (%s x%s)%n",
                     stepNumber++,
                     SccGui.num(step.produced()) + "x",
                     name(step.item()),
                     step.recipe().typeName(),
                     SccGui.num(step.crafts())
                  )
               );
            }
         }

         if (!this.result.leftovers().isEmpty()) {
            text.append("\n-- surplus --\n");
            this.result.leftovers().forEach((item, leftover) -> text.append(String.format("%12s  %s%n", SccGui.num(leftover) + "x", name(item))));
         }

         Minecraft.getInstance().keyboardHandler.setClipboard(text.toString());
         this.status = Component.translatable("scc.msg.copied").getString();
      }
   }

   private void playClick() {
      SccSoundGate.ui(SccSounds.UI_CLICK, 0.7F, 1.0F);
   }

   private static String name(StackKey key) {
      return key.display().getHoverName().getString();
   }

   private static long parseLong(String text) {
      long value = AmountMath.eval(text);
      return value == Long.MIN_VALUE ? -1L : Math.min(999999999L, value);
   }

   private static final class Row {
      boolean header;
      String label = "";
      String right = "";
      int color = SccGui.TEXT;
      int rightColor = SccGui.MUTED;
      int indent;
      @Nullable
      StackKey item;
      long amount;
      @Nullable
      CalcNode node;
      @Nullable
      SccRecipe recipe;
      boolean expandable;
      boolean expanded;
      boolean isBase;
   }
}
