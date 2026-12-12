package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccTransmitterMenu;
import de.scc.calculator.network.SccWirelessReceiverBlockEntity;
import de.scc.calculator.network.SccWirelessTransmitterBlockEntity;
import de.scc.calculator.network.WirelessAccess;
import de.scc.calculator.registry.SccNetworkBlocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.7.1 {@code TransmitterScreen}.
 *
 * <p>The panel layout, animated stage, range badge, state counters, receiver
 * list with scrollbar, bottom buttons, two-step relink dialog, tooltips, scroll
 * and Escape handling mirror the original.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>The original is a standalone {@code SccPanelScreen} fed by
 *    {@code TransmitterViewPayload} and driven by
 *    {@code TransmitterActionPayload}. Fabric opens it through
 *    {@link SccTransmitterMenu}, so it extends {@link SccContainerScreen} and
 *    the view is rebuilt from the synced block entity plus the menu data
 *    (default flag, movable/unknown counts). Toggle-default and relink are menu
 *    buttons handled by the menu.</li>
 *    <li>Receiver rows come from the transmitter's synced known-receiver
 *    list. The live heartbeat set is server-only, so a row can only be
 *    classified as linked/idle, chunk-not-loaded or out of range; the live
 *    counter and the stage particles use the menu's authoritative receiver
 *    count. Waiting rows (pending relink) are likewise server-only.</li>
 *    <li>The {@code mine} star needs the receiver owner; it is shown when the
 *    receiver block entity is loaded on the client and reports this player.</li>
 *    <li>The relink result view has no Fabric payload equivalent: after the
 *    menu action the list stays and the result counters/back button are
 *    omitted. {@code TransmitterScreen.receive} does not exist here.</li>
 *    <li>The previous Fabric screen's three virtual upgrade slots are not part
 *    of the original panel; upgrades are still installed by using them on the
 *    transmitter block.</li>
 * </ul>
 */
public final class SccTransmitterScreen extends SccContainerScreen<SccTransmitterMenu> {
   private static final int ROW_H = 13;
   private static final int STAGE_W = 86;
   private static final int STAGE_H = 66;
   private static final int LIVE = 0;
   private static final int IDLE = 1;
   private static final int ASLEEP = 2;
   private static final int OUT_OF_RANGE = 3;
   private static final int WAITING = 4;
   private final List<SccButton> buttons = new ArrayList<>();
   private final List<SccButton> dialogButtons = new ArrayList<>();
   private int scroll;
   private int confirm;
   private View data;

   public SccTransmitterScreen(SccTransmitterMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.titleLabelX = -10000;
      this.titleLabelY = -10000;
      this.inventoryLabelX = -10000;
      this.inventoryLabelY = -10000;
   }

   @Override
   protected void init() {
      this.imageWidth = Math.min(this.width - 16, 340);
      this.imageHeight = Math.min(this.height - 16, 236);
      super.init();
      this.data = this.view();
      this.rebuild();
   }

   @Override
   protected void containerTick() {
      super.containerTick();
      View next = this.view();
      if (!next.equals(this.data)) {
         this.data = next;
         this.rebuild();
      }
   }

   @Nullable
   private SccWirelessTransmitterBlockEntity transmitter() {
      if (this.minecraft == null || this.minecraft.level == null) {
         return null;
      }
      return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof SccWirelessTransmitterBlockEntity value ? value : null;
   }

   /**
    * Rebuilds the original {@code TransmitterViewPayload} from the port's data
    * sources. Fields that only the NeoForge payload carried are documented in
    * the class javadoc.
    */
   private View view() {
      SccWirelessTransmitterBlockEntity transmitter = this.transmitter();
      BlockPos pos = this.menu.pos();
      String dim = this.minecraft == null || this.minecraft.level == null
            ? "" : this.minecraft.level.dimension().location().toString();
      return new View(
            pos,
            dim,
            transmitter == null ? 0 : transmitter.rangeUpgrades(),
            transmitter != null && transmitter.infinite(),
            transmitter != null && transmitter.dimensional(),
            this.menu.isDefault(),
            this.mayBuild(transmitter),
            this.rows(transmitter, dim),
            this.menu.movable(),
            this.menu.unknown()
      );
   }

   private boolean mayBuild(@Nullable SccWirelessTransmitterBlockEntity transmitter) {
      if (transmitter == null || this.minecraft == null || this.minecraft.player == null) {
         return false;
      }
      // The menu resolves the ACL on the server and syncs the answer; the client
      // cannot resolve team rights on its own.
      return this.menu.canConfigure();
   }

   private List<Row> rows(@Nullable SccWirelessTransmitterBlockEntity transmitter, String dim) {
      if (transmitter == null) {
         return List.of();
      }
      List<Row> rows = new ArrayList<>();
      for (GlobalPos endpoint : transmitter.knownReceivers()) {
         String rowDim = endpoint.dimension().location().toString();
         BlockPos rowPos = endpoint.pos();
         boolean sameDim = rowDim.equals(dim);
         int code;
         if (sameDim && (this.minecraft == null || this.minecraft.level == null || !this.minecraft.level.hasChunkAt(rowPos))) {
            code = ASLEEP;
         } else if (!transmitter.reaches(endpoint.dimension(), rowPos)) {
            code = OUT_OF_RANGE;
         } else {
            code = IDLE;
         }
         boolean mine = sameDim && this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null
               && this.minecraft.level.hasChunkAt(rowPos)
               && this.minecraft.level.getBlockEntity(rowPos) instanceof SccWirelessReceiverBlockEntity receiver
               && this.minecraft.player.getUUID().equals(receiver.owner());
         rows.add(new Row(rowDim, rowPos.asLong(), code, mine));
      }
      rows.sort(Comparator.comparingInt(Row::code).thenComparing(Row::dim).thenComparingLong(Row::pos));
      return rows;
   }

   private void rebuild() {
      this.buttons.clear();
      this.dialogButtons.clear();
      int y = this.topPos + this.imageHeight - 21;
      boolean isDefault = this.data.isDefault();
      SccButton toggle = new SccButton(
            Component.translatable(isDefault ? "scc.gui.tx.btn.default.on" : "scc.gui.tx.btn.default.off").getString(),
            () -> this.send(SccTransmitterMenu.ACTION_TOGGLE_DEFAULT))
         .bounds(this.leftPos + 6, y, 92, 15)
         .icon(isDefault ? "check" : "flag")
         .tooltip(Component.translatable(isDefault ? "scc.gui.tx.btn.default.on.tip" : "scc.gui.tx.btn.default.off.tip").getString());
      toggle.active = this.data.mayBuild();
      this.buttons.add(toggle);
      String relink = this.data.movable() > 0
         ? Component.translatable("scc.gui.tx.btn.relink", this.data.movable()).getString()
         : Component.translatable("scc.gui.tx.btn.relink.none").getString();
      SccButton move = new SccButton(relink, () -> {
         this.confirm = 1;
         this.rebuild();
      })
         .bounds(this.leftPos + 102, y, this.imageWidth - 102 - 70, 15)
         .icon("link")
         .tooltip(Component.translatable(this.data.mayBuild() ? "scc.gui.tx.btn.relink.tip" : "scc.gui.tx.nobuild").getString());
      move.active = this.data.mayBuild() && this.data.movable() > 0;
      this.buttons.add(move);
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
               .bounds(this.leftPos + this.imageWidth - 64, y, 58, 15)
               .icon("close")
         );

      if (this.confirm > 0) {
         int dialogW = Math.min(this.imageWidth - 40, 260);
         int dialogX = this.leftPos + (this.imageWidth - dialogW) / 2;
         int dialogY = this.dialogY();
         int dialogH = this.dialogH();
         String yes = this.confirm == 1
            ? Component.translatable("scc.gui.tx.confirm.yes").getString()
            : Component.translatable("scc.gui.tx.confirm.go", this.data.movable()).getString();
         this.dialogButtons.add(new SccButton(yes, () -> {
            if (this.confirm == 1) {
               this.confirm = 2;
               this.rebuild();
            } else {
               this.confirm = 0;
               this.send(SccTransmitterMenu.ACTION_RELINK);
               this.rebuild();
            }
         }).bounds(dialogX + 8, dialogY + dialogH - 21, (dialogW - 24) / 2 + 20, 15).icon(this.confirm == 1 ? "arrow_right" : "link"));
         this.dialogButtons.add(new SccButton(Component.translatable("scc.gui.tx.confirm.no").getString(), () -> {
            this.confirm = 0;
            this.rebuild();
         }).bounds(dialogX + 16 + (dialogW - 24) / 2 + 20, dialogY + dialogH - 21, (dialogW - 24) / 2 - 20, 15).icon("close"));
      }
   }

   private void send(int action) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, action);
      }
   }

   private int dialogY() {
      return this.topPos + this.imageHeight / 2 - this.dialogH() / 2;
   }

   private int dialogH() {
      return 96;
   }

   @Override
   protected boolean modalOpen() {
      return this.confirm > 0;
   }

   private int rgb() {
      return this.data.dimensional() ? 11566335 : (this.data.infinite() ? 6277624 : 8116367);
   }

   private static int stateRgb(int code) {
      return switch (code) {
         case 0, 10 -> 8116367;
         case 1 -> 6277624;
         case 2 -> 9279403;
         case 3, 11 -> 15899214;
         case 4, 12 -> 15909198;
         default -> 15757688;
      };
   }

   private String rangeText() {
      if (this.data.dimensional()) {
         return Component.translatable("scc.gui.tx.range.anywhere").getString();
      }
      if (this.data.infinite()) {
         return Component.translatable("scc.gui.tx.range.dimension").getString();
      }
      int blocks = 32 + this.data.range() * 32;
      return Component.translatable("scc.gui.tx.range.blocks", blocks).getString();
   }

   private static String shortDim(String dim) {
      return dim.startsWith("minecraft:") ? dim.substring(10) : dim;
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      // The original panel draws everything itself in sccRender.
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      int color = this.rgb();
      boolean modal = this.confirm > 0;
      int hoverX = modal ? -10000 : mouseX;
      int hoverY = modal ? -10000 : mouseY;
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      StarFx.frame(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, color);
      String badge = this.data.dimensional()
         ? Component.translatable("scc.gui.tx.badge.anywhere").getString()
         : (this.data.infinite()
            ? Component.translatable("scc.gui.tx.badge.dimension").getString()
            : Component.translatable("scc.gui.tx.distance", 32 + this.data.range() * 32).getString());
      StarFx.badge(graphics, this.font, badge, this.leftPos + this.imageWidth - 8, this.topPos + 4, color);
      SccGui.clipped(graphics, this.font, this.title.getString(), this.leftPos + 8, this.topPos + 4,
            this.imageWidth - 24 - this.font.width(badge), SccGui.ACCENT);
      int live = 0;
      int idle = 0;
      int asleep = 0;
      int far = 0;
      int waiting = 0;

      for (Row row : this.data.rows()) {
         switch (row.code()) {
            case 0:
               live++;
               break;
            case 1:
            default:
               idle++;
               break;
            case 2:
               asleep++;
               break;
            case 3:
               far++;
               break;
            case 4:
               waiting++;
         }
      }
      // The heartbeat set is server-only; the menu's receiver count is the
      // authoritative live number.
      live = this.menu.receiverCount();

      this.renderStage(graphics, this.leftPos + 8, this.topPos + 20, color, live);
      int infoX = this.leftPos + 8 + 86 + 8;
      int infoW = this.imageWidth - (infoX - this.leftPos) - 8;
      BlockPos pos = this.data.pos();
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable("scc.gui.tx.where", pos.getX(), pos.getY(), pos.getZ(), shortDim(this.data.dim())).getString(),
         infoX,
         this.topPos + 21,
         infoW,
         SccGui.TEXT
      );
      SccGui.fitted(graphics, this.font, this.rangeText(), infoX, this.topPos + 32, infoW, 0xFF000000 | color);
      StarFx.statusDot(graphics, infoX, this.topPos + 44, this.data.isDefault() ? 8116367 : 9279403, this.data.isDefault());
      SccGui.fitted(
         graphics,
         this.font,
         Component.translatable(this.data.isDefault() ? "scc.gui.tx.default.yes" : "scc.gui.tx.default.no").getString(),
         infoX + 8,
         this.topPos + 43,
         infoW - 8,
         this.data.isDefault() ? SccGui.GOOD : SccGui.MUTED
      );
      int counterX = infoX;
      int counterY = this.topPos + 56;
      counterX = this.counter(graphics, counterX, counterY, live, "scc.gui.tx.count.live", 0);
      counterX = this.counter(graphics, counterX, counterY, idle, "scc.gui.tx.count.idle", 1);
      counterX = this.counter(graphics, counterX, counterY, asleep, "scc.gui.tx.count.asleep", 2);
      counterX = this.counter(graphics, counterX, counterY, far, "scc.gui.tx.count.far", 3);
      this.counter(graphics, counterX, counterY, waiting, "scc.gui.tx.count.waiting", 4);
      if (this.data.unknown() > 0) {
         SccGui.wrapped(
            graphics,
            this.font,
            Component.translatable("scc.gui.tx.unknown", this.data.unknown()),
            infoX,
            this.topPos + 68,
            infoW,
            2,
            SccGui.MUTED
         );
      }

      List<Component> tooltip = this.renderList(graphics, hoverX, hoverY);
      SccButton.renderAll(this.buttons, graphics, this.font, hoverX, hoverY);
      if (modal) {
         this.renderDialog(graphics, mouseX, mouseY);
      } else if (!SccButton.renderTooltips(this.buttons, graphics, this.font, hoverX, hoverY)) {
         if (tooltip != null) {
            SccGui.tooltip(graphics, this.font, tooltip, hoverX, hoverY);
         }
      }
   }

   private int counter(GuiGraphics graphics, int x, int y, int count, String key, int code) {
      if (count <= 0) {
         return x;
      }
      String text = Component.translatable(key, count).getString();
      StarFx.statusDot(graphics, x, y + 1, stateRgb(code), code == 0);
      graphics.drawString(this.font, text, x + 7, y, SccGui.TEXT, false);
      return x + 7 + this.font.width(text) + 8;
   }

   private void renderStage(GuiGraphics graphics, int x, int y, int color, int live) {
      StarFx.stage(graphics, x, y, STAGE_W, STAGE_H, color, this.data.pos().asLong());
      int centerX = x + 43;
      int centerY = y + 33 + 2;
      float time = StarFx.time();

      for (int ring = 0; ring < 3; ring++) {
         float along = (time * 0.02F + ring / 3.0F) % 1.0F;
         int radius = 8 + Math.round(along * 26.0F);
         StarFx.ring(graphics, centerX, centerY - 6, radius, StarFx.argb(color, 0.55F * (1.0F - along)));
      }

      StarFx.glow(graphics, centerX, centerY - 6, 10, color, 0.35F);
      int dots = Math.min(live, 24);

      for (int dot = 0; dot < dots; dot++) {
         double angle = time * 0.03 + dot * ((Math.PI * 2) / dots);
         int dotX = (int)Math.round(Math.cos(angle) * 32.0);
         int dotY = (int)Math.round(Math.sin(angle) * 14.0);
         StarFx.glow(graphics, centerX + dotX, centerY - 4 + dotY, 2, 8116367, 0.6F);
         StarFx.px(graphics, centerX + dotX, centerY - 4 + dotY, -1507352);
      }

      StarFx.plinth(graphics, centerX, y + STAGE_H - 9, 16, color, 0.8F);
      StarFx.bigItem(graphics, new ItemStack(SccNetworkBlocks.WIRELESS_TRANSMITTER.get()), centerX, centerY - 4, 2.0F);
   }

   private int listTop() {
      return this.topPos + 20 + 66 + 8;
   }

   private int listBottom() {
      return this.topPos + this.imageHeight - 26;
   }

   @Nullable
   private List<Component> renderList(GuiGraphics graphics, int mouseX, int mouseY) {
      int top = this.listTop();
      List<Row> rows = this.data.rows();
      StarFx.section(
         graphics,
         this.font,
         Component.translatable("scc.gui.tx.list", rows.size()).getString(),
         this.leftPos + 8,
         top,
         this.leftPos + this.imageWidth - 8,
         this.rgb()
      );
      int listY = top + 12;
      int visible = Math.max(1, (this.listBottom() - listY) / ROW_H);
      if (rows.isEmpty()) {
         SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.tx.list.empty"),
               this.leftPos + 10, listY + 2, this.imageWidth - 20, 4, SccGui.MUTED);
         return null;
      }

      this.scroll = Math.max(0, Math.min(this.scroll, rows.size() - visible));
      List<Component> tooltip = null;

      for (int i = 0; i < visible && i + this.scroll < rows.size(); i++) {
         Row row = rows.get(i + this.scroll);
         int rowY = listY + i * ROW_H;
         boolean hovered = mouseX >= this.leftPos + 6 && mouseX < this.leftPos + this.imageWidth - 12
               && mouseY >= rowY && mouseY < rowY + ROW_H;
         graphics.fill(this.leftPos + 6, rowY, this.leftPos + this.imageWidth - 12, rowY + ROW_H - 1,
               hovered ? SccGui.ROW_HOVER : (i % 2 == 0 ? SccGui.ROW_ALT : 0));
         StarFx.statusDot(graphics, this.leftPos + 9, rowY + 3, stateRgb(row.code()), row.code() == LIVE);
         BlockPos pos = BlockPos.of(row.pos());
         String where = pos.getX() + " / " + pos.getY() + " / " + pos.getZ();
         SccGui.clipped(graphics, this.font, where, this.leftPos + 18, rowY + 2, 104, SccGui.TEXT);
         String dim = shortDim(row.dim());
         int dimX = this.leftPos + 126;
         SccGui.clipped(graphics, this.font, dim, dimX, rowY + 2, 62, SccGui.MUTED);
         String distance = row.dim().equals(this.data.dim())
            ? Component.translatable("scc.gui.tx.distance", (int)Math.round(Math.sqrt(pos.distSqr(this.data.pos())))).getString()
            : Component.translatable("scc.gui.tx.otherdim").getString();
         SccGui.clipped(graphics, this.font, distance, dimX + 66, rowY + 2, 58, SccGui.MUTED);
         String state = Component.translatable("scc.gui.tx.state." + row.code()).getString();
         int stateX = dimX + 128;
         SccGui.clipped(graphics, this.font, state, stateX, rowY + 2, this.leftPos + this.imageWidth - 14 - stateX,
               0xFF000000 | stateRgb(row.code()));
         if (row.mine()) {
            StarFx.star(graphics, this.leftPos + this.imageWidth - 18, rowY + 6, 2, StarFx.argb(16766073, 0.9F));
         }

         if (hovered) {
            tooltip = new ArrayList<>();
            tooltip.add(Component.literal(where + "  ·  " + dim).withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("scc.gui.tx.state." + row.code() + ".tip").withStyle(ChatFormatting.GRAY));
            tooltip.add(
               Component.translatable(row.mine() ? "scc.gui.tx.yours" : "scc.gui.tx.others")
                  .withStyle(row.mine() ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY)
            );
         }
      }

      SccGui.verticalScrollbar(graphics, this.leftPos + this.imageWidth - 10, listY, visible * ROW_H,
            rows.size(), 1, visible, this.scroll);
      return tooltip;
   }

   private void renderDialog(GuiGraphics graphics, int mouseX, int mouseY) {
      graphics.pose().pushPose();
      graphics.pose().translate(0.0F, 0.0F, 300.0F);
      graphics.fill(this.leftPos + 1, this.topPos + 1, this.leftPos + this.imageWidth - 1,
            this.topPos + this.imageHeight - 1, -1342177280);
      int dialogW = Math.min(this.imageWidth - 40, 260);
      int dialogX = this.leftPos + (this.imageWidth - dialogW) / 2;
      int dialogY = this.dialogY();
      int dialogH = this.dialogH();
      int color = this.confirm == 1 ? 15909198 : 15757688;
      SccGui.panel(graphics, dialogX, dialogY, dialogW, dialogH, SccGui.BG);
      StarFx.frame(graphics, dialogX, dialogY, dialogW, dialogH, color);
      StarFx.glow(graphics, dialogX + 14, dialogY + 14, 8, color, 0.5F);
      graphics.drawString(this.font, "!", dialogX + 13, dialogY + 10, 0xFF000000 | color, true);
      graphics.drawString(
         this.font,
         Component.translatable(this.confirm == 1 ? "scc.gui.tx.confirm1.title" : "scc.gui.tx.confirm2.title").getString(),
         dialogX + 26,
         dialogY + 10,
         0xFF000000 | color,
         false
      );
      BlockPos pos = this.data.pos();
      MutableComponent text = this.confirm == 1
         ? Component.translatable("scc.gui.tx.confirm1.text", this.data.movable())
         : Component.translatable("scc.gui.tx.confirm2.text", this.data.movable(), pos.getX(), pos.getY(), pos.getZ());
      SccGui.wrapped(graphics, this.font, text, dialogX + 10, dialogY + 28, dialogW - 20, 4, SccGui.TEXT);
      SccButton.renderAll(this.dialogButtons, graphics, this.font, mouseX, mouseY);
      graphics.pose().popPose();
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.confirm > 0) {
         for (SccButton widget : this.dialogButtons) {
            if (widget.active && widget.click(mouseX, mouseY)) {
               return true;
            }
         }
         return true;
      }
      for (SccButton widget : this.buttons) {
         if (widget.active && widget.click(mouseX, mouseY)) {
            return true;
         }
      }
      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.confirm > 0) {
         return true;
      }
      this.scroll = Math.max(0, this.scroll - (int)Math.signum(scrollY));
      return true;
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.confirm > 0 && keyCode == 256) {
         this.confirm = 0;
         this.rebuild();
         return true;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }

   public static String devStep(int step) {
      if (Minecraft.getInstance().screen instanceof SccTransmitterScreen screen) {
         switch (step) {
            case 1:
               screen.confirm = 1;
               break;
            case 2:
               screen.confirm = 2;
               break;
            case 3:
               screen.confirm = 0;
               screen.send(SccTransmitterMenu.ACTION_RELINK);
               break;
            default:
               return "unknown step";
         }
         screen.rebuild();
         return "step " + step + " movable=" + screen.data.movable();
      }
      return "no transmitter screen";
   }

   public static String devSummary() {
      if (Minecraft.getInstance().screen instanceof SccTransmitterScreen screen) {
         StringBuilder summary = new StringBuilder("rows=")
            .append(screen.data.rows().size())
            .append(" movable=")
            .append(screen.data.movable())
            .append(" unknown=")
            .append(screen.data.unknown())
            .append(" default=")
            .append(screen.data.isDefault());

         for (Row row : screen.data.rows()) {
            summary.append(" [").append(BlockPos.of(row.pos()).toShortString()).append(' ').append(row.code())
               .append(row.mine() ? " mine" : "").append(']');
         }
         return summary.toString();
      }
      return "no transmitter screen";
   }

   private record Row(String dim, long pos, int code, boolean mine) {
   }

   private record View(BlockPos pos, String dim, int range, boolean infinite, boolean dimensional,
                       boolean isDefault, boolean mayBuild, List<Row> rows, int movable, int unknown) {
   }
}
