package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.WirelessClient;
import de.scc.calculator.network.FtbQuestsCompat;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.RestockConfig;
import de.scc.calculator.network.RestockMenu;
import de.scc.calculator.network.payload.RestockPayload;
import de.scc.calculator.network.payload.WirelessOpenPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Restock editor of the portable wireless terminal, ported from SCC 1.6.5.
 *
 * <p>{@code JeiTransfer} is not part of the port, so the recipe-transfer branch of
 * {@code containerTick} is absent. Ghost slots, the carried stack and JEI
 * drag-and-drop still fill the filter slots.</p>
 */
public class RestockScreen extends SccContainerScreen<RestockMenu> implements ViewerAreas.Ghost {
   private final List<SccButton> buttons = new ArrayList<>();
   private final StackKey[] keys = new StackKey[9];
   private final int[] want = new int[9];
   private boolean fluids;
   private boolean energy;
   private boolean quests;
   private boolean repair;
   private boolean magnet;
   private boolean magnetBlack;
   private final String[] magnetFilter = new String[9];
   private boolean feed;
   private boolean feedBlack;
   private int feedMode;
   private final String[] feedFilter = new String[9];
   @Nullable
   private SearchBox pattern;
   private static final int SLOT = 18;
   private static final int ROW_Y = 34;
   private static final int MAGNET_Y = 56;
   private static final int MAGNET_ROW_Y = 72;
   private static final int FEED_Y = 94;
   private static final int FEED_ROW_Y = 106;
   @Nullable
   private final Boolean back;
   @Nullable
   private static Boolean pendingBack;
   private static long pendingAt;

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      ArrayList<ViewerAreas.GhostSlot> slots = new ArrayList<>(9);

      for (int index = 0; index < 9; index++) {
         int slot = index;
         slots.add(new ViewerAreas.GhostSlot(
                 new Rect2i(this.slotX(index) - 1, this.topPos + ROW_Y - 1, 18, 18), stack -> {
            this.keys[slot] = keyOf(stack);
            if (this.want[slot] <= 0) {
               this.want[slot] = stack.getMaxStackSize();
            }

            this.send();
         }));
      }

      for (int index = 0; index < 9; index++) {
         int slot = index;
         slots.add(new ViewerAreas.GhostSlot(
                 new Rect2i(this.slotX(index) - 1, this.topPos + MAGNET_ROW_Y - 1, 18, 18),
                 stack -> this.setMagnet(slot, ItemFilter.itemEntry(stack.getItem()))));
      }

      for (int index = 0; index < 9; index++) {
         int slot = index;
         slots.add(new ViewerAreas.GhostSlot(
                 new Rect2i(this.slotX(index) - 1, this.topPos + FEED_ROW_Y - 1, 18, 18),
                 stack -> this.setFeed(slot, ItemFilter.itemEntry(stack.getItem()))));
      }

      return slots;
   }

   public RestockScreen(RestockMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.back = pendingBack != null && Util.getMillis() - pendingAt < 5000L ? pendingBack : null;
      pendingBack = null;
      this.imageWidth = 178;
      this.imageHeight = RestockMenu.invY() + 58 + 24;
      ItemStack terminal = WirelessClient.heldTerminal();
      RestockConfig config = RestockConfig.of(terminal);
      int index = 0;

      for (RestockConfig.Entry entry : config.items()) {
         if (index >= 9) {
            break;
         }

         this.keys[index] = entry.key();
         this.want[index] = entry.want();
         index++;
      }

      this.fluids = config.fluids();
      this.energy = config.energy();
      this.quests = config.quests();
      this.repair = config.repair();
      this.magnet = config.magnet();
      this.magnetBlack = config.magnetBlacklist();

      for (int slot = 0; slot < config.magnetFilter().size() && slot < this.magnetFilter.length; slot++) {
         this.magnetFilter[slot] = config.magnetFilter().get(slot);
      }

      this.feed = config.feed();
      this.feedBlack = config.feedBlacklist();
      this.feedMode = config.feedMode();

      for (int slot = 0; slot < config.feedFilter().size() && slot < this.feedFilter.length; slot++) {
         this.feedFilter[slot] = config.feedFilter().get(slot);
      }
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buildButtons();
      String value = this.pattern == null ? "" : this.pattern.getValue();
      this.pattern = new SearchBox(
              this.font, this.leftPos + 60, this.topPos + MAGNET_Y, this.imageWidth - 68, 12,
              Component.translatable("scc.gui.connector.filter.pattern"));
      this.pattern.setMaxLength(200);
      this.pattern.setValue(value);
      this.addRenderableWidget(this.pattern);
   }

   private void buildButtons() {
      this.buttons.clear();
      this.clearRail();
      SccButton fluidsButton = new SccButton(Component.translatable("scc.gui.restock.fluids").getString(), () -> {
         this.fluids = !this.fluids;
         this.buildButtons();
      });
      SccSettings.toggle(fluidsButton, "bucket", this.fluids,
              "scc.gui.restock.fluids", "scc.gui.restock.fluids.tip", fluidsButton.label);
      this.buttons.add(this.rail(fluidsButton));
      SccButton energyButton = new SccButton(Component.translatable("scc.gui.restock.energy").getString(), () -> {
         this.energy = !this.energy;
         this.buildButtons();
      });
      SccSettings.toggle(energyButton, "battery", this.energy,
              "scc.gui.restock.energy", "scc.gui.restock.energy.tip", energyButton.label);
      this.buttons.add(this.rail(energyButton));
      SccButton repairButton = new SccButton(Component.translatable("scc.gui.restock.repair").getString(), () -> {
         this.repair = !this.repair;
         this.buildButtons();
      });
      SccSettings.toggle(repairButton, "xp", this.repair,
              "scc.gui.restock.repair", "scc.gui.restock.repair.tip", repairButton.label);
      this.buttons.add(this.rail(repairButton));
      SccButton magnetButton = new SccButton(Component.translatable("scc.gui.restock.magnet").getString(), () -> {
         this.magnet = !this.magnet;
         this.buildButtons();
         this.send();
      });
      SccSettings.toggle(magnetButton, "magnet", this.magnet,
              "scc.gui.restock.magnet", "scc.gui.restock.magnet.tip", magnetButton.label);
      this.buttons.add(this.rail(magnetButton));
      SccButton magnetList = new SccButton("", () -> {
         this.magnetBlack = !this.magnetBlack;
         this.buildButtons();
         this.send();
      });
      SccSettings.filterList(magnetList, this.magnetBlack, "scc.gui.restock.magnet.list.tip");
      this.buttons.add(this.rail(magnetList));
      SccButton feedButton = new SccButton(Component.translatable("scc.gui.restock.feed").getString(), () -> {
         this.feed = !this.feed;
         this.buildButtons();
         this.send();
      });
      SccSettings.toggle(feedButton, "food", this.feed,
              "scc.gui.restock.feed", "scc.gui.restock.feed.tip", feedButton.label);
      this.buttons.add(this.rail(feedButton));
      SccButton feedList = new SccButton("", () -> {
         this.feedBlack = !this.feedBlack;
         this.buildButtons();
         this.send();
      });
      SccSettings.filterList(feedList, this.feedBlack, "scc.gui.restock.feed.list.tip");
      this.buttons.add(this.rail(feedList));
      SccButton mode = new SccButton(Component.translatable("scc.gui.restock.feed.mode").getString(), () -> {
         this.feedMode = (this.feedMode + 1) % RestockConfig.FEED_MODES.length;
         this.buildButtons();
         this.send();
      });
      mode.icon(this.feedMode == 0 ? "equal" : (this.feedMode == 1 ? "heart" : "at_most"));
      mode.describe(
              Component.translatable("scc.gui.restock.feed.mode"),
              Component.translatable("scc.gui.restock.feed.mode." + RestockConfig.FEED_MODES[this.feedMode]),
              Component.translatable("scc.gui.restock.feed.mode.tip"));
      this.buttons.add(this.rail(mode));
      if (FtbQuestsCompat.installed()) {
         SccButton questsButton = new SccButton(Component.translatable("scc.gui.restock.quests").getString(), () -> {
            this.quests = !this.quests;
            this.buildButtons();
         });
         SccSettings.toggle(questsButton, "quest", this.quests,
                 "scc.gui.restock.quests", "scc.gui.restock.quests.tip", questsButton.label);
         this.buttons.add(this.rail(questsButton));
      }
   }

   private int slotX(int slot) {
      return this.leftPos + 8 + slot * SLOT;
   }

   private int slotAt(double mouseX, double mouseY) {
      if (mouseY < this.topPos + ROW_Y || mouseY >= this.topPos + ROW_Y + 16) {
         return -1;
      }
      for (int slot = 0; slot < 9; slot++) {
         if (mouseX >= this.slotX(slot) && mouseX < this.slotX(slot) + 16) {
            return slot;
         }
      }
      return -1;
   }

   private int magnetSlotAt(double mouseX, double mouseY) {
      if (mouseY < this.topPos + MAGNET_ROW_Y || mouseY >= this.topPos + MAGNET_ROW_Y + 16) {
         return -1;
      }
      for (int slot = 0; slot < 9; slot++) {
         if (mouseX >= this.slotX(slot) && mouseX < this.slotX(slot) + 16) {
            return slot;
         }
      }
      return -1;
   }

   private int feedSlotAt(double mouseX, double mouseY) {
      if (mouseY < this.topPos + FEED_ROW_Y || mouseY >= this.topPos + FEED_ROW_Y + 16) {
         return -1;
      }
      for (int slot = 0; slot < 9; slot++) {
         if (mouseX >= this.slotX(slot) && mouseX < this.slotX(slot) + 16) {
            return slot;
         }
      }
      return -1;
   }

   private void setFeed(int slot, @Nullable String entry) {
      if (slot >= 0 && slot < this.feedFilter.length) {
         this.feedFilter[slot] = entry != null && !entry.isBlank() ? entry : null;
         this.send();
      }
   }

   private void setMagnet(int slot, @Nullable String entry) {
      if (slot >= 0 && slot < this.magnetFilter.length) {
         this.magnetFilter[slot] = entry != null && !entry.isBlank() ? entry : null;
         this.send();
      }
   }

   private int firstFreeMagnet() {
      for (int slot = 0; slot < this.magnetFilter.length; slot++) {
         if (this.magnetFilter[slot] == null) {
            return slot;
         }
      }
      return -1;
   }

   private void addPattern() {
      if (this.pattern == null) {
         return;
      }

      String value = this.pattern.getValue().trim();
      if (value.startsWith("#")) {
         value = value.substring(1);
      }

      if (!value.isEmpty()) {
         int slot = this.firstFreeMagnet();
         if (slot >= 0) {
            Item item = value.indexOf(42) < 0 && !this.pattern.getValue().trim().startsWith("#")
                    ? ItemFilter.itemOf(value) : null;
            this.setMagnet(slot, item != null ? ItemFilter.itemEntry(item) : ItemFilter.tagEntry(value, null));
            this.pattern.setValue("");
         }
      }
   }

   private void cycleTag(int slot, int direction) {
      cycleTag(this.magnetFilter, slot, direction);
      this.send();
   }

   private static void cycleTag(String[] entries, int slot, int direction) {
      String entry = entries[slot];
      Item icon = ItemFilter.iconOf(entry);
      if (entry == null || icon == null) {
         return;
      }

      List<String> tags = ItemFilter.tagsOf(icon);
      if (tags.isEmpty()) {
         return;
      }

      String tag = ItemFilter.tagOf(entry);
      int at = tag == null ? -1 : tags.indexOf(tag);
      int next = at + direction;
      if (next < -1) {
         next = tags.size() - 1;
      }
      if (next >= tags.size()) {
         next = -1;
      }

      String value = next < 0 ? ItemFilter.itemEntry(icon) : ItemFilter.tagEntry(tags.get(next), icon);
      entries[slot] = ItemFilter.denied(entry) ? ItemFilter.flip(value) : value;
   }

   private static int step() {
      return hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + RestockMenu.invY(), 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + RestockMenu.invY() + 58, 9, 1);
   }

   private void renderFilterRow(GuiGraphics graphics, String[] entries, int y, boolean enabled) {
      for (int slot = 0; slot < 9; slot++) {
         int x = this.slotX(slot) - 1;
         int slotY = this.topPos + y - 1;
         SccGui.slot(graphics, x, slotY);
         String entry = entries[slot];
         if (entry != null) {
            ItemStack icon = ControllerRulesPanel.iconFor(ItemFilter.body(entry));
            boolean tag = ItemFilter.tagOf(entry) != null;
            if (!icon.isEmpty()) {
               if (tag || !enabled) {
                  graphics.setColor(1.0F, 1.0F, 1.0F, 0.75F);
               }

               graphics.renderItem(icon, x + 1, slotY + 1);
               graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }

            if (ItemFilter.denied(entry)) {
               SccGui.denyMark(graphics, x, slotY);
            }

            if (tag) {
               graphics.pose().pushPose();
               graphics.pose().translate(0.0F, 0.0F, 232.0F);
               graphics.fill(x + 9, slotY + 9, x + 17, slotY + 17, SccGui.ITEM_SHADE);
               graphics.drawString(this.font, "#", x + 11, slotY + 10, SccGui.ACCENT, false);
               graphics.pose().popPose();
            }
         }
      }
   }

   private void filterTooltip(GuiGraphics graphics, @Nullable String entry, String emptyKey,
                              int mouseX, int mouseY) {
      ArrayList<Component> lines = new ArrayList<>(5);
      if (entry == null) {
         lines.add(Component.translatable(emptyKey));
         lines.add(Component.translatable("scc.gui.connector.filter.empty.tip").withStyle(ChatFormatting.DARK_GRAY));
      } else {
         String tag = ItemFilter.tagOf(entry);
         ItemStack icon = ControllerRulesPanel.iconFor(ItemFilter.body(entry));
         lines.add(tag != null ? Component.literal("#" + tag).withStyle(ChatFormatting.AQUA) : icon.getHoverName().copy());
         if (ItemFilter.iconOf(entry) != null) {
            lines.add(Component.translatable("scc.gui.connector.filter.scroll").withStyle(ChatFormatting.DARK_GRAY));
         }

         if (ItemFilter.denied(entry)) {
            lines.add(Component.translatable("scc.gui.connector.filter.deny").withStyle(ChatFormatting.RED));
         }

         lines.add(Component.translatable("scc.gui.connector.filter.deny.tip").withStyle(ChatFormatting.DARK_GRAY));
         lines.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
      }

      SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      graphics.drawString(this.font, this.title.getString(), this.leftPos + 8, this.topPos + 4,
              SccGui.ACCENT, false);
      SccGui.clipped(graphics, this.font,
              Component.translatable("scc.gui.restock.hint").getString(),
              this.leftPos + 8, this.topPos + 20, this.imageWidth - 16, SccGui.MUTED);
      graphics.drawString(this.font,
              Component.translatable("scc.gui.restock.magnet.row").getString(),
              this.leftPos + 8, this.topPos + MAGNET_Y + 2,
              this.magnet ? SccGui.TEXT : SccGui.MUTED, false);
      if (this.pattern != null) {
         this.pattern.renderInto(graphics, this.font, this.leftPos + 60, this.topPos + MAGNET_Y,
                 this.imageWidth - 68, 12,
                 Component.translatable("scc.gui.connector.filter.pattern").getString());
      }

      int magnetSlot = this.magnetSlotAt(mouseX, mouseY);
      this.renderFilterRow(graphics, this.magnetFilter, MAGNET_ROW_Y, this.magnet);
      graphics.drawString(this.font,
              Component.translatable("scc.gui.restock.feed.row").getString(),
              this.leftPos + 8, this.topPos + FEED_Y + 2,
              this.feed ? SccGui.TEXT : SccGui.MUTED, false);
      int feedSlot = this.feedSlotAt(mouseX, mouseY);
      this.renderFilterRow(graphics, this.feedFilter, FEED_ROW_Y, this.feed);

      for (int slot = 0; slot < 9; slot++) {
         SccGui.slot(graphics, this.slotX(slot) - 1, this.topPos + ROW_Y - 1);
         if (this.keys[slot] != null) {
            graphics.renderItem(this.keys[slot].display(), this.slotX(slot), this.topPos + ROW_Y);
            SccGui.count(graphics, this.font, this.slotX(slot) - 1, this.topPos + ROW_Y - 1,
                    SccGui.shortNumber(this.want[slot]));
         }
      }

      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (!this.menu.getCarried().isEmpty()) {
         return;
      }

      if (this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
         this.renderTooltip(graphics, mouseX, mouseY);
      } else if (magnetSlot >= 0) {
         this.filterTooltip(graphics, this.magnetFilter[magnetSlot],
                 "scc.gui.restock.magnet.empty", mouseX, mouseY);
      } else if (feedSlot >= 0) {
         this.filterTooltip(graphics, this.feedFilter[feedSlot],
                 "scc.gui.restock.feed.empty", mouseX, mouseY);
      } else {
         int slot = this.slotAt(mouseX, mouseY);
         if (slot >= 0 && this.keys[slot] != null) {
            ArrayList<Component> lines = new ArrayList<>(4);
            lines.add(Component.literal(RecipeUtil.nameOf(this.keys[slot])));
            lines.add(Component.translatable("scc.gui.restock.keep", this.want[slot]));
            lines.add(Component.translatable("scc.gui.restock.wheel"));
            lines.add(Component.translatable("scc.gui.restock.clear"));
            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         } else if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (this.pattern != null && this.pattern.isMouseOver(mouseX, mouseY)
                    && this.pattern.getValue().isEmpty()) {
               SccGui.tooltip(graphics, this.font,
                       Component.translatable("scc.gui.connector.filter.pattern.tip"), mouseX, mouseY);
            }
         }
      }
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      for (SccButton candidate : this.buttons) {
         if (candidate.click(mouseX, mouseY)) {
            return true;
         }
      }

      int magnetSlot = this.magnetSlotAt(mouseX, mouseY);
      if (magnetSlot >= 0) {
         String entry = this.magnetFilter[magnetSlot];
         if (button == 1) {
            this.setMagnet(magnetSlot, null);
            return true;
         }

         if (button == 0 && hasShiftDown() && entry != null) {
            this.setMagnet(magnetSlot, ItemFilter.flip(entry));
            return true;
         }

         ItemStack carried = this.menu.getCarried();
         if (!carried.isEmpty()) {
            this.setMagnet(magnetSlot, ItemFilter.itemEntry(carried.getItem()));
            return true;
         }

         if (this.minecraft != null) {
            int slotIndex = magnetSlot;
            this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
               if (key != null) {
                  this.setMagnet(slotIndex, ItemFilter.itemEntry(key.item()));
               }
            }));
         }

         return true;
      }

      int feedSlot = this.feedSlotAt(mouseX, mouseY);
      if (feedSlot >= 0) {
         String entry = this.feedFilter[feedSlot];
         if (button == 1) {
            this.setFeed(feedSlot, null);
            return true;
         }

         if (button == 0 && hasShiftDown() && entry != null) {
            this.setFeed(feedSlot, ItemFilter.flip(entry));
            return true;
         }

         ItemStack carried = this.menu.getCarried();
         if (!carried.isEmpty()) {
            this.setFeed(feedSlot, ItemFilter.itemEntry(carried.getItem()));
            return true;
         }

         if (this.minecraft != null) {
            int slotIndex = feedSlot;
            this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
               if (key != null) {
                  this.setFeed(slotIndex, ItemFilter.itemEntry(key.item()));
               }
            }));
         }

         return true;
      }

      if (this.pattern != null && !this.pattern.isMouseOver(mouseX, mouseY) && this.pattern.isFocused()) {
         this.pattern.setFocused(false);
         this.setFocused(null);
      }

      int slot = this.slotAt(mouseX, mouseY);
      if (slot < 0) {
         return super.sccMouseClicked(mouseX, mouseY, button);
      }

      if (button == 1) {
         this.keys[slot] = null;
         this.want[slot] = 0;
         this.send();
         return true;
      }

      ItemStack carried = this.menu.getCarried();
      if (!carried.isEmpty()) {
         this.keys[slot] = keyOf(carried);
         if (this.want[slot] <= 0) {
            this.want[slot] = carried.getMaxStackSize();
         }

         this.send();
         return true;
      }

      if (this.minecraft != null) {
         int slotIndex = slot;
         this.minecraft.setScreen(new ItemPickerScreen(this, key -> {
            this.keys[slotIndex] = key;
            if (this.want[slotIndex] <= 0) {
               this.want[slotIndex] = key == null ? 0 : key.display().getMaxStackSize();
            }

            this.send();
         }));
      }

      return true;
   }

   private static StackKey keyOf(ItemStack stack) {
      return stack.getMaxStackSize() == 1 ? StackKey.of(stack.getItem()) : StackKey.of(stack);
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.pattern != null && this.pattern.isFocused()) {
         if (keyCode == 257 || keyCode == 335) {
            this.addPattern();
            return true;
         }

         if (keyCode == 256) {
            this.pattern.setFocused(false);
            this.setFocused(null);
            return true;
         }

         if (this.pattern.keyPressed(keyCode, scanCode, modifiers) || this.pattern.canConsumeInput()) {
            return true;
         }
      }

      return super.keyPressed(keyCode, scanCode, modifiers);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      int magnetSlot = this.magnetSlotAt(mouseX, mouseY);
      if (magnetSlot >= 0) {
         this.cycleTag(magnetSlot, scrollY < 0.0 ? 1 : -1);
         return true;
      }

      int feedSlot = this.feedSlotAt(mouseX, mouseY);
      if (feedSlot >= 0) {
         cycleTag(this.feedFilter, feedSlot, scrollY < 0.0 ? 1 : -1);
         this.send();
         return true;
      }

      int slot = this.slotAt(mouseX, mouseY);
      if (slot >= 0 && this.keys[slot] != null) {
         this.want[slot] = Math.max(1, Math.min(9999,
                 this.want[slot] + (int) Math.signum(scrollY) * step()));
         return true;
      }

      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   @Override
   public void onClose() {
      this.send();
      super.onClose();
      if (this.back != null) {
         PlatformNetworkClient.sendToServer(new WirelessOpenPayload(this.back));
      }
   }

   public static void returnToTerminal(boolean crafting) {
      pendingBack = crafting;
      pendingAt = Util.getMillis();
   }

   private void send() {
      ArrayList<RestockConfig.Entry> items = new ArrayList<>(9);

      for (int slot = 0; slot < 9; slot++) {
         if (this.keys[slot] != null && this.want[slot] > 0) {
            items.add(new RestockConfig.Entry(this.keys[slot], this.want[slot]));
         }
      }

      ArrayList<String> magnets = new ArrayList<>(9);

      for (String entry : this.magnetFilter) {
         if (entry != null) {
            magnets.add(entry);
         }
      }

      ArrayList<String> feeds = new ArrayList<>(9);

      for (String entry : this.feedFilter) {
         if (entry != null) {
            feeds.add(entry);
         }
      }

      RestockConfig config = new RestockConfig(
              items,
              this.fluids,
              this.energy,
              this.quests,
              this.repair,
              this.magnet,
              this.magnetBlack,
              List.copyOf(magnets),
              this.feed,
              this.feedBlack,
              List.copyOf(feeds),
              this.feedMode);
      PlatformNetworkClient.sendToServer(new RestockPayload(config.encode()));
      ItemStack terminal = WirelessClient.heldTerminal();
      if (!terminal.isEmpty()) {
         config.saveTo(terminal);
      }
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }
}
