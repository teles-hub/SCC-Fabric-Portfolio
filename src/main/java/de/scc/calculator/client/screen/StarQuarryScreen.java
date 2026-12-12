package de.scc.calculator.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import de.scc.calculator.client.QuarryEstimateClient;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.QuarryArea;
import de.scc.calculator.network.QuarryCardItem;
import de.scc.calculator.network.QuarrySurvey;
import de.scc.calculator.network.QuarrySurveyItem;
import de.scc.calculator.network.QuarryTierProfile;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.StarQuarryMenu;
import de.scc.calculator.network.payload.QuarryEstimatePayload;
import de.scc.calculator.registry.SccItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Star Quarry control panel, ported faithfully from SCC 1.7.1
 * ({@code StarQuarryScreen}, 869 non-empty decompiled lines): layout, rail,
 * area rows, top-view map, hologram, status line, tabs, tooltips, typed field
 * entry and mouse-wheel stepping are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>The port's {@link StarQuarryBlockEntity} does not sync its server NBT
 *       to the client ({@code getUpdateTag} is not overridden), so live values
 *       come from the {@link StarQuarryMenu} data slots (running, status, mined,
 *       orbital, orbital kinds, fields and tier) and from the client block
 *       entity's block-derived data (tier, back direction) plus its synced
 *       inventory handlers.</li>
 *   <li>The work area is rebuilt in the screen from the menu fields with
 *       {@link QuarryTierProfile} and {@link QuarryArea}; the client block
 *       entity only holds default fields.</li>
 *   <li>The un-synced traversal cursor is approximated by the mined count for
 *       the progress bar, the seconds left, the map marker and the hologram.</li>
 *   <li>{@code StarQuarryRenderer.preview}/{@code colour} have no Fabric
 *       equivalent; the preview calls are omitted and the tier colour comes
 *       from {@link SccContainerScreen#tierRgb}.</li>
 *   <li>The refill/fluids toggles keep an optimistic local state because the
 *       port does not sync them back; the port's menu has no fill-item action,
 *       so the fill ghost slot accepts nothing.</li>
 * </ul>
 *
 * <p>Omitted because the Fabric port has no equivalent data source (their
 * layout space stays reserved): the found list and the deferred hint, because
 * {@code StarQuarryBlockEntity} exposes no found map nor deferred counter, and
 * the fill-item name/icon, because {@code fillItem} is private without an
 * accessor ({@code StarQuarryBlockEntity.java:106}). The per-ore estimate,
 * unknown and sampled hints come from {@link QuarryEstimateClient} (fed by
 * {@code QuarryEstimatePayload} from the server-side scan). The energy, last cost, voided and
 * fill counters come from {@link StarQuarryMenu} data slots; the survey bonus
 * is derived from the survey tool linked to this quarry in the survey slot.</p>
 */
public final class StarQuarryScreen extends SccContainerScreen<StarQuarryMenu> implements ViewerAreas.Ghost, SccTextInput {
   private static final int ROW_Y = 18;
   private static final int ROW_H = 12;
   private static final int MAP_X = 118;
   private static final int MAP_Y = 18;
   private static final int MAP_W = 166;
   private static final int MAP_H = 72;
   private static final int VIEW_W = 76;
   private static final int HOLO_X = 197;
   private static final int HOLO_W = 87;
   private static final int STATUS_Y = 114;
   private static final int LIST_Y = 152;
   private static final int LIST_ROWS = 3;
   private static final int LIST_COLS = 3;
   private static final int MAP_DEPTH = 48;
   private static final int MAP_MAX = 192;
   private static final int MAP_BUDGET = 6000;
   private static final int NUM_X = 56;
   private static final int NUM_W = 31;
   private final List<SccButton> buttons = new ArrayList<>();
   private SccButton run;
   private SccButton restart;
   private SccButton scan;
   private SccButton refill;
   private SccButton fluids;
   private SccButton tabEstimate;
   private SccButton tabFound;
   private SccButton tabFilter;
   private SccButton filterListButton;
   private boolean showFound;
   private boolean showFilter;
   private int estimateScroll;
   private boolean refillOn;
   private boolean fluidsOn;
   @Nullable
   private DynamicTexture map;
   @Nullable
   private ResourceLocation mapId;
   private int mapW;
   private int mapH;
   private int mapRow;
   private long mapKey;
   private int mapStep = 1;
   private int typing = -1;
   private String typed = "";

   @Override
   public boolean sccTyping() {
      return this.typing >= 0;
   }

   public StarQuarryScreen(StarQuarryMenu menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.imageWidth = 292;
      this.imageHeight = 278;
      this.titleLabelX = 8;
      this.titleLabelY = 4;
   }

   @Nullable
   private StarQuarryBlockEntity be() {
      if (this.minecraft != null && this.minecraft.level != null) {
         return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof StarQuarryBlockEntity quarry ? quarry : null;
      } else {
         return null;
      }
   }

   @Override
   protected boolean hasRail() {
      return true;
   }

   @Override
   protected void init() {
      super.init();
      this.buttons.clear();
      this.run = this.rail(new SccButton("", () -> this.send(StarQuarryMenu.ACTION_RUN)));
      this.restart = this.rail(new SccButton("", () -> this.send(StarQuarryMenu.ACTION_RESTART)));
      this.railGap();
      this.scan = this.rail(new SccButton("", () -> this.send(StarQuarryMenu.ACTION_SCAN)));
      this.buttons.add(this.run);
      this.buttons.add(this.restart);
      this.buttons.add(this.scan);
      this.railGap();
      this.refill = this.rail(new SccButton("", () -> {
         this.refillOn = !this.refillOn;
         this.send(StarQuarryMenu.ACTION_REFILL);
      }));
      this.fluids = this.rail(new SccButton("", () -> {
         this.fluidsOn = !this.fluidsOn;
         this.send(StarQuarryMenu.ACTION_REPLACE_FLUIDS);
      }));
      this.buttons.add(this.refill);
      this.buttons.add(this.fluids);

      for (int index = 0; index < 6; index++) {
         int field = index;
         int rowY = this.topPos + 18 + index * 12;
         this.buttons
            .add(
               new SccButton("-", () -> this.step(field, -1))
                  .bounds(this.leftPos + 88, rowY, 11, 11)
                  .tooltip(Component.translatable("scc.gui.quarry.step").getString())
            );
         this.buttons
            .add(
               new SccButton("+", () -> this.step(field, 1))
                  .bounds(this.leftPos + 100, rowY, 11, 11)
                  .tooltip(Component.translatable("scc.gui.quarry.step").getString())
            );
      }

      this.tabEstimate = new SccButton(Component.translatable("scc.gui.quarry.estimate").getString(), () -> {
         this.showFound = false;
         this.showFilter = false;
      }).bounds(this.leftPos + 8, this.topPos + 152, 70, 11);
      this.tabFound = new SccButton(Component.translatable("scc.gui.quarry.found").getString(), () -> {
         this.showFound = true;
         this.showFilter = false;
      }).bounds(this.leftPos + 80, this.topPos + 152, 70, 11);
      this.tabFilter = new SccButton(Component.translatable("scc.gui.quarry.filter").getString(), () -> {
         this.showFilter = true;
      }).bounds(this.leftPos + 152, this.topPos + 152, 60, 11);
      this.filterListButton = new SccButton("", () -> {
         ItemFilter filter = this.cardFilter();
         if (filter != null) this.setFilterEntry(-1, filter.blacklist() ? "0" : "1");
      }).bounds(this.leftPos + 176, this.topPos + 152 + 18, 16, 16);
      this.tabEstimate.tabStyle = true;
      this.tabFound.tabStyle = true;
      this.tabFilter.tabStyle = true;
      this.buttons.add(this.tabEstimate);
      this.buttons.add(this.tabFound);
      this.buttons.add(this.tabFilter);
      this.buttons.add(this.filterListButton);
      if (this.running() || this.mined() > 0L) {
         this.showFound = true;
      }

      this.refresh();
   }

   @Override
   public void removed() {
      if (this.mapId != null && this.minecraft != null) {
         this.minecraft.getTextureManager().release(this.mapId);
      }

      this.map = null;
      this.mapId = null;
      super.removed();
   }

   private void send(int action) {
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, action);
      }
   }

   private void step(int field, int direction) {
      boolean control = Screen.hasControlDown();
      boolean shift = Screen.hasShiftDown();
      int size = control && shift ? 6 : (control ? 4 : (shift ? 2 : 0));
      this.send(StarQuarryMenu.ACTION_FIELD + field * 8 + size + (direction > 0 ? 1 : 0));
   }

   private void commitTyped() {
      if (this.typing >= 0) {
         int field = this.typing;
         this.typing = -1;
         String value = this.typed.trim();
         this.typed = "";
         if (!value.isEmpty() && !value.equals("-")) {
            try {
               this.send(StarQuarryMenu.setButton(field, Integer.parseInt(value)));
            } catch (NumberFormatException ignored) {
            }
         }
      }
   }

   private int numberFieldAt(double mouseX, double mouseY) {
      if (!(mouseX < this.leftPos + NUM_X) && !(mouseX >= this.leftPos + NUM_X + NUM_W)) {
         for (int field = 0; field < 6; field++) {
            int rowY = this.topPos + 18 + field * 12;
            if (mouseY >= rowY && mouseY < rowY + 11) {
               return field;
            }
         }

         return -1;
      } else {
         return -1;
      }
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (this.typing < 0) {
         return super.charTyped(character, modifiers);
      }

      if (character >= '0' && character <= '9' && this.typed.replace("-", "").length() < 5
            || character == '-' && this.typed.isEmpty()) {
         this.typed = this.typed + character;
      }

      return true;
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.typing < 0) {
         return super.keyPressed(keyCode, scanCode, modifiers);
      }

      if (keyCode == 259) {
         if (!this.typed.isEmpty()) {
            this.typed = this.typed.substring(0, this.typed.length() - 1);
         }
      } else if (keyCode == 257 || keyCode == 335 || keyCode == 258) {
         int next = this.typing + 1;
         boolean tab = keyCode == 258;
         this.commitTyped();
         if (tab && next < 6) {
            this.typing = next;
         }
      } else if (keyCode == 256) {
         this.typing = -1;
         this.typed = "";
      }

      return true;
   }

   public static void devType(int field, String value) {
      if (Minecraft.getInstance().screen instanceof StarQuarryScreen screen) {
         int rowY = screen.topPos + 18 + field * 12 + 5;
         screen.mouseClicked(screen.leftPos + 56 + 10, rowY, 0);

         for (char character : value.toCharArray()) {
            screen.charTyped(character, 0);
         }

         screen.keyPressed(257, 0, 0);
      }
   }

   private void refresh() {
      boolean running = this.running();
      this.run.icon(running ? "stop" : "play");
      this.run.toggled(running);
      this.run.label = Component.translatable(running ? "scc.gui.quarry.pause" : "scc.gui.quarry.start").getString();
      this.run.describe(Component.translatable("scc.gui.quarry.run"), Component.literal(this.run.label),
            Component.translatable("scc.gui.quarry.run.tip"));
      SccSettings.action(this.restart, "cycle", Component.translatable("scc.gui.quarry.restart"),
            Component.translatable("scc.gui.quarry.restart.tip"));
      this.restart.label = Component.translatable("scc.gui.quarry.restart").getString();
      SccSettings.action(this.scan, "search", Component.translatable("scc.gui.quarry.scan"),
            Component.translatable("scc.gui.quarry.scan.tip"));
      this.scan.label = Component.translatable("scc.gui.quarry.scan").getString();
      SccSettings.toggle(this.refill, "place", this.refillOn, "scc.gui.quarry.refill", "scc.gui.quarry.refill.tip",
            Component.translatable("scc.gui.quarry.refill").getString());
      SccSettings.toggle(this.fluids, "bucket", this.fluidsOn, "scc.gui.quarry.fluids", "scc.gui.quarry.fluids.tip",
            Component.translatable("scc.gui.quarry.fluids").getString());
      this.tabEstimate.selected = !this.showFound && !this.showFilter;
      this.tabFound.selected = this.showFound && !this.showFilter;
      this.tabFilter.selected = this.showFilter;
      this.filterListButton.hidden = !this.showFilter;
      this.filterListButton.active = this.showFilter;
   }

   @Override
   protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
      SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
      SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
      StarFx.stage(graphics, this.leftPos + MAP_X - 1, this.topPos + MAP_Y - 1, 168, 74, this.frameRgb(),
            this.menu.pos().asLong());
      int unlocked = this.unlockedCards();

      for (int card = 0; card < 6; card++) {
         int slotX = this.leftPos + 8 + card * 18;
         int slotY = this.topPos + 94;
         SccGui.slotAround(graphics, slotX, slotY);
         if (card >= unlocked) {
            graphics.fill(slotX, slotY, slotX + 16, slotY + 16, -1072688104);

            for (int step = 3; step < 13; step++) {
               graphics.fill(slotX + step, slotY + step, slotX + step + 1, slotY + step + 1, -10853264);
               graphics.fill(slotX + 15 - step, slotY + step, slotX + 16 - step, slotY + step + 1, -10853264);
            }
         }
      }

      SccGui.slotsAround(graphics, this.leftPos + 124, this.topPos + 94, 9, 1);
      SccGui.inset(graphics, this.leftPos + 7, this.topPos + 152 + 12, this.imageWidth - 14, 32);
      SccGui.slotAround(graphics, this.leftPos + 27, this.topPos + 212);
      this.surveySlotBg(graphics);
      SccGui.slotsAround(graphics, this.leftPos + 65, this.topPos + 198, 9, 3);
      SccGui.slotsAround(graphics, this.leftPos + 65, this.topPos + 198 + 58, 9, 1);
   }

   @Override
   protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
      this.refresh();
      super.sccRender(graphics, mouseX, mouseY, partialTick);
      boolean present = this.be() != null;
      SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
      if (!present) {
         this.renderTooltip(graphics, mouseX, mouseY);
      } else {
         this.renderAreaRows(graphics, mouseX, mouseY);
         QuarryArea area = this.area();
         this.drawMap(graphics, area);
         this.hologram(graphics, area, this.leftPos + HOLO_X, this.topPos + 18, HOLO_W, 72);
         this.renderStageCaption(graphics, area);
         this.renderStatus(graphics);
         this.renderPower(graphics);
         this.renderFillAndSurvey(graphics);
         this.renderTabs(graphics, mouseX, mouseY);
         this.renderTooltips(graphics, mouseX, mouseY, area);
      }
   }

   private void renderAreaRows(GuiGraphics graphics, int mouseX, int mouseY) {
      for (int field = 0; field < 6; field++) {
         int rowY = this.topPos + 18 + field * 12;
         SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.quarry.f." + field).getString(),
               this.leftPos + 8, rowY + 2, 46, SccGui.MUTED);
         int effective = this.effective(field);
         boolean changed = effective != this.menu.field(field);
         if (this.typing == field) {
            SccGui.textField(graphics, this.font, this.typed, this.leftPos + NUM_X, rowY, NUM_W, 11, true, "");
         } else {
            SccGui.inset(graphics, this.leftPos + NUM_X, rowY, NUM_W, 11);
            String value = String.valueOf(effective);
            graphics.drawString(this.font, value, this.leftPos + NUM_X + NUM_W - 3 - this.font.width(value), rowY + 2,
                  changed ? SccGui.WARN : SccGui.TEXT, false);
         }
      }
   }

   private void renderStageCaption(GuiGraphics graphics, QuarryArea area) {
      String size = area.sizeX() + "Ã—" + area.sizeZ() + "Ã—" + area.sizeY();
      String withTier = size + "  Â·  " + Component.translatable("scc.tier." + this.tier().id()).getString();
      if (this.font.width(withTier) <= 85) {
         size = withTier;
      }

      graphics.pose().pushPose();
      graphics.pose().translate(0.0F, 0.0F, 50.0F);
      SccGui.clipped(graphics, this.font, size, this.leftPos + HOLO_X + 1, this.topPos + 18 + 72 - 9, 85, -520093697);
      graphics.pose().popPose();
   }

   private void renderStatus(GuiGraphics graphics) {
      String status = this.mappedStatus();
      int colour = this.statusColour(status);
      if (!this.running() && !status.equals("done")) {
         status = this.mined() > 0L ? "paused" : "idle";
         colour = SccGui.MUTED;
      }

      if (status.equals("done") && this.refillOn) {
         status = "donefilled";
      }

      String text = Component.translatable("scc.gui.quarry.st." + status).getString();
      StarFx.statusDot(graphics, this.leftPos + 9, this.topPos + STATUS_Y, colour & 16777215,
            this.running() && colour == SccGui.GOOD);
      SccGui.clipped(graphics, this.font, text, this.leftPos + 17, this.topPos + STATUS_Y, this.imageWidth - 25, colour);
      StarFx.glassBar(graphics, this.leftPos + 8, this.topPos + STATUS_Y + 9, this.imageWidth - 16, 6,
            this.progressPermille() / 1000.0F, tierRgb(this.tier()) & 16777215);
      String info;
      if (this.orbital()) {
         String seconds = String.format(Locale.ROOT, "%.1f", this.profile().orbitalTicks() / 20.0);
         info = this.menu.orbitalKinds() > 0
               ? Component.translatable("scc.gui.quarry.info.orbital.ores", SccGui.num(this.mined()),
                     this.menu.orbitalKinds(), seconds).getString()
               : Component.translatable("scc.gui.quarry.info.orbital.loot", SccGui.num(this.mined()), seconds).getString();
      } else {
         long left = this.secondsLeft();
         String time = left >= 3600L
               ? left / 3600L + "h " + left % 3600L / 60L + "m"
               : left / 60L + ":" + String.format("%02d", left % 60L);
         info = Component.translatable("scc.gui.quarry.info", this.progressPermille() / 10, time,
               SccGui.num(this.mined())).getString();
      }

      SccGui.clipped(graphics, this.font, info, this.leftPos + 8, this.topPos + STATUS_Y + 17,
            this.imageWidth - 16, SccGui.MUTED);
   }

   private void renderPower(GuiGraphics graphics) {
      boolean orbital = this.orbital();
      int cost = orbital ? StarQuarryBlockEntity.orbitalFe()
             : (this.menu.lastCost() > 0 ? this.menu.lastCost() : this.nominalCost());
      String text = Component.translatable(orbital ? "scc.gui.quarry.info.power.orbital" : "scc.gui.quarry.info.power",
            SccGui.num(cost), SccGui.num(this.fullSpeedFePerTick()), SccGui.shortNumber(this.menu.energy())).getString();
      SccGui.clipped(graphics, this.font, text, this.leftPos + 8, this.topPos + STATUS_Y + 27,
            this.imageWidth - 16, this.mappedStatus().equals("nopower") ? SccGui.WARN : SccGui.MUTED);
   }

   private void renderFillAndSurvey(GuiGraphics graphics) {
      int fillX = this.leftPos + 27;
      int fillY = this.topPos + 212;
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.quarry.fill").getString(),
            this.leftPos + 8, fillY - 11, 54, !this.refillOn && !this.fluidsOn ? SccGui.MUTED : SccGui.TEXT);
      // The fill item icon is omitted: StarQuarryBlockEntity.java:106 keeps
      // fillItem private and exposes no accessor.
      if (!this.refillOn && !this.fluidsOn) {
         graphics.fill(fillX, fillY, fillX + 16, fillY + 16, -2146429928);
      }

      int surveyY = this.topPos + 248;
      SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.quarry.survey").getString(),
            this.leftPos + 8, surveyY - 11, 54, this.surveyBonus() ? SccGui.TEXT : SccGui.MUTED);
   }

   private void renderTabs(GuiGraphics graphics, int mouseX, int mouseY) {
      int listY = this.topPos + LIST_Y + 13;
      String raw = this.menu.status();
      if (this.showFound && this.menu.voided() > 0L) {
         SccGui.clipped(graphics, this.font,
               Component.translatable("scc.gui.quarry.voided", SccGui.num(this.menu.voided())).getString(),
               this.leftPos + 154, this.topPos + LIST_Y + 2, this.imageWidth - 162, SccGui.MUTED);
      }

      if (this.showFound) {
         if (this.menu.voided() <= 0L && this.mined() <= 0L) {
            SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.quarry.found.empty").getString(),
                   this.leftPos + 10, listY + 2, this.imageWidth - 20, SccGui.MUTED);
         }
         return;
      }

      if (this.showFilter) {
         ItemFilter filter = this.cardFilter();
         for (int slot = 0; slot < 9; slot++) {
            String entry = filter == null ? null : filter.entry(slot);
            if (entry == null) continue;
            int x = this.filterX(slot);
            int y = this.filterY();
            Item icon = ItemFilter.iconOf(entry);
            ItemStack stack = icon == null
                    ? new ItemStack(net.minecraft.world.item.Items.BARRIER) : new ItemStack(icon);
            graphics.renderItem(stack, x, y);
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
               SccGui.tooltip(graphics, this.font, List.of(Component.literal(entry)), mouseX, mouseY);
            }
         }
         String label = filter == null || filter.isEmpty()
                 ? Component.translatable("scc.gui.quarry.filter.empty").getString()
                 : Component.translatable(filter.blacklist() ? "scc.gui.quarry.filter.black"
                 : "scc.gui.quarry.filter.white").getString();
         SccGui.clipped(graphics, this.font, label, this.leftPos + 196, this.topPos + 152 + 22, 84, SccGui.MUTED);
         return;
      }

      // Estimate tab: the same sampled map the original read from its block entity,
      // now delivered by QuarryEstimatePayload.
      QuarryEstimatePayload estimate = QuarryEstimateClient.get(this.menu.pos());
      List<Map.Entry<String, Long>> rows = new ArrayList<>();
      if (estimate != null) {
         int size = Math.min(estimate.ores().size(), estimate.counts().size());
         for (int index = 0; index < size; index++) {
            rows.add(Map.entry(estimate.ores().get(index), (long) estimate.counts().get(index)));
         }
      }
      rows.sort((left, right) -> Long.compare(right.getValue(), left.getValue()));
      int maxScroll = Math.max(0, (rows.size() + 3 - 1) / 3 - 3);
      this.estimateScroll = Math.max(0, Math.min(maxScroll, this.estimateScroll));
      if (rows.isEmpty()) {
         String message = estimate == null || !estimate.done()
               ? "scc.gui.quarry.estimate.running" : "scc.gui.quarry.estimate.none";
         SccGui.clipped(graphics, this.font, Component.translatable(message).getString(),
               this.leftPos + 10, listY + 2, this.imageWidth - 20, SccGui.MUTED);
      }

      String hover = null;
      int columnWidth = (this.imageWidth - 16) / 3;
      for (int index = this.estimateScroll * 3; index < rows.size() && index < (this.estimateScroll + 3) * 3; index++) {
         int row = index / 3 - this.estimateScroll;
         int column = index % 3;
         int x = this.leftPos + 8 + column * columnWidth;
         int y = listY + row * 10;
         ItemStack icon = estimateIcon(rows.get(index).getKey());
         graphics.pose().pushPose();
         graphics.pose().translate(x + 1, y + 1, 0.0F);
         graphics.pose().scale(0.5F, 0.5F, 1.0F);
         graphics.renderItem(icon, 0, 0);
         graphics.pose().popPose();
         String count = SccGui.shortNumber(rows.get(index).getValue());
         graphics.drawString(this.font, count, x + 11, y + 1, SccGui.TEXT, false);
         SccGui.clipped(graphics, this.font, icon.getHoverName().getString(),
               x + 13 + this.font.width(count), y + 1,
               columnWidth - 15 - this.font.width(count), SccGui.MUTED);
         if (mouseX >= x && mouseX < x + columnWidth && mouseY >= y && mouseY < y + 10) {
            hover = icon.getHoverName().getString() + ": " + SccGui.num(rows.get(index).getValue());
         }
      }

      if (estimate != null && estimate.unknown() > 0) {
         SccGui.clipped(graphics, this.font,
               Component.translatable("scc.gui.quarry.estimate.unknown", SccGui.num(estimate.unknown())).getString(),
               this.leftPos + 154, this.topPos + LIST_Y + 2, this.imageWidth - 162, SccGui.WARN);
      } else if (estimate != null && estimate.step() > 1) {
         SccGui.clipped(graphics, this.font,
               Component.translatable("scc.gui.quarry.estimate.sampled", estimate.step()).getString(),
               this.leftPos + 154, this.topPos + LIST_Y + 2, this.imageWidth - 162, SccGui.MUTED);
      }

      if (hover != null) {
         SccGui.tooltip(graphics, this.font, List.of(Component.literal(hover)), mouseX, mouseY);
      }
   }

   /** Original icon(): block id first, then item id, barrier when neither exists. */
   private static ItemStack estimateIcon(String id) {
      ResourceLocation location = ResourceLocation.tryParse(id);
      if (location == null) return new ItemStack(Items.BARRIER);
      Item item = BuiltInRegistries.BLOCK.containsKey(location)
            ? BuiltInRegistries.BLOCK.get(location).asItem() : Items.AIR;
      if (item == Items.AIR && BuiltInRegistries.ITEM.containsKey(location)) {
         item = BuiltInRegistries.ITEM.get(location);
      }
      return new ItemStack(item == Items.AIR ? Items.BARRIER : item);
   }

   private void renderTooltips(GuiGraphics graphics, int mouseX, int mouseY, QuarryArea area) {
      if (SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
         return;
      }

      int field = this.fieldAt(mouseX, mouseY);
      if (field >= 0) {
         QuarryTierProfile profile = this.profile();
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.f." + field).withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.f." + field + ".tip").withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.quarry.max", this.maxSize(), this.maxSize(), profile.maxDepth())
               .withStyle(ChatFormatting.DARK_GRAY));
         if (this.surveyBonus()) {
            lines.add(Component.translatable("scc.gui.quarry.survey.bonus", profile.maxSide(), this.maxSize())
                  .withStyle(ChatFormatting.AQUA));
         }

         if (field == 5) {
            lines.add(Component.translatable("scc.gui.quarry.maxheight", this.maxHeight()).withStyle(ChatFormatting.DARK_GRAY));
         }

         lines.add(Component.translatable("scc.gui.quarry.step").withStyle(ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      if (mouseX >= this.leftPos + MAP_X && mouseX < this.leftPos + MAP_X + MAP_W
            && mouseY >= this.topPos + MAP_Y && mouseY < this.topPos + MAP_Y + MAP_H) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.map").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.map.tip").withStyle(ChatFormatting.GRAY));
         lines.add(Component.literal(area.minX() + " " + area.maxY() + " " + area.minZ() + "  â†’  "
               + area.maxX() + " " + area.minY() + " " + area.maxZ()).withStyle(ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      if (this.overSurvey(mouseX, mouseY) && this.surveyStack().isEmpty()) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.survey").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.survey.tip").withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.quarry.survey.size", this.profile().maxSide(), this.surveySide())
               .withStyle(ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      if (this.overFill(mouseX, mouseY)) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.fill").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.fill.tip").withStyle(ChatFormatting.GRAY));
         if (this.menu.filled() > 0L) {
            lines.add(Component.translatable("scc.gui.quarry.fill.count", SccGui.num(this.menu.filled()))
                  .withStyle(ChatFormatting.DARK_GRAY));
         }
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      int card = this.cardSlotAt(mouseX, mouseY);
      if (card >= 0 && card >= this.unlockedCards() && this.menu.getSlot(card).getItem().isEmpty()) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.cards.locked").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.cards.locked.tip",
               Component.translatable("scc.tier." + SccTier.values()[Math.min(card, SccTier.values().length - 1)].id()))
               .withStyle(ChatFormatting.GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      if (card >= 0 && this.menu.getSlot(card).getItem().isEmpty()) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.cards").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.cards.tip", this.profile().fortune(),
               this.unlockedCards(), 6).withStyle(ChatFormatting.GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + this.imageWidth - 8
            && mouseY >= this.topPos + STATUS_Y && mouseY < this.topPos + STATUS_Y + 36) {
         List<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.quarry.power").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.quarry.power.buffer", SccGui.num(this.menu.energy()),
               SccGui.num(this.capacity())).withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.quarry.power.rate", SccGui.num(this.fullSpeedFePerTick()),
               SccGui.num(this.nominalCost())).withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.quarry.power.tip").withStyle(ChatFormatting.DARK_GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return;
      }

      this.renderTooltip(graphics, mouseX, mouseY);
   }

   private void drawMap(GuiGraphics graphics, QuarryArea area) {
      ClientLevel level = this.minecraft == null ? null : this.minecraft.level;
      if (level == null || this.minecraft == null) {
         return;
      }

      int step = Math.max(1, (Math.max(area.sizeX(), area.sizeZ()) + MAP_MAX - 1) / MAP_MAX);
      int mapWanted = (area.sizeX() + step - 1) / step;
      int mapHeight = (area.sizeZ() + step - 1) / step;
      long key = (area.minX() * 31L + area.minZ()) * 31L + area.maxY() + mapWanted * 1000003L + mapHeight * 7919L;
      if (this.map == null || mapWanted != this.mapW || mapHeight != this.mapH || step != this.mapStep) {
         if (this.mapId != null) {
            this.minecraft.getTextureManager().release(this.mapId);
         }

         this.map = new DynamicTexture(mapWanted, mapHeight, true);
         this.mapId = ResourceLocation.fromNamespaceAndPath("scc", "quarry_map/" + Integer.toHexString(this.hashCode()));
         this.minecraft.getTextureManager().register(this.mapId, this.map);
         this.mapW = mapWanted;
         this.mapH = mapHeight;
         this.mapStep = step;
         this.mapRow = 0;
      }

      if (key != this.mapKey) {
         this.mapKey = key;
         this.mapRow = 0;
      }

      NativeImage pixels = this.map.getPixels();
      if (pixels == null) {
         return;
      }

      MutableBlockPos cursor = new MutableBlockPos();
      int depth = Math.min(MAP_DEPTH, area.sizeY() + 2);
      int rows = Math.max(1, MAP_BUDGET / Math.max(1, mapWanted * depth));

      for (int row = 0; row < rows; row++) {
         int mapRow = this.mapRow % mapHeight;
         int z = area.minZ() + Math.min(area.sizeZ() - 1, mapRow * step + step / 2);

         for (int column = 0; column < mapWanted; column++) {
            int x = area.minX() + Math.min(area.sizeX() - 1, column * step + step / 2);
            int colour = -15986666;
            if (level.hasChunk(x >> 4, z >> 4)) {
               for (int down = 0; down < depth; down++) {
                  cursor.set(x, area.maxY() - down, z);
                  BlockState state = level.getBlockState(cursor);
                  if (!state.isAir()) {
                     int mapColour = state.getMapColor(level, cursor).col;
                     if (mapColour == 0) {
                        mapColour = 8421504;
                     }

                     float shade = Math.max(0.25F, 1.0F - (float) down
                           / Math.min(MAP_DEPTH, Math.max(8, area.sizeY())) * 0.75F);
                     int red = (int) ((mapColour >> 16 & 0xFF) * shade);
                     int green = (int) ((mapColour >> 8 & 0xFF) * shade);
                     int blue = (int) ((mapColour & 0xFF) * shade);
                     colour = 0xFF000000 | red << 16 | green << 8 | blue;
                     break;
                  }
               }
            }

            pixels.setPixelRGBA(column, mapRow, colour & -16711936 | colour >> 16 & 0xFF | (colour & 0xFF) << 16);
         }

         this.mapRow++;
      }

      this.map.upload();
      float scale = Math.min(72.0F / area.sizeX(), 68.0F / area.sizeZ());
      int drawnW = Math.max(1, Math.round(area.sizeX() * scale));
      int drawnH = Math.max(1, Math.round(area.sizeZ() * scale));
      int mapX = this.leftPos + MAP_X + (VIEW_W - drawnW) / 2;
      int mapY = this.topPos + MAP_Y + (MAP_H - drawnH) / 2;
      graphics.blit(this.mapId, mapX, mapY, drawnW, drawnH, 0.0F, 0.0F, mapWanted, mapHeight, mapWanted, mapHeight);
      int edge = 1889580232;
      graphics.fill(mapX, mapY, mapX + drawnW, mapY + 1, edge);
      graphics.fill(mapX, mapY + drawnH - 1, mapX + drawnW, mapY + drawnH, edge);
      graphics.fill(mapX, mapY, mapX + 1, mapY + drawnH, edge);
      graphics.fill(mapX + drawnW - 1, mapY, mapX + drawnW, mapY + drawnH, edge);
      BlockPos focus = this.approxCursor(area);
      if (this.running() && focus != null && System.currentTimeMillis() / 300L % 2L == 0L) {
         int fx = mapX + (int) ((focus.getX() - area.minX()) * scale);
         int fy = mapY + (int) ((focus.getZ() - area.minZ()) * scale);
         int dot = Math.max(2, (int) scale);
         graphics.fill(fx, fy, fx + dot, fy + dot, -1);
      }

      BlockPos core = this.menu.pos();
      int coreX = mapX + (int) ((core.getX() - area.minX() + 0.5) * scale);
      int coreZ = mapY + (int) ((core.getZ() - area.minZ() + 0.5) * scale);
      coreX = Math.max(this.leftPos + MAP_X, Math.min(this.leftPos + MAP_X + VIEW_W - 3, coreX - 1));
      coreZ = Math.max(this.topPos + MAP_Y, Math.min(this.topPos + MAP_Y + MAP_H - 3, coreZ - 1));
      graphics.fill(coreX, coreZ, coreX + 3, coreZ + 3, -14802);
      graphics.drawString(this.font, "N", this.leftPos + MAP_X + VIEW_W - 7, this.topPos + MAP_Y + 1, -1593835521, true);
      graphics.fill(this.leftPos + MAP_X + VIEW_W + 1, this.topPos + MAP_Y + 3,
            this.leftPos + MAP_X + VIEW_W + 2, this.topPos + MAP_Y + MAP_H - 3, StarFx.argb(this.frameRgb(), 0.3F));
   }

   @Override
   protected int frameRgb() {
      StarQuarryBlockEntity quarry = this.be();
      return quarry == null ? super.frameRgb() : tierRgb(this.tier());
   }

   @Override
   protected String frameBadge() {
      StarQuarryBlockEntity quarry = this.be();
      return quarry == null ? null : tierName(this.tier());
   }

   private void hologram(GuiGraphics graphics, QuarryArea area, int x, int y, int width, int height) {
      int frame = this.frameRgb();
      float time = StarFx.time();
      boolean running = this.running();
      boolean active = running && !this.mappedStatus().equals("nopower") && !this.mappedStatus().equals("full");
      if (this.orbital()) {
         int centreX = x + width / 2;
         int centreY = y + height / 2 - 4;
         StarFx.glow(graphics, centreX, centreY, 16, frame, active ? 0.9F : 0.3F);
         StarFx.disc(graphics, centreX, centreY, 9, StarFx.blend(-14667704, 0xFF000000 | frame, 0.35F));
         StarFx.disc(graphics, centreX - 3, centreY - 3, 3, StarFx.argb(16777215, 0.25F));
         StarFx.ellipse(graphics, centreX, centreY, 26, 8, StarFx.argb(frame, 0.5F));
         double angle = time * (active ? 0.05F : 0.01F);
         int starX = centreX + (int) Math.round(Math.cos(angle) * 26.0);
         int starY = centreY + (int) Math.round(Math.sin(angle) * 8.0);
         StarFx.star(graphics, starX, starY, 2, -1);
         if (active && Math.sin(angle) > 0.0) {
            StarFx.pulseBeam(graphics, starX, starY, centreX, centreY, frame, 0.8F, 0.1F, true);
         }
      } else {
         float sizeX = area.sizeX();
         float sizeZ = area.sizeZ();
         float widest = Math.max(sizeX, sizeZ);
         float tall = Math.max(widest * 0.3F, Math.min(widest * 1.1F, area.sizeY()));
         float scale = Math.min((width - 10) / ((sizeX + sizeZ) * 0.866F),
               (height - 16) / ((sizeX + sizeZ) * 0.5F + tall));
         float originX = x + width / 2.0F - (sizeX - sizeZ) * 0.866F * scale / 2.0F;
         float originY = y + 4 + tall * scale;
         BiFunction<float[], Float, int[]> project = (corner, lift) -> new int[]{
            Math.round(originX + (corner[0] - corner[1]) * 0.866F * scale),
            Math.round(originY + (corner[0] + corner[1]) * 0.5F * scale - lift * scale)
         };
         float[][] corners = new float[][]{{0.0F, 0.0F}, {sizeX, 0.0F}, {sizeX, sizeZ}, {0.0F, sizeZ}};
         BlockPos focus = this.approxCursor(area);
         boolean done = this.mappedStatus().equals("done") || focus == null;
         int drop = focus == null ? area.sizeY() : area.maxY() - focus.getY();
         float level = tall * (1.0F - (float) drop / area.sizeY());
         int strong = StarFx.argb(frame, active ? 0.8F : 0.5F);
         int faint = StarFx.argb(frame, 0.25F);
         int[] topA = project.apply(corners[0], 0.0F);
         int[] topB = project.apply(corners[1], 0.0F);
         int[] topD = project.apply(corners[3], 0.0F);
         int[] pillar = project.apply(corners[0], tall);
         StarFx.wire(graphics, topA[0], topA[1], topB[0], topB[1], faint);
         StarFx.wire(graphics, topA[0], topA[1], topD[0], topD[1], faint);
         StarFx.wire(graphics, topA[0], topA[1], pillar[0], pillar[1], faint);
         if (!done) {
            int layers = Math.max(1, Math.round(level * scale / 2.0F));

            for (int layer = 0; layer < layers; layer++) {
               float lift = level * layer / layers;
               rhombus(graphics, project, corners, lift, StarFx.argb(frame, 0.16F));
            }

            float pulse = 0.75F + 0.25F * (float) Math.sin(time * 0.3F);
            rhombus(graphics, project, corners, level - 1.0F / scale, StarFx.argb(frame, active ? 0.45F : 0.25F));
            rhombus(graphics, project, corners, level, StarFx.argb(active ? 16777215 : frame, active ? pulse : 0.5F));
         }

         for (int side = 0; side < 4; side++) {
            int[] from = project.apply(corners[side], tall);
            int[] to = project.apply(corners[(side + 1) % 4], tall);
            StarFx.wire(graphics, from[0], from[1], to[0], to[1], strong);
         }

         for (int corner = 1; corner < 4; corner++) {
            int[] from = project.apply(corners[corner], 0.0F);
            int[] to = project.apply(corners[corner], tall);
            StarFx.wire(graphics, from[0], from[1], to[0], to[1], corner == 2 ? strong : StarFx.argb(frame, 0.55F));
         }

         int[] b = project.apply(corners[1], 0.0F);
         int[] c = project.apply(corners[2], 0.0F);
         int[] d = project.apply(corners[3], 0.0F);
         StarFx.wire(graphics, b[0], b[1], c[0], c[1], strong);
         StarFx.wire(graphics, c[0], c[1], d[0], d[1], strong);
         if (done) {
            StarFx.glow(graphics, (c[0] + pillar[0]) / 2, (c[1] + pillar[1]) / 2, 10, frame, 0.5F);
         } else {
            // The exact traversal cursor is not synced; the glowing head sits on
            // the projected top face centre instead of the current block.
            int[] head = project.apply(new float[]{sizeX / 2.0F, sizeZ / 2.0F}, level);
            StarFx.glow(graphics, head[0], head[1], 5, active ? 16777215 : frame, active ? 1.0F : 0.4F);
            StarFx.disc(graphics, head[0], head[1], 1, active ? -1 : StarFx.argb(frame, 0.8F));
         }
      }
   }

   private static void rhombus(GuiGraphics graphics, BiFunction<float[], Float, int[]> project, float[][] corners,
         float lift, int colour) {
      for (int side = 0; side < 4; side++) {
         int[] from = project.apply(corners[side], lift);
         int[] to = project.apply(corners[(side + 1) % 4], lift);
         StarFx.wire(graphics, from[0], from[1], to[0], to[1], colour);
      }
   }

   private void surveySlotBg(GuiGraphics graphics) {
      int x = this.leftPos + 27;
      int y = this.topPos + 248;
      SccGui.slotAround(graphics, x, y);
      if (this.surveyBonus()) {
         float pulse = 0.55F + 0.35F * (float) Math.sin(StarFx.time() * 0.15F);
         StarFx.corners(graphics, x - 2, y - 2, 20, 20, 4, StarFx.argb(this.frameRgb(), pulse));
      }

      if (this.surveyStack().isEmpty()) {
         graphics.renderItem(new ItemStack(SccItems.QUARRY_SURVEY_TOOL.get()), x, y);
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 200.0F);
         graphics.fill(x, y, x + 16, y + 16, -1609295326);
         graphics.pose().popPose();
      }
   }

   private boolean overSurvey(double mouseX, double mouseY) {
      int x = this.leftPos + 27;
      int y = this.topPos + 248;
      return mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
   }

   private boolean overFill(double mouseX, double mouseY) {
      int x = this.leftPos + 27;
      int y = this.topPos + 212;
      return mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
   }

   @Override
   public List<ViewerAreas.GhostSlot> sccGhostSlots() {
      List<ViewerAreas.GhostSlot> slots = new ArrayList<>();
      if (this.showFilter) {
         for (int index = 0; index < 9; index++) {
            int slot = index;
            slots.add(new ViewerAreas.GhostSlot(
                    new net.minecraft.client.renderer.Rect2i(this.filterX(index) - 1, this.filterY() - 1, 18, 18),
                    stack -> this.setFilterEntry(slot, ItemFilter.itemEntry(stack.getItem()))));
         }
      }
      return slots;
   }

   private int filterX(int slot) {
      return this.leftPos + 11 + slot * 18;
   }

   private int filterY() {
      return this.topPos + 152 + 19;
   }

   private int filterSlotIndex() {
      int unlocked = this.unlockedCards();
      for (int slot = 0; slot < unlocked; slot++) {
         ItemStack stack = this.menu.getSlot(slot).getItem();
         if (stack.getItem() instanceof QuarryCardItem card && card.kind() == QuarryCardItem.Kind.FILTER) {
            return slot;
         }
      }
      return -1;
   }

   @Nullable
   private ItemFilter cardFilter() {
      int slot = this.filterSlotIndex();
      return slot < 0 ? null : QuarryCardItem.filterOf(this.menu.getSlot(slot).getItem());
   }

   private void setFilterEntry(int slot, @Nullable String value) {
      int cardSlot = this.filterSlotIndex();
      if (cardSlot < 0) return;
      ItemFilter filter = QuarryCardItem.filterOf(this.menu.getSlot(cardSlot).getItem());
      if (slot < 0) {
         filter.setBlacklist("1".equals(value));
      } else {
         filter.set(slot, value);
      }
      QuarryCardItem.writeFilter(this.menu.getSlot(cardSlot).getItem(), filter);
      PlatformNetworkClient.sendConnectorFilter(this.menu.pos(), slot, value == null ? "" : value);
   }

   private int cardSlotAt(double mouseX, double mouseY) {
      int rowY = this.topPos + 94;
      if (!(mouseY < rowY) && !(mouseY >= rowY + 16)) {
         for (int card = 0; card < 6; card++) {
            int slotX = this.leftPos + 8 + card * 18;
            if (mouseX >= slotX && mouseX < slotX + 16) {
               return card;
            }
         }

         return -1;
      } else {
         return -1;
      }
   }

   private int fieldAt(double mouseX, double mouseY) {
      if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 86
            && mouseY >= this.topPos + 18 && mouseY < this.topPos + 18 + 6 * 12) {
         return (int) ((mouseY - this.topPos - 18) / 12);
      }

      return -1;
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      this.drawTitle(graphics);
   }

   @Override
   protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
      if (this.showFilter) {
         for (int slot = 0; slot < 9; slot++) {
            int x = this.filterX(slot);
            int y = this.filterY();
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) {
               ItemFilter filter = this.cardFilter();
               String entry = filter == null ? null : filter.entry(slot);
               if (button == 0) {
                  Item icon = entry == null ? null : ItemFilter.iconOf(entry);
                  List<String> tags = icon == null ? List.of() : ItemFilter.tagsOf(icon);
                  String tag = ItemFilter.tagOf(entry);
                  int current = tag == null ? -1 : tags.indexOf(tag);
                  if (current >= 0 && current + 1 < tags.size()) {
                     this.setFilterEntry(slot, ItemFilter.tagEntry(tags.get(current + 1), icon));
                  } else if (current >= 0 || entry == null || tags.isEmpty()) {
                     this.setFilterEntry(slot, null);
                  } else {
                     this.setFilterEntry(slot, ItemFilter.tagEntry(tags.get(0), icon));
                  }
               } else if (button == 1) {
                  this.setFilterEntry(slot, null);
               }
               return true;
            }
         }
      }
      int field = this.numberFieldAt(mouseX, mouseY);
      if (field >= 0 && button == 0) {
         this.commitTyped();
         this.typing = field;
         this.typed = "";
         return true;
      }

      this.commitTyped();

      for (SccButton candidate : this.buttons) {
         if (candidate.active && candidate.click(mouseX, mouseY)) {
            return true;
         }
      }

      return super.sccMouseClicked(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 112
            && mouseY >= this.topPos + 18 && mouseY < this.topPos + 18 + 72) {
         int row = (int) ((mouseY - this.topPos - 18.0) / 12.0);
         this.step(row, scrollY > 0.0 ? 1 : -1);
         return true;
      }

      if (!this.showFound && mouseY >= this.topPos + LIST_Y + 13 && mouseY < this.topPos + LIST_Y + 43) {
         this.estimateScroll = Math.max(0, this.estimateScroll + (scrollY < 0 ? 1 : -1));
         return true;
      }

      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   // --- Fabric data bridges -------------------------------------------------

   private SccTier tier() {
      return this.menu.tier();
   }

   private int unlockedCards() {
      return Math.min(6, this.tier().ordinal() + 1);
   }

   private QuarryTierProfile profile() {
      return QuarryTierProfile.defaults(this.tier());
   }

   private boolean running() {
      return this.menu.running();
   }

   private boolean orbital() {
      return this.menu.orbital();
   }

   private long mined() {
      return this.menu.mined();
   }

   private int surveySlot() {
      return this.menu.slots.size() - 1;
   }

   private ItemStack surveyStack() {
      return this.menu.getSlot(this.surveySlot()).getItem();
   }

   /** Survey tool in the slot only counts when it is linked to this quarry and orientation. */
   @Nullable
   private QuarrySurvey activeSurvey() {
      QuarrySurvey survey = QuarrySurveyItem.survey(this.surveyStack());
      if (survey == null || !survey.core().equals(this.menu.pos())) {
         return null;
      }
      if (this.minecraft != null && this.minecraft.level != null
            && !survey.dimension().equals(this.minecraft.level.dimension())) {
         return null;
      }
      return survey.back() == this.back() ? survey : null;
   }

   private boolean surveyBonus() {
      return this.activeSurvey() != null;
   }

   /** Side limit of the area: the survey tool may exceed the tier limit. */
   private int maxSize() {
      QuarrySurvey survey = this.activeSurvey();
      return survey == null ? this.profile().maxSide() : Math.max(this.profile().maxSide(), survey.maxSize());
   }

   private Direction back() {
      StarQuarryBlockEntity quarry = this.be();
      return quarry == null ? Direction.NORTH : quarry.back();
   }

   private int surveySide() {
      QuarrySurvey survey = QuarrySurveyItem.survey(this.surveyStack());
      return survey != null ? survey.maxSize() : this.profile().maxSide();
   }

   private int maxHeight() {
      if (this.minecraft == null || this.minecraft.level == null) {
         return 384;
      }

      return Math.max(0, this.minecraft.level.getMaxBuildHeight() - 1 - this.menu.pos().getY());
   }

   private int effective(int field) {
      QuarryTierProfile limits = this.profile();
      return QuarrySurvey.clampField(field, this.menu.field(field), limits.maxSide(), this.maxSize(),
            limits.maxDepth(), this.maxHeight(), this.menu.field(1), this.menu.field(0));
   }

   private QuarryArea area() {
      int[] fields = new int[6];
      for (int field = 0; field < 6; field++) {
         fields[field] = this.effective(field);
      }

      int minY = this.minecraft == null || this.minecraft.level == null ? -64 : this.minecraft.level.getMinBuildHeight();
      int maxY = this.minecraft == null || this.minecraft.level == null ? 319 : this.minecraft.level.getMaxBuildHeight() - 1;
      StarQuarryBlockEntity quarry = this.be();
      Direction back = quarry == null ? Direction.NORTH : quarry.back();
      return QuarryArea.from(this.menu.pos(), back, fields, minY, maxY, this.profile().layers());
   }

   @Nullable
   private BlockPos approxCursor(QuarryArea area) {
      long cursor = Math.max(0L, Math.min(this.mined(), area.total()));
      return cursor < area.total() ? area.at(cursor) : null;
   }

   private int progressPermille() {
      QuarryArea area = this.area();
      long total = area.total();
      return total <= 0L ? 0 : (int) Math.min(1000L, Math.max(0L, this.mined()) * 1000L / total);
   }

   private long secondsLeft() {
      long left = Math.max(0L, this.area().total() - this.mined());
      double perSecond = this.profile().blocksPerSecond();
      return perSecond <= 0.0 ? 0L : (long) Math.ceil(left / perSecond);
   }

   private int nominalCost() {
      int surcharge = 0;
      for (int slot = 0; slot < 6; slot++) {
         if (this.menu.getSlot(slot).getItem().getItem() instanceof QuarryCardItem card
               && card.kind().contributesSurcharge()) {
            surcharge += card.kind().surcharge();
         }
      }

      return (int) Math.ceil(this.profile().energyPerBlock() * (100 + surcharge) / 100.0);
   }

   private long fullSpeedFePerTick() {
      if (this.orbital()) {
         return (long) Math.ceil((double) StarQuarryBlockEntity.orbitalFe() / Math.max(1, this.profile().orbitalTicks()));
      }

      int cost = this.menu.lastCost() > 0 ? this.menu.lastCost() : this.nominalCost();
      return (long) Math.ceil(cost * this.profile().blocksPerSecond() / 20.0);
   }

   private int capacity() {
      int base = this.profile().energyCapacity();
      return this.orbital()
            ? (int) Math.min(1073741823L, Math.max(base, StarQuarryBlockEntity.orbitalFe() * 2L))
            : base;
   }

   private String mappedStatus() {
      String raw = this.menu.status();
      if (raw == null) {
         return "idle";
      }

      if (raw.startsWith("estimate_")) {
         return "loading";
      }

      return switch (raw) {
         case "mining" -> "working";
         case "orbital" -> "orbital";
         case "filling" -> "filling";
         case "area_complete" -> "done";
         case "no_energy", "no_energy_network", "providers_unavailable", "engine_not_bound" -> "nopower";
         case "protected" -> "protected";
         case "waiting_for_chunk" -> "unloaded";
         case "starting" -> "loading";
         case "paused_after_load", "paused_on_shutdown", "survey_applied", "error" -> "paused";
         default -> "idle";
      };
   }

   private int statusColour(String status) {
      return switch (status) {
         case "working", "orbital", "settling", "filling" -> SccGui.GOOD;
         case "done", "donefilled" -> SccGui.ACCENT;
         case "nopower", "full", "protected", "nofill" -> SccGui.BAD;
         case "redstone", "unloaded", "paused", "loading" -> SccGui.WARN;
         default -> SccGui.MUTED;
      };
   }
}
