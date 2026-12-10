package de.scc.calculator.client.screen;

import de.scc.calculator.network.InterfaceBlockEntity;
import de.scc.calculator.network.InterfaceMenu;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 Interface screen.
 *
 * <p>The layout, the nine template slots over the nine buffer slots, the
 * animated links, the state dots, the full/low/empty bars, the template
 * tooltip, the amount wheel and the soul rail button follow
 * {@code de.scc.calculator.client.screen.InterfaceScreen}. The server stays the
 * only writer: template edits and amounts are integer menu buttons handled by
 * {@link InterfaceMenu} against {@link InterfaceBlockEntity}.</p>
 *
 * <p><b>Port adaptations</b></p>
 * <ul>
 *    <li>{@code InterfaceMenu} already exposes the template row as real menu
 *    slots (0-8) and publishes amount, held and fluid flags through data slots,
 *    so {@link #stateOf(int)}, {@link #target(int)} and the tooltip read the
 *    menu instead of the client BlockEntity.</li>
 *    <li>The original {@code ItemFilter} string entries became the port's
 *    {@code InterfaceFilter} ({@link ItemStack} plus {@link FluidVariant}):
 *    {@code iconOf/fluidOfEntry/chemicalOfEntry} are replaced by the template
 *    stack, a local fluid lookup and {@link InterfaceMenu#templateFluid(int)}.
 *    A template item that carries a fluid is treated as a fluid template,
 *    matching the port filter model.</li>
 *    <li>{@code ConnectorFilterPayload} is not part of the port, so
 *    {@link #setEntry(int, ItemStack)} uses the
 *    {@link InterfaceMenu#filterClear(int)} / {@link InterfaceMenu#filterItem}
 *    menu actions added for this screen.</li>
 *    <li>{@code IfSouls.loaded()} is {@code true}: soul transfer is part of the
 *    port's own network instead of an optional mod.</li>
 *    <li>{@code renderSlotContents} does not exist in 1.21.1; the buffer count
 *    override and the hidden template row live in {@link #renderSlot}.</li>
 *    <li>Chemical templates are omitted: the port filter has no chemical
 *    entries and the chemical icon/tooltip/drag have no equivalent.</li>
 * </ul>
 */
public class InterfaceScreen extends SccContainerScreen<InterfaceMenu> implements ViewerAreas.Ghost {
   private static final int SLOTS = 9;
   private static final int BUFFER_END = SLOTS * 2;
   private static final int TEMPLATE_Y = InterfaceMenu.TEMPLATE_Y;
   private static final int BUFFER_Y = InterfaceMenu.BUFFER_Y;
   private final List<SccButton> buttons = new ArrayList<>();
   @Nullable
   private SccButton soulButton;

   public InterfaceScreen(InterfaceMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 176;
      this.imageHeight = InterfaceMenu.invY() + 58 + 24;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      this.soulButton = null;
      if (this.hasRail()) {
         this.soulButton = new SccButton("", () -> {
            InterfaceBlockEntity iface = this.iface();
            if (iface != null) {
               iface.cycleSoulMode();
            }
            this.send(InterfaceMenu.SOUL_MODE_BUTTON);
            this.rebuildSoul();
         });
         this.buttons.add(this.rail(this.soulButton));
         this.rebuildSoul();
      }
   }

   private void rebuildSoul() {
      if (this.soulButton == null) {
         return;
      }
      int mode = this.soulMode();
      String state = switch (mode) {
         case 1 -> "accept";
         case 2 -> "off";
         default -> "supply";
      };
      this.soulButton.label = Component.translatable("scc.gui.interface.souls." + state).getString();
      this.soulButton.icon(switch (mode) {
         case 1 -> "dir_in";
         case 2 -> "sides_none";
         default -> "dir_out";
      });
      this.soulButton.dim = mode == 2;
      this.soulButton.describe(
            Component.translatable("scc.gui.interface.souls.title"),
            Component.literal(this.soulButton.label),
            Component.translatable("scc.gui.interface.souls." + state + ".tip"));
   }

   private int soulMode() {
      InterfaceBlockEntity iface = this.iface();
      return iface != null ? iface.soulMode() : this.menu.soulMode();
   }

   @Nullable
   private InterfaceBlockEntity iface() {
      return this.menu.iface();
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
      SccGui.inset(graphics, this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 33);
      SccGui.inset(graphics, this.leftPos + 7, this.topPos + 62, this.imageWidth - 14, 38);
      SccGui.slotGrid(graphics, this.leftPos + 8, this.topPos + TEMPLATE_Y, 9, 1);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + BUFFER_Y, 9, 1);
      this.links(graphics);
      int invY = InterfaceMenu.invY();
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + invY, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + invY + 58, 9, 1);
   }

   private int stateOf(int slot) {
      if (!this.menu.present()) {
         return 0;
      }
      ItemStack template = this.menu.template(slot);
      if (template.isEmpty()) {
         return 0;
      }
      if (this.menu.templateFluid(slot)) {
         return 4;
      }
      int held = this.menu.held(slot);
      if (held <= 0) {
         return 1;
      }
      return held >= this.target(slot) ? 3 : 2;
   }

   private int target(int slot) {
      int amount = this.menu.amount(slot);
      if (amount > 0) {
         return amount;
      }
      ItemStack template = this.menu.template(slot);
      return template.isEmpty() ? 64 : Math.max(1, template.getMaxStackSize());
   }

   private static int stateColour(int state) {
      return switch (state) {
         case 1 -> SccGui.BAD;
         case 2 -> SccGui.WARN;
         case 3 -> SccGui.GOOD;
         case 4 -> SccGui.ACCENT;
         default -> SccGui.MUTED;
      };
   }

   private void links(GuiGraphics graphics) {
      float time = StarFx.time();
      int from = this.topPos + TEMPLATE_Y + 20;
      int to = this.topPos + 62;
      for (int slot = 0; slot < SLOTS; slot++) {
         int state = this.stateOf(slot);
         int x = this.leftPos + 8 + slot * 18 + 8;
         if (state != 0 && state != 4) {
            int rgb = stateColour(state) & 0xFFFFFF;
            graphics.fill(x, from + 1, x + 1, to, StarFx.argb(rgb, 0.45F));
            if (state != 3) {
               float phase = (time * 0.06F + slot * 0.17F) % 1.0F;
               int y = from + 1 + Math.round(phase * (to - from - 2));
               graphics.fill(x - 1, y, x + 2, y + 2, StarFx.argb(0xFFFFFF, 0.85F * (1.0F - phase * 0.5F)));
            }
         } else {
            graphics.fill(x, from + 2, x + 1, to - 1, StarFx.argb(SccGui.MUTED & 0xFFFFFF, 0.25F));
         }
      }
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      if (!this.buttons.isEmpty()) {
         SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
         if (SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            return;
         }
      }
      int present = 0;
      int full = 0;
      int empty = 0;
      for (int slot = 0; slot < SLOTS; slot++) {
         int state = this.stateOf(slot);
         if (state != 0) {
            present++;
         }
         if (state == 3 || state == 4) {
            full++;
         }
         if (state == 1) {
            empty++;
         }
      }
      StarFx.statusDot(graphics, this.leftPos + 11, this.topPos + 18 + 3,
            (present > 0 ? SccGui.ACCENT : SccGui.MUTED) & 0xFFFFFF, present > 0);
      int dot = present == 0 ? SccGui.MUTED
            : (full == present ? SccGui.GOOD : (empty == present ? SccGui.BAD : SccGui.WARN));
      StarFx.statusDot(graphics, this.leftPos + 11, this.topPos + 62 + 3, dot & 0xFFFFFF,
            present > 0 && full < present);
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.interface.templates").getString(),
            this.leftPos + 20, this.topPos + 18 + 3, this.imageWidth - 28, SccGui.MUTED);
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.interface.slots").getString(),
            this.leftPos + 20, this.topPos + 62 + 3, this.imageWidth - 28, SccGui.MUTED);
      for (int slot = 0; slot < SLOTS; slot++) {
         int state = this.stateOf(slot);
         if (state != 0 && state != 4) {
            float progress = Math.min(1.0F, (float) this.menu.held(slot) / this.target(slot));
            StarFx.glassBar(graphics, this.leftPos + 8 + slot * 18 + 1, this.topPos + BUFFER_Y + 20,
                  16, 4, progress, stateColour(state) & 0xFFFFFF);
         }
      }
      int iconY = this.topPos + TEMPLATE_Y;
      for (int slot = 0; slot < SLOTS; slot++) {
         ItemStack template = this.menu.template(slot);
         if (template.isEmpty()) {
            continue;
         }
         int x = this.leftPos + 8 + slot * 18 + 1;
         if (this.menu.templateFluid(slot)) {
            Fluid fluid = fluidOf(template);
            if (fluid != null) {
               SccGui.fluidIcon(graphics, this.font, fluid, x, iconY + 1, 0L);
            }
         } else {
            graphics.renderItem(template, x, iconY + 1);
            int amount = this.menu.amount(slot);
            if (amount > 0) {
               SccGui.count(graphics, this.font, x - 1, iconY, SccGui.shortNumber(amount));
            }
         }
      }
      int template = this.templateAt(mouseX, mouseY);
      if (template >= 0) {
         this.templateTooltip(graphics, template, mouseX, mouseY);
      } else {
         this.renderTooltip(graphics, mouseX, mouseY);
      }
   }

   private void templateTooltip(GuiGraphics graphics, int slot, int mouseX, int mouseY) {
      ItemStack template = this.menu.template(slot);
      Fluid fluid = this.menu.templateFluid(slot) ? fluidOf(template) : null;
      List<Component> lines = new ArrayList<>();
      if (fluid != null) {
         lines.add(Component.translatable("scc.gui.interface.template.fluid", fluidName(fluid))
               .withStyle(ChatFormatting.AQUA));
      } else {
         lines.add(Component.translatable(template.isEmpty()
               ? "scc.gui.interface.template.empty" : "scc.gui.interface.template.set"));
      }
      lines.add(Component.translatable("scc.gui.interface.template.tip"));
      lines.add(Component.translatable("scc.gui.interface.template.fluid.tip").withStyle(ChatFormatting.DARK_GRAY));
      if (!template.isEmpty() && this.menu.present() && fluid == null) {
         int amount = this.menu.amount(slot);
         lines.add(Component.translatable(amount > 0 ? "scc.gui.interface.amount"
               : "scc.gui.interface.amount.stack", amount).withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.interface.amount.have", this.menu.held(slot))
               .withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.interface.amount.tip").withStyle(ChatFormatting.DARK_GRAY));
      }
      SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
   }

   /**
    * 1.21.1 replacement for the original {@code renderSlotContents} override:
    * the template row is drawn by this screen (like the original ghost row) and
    * oversized buffer counts use the compact number.
    */
   @Override
   protected void renderSlot(GuiGraphics graphics, Slot slot) {
      if (slot.index < SLOTS) {
         return;
      }
      ItemStack stack = slot.getItem();
      if (slot.index < BUFFER_END && stack.getCount() > 999) {
         graphics.renderItem(stack, slot.x, slot.y);
         SccGui.count(graphics, this.font, slot.x, slot.y, SccGui.shortNumber(stack.getCount()));
         return;
      }
      super.renderSlot(graphics, slot);
   }

   @Nullable
   private static Fluid fluidOf(ItemStack stack) {
      if (stack.isEmpty()) {
         return null;
      }
      Storage<FluidVariant> storage = ContainerItemContext.withConstant(stack).find(FluidStorage.ITEM);
      if (storage == null) {
         return null;
      }
      for (StorageView<FluidVariant> view : storage) {
         if (!view.isResourceBlank() && view.getAmount() > 0L) {
            return view.getResource().getFluid();
         }
      }
      return null;
   }

   private static String fluidName(Fluid fluid) {
      try {
         Item bucket = fluid.getBucket();
         if (bucket != Items.AIR) {
            return new ItemStack(bucket).getHoverName().getString();
         }
      } catch (Throwable ignored) {
         // Fall through to the registry id, like the original.
      }
      return String.valueOf(BuiltInRegistries.FLUID.getKey(fluid));
   }

   private int templateAt(double mouseX, double mouseY) {
      int y = this.topPos + TEMPLATE_Y;
      if (mouseY < y || mouseY >= y + 18) {
         return -1;
      }
      int x = (int) (mouseX - (this.leftPos + 8));
      return x >= 0 && x < 162 ? x / 18 : -1;
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton candidate : this.buttons) {
         if (candidate != null && candidate.click(mouseX, mouseY)) {
            return true;
         }
      }
      int slot = this.templateAt(mouseX, mouseY);
      if (slot < 0) {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }
      if (button == 1) {
         this.setEntry(slot, ItemStack.EMPTY);
         return true;
      }
      ItemStack carried = this.menu.getCarried();
      if (!carried.isEmpty()) {
         this.setEntry(slot, carried);
      }
      return true;
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int slot = this.templateAt(mouseX, mouseY);
      if (slot >= 0 && this.menu.present() && !this.menu.template(slot).isEmpty()
            && !this.menu.templateFluid(slot)) {
         int step = hasControlDown() && hasShiftDown() ? 1024 : (hasControlDown() ? 64 : (hasShiftDown() ? 16 : 1));
         int next = Math.max(0, Math.min(InterfaceBlockEntity.MAX_AMOUNT,
               this.menu.amount(slot) + (scrollY > 0 ? step : -step)));
         this.send(InterfaceMenu.amountAction(slot, next));
         return true;
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   private void setEntry(int slot, ItemStack stack) {
      if (stack == null || stack.isEmpty()) {
         this.send(InterfaceMenu.filterClear(slot));
      } else {
         this.send(InterfaceMenu.filterItem(slot, stack.getItem()));
      }
   }

   private void setFluid(int slot, Fluid fluid) {
      Item bucket = fluid == null ? Items.AIR : fluid.getBucket();
      if (bucket != Items.AIR) {
         this.setEntry(slot, new ItemStack(bucket));
      }
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      List<ViewerAreas.GhostSlot> ghosts = new ArrayList<>(SLOTS);
      int y = this.topPos + TEMPLATE_Y;
      for (int slot = 0; slot < SLOTS; slot++) {
         int index = slot;
         ghosts.add(new ViewerAreas.GhostSlot(
               new Rect2i(this.leftPos + 8 + slot * 18, y, 18, 18),
               stack -> this.setEntry(index, stack),
               fluid -> this.setFluid(index, fluid.getFluid())));
      }
      return ghosts;
   }
}
