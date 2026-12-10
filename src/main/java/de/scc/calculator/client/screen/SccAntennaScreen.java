package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccAntennaMenu;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccPower;
import de.scc.calculator.network.WirelessTerminalItem;
import de.scc.calculator.registry.SccItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Antenna link configuration, ported line by line from the original SCC 1.6.5
 * {@code NetworkAntennaScreen}.
 *
 * <p>Adapted for the Fabric port: {@code NetworkAntennaMenu} is
 * {@link SccAntennaMenu}, {@code NetworkAntennaBlockEntity} is
 * {@link SccNetworkAntennaBlockEntity}, the upgrade items come from
 * {@link SccItems} instead of {@code SccRegistry}, and the original
 * {@code LinkTargets.canLink} check is reduced to its wireless-terminal branch
 * because the AE2 and Gadget link integrations are not part of this port.</p>
 */
public final class SccAntennaScreen extends SccContainerScreen<SccAntennaMenu> {
   private final List<SccButton> buttons = new ArrayList<>();
   private static final int BUTTON_Y = 62;
   private static final int HINT_Y = 82;
   private static final int POWER_Y = 93;
   private static final Item[] UPGRADE_ITEMS = new Item[]{
      SccItems.RANGE_UPGRADE.get(), SccItems.INFINITE_RANGE_UPGRADE.get(), SccItems.DIMENSIONAL_UPGRADE.get()
   };

   public SccAntennaScreen(SccAntennaMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 176;
      this.imageHeight = 188;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private SccNetworkAntennaBlockEntity antenna() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof SccNetworkAntennaBlockEntity value ? value : null;
      } else {
         return null;
      }
   }

   /** {@code LinkTargets.canLink} without the AE2/Gadget integrations this port does not load. */
   private static boolean canLink(ItemStack stack) {
      return !stack.isEmpty() && stack.getItem() instanceof WirelessTerminalItem;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.antenna.link").getString(), () -> this.send(SccAntennaMenu.ACTION_LINK))
               .bounds(this.leftPos + 20, this.topPos + 62, 62, 16)
               .icon("link")
               .tooltip(Component.translatable("scc.gui.antenna.link.tip").getString())
         );
      this.buttons
         .add(
            new SccButton(Component.translatable("scc.gui.antenna.unlink").getString(), () -> this.send(SccAntennaMenu.ACTION_UNLINK))
               .bounds(this.leftPos + 94, this.topPos + 62, 62, 16)
               .icon("unlink")
               .tooltip(Component.translatable("scc.gui.antenna.unlink.tip").getString())
         );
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
      this.stage(graphics, this.antenna(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 40);
      SccGui.slotsAround(graphics, this.leftPos + 80, this.topPos + 34, 1, 1);

      for (int index = 0; index < 3; index++) {
         SccGui.slotsAround(graphics, this.leftPos + 116 + index * 18, this.topPos + 34, 1, 1);
      }

      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 106, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 106 + 58, 9, 1);
   }

   private void stage(GuiGraphics graphics, @Nullable SccNetworkAntennaBlockEntity antenna, int x, int y, int width, int height) {
      boolean unlimited = antenna != null && (antenna.infinite() || antenna.dimensional());
      int color = antenna != null && antenna.dimensional() ? 11563263 : this.frameRgb();
      StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong());
      float time = StarFx.time();
      int centerX = x + 16;
      int baseY = y + height - 9;
      int range = antenna == null ? 16 : antenna.range();
      float reach = unlimited ? 1.0F : (float)Math.min(1.0, Math.log(Math.max(2, range)) / Math.log(256.0));
      int radius = 14 + Math.round((width - 20) * reach);
      ItemStack link = this.menu.linkStack();
      boolean linkable = !link.isEmpty() && canLink(link);
      float speed = linkable ? 0.9F : 0.5F;
      int ringY = baseY - 15;

      for (int ring = 0; ring < 4; ring++) {
         float along = (time * speed + ring * radius / 4.0F) % radius;
         float alpha = 0.6F * (1.0F - along / radius);
         int at = Math.round(along);
         if (at >= 3) {
            for (int[] point : StarFx.ringPoints(at)) {
               int pointY = ringY + point[1];
               int pointX = centerX + point[0];
               if (pointY >= y + 1 && pointY < y + height - 1 && pointX >= x + 1 && pointX < x + width - 1) {
                  StarFx.px(graphics, pointX, pointY, StarFx.argb(color, alpha));
               }
            }
         }
      }

      graphics.fill(centerX - 4, baseY + 1, centerX + 5, baseY + 3, -13879737);
      graphics.fill(centerX - 4, baseY + 1, centerX + 5, baseY + 2, StarFx.argb(color, 0.7F));
      graphics.fill(centerX, baseY - 14, centerX + 1, baseY + 1, -7497813);
      StarFx.wire(graphics, centerX - 4, baseY, centerX, baseY - 8, -10853256);
      StarFx.wire(graphics, centerX + 4, baseY, centerX + 1, baseY - 8, -10853256);
      float pulse = 0.6F + 0.4F * (float)Math.sin(time * 0.25F);
      StarFx.glow(graphics, centerX, baseY - 15, 6, color, pulse);
      StarFx.disc(graphics, centerX, baseY - 15, 1, StarFx.argb(16777215, 0.95F));
      if (linkable) {
         int targetX = this.leftPos + 80 - 2;
         int targetY = this.topPos + 34 + 8;
         StarFx.pulseBeam(graphics, centerX + 2, baseY - 15, targetX, targetY, color, 0.95F, 0.06F, true);
      }
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      SccNetworkAntennaBlockEntity antenna = this.antenna();
      boolean dimensional = antenna != null && antenna.dimensional();
      String range = dimensional
         ? Component.translatable("scc.gui.antenna.range.infinite").getString()
         : (
            antenna != null && antenna.infinite()
               ? Component.translatable("scc.gui.antenna.range.dimension").getString()
               : Component.translatable("scc.gui.antenna.range", antenna == null ? 0 : antenna.range(), "").getString()
         );
      int rangeWidth = Math.min(this.font.width(range), this.imageWidth - 48);
      SccGui.clipped(graphics, this.font, range, this.leftPos + this.imageWidth - 10 - rangeWidth, this.topPos + 18 + 4, rangeWidth, -1511947);
      ItemStack link = this.menu.linkStack();
      MutableComponent hint;
      int hintColor;
      if (link.isEmpty()) {
         hint = Component.translatable("scc.gui.antenna.hint");
         hintColor = SccGui.MUTED;
      } else if (canLink(link)) {
         hint = Component.translatable("scc.gui.antenna.ready", link.getHoverName());
         hintColor = SccGui.GOOD;
      } else {
         hint = Component.translatable("scc.gui.antenna.no", link.getHoverName());
         hintColor = SccGui.BAD;
      }

      SccGui.clipped(graphics, this.font, hint.getString(), this.leftPos + 8, this.topPos + 82, this.imageWidth - 16, hintColor);
      String power = Component.translatable("scc.gui.antenna.power", SccPower.format(this.menu.powerHundredths())).getString();
      SccGui.clipped(graphics, this.font, power, this.leftPos + 8, this.topPos + 93, this.imageWidth - 16, SccGui.WARN);
      boolean linkable = !link.isEmpty() && canLink(link);

      for (SccButton button : this.buttons) {
         button.hidden = !linkable;
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (antenna != null) {
         this.drawUpgrades(graphics, antenna);
      }

      for (SccButton button : this.buttons) {
         if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, this.font, button.tooltip, mouseX, mouseY);
            return;
         }
      }

      int upgrade = this.upgradeAt(mouseX, mouseY);
      if (upgrade >= 0 && antenna != null && this.menu.getCarried().isEmpty()) {
         SccGui.tooltip(graphics, this.font, this.upgradeTip(antenna, upgrade), mouseX, mouseY);
      } else {
         this.renderTooltip(graphics, mouseX, mouseY);
      }
   }

   private int upgradeAt(double mouseX, double mouseY) {
      int y = this.topPos + 34;
      if (!(mouseY < y) && !(mouseY >= y + 16)) {
         for (int index = 0; index < 3; index++) {
            int x = this.leftPos + 116 + index * 18;
            if (mouseX >= x && mouseX < x + 16) {
               return index;
            }
         }

         return -1;
      } else {
         return -1;
      }
   }

   private static int count(SccNetworkAntennaBlockEntity antenna, int index) {
      return index == 0 ? antenna.rangeUpgrades() : (index == 1 ? (antenna.infinite() ? 1 : 0) : (antenna.dimensional() ? 1 : 0));
   }

   private void drawUpgrades(GuiGraphics graphics, SccNetworkAntennaBlockEntity antenna) {
      for (int index = 0; index < 3; index++) {
         int x = this.leftPos + 116 + index * 18;
         int y = this.topPos + 34;
         int count = count(antenna, index);
         ItemStack stack = new ItemStack(UPGRADE_ITEMS[index], Math.max(1, count));
         if (count > 0) {
            graphics.renderItem(stack, x, y);
            graphics.renderItemDecorations(this.font, stack, x, y);
         } else {
            graphics.setColor(0.42F, 0.45F, 0.52F, 0.55F);
            graphics.renderFakeItem(stack, x, y);
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 232.0F);
            graphics.fill(x, y, x + 16, y + 16, SccGui.SLOT_FACE & 16777215 | -1644167168);
            graphics.pose().popPose();
         }
      }
   }

   private List<Component> upgradeTip(SccNetworkAntennaBlockEntity antenna, int index) {
      List<Component> lines = new ArrayList<>();
      lines.add(new ItemStack(UPGRADE_ITEMS[index]).getHoverName().copy().withStyle(ChatFormatting.GOLD));
      int count = count(antenna, index);
      if (index == 0) {
         lines.add(Component.literal(count + " / 8").withStyle(count > 0 ? ChatFormatting.GOLD : ChatFormatting.AQUA));
      } else {
         lines.add(
            Component.translatable(count > 0 ? "scc.gui.module.state.on" : "scc.gui.module.state.off")
               .withStyle(count > 0 ? ChatFormatting.GOLD : ChatFormatting.AQUA)
         );
      }

      lines.addAll(ModuleSlotClient.hint(this.menu, -1 - index, false));
      if (count > 0) {
         lines.add(Component.translatable("scc.gui.antenna.upgrade.remove").withStyle(ChatFormatting.DARK_GRAY));
      }

      return lines;
   }

   @Override
   protected int moduleVirtualAt(double mouseX, double mouseY) {
      int upgrade = this.upgradeAt(mouseX, mouseY);
      return upgrade >= 0 ? -1 - upgrade : Integer.MIN_VALUE;
   }

   @Override
   protected boolean ownModuleTip(int index) {
      return index < 0 && index != Integer.MIN_VALUE;
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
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
}
