package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.calc.AnalysisJob;
import de.scc.calculator.calc.CraftingPlan;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe analysis window, ported from SCC 1.6.5 {@code AnalysisScreen}.
 *
 * <p>The only adaptation is {@link AnalysisManager}: the original used
 * {@code de.scc.calculator.calc.AnalysisManager}, while the port keeps its
 * Fabric-native client lifecycle in {@code de.scc.calculator.client}. Layout,
 * lines, progress bar, buttons, tooltips, keyboard handling and the ready
 * hand-off to {@link CalculatorScreen} are unchanged.</p>
 */
public class AnalysisScreen extends SccPanelScreen {
   @Nullable
   private final Screen parent;
   @Nullable
   private final StackKey pendingTarget;
   private final List<SccButton> buttons = new ArrayList<>();
   private static final long HURRY_MILLIS = 55L;
   private boolean autoOpenDone;
   private AnalysisManager.State lastState = AnalysisManager.State.IDLE;

   public AnalysisScreen(@Nullable Screen parent, @Nullable StackKey pendingTarget) {
      super(Component.translatable("scc.analysis.title"));
      this.parent = parent;
      this.pendingTarget = pendingTarget;
   }

   public static void open(@Nullable Screen parent, @Nullable StackKey pendingTarget) {
      Minecraft.getInstance().setScreen(new AnalysisScreen(parent, pendingTarget));
   }

   @Override
   protected void sccInit() {
      this.panelW = Math.min(this.width - 20, 360);
      this.panelH = Math.min(this.height - 20, 240);
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.lastState = AnalysisManager.get().state();
      this.rebuildButtons();
   }

   private void rebuildButtons() {
      this.buttons.clear();
      AnalysisManager manager = AnalysisManager.get();
      int rowY = this.top + this.panelH - 24;
      int buttonWidth = (this.panelW - 24) / 3;
      if (manager.isRunning()) {
         this.buttons.add(new SccButton(Component.translatable("scc.analysis.cancel").getString(), () -> {
            manager.cancel();
            this.rebuildButtons();
         }).bounds(this.left + 8, rowY, buttonWidth, 16).icon("stop"));
      } else {
         String label = manager.isReady()
            ? Component.translatable("scc.analysis.again").getString()
            : Component.translatable("scc.analysis.start").getString();
         this.buttons.add(new SccButton(label, () -> {
            manager.start();
            this.rebuildButtons();
         }).bounds(this.left + 8, rowY, buttonWidth, 16).icon(manager.isReady() ? "cycle" : "play").tooltip(Component.translatable("scc.analysis.tip.start").getString()));
      }

      SccButton clear = new SccButton(Component.translatable("scc.analysis.clear").getString(), () -> {
         manager.clearCache();
         this.rebuildButtons();
      }).bounds(this.left + 12 + buttonWidth, rowY, buttonWidth, 16).icon("trash").tooltip(Component.translatable("scc.analysis.tip.clear").getString());
      clear.active = !manager.isRunning();
      this.buttons.add(clear);
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.analysis.close").getString(), this::onClose)
               .bounds(this.left + 16 + buttonWidth * 2, rowY, buttonWidth, 16)
               .icon("close")
         );
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      AnalysisManager manager = AnalysisManager.get();
      if (manager.isRunning()) {
         manager.tick(Math.max(SccConfig.get().analysisMillisPerFrame, 55L));
      }

      this.renderBackground(graphics, mouseX, mouseY, partialTick);
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      graphics.fill(this.left + 1, this.top + 1, this.left + this.panelW - 1, this.top + 24, SccGui.HEADER);
      SccGui.hLine(graphics, this.left + 1, this.top + 24, this.panelW - 2, SccGui.BORDER);
      graphics.drawString(this.font, Component.translatable("scc.analysis.title").getString(), this.left + 8, this.top + 9, SccGui.ACCENT, false);
      int y = this.top + 34;
      y = this.line(
         graphics, y, Component.translatable("scc.analysis.source", manager.sourceName(), SccGui.num(manager.recipesFound())).getString(), SccGui.MUTED
      );
      switch (manager.state()) {
         case IDLE:
            if (manager.waitingForAddons()) {
               y = this.line(graphics, y, Component.translatable("scc.analysis.state.running").getString(), SccGui.ACCENT);
               y = this.line(
                  graphics,
                  y,
                  Component.translatable("scc.analysis.state.addons", Math.round(SccRecipeProviders.progress() * 100.0F)).getString(),
                  SccGui.TEXT
               );
            } else {
               y = this.line(graphics, y, Component.translatable("scc.analysis.state.idle").getString(), SccGui.WARN);
               y += 4;
               y = this.wrap(graphics, y, Component.translatable("scc.analysis.explain").getString(), SccGui.MUTED);
            }
            break;
         case RUNNING:
            y = this.line(graphics, y, Component.translatable("scc.analysis.state.running").getString(), SccGui.ACCENT);
            y = this.line(graphics, y, phaseText(manager) + "   " + manager.detail(), SccGui.TEXT);
            y = this.line(
               graphics,
               y,
               Component.translatable(
                     "scc.analysis.counters", SccGui.num(manager.recipesFound()), SccGui.num(manager.itemsResolved()), SccGui.num(manager.totalItems())
                  )
                  .getString(),
               SccGui.MUTED
            );
            break;
         case READY:
            CraftingPlan plan = manager.plan();
            y = this.line(graphics, y, Component.translatable("scc.analysis.state.ready").getString(), SccGui.GOOD);
            if (plan != null) {
               y = this.line(
                  graphics,
                  y,
                  Component.translatable(
                        "scc.analysis.stats", SccGui.num(plan.itemCount), SccGui.num(plan.all().size()), SccGui.num(plan.brokenCycles().size())
                     )
                     .getString(),
                  SccGui.MUTED
               );
            }

            RecipeBook book = manager.book();
            if (book != null) {
               y = this.line(
                  graphics, y, Component.translatable("scc.analysis.categories", SccGui.num(book.typeCounts().size())).getString(), SccGui.MUTED
               );
               y = this.wrap(graphics, y, topCategories(book), SccGui.MUTED);
            }

            y = this.line(
               graphics,
               y,
               manager.loadedFromCache() ? Component.translatable("scc.analysis.fromcache").getString() : Component.translatable("scc.analysis.saved").getString(),
               SccGui.MUTED
            );
            break;
         case ERROR:
            y = this.line(graphics, y, Component.translatable("scc.analysis.state.error", manager.message()).getString(), SccGui.BAD);
      }

      int barY = this.top + this.panelH - 46;
      int barWidth = this.panelW - 16;
      graphics.fill(this.left + 8, barY, this.left + 8 + barWidth, barY + 10, SccGui.BAR_BG);
      double progress = Math.max(0.0, Math.min(1.0, manager.progress()));
      int filled = (int)(barWidth * progress);
      if (filled > 0) {
         graphics.fill(this.left + 8, barY, this.left + 8 + filled, barY + 10, manager.isReady() ? SccGui.GOOD : SccGui.ACCENT);
      }

      SccGui.panel(graphics, this.left + 8, barY, barWidth, 10, 0);
      String percent = String.format("%.0f%%", progress * 100.0);
      boolean darkText = filled >= barWidth / 2;
      graphics.drawString(this.font, percent, this.left + 8 + (barWidth - this.font.width(percent)) / 2, barY + 1, darkText ? SccGui.BG : SccGui.TEXT, false);
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);

      for (SccButton button : this.buttons) {
         if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, this.font, button.tooltip, mouseX, mouseY);
            break;
         }
      }

      if (manager.isReady() && !this.autoOpenDone && this.pendingTarget != null) {
         this.autoOpenDone = true;
         CalculatorScreen.open(this.pendingTarget, this.parent);
      }

      if (manager.state() != this.lastState) {
         this.lastState = manager.state();
         this.rebuildButtons();
      }
   }

   private static String phaseText(AnalysisManager manager) {
      AnalysisJob.Phase phase = manager.phase();
      if (phase == null) {
         return "";
      }

      return switch (phase) {
         case SCAN -> Component.translatable("scc.analysis.phase.scan").getString();
         case LINK -> Component.translatable("scc.analysis.phase.link").getString();
         case SEED -> Component.translatable("scc.analysis.phase.seed").getString();
         case SOLVE -> Component.translatable("scc.analysis.phase.solve").getString();
         case CYCLES -> Component.translatable("scc.analysis.phase.cycles").getString();
         case SELECT -> Component.translatable("scc.analysis.phase.select").getString();
         case LOOPS -> Component.translatable("scc.analysis.phase.loops").getString();
         case DONE -> Component.translatable("scc.analysis.phase.done").getString();
      };
   }

   private static String topCategories(RecipeBook book) {
      ArrayList<Entry<ResourceLocation, Integer>> entries = new ArrayList<>(book.typeCounts().entrySet());
      entries.sort((first, second) -> second.getValue() - first.getValue());
      StringBuilder text = new StringBuilder();
      int shown = 0;

      for (Entry<ResourceLocation, Integer> entry : entries) {
         if (shown++ >= 8) {
            break;
         }

         if (text.length() > 0) {
            text.append("  -  ");
         }

         text.append(entry.getKey()).append(' ').append(entry.getValue());
      }

      return text.toString();
   }

   private int line(GuiGraphics graphics, int y, String text, int color) {
      graphics.drawString(this.font, this.font.plainSubstrByWidth(text, this.panelW - 16), this.left + 8, y, color, false);
      return y + 11;
   }

   private int wrap(GuiGraphics graphics, int y, String text, int color) {
      int bottom = this.top + this.panelH - 50;

      for (FormattedCharSequence sequence : this.font.split(Component.literal(text), this.panelW - 16)) {
         if (y + 8 > bottom) {
            break;
         }

         graphics.drawString(this.font, sequence, this.left + 8, y, color, false);
         y += 10;
      }

      return y;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton sccButton : this.buttons) {
         if (sccButton.click(mouseX, mouseY)) {
            return true;
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   public void onClose() {
      this.minecraft.setScreen(this.parent);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }
}
