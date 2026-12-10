package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.JeiTransfer;
import de.scc.calculator.network.SccRequesterBlockEntity;
import de.scc.calculator.network.SccRequesterMenu;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 Requester screen.
 *
 * <p>Layout, the six keep-stock rows, interval presets, batch and amount
 * editors, enabled/state indicators, the server-side plan progress bar,
 * tooltips and the click/scroll/key handling mirror
 * {@code de.scc.calculator.client.screen.RequesterScreen}. The server remains
 * the only writer: every edit is an integer menu button handled by
 * {@link SccRequesterMenu} against {@link SccRequesterBlockEntity}.</p>
 *
 * <p><b>Adaptações do port</b></p>
 * <ul>
 *    <li>{@code RequesterMenu}/{@code RequesterBlockEntity} became
 *    {@link SccRequesterMenu}/{@link SccRequesterBlockEntity}. Exact amount,
 *    batch, item and fluid-mode edits use the extra menu actions added to the
 *    Fabric menu (the port has no {@code RequesterAmountPayload} or
 *    {@code MenuItemPayload}).</li>
 *    <li>{@code Row.substance()/liquid()/fluidOf()/canBeFluid()} live in this
 *    screen as private helpers because the port's row is a smaller record. The
 *    maximum amount is the port's {@link SccRequesterBlockEntity#MAX_AMOUNT}
 *    (the job queue cap), not the original 999,999,999.</li>
 *    <li>Item drops are carried by registry id, so component data of a
 *    dragged stack is not preserved; fluid drops use the substance action
 *    instead.</li>
 *    <li>{@code Row.gaps()} is not persisted by the port, so the missing
 *    ingredient lines of the tooltip are omitted; the job-failure line uses
 *    {@code Row.fails} because {@code jobFails} does not exist.</li>
 *    <li>Chemical keys are unavailable while the Mekanism integration is not
 *    ported ({@link SubstanceItem#chemicalKey(String)} returns null).</li>
 * </ul>
 */
public class SccRequesterScreen extends SccContainerScreen<SccRequesterMenu>
        implements ViewerAreas.Ghost, SccTextInput {
   private static final int ROW_H = 19;
   private static final int LIST_Y = 20;
   private static final int HAVE_RIGHT = 90;
   private static final int MINUS_X = 92;
   private static final int AMOUNT_X = 105;
   private static final int AMOUNT_W = 38;
   private static final int PLUS_X = 144;
   private static final int ITEM_X = 20;
   private static final int TOGGLE_X = 7;
   private final List<SccButton> buttons = new ArrayList<>();
   private final int[][] batchBounds = new int[6][];
   private int batchFocus = -1;
   private int amountFocus = -1;
   private String amountText = "";
   private boolean amountFresh;
   private String batchText = "";
   private final List<SccButton> toggleButtons = new ArrayList<>();
   @Nullable
   private SccButton quietButton;
   private final long[] sentAmount = new long[6];
   private final long[] sentAt = new long[6];

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      ArrayList<ViewerAreas.GhostSlot> ghosts = new ArrayList<>(6);

      for (int index = 0; index < 6; index++) {
         int row = index;
         int y = this.topPos + LIST_Y + index * ROW_H;
         ghosts.add(new ViewerAreas.GhostSlot(new Rect2i(this.leftPos + ITEM_X, y - 1, 18, 18),
               stack -> this.setRowStack(row, stack),
               fluid -> {
                  Item bucket = fluid.getFluid().getBucket();
                  if (bucket != null && bucket != Items.AIR) {
                     this.send(SccRequesterMenu.itemButton(row, bucket));
                     SccRequesterBlockEntity requester = this.requester();
                     if (requester == null || !requester.row(row).fluid) {
                        this.send(SccRequesterMenu.fluidButton(row));
                     }
                  } else {
                     ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid.getFluid());
                     if (id != null) {
                        this.send(SccRequesterMenu.substanceButton(row, fluid.getFluid()));
                     }
                  }
               }).withChemical(chemical -> {
            StackKey key = SubstanceItem.chemicalKey(chemical);
            if (key != null) {
               this.setRowStack(row, key.display());
            }
         }));
      }

      return ghosts;
   }

   @Override
   public boolean sccTyping() {
      return this.batchFocus >= 0 || this.amountFocus >= 0;
   }

   public SccRequesterScreen(SccRequesterMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 240;
      this.imageHeight = 219;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private SccRequesterBlockEntity requester() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof SccRequesterBlockEntity block
                ? block : null;
      }
      return null;
   }

   @Override
   protected void init() {
      super.init();
      this.buildButtons();
   }

   @Override
   protected void containerTick() {
      super.containerTick();
      this.updateQuietButton();
      JeiTransfer.Recipe recipe = JeiTransfer.take(this.menu.containerId);
      SccRequesterBlockEntity requester = this.requester();
      if (recipe != null && requester != null && !recipe.mainOutput().isEmpty()) {
         for (int row = 0; row < 6; row++) {
            if (requester.row(row).item == null) {
               this.setRowStack(row, recipe.mainOutput());
               return;
            }
         }
      }
   }

   private void buildButtons() {
      this.buttons.clear();

      for (int index = 0; index < 6; index++) {
         int row = index;
         int y = this.topPos + LIST_Y + row * ROW_H;
         this.buttons.add(new SccButton("-", () -> this.changeAmount(row, -this.step(row)))
               .bounds(this.leftPos + MINUS_X, y + 1, 12, 12)
               .icon("minus")
               .tooltip(Component.translatable("scc.gui.requester.amount.tip").getString()));
         this.buttons.add(new SccButton("+", () -> this.changeAmount(row, this.step(row)))
               .bounds(this.leftPos + PLUS_X, y + 1, 12, 12)
               .icon("plus")
               .tooltip(Component.translatable("scc.gui.requester.amount.tip").getString()));
         this.buttons.add(new SccButton("<", () -> this.changeInterval(row, -1))
               .bounds(this.leftPos + 159, y + 1, 12, 12)
               .icon("arrow_left")
               .tooltip(Component.translatable("scc.gui.requester.interval.tip").getString()));
         this.buttons.add(new SccButton(">", () -> this.changeInterval(row, 1))
               .bounds(this.leftPos + 192, y + 1, 12, 12)
               .icon("arrow_right")
               .tooltip(Component.translatable("scc.gui.requester.interval.tip").getString()));
         this.batchBounds[row] = new int[]{this.leftPos + 206, y + 1, 30, 12};
      }

      this.toggleButtons.clear();

      for (int index = 0; index < 6; index++) {
         int row = index;
         int y = this.topPos + LIST_Y + row * ROW_H;
         SccButton toggle = new SccButton("", () -> this.send(SccRequesterMenu.toggleButton(row)))
               .bounds(this.leftPos + TOGGLE_X, y + 2, 12, 12);
         this.toggleButtons.add(toggle);
      }

      this.updateToggleButtons();
      this.quietButton = new SccButton("", () -> this.send(SccRequesterMenu.ACTION_QUIET))
            .bounds(this.leftPos + this.imageWidth - 22, this.topPos + 3, 16, 12);
      this.updateQuietButton();
      this.buttons.add(this.quietButton);
      this.buttons.addAll(this.toggleButtons);
   }

   private void updateToggleButtons() {
      SccRequesterBlockEntity requester = this.requester();

      for (int index = 0; index < this.toggleButtons.size(); index++) {
         SccButton button = this.toggleButtons.get(index);
         boolean enabled = requester != null && requester.row(index).enabled;
         button.icon(enabled ? "play" : "pause");
         button.selected = enabled;
         button.dim = false;
         button.hidden = this.rowEmpty(index);
         button.describe(Component.translatable("scc.gui.requester.row.toggle"),
               Component.translatable(enabled ? "scc.gui.requester.row.on" : "scc.gui.requester.row.off"),
               Component.translatable("scc.gui.requester.row.toggle.tip"));
      }
   }

   private void updateQuietButton() {
      SccRequesterBlockEntity requester = this.requester();
      if (this.quietButton != null) {
         boolean quiet = requester != null && requester.quiet();
         this.quietButton.icon(quiet ? "sound_off" : "sound").toggled(!quiet);
         this.quietButton.tooltip(Component.translatable(
               quiet ? "scc.gui.requester.quiet.on" : "scc.gui.requester.quiet.off").getString());
      }
   }

   private long step(int row) {
      long step = AmountMath.wheelStep(hasShiftDown(), hasControlDown(), false);
      SccRequesterBlockEntity requester = this.requester();
      return requester != null && rowSubstance(requester.row(row)) ? step * 1000L : step;
   }

   private void changeAmount(int row, long delta) {
      SccRequesterBlockEntity requester = this.requester();
      if (requester == null) {
         return;
      }
      long now = Util.getMillis();
      long current = now - this.sentAt[row] < 1000L ? this.sentAmount[row] : requester.row(row).amount;
      long unit = 1000L;
      if (rowSubstance(requester.row(row)) && current % unit != 0L) {
         current = delta > 0L ? current / unit * unit : (current / unit + 1L) * unit;
      }
      this.setAmount(row, current + delta);
   }

   private void setAmount(int row, long amount) {
      SccRequesterBlockEntity requester = this.requester();
      if (requester == null) {
         return;
      }
      long clamped = Math.max(1L, Math.min(SccRequesterBlockEntity.MAX_AMOUNT, amount));
      this.sentAmount[row] = clamped;
      this.sentAt[row] = Util.getMillis();
      this.send(SccRequesterMenu.amountButton(row, clamped));
   }

   private int amountRowAt(double mouseX, double mouseY) {
      for (int row = 0; row < 6; row++) {
         if (!this.rowEmpty(row)) {
            int y = this.topPos + LIST_Y + row * ROW_H;
            if (mouseX >= this.leftPos + MINUS_X && mouseX < this.leftPos + PLUS_X + 12
                  && mouseY >= y && mouseY < y + ROW_H) {
               return row;
            }
         }
      }
      return -1;
   }

   private int amountFieldAt(double mouseX, double mouseY) {
      for (int row = 0; row < 6; row++) {
         if (!this.rowEmpty(row)) {
            int y = this.topPos + LIST_Y + row * ROW_H;
            if (mouseX >= this.leftPos + AMOUNT_X && mouseX < this.leftPos + AMOUNT_X + AMOUNT_W
                  && mouseY >= y + 1 && mouseY < y + 14) {
               return row;
            }
         }
      }
      return -1;
   }

   private void focusAmount(int row) {
      this.commitBatch();
      this.commitAmount();
      SccRequesterBlockEntity requester = this.requester();
      if (requester != null && requester.row(row).item != null) {
         this.amountFocus = row;
         this.amountText = editText(requester.row(row));
         this.amountFresh = true;
      }
   }

   private void commitAmount() {
      if (this.amountFocus >= 0) {
         int row = this.amountFocus;
         String text = this.amountText;
         this.amountFocus = -1;
         this.amountText = "";
         SccRequesterBlockEntity requester = this.requester();
         if (requester != null && requester.row(row).item != null) {
            long amount = parseAmount(text, requester.row(row));
            if (amount != Long.MIN_VALUE && amount > 0L && amount != requester.row(row).amount) {
               this.setAmount(row, amount);
            }
         }
      }
   }

   private void changeBatch(int row, int direction) {
      SccRequesterBlockEntity requester = this.requester();
      if (requester != null) {
         this.send(SccRequesterMenu.batchButton(row, requester.row(row).nextBatch(direction)));
      }
   }

   private String batchLabel(int row) {
      SccRequesterBlockEntity requester = this.requester();
      int batch = requester == null ? 0 : requester.row(row).batchSize();
      if (batch <= 0) {
         return "-";
      }
      String suffix = rowLiquid(requester.row(row)) ? "B" : "";
      int width = this.batchBounds[row] == null ? 22 : this.batchBounds[row][2] - 8;
      String shortLabel = batch >= 1000 ? compactK(batch) : null;
      String[] candidates = shortLabel == null
            ? new String[]{"x" + batch + suffix, batch + suffix}
            : new String[]{"x" + batch + suffix, batch + suffix, "x" + shortLabel + suffix,
                           shortLabel + suffix, shortLabel};
      for (String candidate : candidates) {
         if (this.font.width(candidate) <= width) {
            return candidate;
         }
      }
      return candidates[candidates.length - 1];
   }

   private static String compactK(int value) {
      int hundreds = value / 100;
      return hundreds % 10 == 0 ? hundreds / 10 + "k" : hundreds / 10 + "." + hundreds % 10 + "k";
   }

   private void focusBatch(int row) {
      this.commitAmount();
      this.commitBatch();
      SccRequesterBlockEntity requester = this.requester();
      int batch = requester == null ? 0 : requester.row(row).batchSize();
      this.batchFocus = row;
      this.batchText = batch <= 0 ? "" : String.valueOf(batch);
   }

   private void commitBatch() {
      if (this.batchFocus >= 0) {
         int row = this.batchFocus;
         String text = this.batchText.trim();
         this.batchFocus = -1;
         this.batchText = "";
         int batch = 0;
         if (!text.isEmpty()) {
            long value = AmountMath.eval(text);
            if (value == Long.MIN_VALUE) {
               return;
            }
            batch = (int) Math.max(0L, Math.min(9999L, value));
         }
         this.send(SccRequesterMenu.batchButton(row, batch));
      }
   }

   private int batchAt(double mouseX, double mouseY) {
      for (int row = 0; row < 6; row++) {
         int[] bounds = this.batchBounds[row];
         if (bounds != null && !this.rowEmpty(row) && mouseX >= bounds[0] && mouseX < bounds[0] + bounds[2]
               && mouseY >= bounds[1] && mouseY < bounds[1] + bounds[3]) {
            return row;
         }
      }
      return -1;
   }

   private boolean rowEmpty(int row) {
      SccRequesterBlockEntity requester = this.requester();
      return requester == null || requester.row(row).item == null;
   }

   private void changeInterval(int row, int direction) {
      SccRequesterBlockEntity requester = this.requester();
      if (requester == null) {
         return;
      }
      int next = requester.row(row).interval + direction;
      if (next < 0 || next >= SccRequesterBlockEntity.INTERVALS.length) {
         return;
      }
      this.send(direction > 0 ? SccRequesterMenu.intervalNextButton(row) : SccRequesterMenu.intervalPrevButton(row));
   }

   private void pickItem(int row) {
      if (this.minecraft != null) {
         ItemStack carried = this.menu.getCarried();
         if (!carried.isEmpty()) {
            this.setRowStack(row, carried);
         } else {
            this.minecraft.setScreen(new ItemPickerScreen(this, key -> this.setRowStack(row, key.display())));
         }
      }
   }

   private void setRowStack(int row, ItemStack stack) {
      this.send(SccRequesterMenu.itemButton(row, stack.getItem()));
   }

   private void send(int id) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
      }
   }

   static String unitText(SccRequesterBlockEntity.Row row, long amount) {
      if (rowSubstance(row)) {
         return amount < 1000L ? amount + "mB" : compact(amount / 1000.0) + "B";
      }
      return compact(amount) + (row.fluid ? "B" : "");
   }

   static String exactText(SccRequesterBlockEntity.Row row, long amount) {
      return rowSubstance(row) ? SccGui.num(amount) + " mB" : SccGui.num(amount) + (row.fluid ? " B" : "");
   }

   static String compact(double value) {
      if (value < 10000.0) {
         return value != Math.floor(value) && !(value >= 100.0)
                ? trimmed(Math.floor(value * 10.0) / 10.0)
                : String.valueOf((long) Math.floor(value));
      }
      String[] suffixes = new String[]{"K", "M", "G"};
      double scale = 1000.0;
      for (String suffix : suffixes) {
         double scaled = value / scale;
         if (scaled < 1000.0 || "G".equals(suffix)) {
            return (scaled < 100.0 ? trimmed(Math.floor(scaled * 10.0) / 10.0)
                                  : String.valueOf((long) Math.floor(scaled))) + suffix;
         }
         scale *= 1000.0;
      }
      return String.valueOf((long) value);
   }

   private static String trimmed(double value) {
      long whole = (long) value;
      int tenth = (int) Math.round((value - whole) * 10.0);
      if (tenth >= 10) {
         return String.valueOf(whole + 1L);
      }
      return tenth == 0 ? String.valueOf(whole) : whole + "." + tenth;
   }

   private static String editText(SccRequesterBlockEntity.Row row) {
      if (rowSubstance(row)) {
         return row.amount % 1000L == 0L ? String.valueOf(row.amount / 1000L) : row.amount + "mB";
      }
      return String.valueOf(row.amount);
   }

   private static boolean amountChar(char c) {
      return AmountMath.allowed(c) || c == '.' || c == ',' || "kKmMgGbB".indexOf(c) >= 0;
   }

   static long parseAmount(String text, SccRequesterBlockEntity.Row row) {
      if (text == null) {
         return Long.MIN_VALUE;
      }
      String value = text.toLowerCase(Locale.ROOT).replace(" ", "").replace("_", "");
      if (value.isEmpty()) {
         return Long.MIN_VALUE;
      }
      boolean liquid = rowLiquid(row);
      boolean mb = false;
      boolean bucket = false;
      if (value.endsWith("mb")) {
         mb = true;
         value = value.substring(0, value.length() - 2);
      } else if (value.endsWith("b")) {
         bucket = true;
         value = value.substring(0, value.length() - 1);
      }
      if ((mb || bucket) && !liquid) {
         return Long.MIN_VALUE;
      }
      double multiplier = 1.0;
      if (!value.isEmpty()) {
         char suffix = value.charAt(value.length() - 1);
         if (suffix == 'k') {
            multiplier = 1000.0;
         } else if (suffix == 'm') {
            multiplier = 1000000.0;
         } else if (suffix == 'g') {
            multiplier = 1.0E9;
         }
         if (multiplier > 1.0) {
            value = value.substring(0, value.length() - 1);
         }
      }
      if (value.isEmpty()) {
         return Long.MIN_VALUE;
      }
      String normalized = multiplier == 1.0 && value.matches("[0-9]{1,3}([.,][0-9]{3})+")
            ? value.replace(".", "").replace(",", "")
            : value.replace(',', '.');
      double parsed;
      if (normalized.matches("[0-9]+(\\.[0-9]+)?|\\.[0-9]+")) {
         parsed = Double.parseDouble(normalized);
      } else {
         long evaluated = AmountMath.eval(value);
         if (evaluated == Long.MIN_VALUE) {
            return Long.MIN_VALUE;
         }
         parsed = evaluated;
      }
      parsed *= multiplier;
      if (Double.isNaN(parsed) || parsed < 0.0) {
         return Long.MIN_VALUE;
      }
      if (rowSubstance(row)) {
         double scaled = mb ? parsed : parsed * 1000.0;
         return (long) Math.min(9.0E15, Math.round(scaled));
      }
      return row.fluid && mb
             ? (long) Math.min(9.0E15, Math.ceil(parsed / 1000.0))
             : (long) Math.min(9.0E15, Math.round(parsed));
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 137, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 137 + 58, 9, 1);
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      SccRequesterBlockEntity requester = this.requester();

      for (int index = 0; index < Math.min(this.buttons.size(), 24); index++) {
         this.buttons.get(index).hidden = this.rowEmpty(index / 4);
      }

      this.updateToggleButtons();

      for (int index = 0; index < 6; index++) {
         int y = this.topPos + LIST_Y + index * ROW_H;
         SccRequesterBlockEntity.Row row = requester == null ? null : requester.row(index);
         int x1 = this.leftPos + 5;
         int x2 = this.leftPos + this.imageWidth - 3;
         int y1 = y - 1;
         int y2 = y + ROW_H - 1;
         boolean hovered = mouseX >= x1 && mouseX < x2 && mouseY >= y1 && mouseY < y2;
         boolean filled = row != null && row.item != null;
         graphics.fill(x1, y1, x2, y2, filled ? SccGui.ROW_ALT : SccGui.ROW_ALT & 16777215 | 167772160);
         if (hovered) {
            graphics.fill(x1, y1, x2, y2, SccGui.ROW_HOVER & 16777215 | 335544320);
         }

         graphics.fill(x1, y1, x2, y1 + 1, SccGui.TEXT & 16777215 | 268435456);
         SccGui.outline(graphics, x1, y1, x2 - x1, y2 - y1, SccGui.BORDER & 16777215 | -1879048192);
         int color = row == null ? SccGui.MUTED : colorOf(row.state);
         boolean active = row != null && row.enabled && ("order".equals(row.state) || "wait".equals(row.state));
         float pulse = active ? 0.6F + 0.4F * (float) Math.sin(StarFx.time() * 0.2F + index) : 1.0F;
         graphics.fill(x1, y1 + 1, x1 + 2, y2 - 1, StarFx.argb(color & 16777215, filled ? pulse : 0.35F));
         if (active) {
            graphics.fill(x1 + 2, y1 + 1, x1 + 3, y2 - 1, StarFx.argb(color & 16777215, 0.3F * pulse));
         }

         int iconX = this.leftPos + ITEM_X;
         SccGui.slot(graphics, iconX, y - 1);
         if (row != null && row.item != null) {
            this.drawRowIcon(graphics, row, iconX + 1, y);
         }

         if (row != null) {
            if (row.item == null) {
               graphics.drawString(this.font,
                     this.font.plainSubstrByWidth(Component.translatable("scc.gui.requester.pick").getString(),
                           this.imageWidth - 48),
                     this.leftPos + ITEM_X + 20, y + 3, SccGui.MUTED, false);
            } else {
               boolean failing = row.enabled && ("missing".equals(row.state) || "norecipe".equals(row.state)
                     || "jobfailed".equals(row.state));
               int textX = this.leftPos + ITEM_X + 20;
               if (failing) {
                  graphics.drawString(this.font, "!", textX, y + 3, SccGui.BAD, false);
                  textX += 5;
               }

               String have = this.font.plainSubstrByWidth(unitText(row, row.have) + " /",
                     this.leftPos + HAVE_RIGHT - textX);
               graphics.drawString(this.font, have, this.leftPos + HAVE_RIGHT - this.font.width(have),
                     y + 3, row.enabled ? SccGui.TEXT : SccGui.MUTED, false);
               int amountX = this.leftPos + AMOUNT_X;
               if (this.amountFocus == index) {
                  SccGui.textField(graphics, this.font, this.amountText, amountX, y + 1, AMOUNT_W, 12, true, "");
               } else {
                  SccGui.lightInset(graphics, amountX, y + 1, AMOUNT_W, 12);
                  boolean amountHover = mouseX >= amountX && mouseX < amountX + AMOUNT_W
                        && mouseY >= y + 1 && mouseY < y + 13;
                  if (amountHover) {
                     SccGui.outline(graphics, amountX, y + 1, AMOUNT_W, 12, SccGui.ACCENT);
                  }
                  String amount = this.font.plainSubstrByWidth(unitText(row, row.amount), 34);
                  graphics.drawString(this.font, amount,
                        amountX + (AMOUNT_W - this.font.width(amount) + 1) / 2, y + 3, SccGui.LIGHT_TEXT, false);
               }

               float progress = row.amount <= 0L ? 1.0F
                     : (float) Math.min(1.0, (double) row.have / row.amount);
               StarFx.glassBar(graphics, this.leftPos + ITEM_X + 20, y + 13, 116, 4, progress,
                     (row.enabled ? colorOf(row.state) : SccGui.MUTED) & 16777215);
               String every = timeText(row.intervalSeconds());
               graphics.drawString(this.font, every, this.leftPos + 182 - this.font.width(every) / 2,
                     y + 3, SccGui.MUTED, false);
               if (row.enabled && row.period > 0 && this.minecraft != null && this.minecraft.level != null) {
                  double remaining = (float) row.nextAt - ((float) this.minecraft.level.getGameTime() + partialTick);
                  double ratio = Math.max(0.0, Math.min(1.0, remaining / row.period));
                  int barX = this.leftPos + 159;
                  int barRight = this.leftPos + this.imageWidth - 8;
                  int barY = y + 15;
                  graphics.fill(barX, barY, barRight, barY + 1, SccGui.MUTED & 16777215 | 1342177280);
                  int width = (int) Math.round((barRight - barX) * ratio);
                  if (width > 0) {
                     graphics.fill(barX, barY, barX + width, barY + 1, SccGui.ACCENT);
                     graphics.fill(barX + width - 1, barY - 1, barX + width, barY + 2,
                           StarFx.argb(16777215, 0.7F));
                  }
               }
            }
         }
      }

      for (int index = 0; index < 6; index++) {
         int[] bounds = this.batchBounds[index];
         if (bounds != null && !this.rowEmpty(index)) {
            boolean focused = this.batchFocus == index;
            SccGui.textField(graphics, this.font, focused ? this.batchText : this.batchLabel(index),
                  bounds[0], bounds[1], bounds[2], bounds[3], focused, "-");
            Component hint = focused ? AmountMath.hint(this.batchText, 0L, 9999L) : null;
            if (hint != null) {
               int width = this.font.width(hint);
               graphics.pose().pushPose();
               graphics.pose().translate(0.0F, 0.0F, 200.0F);
               graphics.fill(bounds[0] - width - 6, bounds[1], bounds[0] - 1, bounds[1] + bounds[3],
                     SccGui.BG);
               AmountMath.drawHint(graphics, this.font, this.batchText, 0L, 9999L, bounds[0] - 3,
                     bounds[1] + 3);
               graphics.pose().popPose();
            }
         }
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (this.amountFocus >= 0 && requester != null) {
         this.drawAmountHint(graphics, requester.row(this.amountFocus), this.amountFocus);
      }

      this.renderTooltips(graphics, mouseX, mouseY);
   }

   private void drawRowIcon(GuiGraphics graphics, SccRequesterBlockEntity.Row row, int x, int y) {
      Fluid fluid = row.fluid ? rowFluidOf(row) : SubstanceItem.fluidOf(row.item);
      if (fluid != null) {
         SccGui.fluidIcon(graphics, this.font, fluid, x, y, 0L);
      } else {
         String chemical = SubstanceItem.chemicalOf(row.item);
         if (chemical != null) {
            SccGui.chemicalIcon(graphics, this.font, chemical, x, y, 0L);
         } else {
            graphics.renderItem(row.item.display(), x, y);
         }
      }
   }

   private void drawAmountHint(GuiGraphics graphics, SccRequesterBlockEntity.Row row, int index) {
      String text = this.amountText.trim();
      if (!text.isEmpty() && (rowLiquid(row) || !text.chars().allMatch(Character::isDigit)
            || parseAmount(text, row) > SccRequesterBlockEntity.MAX_AMOUNT)) {
         long amount = parseAmount(text, row);
         String message;
         int color;
         if (amount != Long.MIN_VALUE && amount > 0L) {
            long shown = Math.min(SccRequesterBlockEntity.MAX_AMOUNT, amount);
            message = Component.translatable(amount > shown ? "scc.gui.amount.math.capped"
                                                            : "scc.gui.amount.math.result",
                  exactText(row, shown)).getString();
            color = -8399233;
         } else {
            message = Component.translatable("scc.gui.amount.math.invalid").getString();
            color = -2072480;
         }

         int y = this.topPos + LIST_Y + index * ROW_H + 1;
         int right = this.leftPos + AMOUNT_X - 1;
         int width = this.font.width(message);
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 200.0F);
         graphics.fill(right - width - 5, y, right, y + 13, SccGui.BG);
         SccGui.outline(graphics, right - width - 5, y, width + 5, 13, SccGui.MUTED);
         graphics.drawString(this.font, message, right - width - 2, y + 3, color, false);
         graphics.pose().popPose();
      }
   }

   private void renderTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
      if (ViewerAreas.dragScreen != this) {
         SccRequesterBlockEntity requester = this.requester();

         for (SccButton button : this.buttons) {
            if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
               SccGui.tooltip(graphics, this.font, button.tooltip, mouseX, mouseY);
               return;
            }
         }

         int batchRow = this.batchAt(mouseX, mouseY);
         if (batchRow >= 0) {
            ArrayList<Component> lines = new ArrayList<>();
            SccRequesterBlockEntity block = this.requester();
            int batch = block == null ? 0 : block.row(batchRow).batchSize();
            if (batch > 0 && block != null) {
               lines.add(Component.translatable("scc.gui.requester.batch",
                     batch + (rowLiquid(block.row(batchRow)) ? " B" : "")).withStyle(ChatFormatting.WHITE));
            }
            lines.add(Component.translatable("scc.gui.requester.batch.tip"));
            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         } else {
            int amountRow = this.amountRowAt(mouseX, mouseY);
            if (amountRow >= 0 && requester != null && this.amountFocus != amountRow) {
               SccRequesterBlockEntity.Row row = requester.row(amountRow);
               ArrayList<Component> lines = new ArrayList<>();
               lines.add(Component.translatable("scc.gui.requester.target", exactText(row, row.amount)));
               lines.add(Component.translatable("scc.gui.requester.amount.tip").withStyle(ChatFormatting.GRAY));
               if (rowLiquid(row)) {
                  lines.add(Component.translatable(rowSubstance(row) ? "scc.gui.requester.amount.substance"
                                                                    : "scc.gui.requester.amount.fluid")
                        .withStyle(ChatFormatting.DARK_GRAY));
               }
               SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            } else {
               int infoRow = this.infoRowAt(mouseX, mouseY);
               if (infoRow >= 0 && requester != null) {
                  SccRequesterBlockEntity.Row row = requester.row(infoRow);
                  ArrayList<Component> lines = new ArrayList<>();
                  if (row.item != null) {
                     lines.add(row.item.display().getHoverName());
                     if (row.fluid) {
                        lines.add(Component.translatable("scc.gui.requester.fluidmode")
                              .withStyle(ChatFormatting.AQUA));
                     }
                     lines.add(Component.translatable("scc.gui.requester.stock",
                           exactText(row, row.have), exactText(row, row.amount)).withStyle(ChatFormatting.WHITE));
                     lines.add(Component.translatable("scc.gui.requester.state." + row.state)
                           .withStyle(ChatFormatting.GRAY));
                     this.whyNot(row, lines);
                     lines.add(Component.translatable("scc.gui.requester.every", timeText(row.intervalSeconds()))
                           .withStyle(ChatFormatting.DARK_GRAY));
                     if (row.batchSize() > 0) {
                        lines.add(Component.translatable("scc.gui.requester.batch",
                              row.batchSize() + (rowLiquid(row) ? " B" : "")).withStyle(ChatFormatting.DARK_GRAY));
                     }
                     if (rowCanBeFluid(row)) {
                        lines.add(Component.translatable("scc.gui.requester.fluid.tip")
                              .withStyle(ChatFormatting.DARK_GRAY));
                     }
                  } else {
                     lines.add(Component.translatable("scc.gui.requester.pick").withStyle(ChatFormatting.AQUA));
                  }
                  lines.add(Component.translatable("scc.gui.requester.click").withStyle(ChatFormatting.DARK_GRAY));
                  SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
               }
            }
         }
      }
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
   }

   private void whyNot(SccRequesterBlockEntity.Row row, List<Component> lines) {
      boolean missing = "missing".equals(row.state);
      boolean jobFailed = "jobfailed".equals(row.state);
      if (missing || jobFailed || "norecipe".equals(row.state)) {
         if (jobFailed && !row.lastFail.isEmpty()) {
            lines.add(Component.translatable("scc.gui.requester.jobfail", row.fails,
                  Component.translatable("scc.msg.job.reason." + row.lastFail)).withStyle(ChatFormatting.RED));
         }
         // Row.gaps() is not persisted by the port, so the missing-ingredient
         // lines of the original tooltip cannot be rebuilt here.
         if (this.minecraft != null && this.minecraft.level != null && row.nextAt > 0L) {
            long seconds = Math.max(0L, (row.nextAt - this.minecraft.level.getGameTime()) / 20L);
            lines.add(Component.translatable(missing ? "scc.gui.requester.retry.gap" : "scc.gui.requester.retry",
                  timeText((int) Math.max(1L, seconds))).withStyle(ChatFormatting.DARK_GRAY));
         }
      }
   }

   private int infoRowAt(double mouseX, double mouseY) {
      for (int row = 0; row < 6; row++) {
         int y = this.topPos + LIST_Y + row * ROW_H;
         if (mouseX >= this.leftPos + ITEM_X && mouseX < this.leftPos + MINUS_X - 1
               && mouseY >= y - 1 && mouseY < y + 15) {
            return row;
         }
      }
      return -1;
   }

   private int rowAt(double mouseX, double mouseY) {
      for (int row = 0; row < 6; row++) {
         int y = this.topPos + LIST_Y + row * ROW_H;
         if (mouseX >= this.leftPos + ITEM_X && mouseX < this.leftPos + ITEM_X + 18
               && mouseY >= y - 1 && mouseY < y + 17) {
            return row;
         }
      }
      return -1;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      int batchRow = this.batchAt(mouseX, mouseY);
      if (batchRow >= 0) {
         if (button == 1) {
            this.commitAmount();
            this.commitBatch();
            this.changeBatch(batchRow, -1);
         } else {
            this.focusBatch(batchRow);
         }
         return true;
      }

      int amountRow = this.amountFieldAt(mouseX, mouseY);
      if (amountRow >= 0 && button == 0) {
         if (this.amountFocus != amountRow) {
            this.focusAmount(amountRow);
         }
         return true;
      }

      this.commitBatch();
      this.commitAmount();

      for (SccButton entry : this.buttons) {
         if (entry.click(mouseX, mouseY)) {
            return true;
         }
      }

      int row = this.rowAt(mouseX, mouseY);
      if (row >= 0) {
         if (button == 2) {
            this.send(SccRequesterMenu.fluidButton(row));
         } else if (button == 1) {
            this.send(SccRequesterMenu.clearButton(row));
         } else if (hasShiftDown()) {
            this.send(SccRequesterMenu.toggleButton(row));
         } else {
            this.pickItem(row);
         }
         return true;
      }
      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   private static int colorOf(@Nullable String state) {
      return switch (state == null ? "" : state) {
         case "ok" -> SccGui.GOOD;
         case "order", "wait" -> SccGui.WARN;
         case "noterminal", "norecipe", "noplanner", "missing", "jobfailed" -> SccGui.BAD;
         case "off" -> SccGui.MUTED;
         default -> SccGui.ACCENT;
      };
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int amountRow = this.amountRowAt(mouseX, mouseY);
      SccRequesterBlockEntity requester = this.requester();
      if (amountRow >= 0 && scrollY != 0.0 && requester != null && requester.row(amountRow).item != null) {
         this.commitAmount();
         this.changeAmount(amountRow, scrollY > 0.0 ? this.step(amountRow) : -this.step(amountRow));
         return true;
      }

      int batchRow = this.batchAt(mouseX, mouseY);
      if (batchRow >= 0 && scrollY != 0.0) {
         this.commitBatch();
         this.changeBatch(batchRow, scrollY > 0.0 ? 1 : -1);
         return true;
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (this.amountFocus >= 0) {
         if (amountChar(character)) {
            if (this.amountFresh) {
               this.amountText = "";
            }
            this.amountFresh = false;
            if (this.amountText.length() < 20) {
               this.amountText = this.amountText + character;
            }
         }
         return true;
      }

      if (this.batchFocus >= 0 && AmountMath.allowed(character)) {
         boolean digit = character >= '0' && character <= '9';
         if (this.batchText.length() < 24
               && (!digit || AmountMath.isExpression(this.batchText) || this.batchText.trim().length() < 4)) {
            this.batchText = this.batchText + character;
         }
         return true;
      }
      return super.charTyped(character, modifiers);
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.amountFocus >= 0) {
         if (keyCode == 259) {
            if (this.amountFresh) {
               this.amountText = "";
            } else if (!this.amountText.isEmpty()) {
               this.amountText = this.amountText.substring(0, this.amountText.length() - 1);
            }
            this.amountFresh = false;
            return true;
         }
         if (keyCode == 257 || keyCode == 335) {
            this.commitAmount();
            return true;
         }
         if (keyCode == 256) {
            this.amountFocus = -1;
            this.amountText = "";
            return true;
         }
         return true;
      }

      if (this.batchFocus >= 0) {
         if (keyCode == 259) {
            if (!this.batchText.isEmpty()) {
               this.batchText = this.batchText.substring(0, this.batchText.length() - 1);
            }
            return true;
         }
         if (keyCode == 257 || keyCode == 335) {
            this.commitBatch();
            return true;
         }
         if (keyCode == 256) {
            this.batchFocus = -1;
            this.batchText = "";
            return true;
         }
         return true;
      }
      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   private static String timeText(int seconds) {
      if (seconds < 60) {
         return seconds + "s";
      }
      return seconds < 3600 ? seconds / 60 + "m" : seconds / 3600 + "h";
   }

   // ---- Port adaptation helpers for the smaller Row model ----

   private static boolean rowSubstance(SccRequesterBlockEntity.Row row) {
      return SubstanceItem.is(row.item);
   }

   private static boolean rowLiquid(SccRequesterBlockEntity.Row row) {
      return row.fluid || rowSubstance(row);
   }

   @Nullable
   private static Fluid rowFluidOf(SccRequesterBlockEntity.Row row) {
      if (row.item == null) {
         return null;
      }
      Fluid substance = SubstanceItem.fluidOf(row.item);
      if (substance != null) {
         return substance;
      }
      ItemStack stack;
      try {
         stack = row.item.display();
      } catch (RuntimeException ignored) {
         return null;
      }
      if (stack.isEmpty()) {
         return null;
      }
      for (Fluid fluid : BuiltInRegistries.FLUID) {
         if (fluid.getBucket() == stack.getItem()) {
            return fluid;
         }
      }
      return null;
   }

   private static boolean rowCanBeFluid(SccRequesterBlockEntity.Row row) {
      return rowFluidOf(row) != null;
   }
}
