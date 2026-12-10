package de.scc.calculator.client.screen;

import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of SCC 1.6.5 {@code CraftingTerminalScreen}.
 *
 * <p>Name mapping: {@code CraftingTerminalMenu} is
 * {@link SccCraftingTerminalMenu}; {@code PacketDistributor} is
 * {@link PlatformNetworkClient}. The original's private {@code gridLeft()}/
 * {@code gridTop()} (the 3x3 crafting grid) are renamed
 * {@code craftGridLeft()}/{@code craftGridTop()} because the Fabric base
 * exposes the storage-grid origin under the original names for recipe viewers.</p>
 *
 * <p>Adaptations: the port's {@code SccConfig} does not carry
 * {@code craftingRows}, so the client-side layout hint is not saved; the server
 * layout is still requested through {@link TerminalLayoutPayload}.</p>
 *
 * <p>Omitted: the original {@code terminalSide()} override
 * ({@code CraftingTerminalScreen.java:74-77}) because
 * {@link SccCraftingTerminalMenu} carries no side (the original menu has it at
 * {@code CraftingTerminalMenu.java:83,195,237-238}; the port menu at
 * {@code SccCraftingTerminalMenu.java:114-124}), and the port resolves a hosted
 * terminal by host lookup in
 * {@code SccNetworkTerminalScreen.terminal()} ({@code SccNetworkTerminalScreen.java:640-647}),
 * which prefers the bus's last opened menu side
 * ({@code SccTerminalBlock.java:87-89}); also omitted is the unused private
 * {@code half()} helper ({@code CraftingTerminalScreen.java:50-52}), which needs
 * the original {@code CraftingTerminalMenu.wide()}.</p>
 */
public final class SccCraftingTerminalScreen extends SccNetworkTerminalScreen<SccCraftingTerminalMenu> {
   private static final int[] LAYOUTS = new int[]{2, 3, 4, 5, 6, 8, 10, 12, 14, 16};
   private final List<SccButton> buttons = new ArrayList<>();
   private int shift;
   @Nullable
   private SccButton choose;
   private boolean choosing;
   private static final int CHOICE_COLS = 6;
   @Nullable
   private SccButton reanalyse;
   @Nullable
   private SccButton clear;

   public SccCraftingTerminalScreen(SccCraftingTerminalMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.applyLayout();
   }

   private int rows() {
      return this.menu.rows();
   }

   private void applyLayout() {
      this.shift = this.menu.shift();
      this.imageWidth = SccCraftingTerminalMenu.widthOf(menu.cols());
      this.imageHeight = SccCraftingTerminalMenu.invY(menu.cols()) + 58 + 24 + menu.shift();
      this.inventoryLabelX = SccCraftingTerminalMenu.invX(this.menu.cols());
      this.inventoryLabelY = SccCraftingTerminalMenu.invY(this.menu.cols()) - 11 + this.shift;
   }

   @Override
   protected int cols() {
      return this.menu.cols();
   }

   @Override
   protected int minCols() {
      return 9;
   }

   @Override
   protected int maxCols() {
      return 18;
   }

   @Override
   protected net.minecraft.core.BlockPos terminalPos() {
      return this.menu.pos();
   }

   @Override
   protected int gridRows() {
      return this.rows();
   }

   @Override
   protected int minRows() {
      return LAYOUTS[0];
   }

   @Override
   protected int maxRows() {
      return LAYOUTS[LAYOUTS.length - 1];
   }

   @Override
   protected void sendLayout(int rows, int columns) {
      // The port's SccConfig does not carry craftingRows (original CraftingTerminalScreen.java:96-97).
      PlatformNetworkClient.sendTerminalLayout(this.terminalPos(), TerminalLayoutPayload.CRAFTING, rows, columns);
   }

   private int shift() {
      return this.shift;
   }

   @Override
   protected void buildExtraEntries(List<TerminalBar.Entry> entries) {
      entries.add(TerminalBar.entry("layout", "layout", Component.translatable("scc.gui.terminal.bar.layout"), () -> {
         int current = this.rows();
         int next = LAYOUTS[0];
         for (int index = 0; index < LAYOUTS.length; index++) {
            if (LAYOUTS[index] == current) {
               next = LAYOUTS[(index + 1) % LAYOUTS.length];
               break;
            }
         }
         if (next > this.fitRows()) {
            next = LAYOUTS[0];
         }
         PlatformNetworkClient.sendTerminalLayout(this.terminalPos(), TerminalLayoutPayload.CRAFTING,
               next, this.menu.cols());
      }).state(Component.literal(String.valueOf(this.rows())))
            .help(Component.translatable("scc.gui.crafting_terminal.layout.tip")));
   }

   @Override
   protected void init() {
      this.applyLayout();
      super.init();
      int fit = this.fitRows();
      int want = this.rows();
      if (want > fit) {
         want = LAYOUTS[0];
         for (int layout : LAYOUTS) {
            if (layout <= fit) {
               want = layout;
            }
         }
      }
      int columns = Math.min(this.menu.cols(), this.fitCols());
      if (want < this.rows() || columns < this.menu.cols()) {
         this.sendLayout(Math.min(want, this.rows()), columns);
      }

      this.buttons.clear();
      this.clear = new SccButton("", () -> this.send(SccCraftingTerminalMenu.ACTION_CLEAR))
            .bounds(this.clearX(), this.clearY(), 12, 12)
            .tooltip(Component.translatable("scc.gui.crafting_terminal.clear.tip").getString());
      this.reanalyse = new SccButton(
            Component.translatable("scc.gui.crafting_terminal.reanalyse").getString(), () -> {
               AnalysisManager.get().reanalyse();
               CraftSim.invalidate();
               TerminalList.invalidate();
               this.invalidateList();
            }).bounds(this.craftGridLeft() + 72, this.craftGridTop() + 2, 50, 14)
            .tooltip(Component.translatable("scc.gui.crafting_terminal.reanalyse.tip").getString());
      this.reanalyse.alert = true;
      this.buttons.add(this.reanalyse);
      this.choose = SccSettings.action(
            new SccButton(Component.translatable("scc.gui.crafting_terminal.choose").getString(),
                  () -> this.choosing = !this.choosing),
            "cycle",
            Component.translatable("scc.gui.crafting_terminal.choose"),
            Component.translatable("scc.gui.crafting_terminal.choose.tip"));
      this.choosing = false;
   }

   private int resultX() {
      return this.leftPos + SccCraftingTerminalMenu.resultX(this.menu.cols());
   }

   private int resultY() {
      return this.topPos + SccCraftingTerminalMenu.resultY(this.menu.cols()) + this.shift();
   }

   private int craftGridLeft() {
      return this.leftPos + SccCraftingTerminalMenu.gridX(this.menu.cols());
   }

   private int craftGridTop() {
      return this.topPos + SccCraftingTerminalMenu.gridY(this.menu.cols()) + this.shift();
   }

   private int[] choiceBox() {
      int count = this.menu.choices().size();
      int perRow = Math.min(CHOICE_COLS, Math.max(1, count));
      int rows = (count + perRow - 1) / perRow;
      int width = perRow * 18 + 4;
      int height = rows * 18 + 4;
      int x = Math.min(this.resultX() - 2, this.leftPos + this.imageWidth - width - 2);
      int y = this.resultY() - 4 - height;
      return new int[]{x, y, width, height, perRow};
   }

   private int choiceAt(double mouseX, double mouseY) {
      if (!this.choosing || this.menu.choices().size() < 2) {
         return -1;
      }
      int[] box = this.choiceBox();
      for (int index = 0; index < this.menu.choices().size(); index++) {
         int x = box[0] + 2 + index % box[4] * 18;
         int y = box[1] + 2 + index / box[4] * 18;
         if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
            return index;
         }
      }
      return -1;
   }

   private void renderChoices(GuiGraphics graphics, int mouseX, int mouseY) {
      boolean available = this.menu.choices().size() >= 2;
      if (!available) {
         this.choosing = false;
      }
      if (this.choose == null || !available) {
         return;
      }
      this.choose.bounds(this.resultX() + 20, this.resultY() + 2, 12, 12);
      this.choose.toggled(this.choosing);
      this.choose.render(graphics, this.font, mouseX, mouseY);
      if (!this.choosing) {
         return;
      }
      int[] box = this.choiceBox();
      graphics.pose().pushPose();
      graphics.pose().translate(0.0F, 0.0F, 300.0F);
      SccGui.panel(graphics, box[0], box[1], box[2], box[3], SccGui.BG);
      List<ItemStack> choices = this.menu.choices();
      int hovered = this.choiceAt(mouseX, mouseY);
      for (int index = 0; index < choices.size(); index++) {
         int x = box[0] + 2 + index % box[4] * 18;
         int y = box[1] + 2 + index / box[4] * 18;
         if (index == this.menu.choice()) {
            graphics.fill(x, y, x + 18, y + 18, SccGui.TAB_SEL_FLAT);
         }
         if (index == hovered) {
            graphics.fill(x, y, x + 18, y + 18, SccGui.ROW_HOVER);
         }
         graphics.renderItem(choices.get(index), x + 1, y + 1);
         graphics.renderItemDecorations(this.font, choices.get(index), x + 1, y + 1);
      }
      graphics.pose().popPose();
   }

   private int clearX() {
      return this.craftGridLeft() + 54 + 3;
   }

   private int clearY() {
      return this.craftGridTop() - 1;
   }

   private void syncReanalyse() {
      if (this.reanalyse != null) {
         boolean dirty = AnalysisManager.get().isDirty();
         if (dirty != this.buttons.contains(this.reanalyse)) {
            if (dirty) {
               this.buttons.add(this.reanalyse);
            } else {
               this.buttons.remove(this.reanalyse);
            }
         }
      }
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      SccGui.well(graphics, this.leftPos + 8, this.topPos + 32, this.cols(), this.rows());
      SccGui.slotGridLight(graphics, this.leftPos + 8, this.topPos + 32, this.cols(), this.rows());
      int gridX = this.craftGridLeft();
      int gridY = this.craftGridTop();
      StarFx.section(graphics, this.font, "", this.leftPos + 7, gridY - 9,
            this.leftPos + this.imageWidth - 7, this.frameRgb());
      boolean ready = this.resultReady();
      if (ready) {
         StarFx.glow(graphics, this.resultX() + 8, this.resultY() + 8, 16, this.frameRgb(), 0.9F);
      }
      SccGui.slotsAround(graphics, gridX, gridY, 3, 3);
      SccGui.slotAround(graphics, this.resultX(), this.resultY());
      SccGui.arrow(graphics, gridX + 58, gridY + 27, 14, SccGui.ACCENT);
      if (ready) {
         StarFx.beam(graphics, gridX + 58, gridY + 27, gridX + 70, gridY + 27, 16777215, 0.9F, 0.04F);
      }

      int inventoryY = this.topPos + SccCraftingTerminalMenu.invY(this.menu.cols()) + this.shift();
      int inventoryX = this.leftPos + SccCraftingTerminalMenu.invX(this.menu.cols());
      SccGui.well(graphics, inventoryX - 1, inventoryY - 1, 9, 3);
      SccGui.slotsAround(graphics, inventoryX, inventoryY, 9, 3);
      SccGui.well(graphics, inventoryX - 1, inventoryY + 57, 9, 1);
      SccGui.slotsAround(graphics, inventoryX, inventoryY + 58, 9, 1);
   }

   private boolean resultReady() {
      int x = SccCraftingTerminalMenu.resultX(this.menu.cols());
      int y = SccCraftingTerminalMenu.resultY(this.menu.cols()) + this.shift();
      for (Slot slot : this.menu.slots) {
         if (slot.x == x && slot.y == y) {
            return slot.hasItem();
         }
      }
      return false;
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.rebuild();
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      this.renderCommon(graphics, mouseX, mouseY);
      this.syncReanalyse();
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (this.clear != null) {
         this.clear.bounds(this.clearX(), this.clearY(), 12, 12);
         boolean over = this.clear.isOver(mouseX, mouseY);
         SccGui.cross(graphics, this.clearX(), this.clearY(), 12, over ? SccGui.BAD_HOVER : SccGui.BAD);
      }

      ItemStack hovered = this.renderGrid(graphics, mouseX, mouseY);
      this.renderChoices(graphics, mouseX, mouseY);
      if (!this.modalOpen()) {
         int choice = this.choiceAt(mouseX, mouseY);
         if (choice >= 0) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 310.0F);
            SccGui.renderItemTooltip(graphics, this.font, this.menu.choices().get(choice), mouseX, mouseY);
            graphics.pose().popPose();
            return;
         }
         if (this.choose != null && this.menu.choices().size() >= 2 && this.choose.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, this.font, List.of(
                  Component.translatable("scc.gui.crafting_terminal.choose"),
                  Component.translatable("scc.gui.crafting_terminal.choose.tip").withStyle(ChatFormatting.GRAY)),
                  mouseX, mouseY);
            return;
         }
         if (this.clear != null && this.clear.isOver(mouseX, mouseY) && this.clear.tooltip != null) {
            SccGui.tooltip(graphics, this.font, this.clear.tooltip, mouseX, mouseY);
            return;
         }
         for (SccButton button : this.buttons) {
            if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
               SccGui.tooltip(graphics, this.font, button.tooltip, mouseX, mouseY);
               return;
            }
         }
      }

      if (!this.renderCommonTooltips(graphics, mouseX, mouseY, hovered)) {
         this.renderTooltip(graphics, mouseX, mouseY);
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (!this.modalOpen()) {
         int choice = this.choiceAt(mouseX, mouseY);
         if (choice >= 0) {
            this.send(SccCraftingTerminalMenu.ACTION_PICK_RECIPE + choice);
            this.choosing = false;
            return true;
         }
         if (this.choose != null && this.menu.choices().size() >= 2 && this.choose.click(mouseX, mouseY)) {
            return true;
         }
         if (this.choosing) {
            this.choosing = false;
            return true;
         }
         if (this.clear != null && this.clear.click(mouseX, mouseY)) {
            return true;
         }
         for (SccButton action : this.buttons) {
            if (action.click(mouseX, mouseY)) {
               return true;
            }
         }
      }
      return this.handleCommonClick(mouseX, mouseY, button) ? true : super.sccMouseClicked(mouseX, mouseY, button);
   }
}
