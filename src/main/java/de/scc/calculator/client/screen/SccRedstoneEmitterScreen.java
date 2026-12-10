package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccRedstoneEmitterBlockEntity;
import de.scc.calculator.network.SccRedstoneEmitterMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 Redstone Emitter screen.
 *
 * <p>Layout, the animated stage (stock bar, threshold marker, torch and
 * sparks), the amount field with its expression hint, the minus/plus and
 * at-least/at-most rail buttons, tooltips, wheel steps and keyboard editing
 * follow {@code de.scc.calculator.client.screen.RedstoneEmitterScreen}. The
 * server stays the only writer through {@link SccRedstoneEmitterMenu}.</p>
 *
 * <p><b>Port adaptations</b></p>
 * <ul>
 *    <li>{@code RedstoneEmitterMenu}/{@code RedstoneEmitterBlockEntity} became
 *    {@link SccRedstoneEmitterMenu} and its block entity; the menu already
 *    resolves the part ({@code SccParts.at} lives in
 *    {@link SccRedstoneEmitterMenu#emitter()}) and publishes amount, mode,
 *    have, lit and item, which drive the rendering.</li>
 *    <li>{@code MenuItemPayload} is not part of the port, so
 *    {@link #setStack(ItemStack)} always uses
 *    {@link SccRedstoneEmitterMenu#itemButton(net.minecraft.world.item.Item)}:
 *    component data of a template is not preserved.</li>
 *    <li>{@code ItemPickerScreen} opens on an empty template-slot click;
 *    fluid/chemical keys are shown but {@link #setStack(ItemStack)} can only
 *    send their display item, because the menu carries a plain item id.</li>
 *    <li>Fluid and chemical drops are not accepted: the menu only carries a
 *    plain item id and cannot represent a substance key
 *    ({@code SubstanceItem.chemicalKey} is also null in this port).</li>
 * </ul>
 */
public final class SccRedstoneEmitterScreen extends SccContainerScreen<SccRedstoneEmitterMenu>
      implements ViewerAreas.Ghost, SccTextInput {
   private static final int STAGE_Y = 18;
   private static final int STAGE_H = 44;
   private static final int SLOT_X = 14;
   private static final int SLOT_Y = 31;
   private static final int BAR_X = 40;
   private static final int BAR_Y = 35;
   private static final int BAR_W = 104;
   private static final int BAR_H = 8;
   private static final int AMOUNT_Y = 66;
   private static final int RULE_Y = 85;
   private static final int INVENTORY_Y = 120;
   private static final int REDSTONE = 16724016;
   private float shownHave = -1.0F;
   private String typed = "";
   private boolean typing;
   private final List<SccButton> buttons = new ArrayList<>();
   private long sentAmount;
   private long sentAt;

   public SccRedstoneEmitterScreen(SccRedstoneEmitterMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 176;
      this.imageHeight = 202;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      return List.of(new ViewerAreas.GhostSlot(
            new Rect2i(this.leftPos + SLOT_X, this.topPos + SLOT_Y, 18, 18),
            this::setStack));
   }

   @Override
   public boolean sccTyping() {
      return this.typing;
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      MutableComponent stepTip = Component.translatable("scc.gui.emitter.step.tip");
      this.buttons.add(
            SccSettings.action(new SccButton("-", () -> this.changeAmount(-this.step())), "minus",
                  Component.translatable("scc.gui.emitter.less"), stepTip)
                  .bounds(this.leftPos + 8, this.topPos + AMOUNT_Y, 14, 14));
      this.buttons.add(
            SccSettings.action(new SccButton("+", () -> this.changeAmount(this.step())), "plus",
                  Component.translatable("scc.gui.emitter.more"), stepTip)
                  .bounds(this.leftPos + this.imageWidth - 22, this.topPos + AMOUNT_Y, 14, 14));
      this.buttons.add(this.rail(this.modeButton(0, "scc.gui.emitter.mode.least", "at_least")));
      this.buttons.add(this.rail(this.modeButton(1, "scc.gui.emitter.mode.most", "at_most")));
      this.syncModeButtons();
   }

   private int step() {
      return hasControlDown() && hasShiftDown() ? 1000
            : (int) AmountMath.wheelStep(hasShiftDown(), hasControlDown(), false);
   }

   @Nullable
   private SccRedstoneEmitterBlockEntity emitter() {
      return this.menu.emitter();
   }

   private boolean present() {
      return this.emitter() != null || this.menu.hasEmitter();
   }

   private long amount() {
      SccRedstoneEmitterBlockEntity emitter = this.emitter();
      return emitter != null ? emitter.amount() : this.menu.amount();
   }

   private int mode() {
      SccRedstoneEmitterBlockEntity emitter = this.emitter();
      return emitter != null ? emitter.mode() : this.menu.mode();
   }

   private long have() {
      SccRedstoneEmitterBlockEntity emitter = this.emitter();
      return emitter != null ? emitter.have() : this.menu.have();
   }

   private boolean lit() {
      SccRedstoneEmitterBlockEntity emitter = this.emitter();
      return emitter != null ? emitter.lit() : this.menu.lit();
   }

   @Nullable
   private StackKey itemKey() {
      SccRedstoneEmitterBlockEntity emitter = this.emitter();
      return emitter != null ? emitter.item() : this.menu.itemKey();
   }

   private SccButton modeButton(int mode, String labelKey, String icon) {
      return new SccButton(Component.translatable(labelKey).getString(), () -> {
         if (this.present() && this.mode() != mode) {
            this.send(SccRedstoneEmitterMenu.ACTION_MODE);
         }
      }).icon(icon);
   }

   private void changeAmount(int delta) {
      if (!this.present()) {
         return;
      }
      long now = Util.getMillis();
      long current = now - this.sentAt < 1000L ? this.sentAmount : this.amount();
      this.sentAmount = Math.max(0L, Math.min(999999L, current + delta));
      this.sentAt = now;
      this.send(SccRedstoneEmitterMenu.amountButton(this.sentAmount));
   }

   private void setStack(@Nullable ItemStack stack) {
      if (stack == null || stack.isEmpty()) {
         this.send(SccRedstoneEmitterMenu.itemButton(null));
      } else {
         this.send(SccRedstoneEmitterMenu.itemButton(stack.getItem()));
      }
   }

   private void send(int id) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
      }
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      this.stage(graphics, this.leftPos + 7, this.topPos + STAGE_Y, this.imageWidth - 14, STAGE_H);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + INVENTORY_Y, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + INVENTORY_Y + 58, 9, 1);
   }

   private void stage(GuiGraphics graphics, int x, int y, int width, int height) {
      int rgb = this.frameRgb();
      StarFx.stage(graphics, x, y, width, height, rgb, this.menu.pos().asLong() ^ 24301L);
      float time = StarFx.time();
      boolean lit = this.lit();
      StackKey key = this.itemKey();
      boolean hasItem = key != null;
      int discX = this.leftPos + SLOT_X + 9;
      int discY = this.topPos + SLOT_Y + 9;
      StarFx.disc(graphics, discX, discY, 13, -1072687582);
      StarFx.ring(graphics, discX, discY, 13, StarFx.argb(rgb, 0.35F));
      if (hasItem) {
         float phase = time * 0.008F % 1.0F;
         StarFx.arc(graphics, discX, discY, 13, phase, phase + 0.25F, lit ? REDSTONE : rgb, 0.85F);
      }
      SccGui.slotAround(graphics, this.leftPos + SLOT_X, this.topPos + SLOT_Y);
      long have = this.present() ? this.have() : 0L;
      long amount = this.present() ? this.amount() : 64L;
      if (this.shownHave < 0.0F) {
         this.shownHave = (float) have;
      }
      this.shownHave += ((float) have - this.shownHave) * 0.15F;
      if (Math.abs((float) have - this.shownHave) < 0.5F) {
         this.shownHave = (float) have;
      }
      double range = Math.max(1.0, Math.max(have, amount) * 1.25);
      int barX = this.leftPos + BAR_X;
      int barY = this.topPos + BAR_Y;
      SccGui.inset(graphics, barX, barY, BAR_W, BAR_H);
      int inner = BAR_W - 2;
      int marker = barX + 1 + (int) Math.round(inner * Math.min(1.0, amount / range));
      boolean atLeast = this.mode() == 0;
      int fillFrom = atLeast ? marker : barX + 1;
      int fillTo = atLeast ? barX + BAR_W - 1 : marker + 1;
      graphics.fill(fillFrom, barY + 1, fillTo, barY + BAR_H - 1, StarFx.argb(REDSTONE, lit ? 0.24F : 0.12F));
      int haveWidth = (int) Math.round(inner * Math.min(1.0, this.shownHave / range));
      int gradient = 0xFF000000 | (lit ? 14698568 : rgb);
      if (haveWidth > 0) {
         StarFx.vGradient(graphics, barX + 1, barY + 1, barX + 1 + haveWidth, barY + BAR_H - 1,
               StarFx.blend(gradient, -1, 0.3F), StarFx.blend(gradient, -16777216, 0.35F));
         if (hasItem) {
            int shine = barX + 1 + (int) (time * 1.4F % (haveWidth + 14)) - 7;
            for (int spark = 0; spark < 7; spark++) {
               int column = shine + spark;
               if (column >= barX + 1 && column < barX + 1 + haveWidth) {
                  graphics.fill(column, barY + 1, column + 1, barY + BAR_H - 1,
                        StarFx.argb(0xFFFFFF, 0.3F * (1.0F - Math.abs(spark - 3) / 3.0F)));
               }
            }
         }
      }
      graphics.fill(barX + 1, barY + 1, barX + BAR_W - 1, barY + 2, StarFx.argb(0xFFFFFF, 0.1F));
      int markerColour = -868018;
      graphics.fill(marker, barY - 2, marker + 1, barY + BAR_H + 2, markerColour);
      graphics.fill(marker - 1, barY - 3, marker + 2, barY - 2, markerColour);
      graphics.fill(marker - 2, barY - 4, marker + 3, barY - 3, markerColour);
      String haveText = SccGui.shortNumber(have);
      String amountText = (atLeast ? "≥" : "≤") + SccGui.shortNumber(amount);
      int haveWidth2 = this.font.width(haveText);
      graphics.drawString(this.font, haveText, barX, barY + BAR_H + 2, lit ? -30070 : SccGui.TEXT, false);
      int amountWidth = this.font.width(amountText);
      int amountX = Math.max(barX + haveWidth2 + 4,
            Math.min(barX + BAR_W - amountWidth, marker - amountWidth / 2));
      graphics.drawString(this.font, amountText, amountX, barY + BAR_H + 2, markerColour, false);
      int torchX = x + width - 13;
      int torchY = y + height / 2 + 2;
      if (lit) {
         float pulse = 0.75F + 0.25F * (float) Math.sin(time * 0.25F);
         StarFx.glow(graphics, torchX, torchY - 3, 14, REDSTONE, pulse);
         int beamEnd = barX + BAR_W + 1;
         int beamStart = torchX - 7;
         int beamY = barY + 4;
         graphics.fill(beamEnd, beamY, beamStart, beamY + 1, StarFx.argb(REDSTONE, 0.35F));
         int spark = beamEnd + (int) (time * 1.5F % Math.max(1, beamStart - beamEnd + 6));
         for (int part = 0; part < 5; part++) {
            int column = spark - part;
            if (column >= beamEnd && column < beamStart) {
               graphics.fill(column, beamY - (part == 0 ? 1 : 0), column + 1,
                     beamY + 1 + (part == 0 ? 1 : 0), StarFx.argb(16744544, 1.0F - part / 5.0F));
            }
         }
      } else {
         StarFx.disc(graphics, torchX, torchY - 2, 7, -15459804);
         StarFx.ring(graphics, torchX, torchY - 2, 8, StarFx.argb(6122890, 0.5F));
      }
      graphics.fill(torchX - 8, torchY + 8, torchX + 8, torchY + 10, -13879737);
      graphics.fill(torchX - 8, torchY + 8, torchX + 8, torchY + 9,
            StarFx.argb(lit ? REDSTONE : 6122890, 0.8F));
      graphics.renderItem(new ItemStack(lit ? Items.REDSTONE_TORCH : Items.REDSTONE), torchX - 8, torchY - 9);
      StarFx.flat(graphics);
      if (lit) {
         long frame = (long) (time / 12.0F);
         float cycle = time % 12.0F / 12.0F;
         Random random = new Random(frame * 977L + this.menu.pos().asLong());
         for (int part = 0; part < 8; part++) {
            double angle = (-Math.PI / 2) + (random.nextDouble() - 0.5) * 1.8;
            float distance = 5.0F + random.nextFloat() * 9.0F;
            int sparkX = torchX + (int) Math.round(Math.cos(angle) * distance * cycle);
            int sparkY = torchY - 9 + (int) Math.round(Math.sin(angle) * distance * cycle + 7.0F * cycle * cycle);
            int colour = part % 2 == 0 ? 16734780 : 16765088;
            graphics.fill(sparkX, sparkY, sparkX + 1 + (part % 3 == 0 ? 1 : 0),
                  sparkY + 1 + (part % 3 == 0 ? 1 : 0), StarFx.argb(colour, 1.0F - cycle));
         }
      }
   }

   private boolean overStage(int mouseX, int mouseY) {
      return mouseX >= this.leftPos + 7 && mouseX < this.leftPos + this.imageWidth - 7
            && mouseY >= this.topPos + STAGE_Y && mouseY < this.topPos + STAGE_Y + STAGE_H;
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      this.syncModeButtons();
      int slotX = this.leftPos + SLOT_X;
      int slotY = this.topPos + SLOT_Y;
      SccGui.slot(graphics, slotX, slotY);
      StackKey key = this.itemKey();
      if (key != null) {
         graphics.renderItem(key.display(), slotX + 1, slotY + 1);
      }
      String name = key != null
            ? key.display().getHoverName().getString()
            : Component.translatable("scc.gui.emitter.pick").getString();
      graphics.drawString(this.font, this.font.plainSubstrByWidth(name, 110), this.leftPos + 40,
            this.topPos + STAGE_Y + 5, key != null ? SccGui.TEXT : SccGui.MUTED, false);
      if (this.present()) {
         int fieldX = this.leftPos + 24;
         int fieldWidth = this.imageWidth - 48;
         String text = this.typing ? this.typed : SccGui.num(this.amount());
         Component hint = this.typing ? AmountMath.hint(this.typed, 0L, 999999L) : null;
         int hintWidth = hint == null ? 0 : this.font.width(hint) + 6;
         SccGui.textField(graphics, this.font, text, fieldX, this.topPos + AMOUNT_Y, fieldWidth - hintWidth,
               14, this.typing, Component.translatable("scc.gui.emitter.amount").getString());
         if (hint != null) {
            AmountMath.drawHint(graphics, this.font, this.typed, 0L, 999999L,
                  fieldX + fieldWidth, this.topPos + AMOUNT_Y + 3);
         }
         MutableComponent rule = Component.translatable(
               this.mode() == 0 ? "scc.gui.emitter.atleast" : "scc.gui.emitter.atmost",
               SccGui.num(this.amount()));
         SccGui.wrapped(graphics, this.font, rule, this.leftPos + 8, this.topPos + RULE_Y,
               this.imageWidth - 16, 2, SccGui.MUTED);
         int footerY = this.topPos + INVENTORY_Y - 12;
         MutableComponent state = Component.translatable(
               this.lit() ? "scc.gui.emitter.on" : "scc.gui.emitter.off");
         int haveRight = this.imageWidth - 20 - this.font.width(state.getString());
         SccGui.clipped(graphics, this.font,
               Component.translatable("scc.gui.emitter.have", SccGui.num(this.have())).getString(),
               this.leftPos + 8, footerY, Math.max(20, haveRight), SccGui.MUTED);
         SccGui.rightAligned(graphics, this.font, state.getString(), this.leftPos + this.imageWidth - 8,
               footerY, this.lit() ? SccGui.GOOD : SccGui.MUTED);
      }
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      this.renderTooltips(graphics, mouseX, mouseY);
   }

   private void renderTooltips(GuiGraphics graphics, int mouseX, int mouseY) {
      if (SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         return;
      }
      if (!this.typing && this.overAmount(mouseX, mouseY)) {
         SccGui.tooltip(graphics, this.font, Component.translatable("scc.gui.emitter.wheel.tip"), mouseX, mouseY);
         return;
      }
      if (this.overSlot(mouseX, mouseY)) {
         List<Component> lines = new ArrayList<>();
         StackKey key = this.itemKey();
         if (key != null) {
            lines.add(key.display().getHoverName());
            lines.add(Component.translatable("scc.gui.emitter.have", SccGui.num(this.have()))
                  .withStyle(ChatFormatting.GRAY));
         }
         lines.add(Component.translatable("scc.gui.emitter.pick").withStyle(ChatFormatting.AQUA));
         lines.add(Component.translatable("scc.gui.emitter.clear").withStyle(ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }
      if (this.present() && this.overStage(mouseX, mouseY)) {
         List<Component> lines = new ArrayList<>();
         StackKey key = this.itemKey();
         lines.add(key == null ? Component.translatable("scc.gui.emitter.pick") : key.display().getHoverName());
         lines.add(Component.translatable("scc.gui.emitter.have", SccGui.num(this.have()))
               .withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable(this.mode() == 0 ? "scc.gui.emitter.atleast"
               : "scc.gui.emitter.atmost", SccGui.num(this.amount())).withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable(this.lit() ? "scc.gui.emitter.on" : "scc.gui.emitter.off")
               .withStyle(this.lit() ? ChatFormatting.RED : ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
      }
   }

   private void syncModeButtons() {
      if (this.buttons.size() < 4) {
         return;
      }
      int mode = this.mode();
      for (int index = 2; index <= 3; index++) {
         SccButton button = this.buttons.get(index);
         button.toggled(mode == (index == 2 ? 0 : 1));
         button.describe(Component.translatable("scc.gui.emitter.mode"),
               Component.literal(button.label), Component.translatable("scc.gui.emitter.mode.tip"));
      }
   }

   private boolean overSlot(double mouseX, double mouseY) {
      return mouseX >= this.leftPos + SLOT_X && mouseX < this.leftPos + SLOT_X + 18
            && mouseY >= this.topPos + SLOT_Y && mouseY < this.topPos + SLOT_Y + 18;
   }

   private boolean overAmount(double mouseX, double mouseY) {
      return mouseX >= this.leftPos + 24 && mouseX < this.leftPos + this.imageWidth - 24
            && mouseY >= this.topPos + AMOUNT_Y && mouseY < this.topPos + AMOUNT_Y + 14;
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (scrollY != 0.0 && this.overAmount(mouseX, mouseY) && this.present()) {
         this.commitTyped();
         this.changeAmount(scrollY > 0.0 ? this.step() : -this.step());
         return true;
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   private void commitTyped() {
      if (!this.typing) {
         return;
      }
      this.typing = false;
      if (this.typed.isEmpty()) {
         return;
      }
      long value = AmountMath.eval(this.typed);
      if (value != Long.MIN_VALUE) {
         this.sentAmount = Math.max(0L, Math.min(999999L, value));
         this.sentAt = Util.getMillis();
         this.send(SccRedstoneEmitterMenu.amountButton(value));
      }
      this.typed = "";
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (!this.typing || !AmountMath.allowed(character)) {
         return super.charTyped(character, modifiers);
      }
      boolean digit = character >= '0' && character <= '9';
      if (this.typed.length() < 24
            && (!digit || AmountMath.isExpression(this.typed) || this.typed.length() < 6)) {
         this.typed = this.typed.isEmpty() && character == '0' ? "" : this.typed + character;
      }
      return true;
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (!this.typing) {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }
      if (keyCode == 259) {
         if (!this.typed.isEmpty()) {
            this.typed = this.typed.substring(0, this.typed.length() - 1);
         }
         return true;
      }
      if (keyCode == 257 || keyCode == 335) {
         this.commitTyped();
         return true;
      }
      if (keyCode == 256) {
         this.typing = false;
         this.typed = "";
         return true;
      }
      return true;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.overAmount(mouseX, mouseY)) {
         this.typing = true;
         this.typed = "";
         return true;
      }
      this.commitTyped();
      for (SccButton candidate : this.buttons) {
         if (candidate.click(mouseX, mouseY)) {
            return true;
         }
      }
      if (!this.overSlot(mouseX, mouseY)) {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }
      if (button == 1) {
         this.send(SccRedstoneEmitterMenu.itemButton(null));
         return true;
      }
      ItemStack carried = this.menu.getCarried();
      if (!carried.isEmpty()) {
         this.setStack(carried);
      } else if (this.minecraft != null) {
         this.minecraft.setScreen(new ItemPickerScreen(this, key -> this.setStack(key.display())).withSubstances());
      }
      return true;
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
   }
}
