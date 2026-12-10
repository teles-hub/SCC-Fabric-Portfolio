package de.scc.calculator.client.screen;

import de.scc.calculator.client.OrderBookClient;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.SccNotice;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * Faithful port of SCC 1.6.5 {@code TerminalScreen}: the plain storage terminal.
 *
 * <p>Name mapping: the original {@code TerminalScreen} keeps its role as
 * {@link SccTerminalScreen}; {@code TerminalMenu} is
 * {@link SccTerminalMenu} and {@code PacketDistributor} is
 * {@link PlatformNetworkClient}. The original class is only the geometry plus
 * {@code renderBg}/{@code sccRender}/{@code sccMouseClicked} on top of
 * {@link SccNetworkTerminalScreen}.</p>
 *
 * <p>Port-only addition kept from the previous screen: the network-tier upgrade
 * panel (opened from an extra terminal-bar entry), because
 * {@code UpgradeConfirmPanel} is already part of the port and its preview
 * payload is still registered.</p>
 *
 * <p>Omitted: the original {@code terminalSide()} override
 * ({@code TerminalScreen.java:50-53}) because {@link SccTerminalMenu} carries
 * no side (the original menu has it at {@code TerminalMenu.java:44,188-193};
 * the port menu at {@code SccTerminalMenu.java:22-28}). The port resolves a
 * hosted terminal by host lookup in
 * {@code SccNetworkTerminalScreen.terminal()} ({@code SccNetworkTerminalScreen.java:640-647}),
 * which prefers the bus's last opened menu side
 * ({@code SccTerminalBlock.java:87-89}).</p>
 */
public final class SccTerminalScreen extends SccNetworkTerminalScreen<SccTerminalMenu> {
   private UpgradeConfirmPanel upgrade;
   private boolean ordersOpen;
   private int orderPage;

   private int rows() {
      return this.menu.rows();
   }

   private int shift() {
      return this.menu.shift();
   }

   public SccTerminalScreen(SccTerminalMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = widthOf(menu.cols());
      this.imageHeight = 228 + menu.shift();
      this.inventoryLabelX = SccTerminalMenu.invX(menu.cols());
      this.inventoryLabelY = 135 + menu.shift();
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
      return 3;
   }

   @Override
   protected int maxRows() {
      return 18;
   }

   @Override
   protected void sendLayout(int rows, int columns) {
      PlatformNetworkClient.sendTerminalLayout(this.terminalPos(), TerminalLayoutPayload.PLAIN, rows, columns);
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      int inventoryY = this.topPos + 146 + this.shift();
      int inventoryX = this.leftPos + SccTerminalMenu.invX(this.cols());
      SccGui.begin();
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      SccGui.well(graphics, this.leftPos + 8, this.topPos + 32, this.cols(), this.rows());
      SccGui.slotGridLight(graphics, this.leftPos + 8, this.topPos + 32, this.cols(), this.rows());
      SccGui.well(graphics, inventoryX - 1, inventoryY - 1, 9, 3);
      SccGui.slotsAround(graphics, inventoryX, inventoryY, 9, 3);
      SccGui.well(graphics, inventoryX - 1, inventoryY + 57, 9, 1);
      SccGui.slotsAround(graphics, inventoryX, inventoryY + 58, 9, 1);
      SccGui.end(graphics);
      StarFx.section(graphics, this.font, "", this.leftPos + 7, inventoryY - 9,
            this.leftPos + this.imageWidth - 7, this.frameRgb());
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.rebuild();
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      this.renderCommon(graphics, mouseX, mouseY);
      ItemStack hovered = this.renderGrid(graphics, mouseX, mouseY);
      if (this.upgrade != null) {
         graphics.fill(this.leftPos, this.topPos, this.leftPos + this.imageWidth,
               this.topPos + this.imageHeight, SccGui.MODAL_VEIL);
         this.upgrade.render(graphics, this.font, mouseX, mouseY);
         return;
      }
      if (this.ordersOpen) {
         this.renderOrders(graphics, mouseX, mouseY);
         return;
      }
      if (!this.renderCommonTooltips(graphics, mouseX, mouseY, hovered)) {
         this.renderTooltip(graphics, mouseX, mouseY);
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.ordersOpen) {
         return this.ordersClick(mouseX, mouseY, button);
      }
      if (this.upgrade != null) {
         this.upgrade.mouseClicked(mouseX, mouseY);
         return true;
      }
      return this.handleCommonClick(mouseX, mouseY, button) ? true : super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.ordersOpen) {
         int perPage = this.ordersPerPage();
         int pageCount = Math.max(1, (OrderBookClient.lists().size() + perPage - 1) / perPage);
         this.orderPage = (this.orderPage + (scrollY > 0 ? -1 : 1) + pageCount) % pageCount;
         return true;
      }
      if (this.upgrade != null) {
         return this.upgrade.mouseScrolled(scrollY);
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.ordersOpen) {
         if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.ordersOpen = false;
            return true;
         }
         if (keyCode == GLFW.GLFW_KEY_R) {
            this.reserveHeldItem();
            return true;
         }
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
      if (this.upgrade != null) {
         if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.upgrade = null;
            return true;
         }
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
      if (keyCode == GLFW.GLFW_KEY_R && !this.modalOpen()
            && (this.search == null || !this.search.isFocused())) {
         this.reserveHeldItem();
         return true;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   @Override
   protected boolean modalOpen() {
      return this.upgrade != null || this.ordersOpen || super.modalOpen();
   }

   // ---- Upgrade panel (port-only addition) ---------------------------------

   @Override
   protected void buildExtraEntries(List<TerminalBar.Entry> entries) {
      super.buildExtraEntries(entries);
      entries.add(TerminalBar.entry("upgrade", "controller",
            Component.translatable("scc.gui.controller.upgrade"), this::openUpgrade)
            .help(Component.translatable("scc.gui.controller.upgrade.tip")));
      entries.add(TerminalBar.entry("orders", "orders",
            Component.translatable("screen.scc.terminal.orders_short"), () -> {
               this.ordersOpen = true;
               OrderBookClient.refresh(menu.pos(), true);
            }).help(Component.translatable("scc.gui.orderlist.open.tip")));
   }

   /**
    * Port-only order-list overlay restored from the pre-faithful terminal shell:
    * it reserves the held item and lets the player plan a saved list. The full
    * editor remains the faithful {@link OrderListScreen} behind the "lists" entry.
    */
   private void reserveHeldItem() {
      boolean saved = PlatformNetworkClient.reserveHeldItem(menu.pos());
      SccNotice.show(ItemStack.EMPTY, Component.translatable(saved
            ? "screen.scc.terminal.reserve_sent" : "screen.scc.terminal.reserve_empty"), saved);
   }

   private int[] ordersBox() {
      return new int[]{this.leftPos + 6, this.topPos + 20, this.imageWidth - 12,
            Math.min(160, this.imageHeight - 34)};
   }

   private int ordersPerPage() {
      return Math.max(1, (this.ordersBox()[3] - 42) / 10);
   }

   private int ordersLineAt(double mouseX, double mouseY) {
      int[] box = this.ordersBox();
      if (mouseX < box[0] + 6 || mouseX >= box[0] + box[2] - 6) {
         return -1;
      }
      int relative = (int) (mouseY - (box[1] + 20));
      if (relative < 0) {
         return -1;
      }
      int line = relative / 10;
      return line < this.ordersPerPage() ? line : -1;
   }

   private void renderOrders(GuiGraphics graphics, int mouseX, int mouseY) {
      graphics.fill(this.leftPos, this.topPos, this.leftPos + this.imageWidth,
            this.topPos + this.imageHeight, SccGui.MODAL_VEIL);
      int[] box = this.ordersBox();
      int x = box[0];
      int y = box[1];
      int width = box[2];
      int height = box[3];
      SccGui.panel(graphics, x, y, width, height, SccGui.PANEL);
      SccGui.header(graphics, x + 1, y + 1, width - 2, 14);
      graphics.drawString(this.font, Component.translatable("screen.scc.terminal.orders_short").getString(),
            x + 6, y + 4, SccGui.ACCENT, false);

      List<OrderBookClient.ListView> lists = OrderBookClient.lists();
      int perPage = this.ordersPerPage();
      int pageCount = Math.max(1, (lists.size() + perPage - 1) / perPage);
      this.orderPage = Math.max(0, Math.min(pageCount - 1, this.orderPage));
      int first = this.orderPage * perPage;
      int shown = Math.min(perPage, Math.max(0, lists.size() - first));
      int lineY = y + 20;
      for (int index = 0; index < shown; index++) {
         OrderBookClient.ListView summary = lists.get(first + index);
         String label = (summary.topUp() ? "* " : "") + summary.name() + " (" + summary.lines().size() + ")";
         SccGui.clipped(graphics, this.font, label, x + 6, lineY + index * 10, width - 12,
               this.ordersLineAt(mouseX, mouseY) == index ? SccGui.ACCENT : SccGui.TEXT);
      }
      if (lists.isEmpty()) {
         graphics.drawString(this.font,
               Component.translatable("screen.scc.terminal.order_book_empty").getString(),
               x + 6, lineY, SccGui.MUTED, false);
      } else if (lists.size() > perPage) {
         graphics.drawString(this.font, Component.literal((this.orderPage + 1) + "/" + pageCount),
               x + width - 30, y + height - 12, SccGui.MUTED, false);
      }
      String hint = "[R] " + Component.translatable("screen.scc.terminal.reserve_short").getString();
      graphics.drawString(this.font, hint, x + 6, y + height - 12, SccGui.MUTED, false);
      if (lists.stream().anyMatch(OrderBookClient.ListView::topUp)) {
         graphics.drawString(this.font, Component.translatable("screen.scc.terminal.reserve_hint"),
               x + 6, y + height - 22, SccGui.WARN, false);
      }
   }

   private boolean ordersClick(double mouseX, double mouseY, int button) {
      int[] box = this.ordersBox();
      boolean outside = mouseX < box[0] || mouseX >= box[0] + box[2]
            || mouseY < box[1] || mouseY >= box[1] + box[3];
      if (button == 1 || outside) {
         this.ordersOpen = false;
         return true;
      }
      int index = this.ordersLineAt(mouseX, mouseY);
      List<OrderBookClient.ListView> lists = OrderBookClient.lists();
      int target = this.orderPage * this.ordersPerPage() + index;
      if (index >= 0 && target >= 0 && target < lists.size()) {
         OrderBookClient.ListView order = lists.get(target);
         PlatformNetworkClient.planOrderList(menu.pos(), order.id());
         SccNotice.show(ItemStack.EMPTY, Component.translatable(
               "screen.scc.terminal.order_plan_sent", order.name()), true);
         this.ordersOpen = false;
      }
      return true;
   }

   private void openUpgrade() {
      if (this.upgrade == null) {
         this.upgrade = this.newUpgradePanel();
         this.upgrade.layout(this.width, this.height);
      }
      PlatformNetworkClient.sendToServer(ControllerUpgradePayload.preview(this.menu.pos(), SccTier.RED_DWARF));
      if (this.search != null) {
         this.search.setFocused(false);
         this.setFocused(null);
      }
   }

   private UpgradeConfirmPanel newUpgradePanel() {
      return new UpgradeConfirmPanel(new UpgradeConfirmPanel.Host() {
         @Override
         public void requestUpgradePreview(SccTier tier) {
            PlatformNetworkClient.sendToServer(ControllerUpgradePayload.preview(SccTerminalScreen.this.menu.pos(), tier));
         }

         @Override
         public void startUpgrade(SccTier tier, String budget, String priority) {
            PlatformNetworkClient.sendToServer(
                  ControllerUpgradePayload.start(SccTerminalScreen.this.menu.pos(), tier, budget, priority));
         }

         @Override
         public void stopUpgrade() {
            PlatformNetworkClient.sendToServer(ControllerUpgradePayload.stop(SccTerminalScreen.this.menu.pos()));
         }

         @Override
         public void closeUpgrade() {
            SccTerminalScreen.this.upgrade = null;
         }
      });
   }

   public static void acceptUpgradePreview(UpgradePreviewPayload payload) {
      if (!(Minecraft.getInstance().screen instanceof SccTerminalScreen screen)
            || !screen.menu.pos().equals(payload.pos())) {
         return;
      }
      // A late response must not reopen a panel the player already closed.
      if (screen.upgrade == null) {
         return;
      }
      screen.upgrade.accept(payload);
      screen.upgrade.layout(screen.width, screen.height);
   }
}
