package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.payload.ScannerViewPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

/**
 * Portable scanner view, ported from SCC 1.7.1 {@code ScannerScreen}.
 *
 * <p>Fabric adaptation: the original was fed by {@code ScannerViewPayload}
 * (built from {@code ScannerContents}) and refreshed through
 * {@code ScannerRefreshPayload}; both payloads and {@code PortableScannerItem}
 * are ported, so the screen is fed by the scanner reply and converted into the
 * port's bounded {@link TerminalSnapshotPayload} entries for rendering with
 * {@code SccGui.renderItemGrid}. The 9x6 grid, search field, sort/pin tabs,
 * summary line, scrollbar, wheel, tooltips, drag-select and keyboard routing
 * are the original layout and logic.</p>
 *
 * <p>The block title is resolved from the client level (the payload carries it
 * too), and fluid rows resolve their display name from the fluid id. The R/U
 * recipe-viewer keys (ScannerScreen.java:391-396) are not wired on this screen,
 * although {@code RecipeViewers} is ported.</p>
 */
public class ScannerScreen extends SccPanelScreen {
   private static final int COLS = 9;
   private static final int ROWS = 6;
   private static final int CELL = 18;
   private static final int PAD = 8;
   private static final int SEARCH_Y = 17;
   private static final int SEARCH_H = 15;
   private static final int HEADER = 48;
   private static final int TAB_W = 14;
   private static final int TAB_H = 14;
   private static final int TAB_GAP = 2;
   private final BlockPos pos;
   private String blockName = "";
   private final List<TerminalSnapshotPayload.Entry> all = new ArrayList<>();
   private final List<TerminalSnapshotPayload.Entry> shown = new ArrayList<>();
   private long totalItems;
   private int kinds;
   private int scroll;
   private SearchBox search;
   private String query;
   private boolean dragSearch;
   private SortMode sort = SortMode.byKey(SccConfig.get().terminalSort);
   private final List<SccButton> tabs = new ArrayList<>();
   private int textGen;
   private long textAt;
   private boolean textSlow;
   private int ticks;

   private ScannerScreen(TerminalSnapshotPayload var1) {
      super(Component.translatable("item.scc.portable_scanner"));
      this.pos = var1.pos();
      SccConfig var2 = SccConfig.get();
      this.query = var2.rememberSearch ? var2.lastSearch : "";
      this.accept(var1);
   }

   /**
    * Routes a snapshot to the open scanner at the same position, or opens a new
    * one when {@code open} is true. The original carried the open flag inside
    * {@code ScannerViewPayload}; the port's terminal snapshot has no such flag,
    * so the caller states it.
    */
   public static void receive(TerminalSnapshotPayload var0, boolean open) {
      Minecraft var1 = Minecraft.getInstance();
      if (var1.screen instanceof ScannerScreen var2 && var2.pos.equals(var0.pos())) {
         var2.accept(var0);
      } else if (open && var0.available()) {
         var1.setScreen(new ScannerScreen(var0));
      }
   }

   /**
    * Routes a scanner reply to the open scanner, opening it when the scanner
    * item asked for it. Item and fluid rows are converted to the bounded
    * terminal snapshot entries this screen already renders.
    */
   public static void receive(ScannerViewPayload payload) {
      List<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
      for (int index = 0; index < payload.keys().size(); index++) {
         entries.add(new TerminalSnapshotPayload.Entry(payload.keys().get(index), "",
               index < payload.counts().size() ? payload.counts().get(index) : 0L,
               TerminalSnapshotPayload.KIND_ITEM, ItemStack.EMPTY));
      }
      for (int index = 0; index < payload.fluids().size(); index++) {
         String id = payload.fluids().get(index);
         entries.add(new TerminalSnapshotPayload.Entry(id, fluidLabel(id),
               index < payload.amounts().size() ? payload.amounts().get(index) : 0L,
               TerminalSnapshotPayload.KIND_FLUID, ItemStack.EMPTY));
      }
      TerminalSnapshotPayload snapshot = new TerminalSnapshotPayload(payload.pos(), true, 0, entries.size(),
            0L, false, 0L, 0L, TerminalSnapshotPayload.FILL_UNKNOWN,
            TerminalSnapshotPayload.FILL_UNKNOWN, 0, entries, List.of());
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.screen instanceof ScannerScreen scanner && scanner.pos.equals(payload.pos())) {
         scanner.accept(snapshot);
      } else if (payload.open()) {
         minecraft.setScreen(new ScannerScreen(snapshot));
      }
   }

   private static String fluidLabel(String id) {
      ResourceLocation location = ResourceLocation.tryParse(id);
      Fluid fluid = location == null ? Fluids.EMPTY : BuiltInRegistries.FLUID.get(location);
      if (fluid == Fluids.EMPTY) return id;
      Item bucket = fluid.getBucket();
      return bucket == Items.AIR ? id : new ItemStack(bucket).getHoverName().getString();
   }

   private void accept(TerminalSnapshotPayload var1) {
      this.all.clear();
      this.totalItems = 0L;
      this.kinds = 0;

      for (TerminalSnapshotPayload.Entry var2 : var1.entries()) {
         if (var2.kind() == TerminalSnapshotPayload.KIND_FLUID) {
            this.all.add(var2);
         } else {
            StackKey var3 = TerminalList.keyOf(var2);
            if (var3 != null) {
               this.totalItems += var2.count();
               this.kinds++;
               this.all.add(var2);
            }
         }
      }

      Minecraft var4 = Minecraft.getInstance();
      this.blockName = var4.level == null ? "" : var4.level.getBlockState(this.pos).getBlock().getName().getString();
      this.filter();
   }

   private void filter() {
      this.textGen = SearchQuery.generation();
      this.textAt = Util.getMillis();
      SearchQuery.allowInline(3000000L);

      try {
         this.filterNow();
      } finally {
         SearchQuery.endInline();
      }
   }

   private void filterNow() {
      this.shown.clear();
      SearchQuery var1 = SearchQuery.parse(this.query);
      this.textSlow = var1.isSlow();
      String var2 = var1.isPlainText() ? this.query.trim().toLowerCase(Locale.ROOT) : null;

      for (TerminalSnapshotPayload.Entry var4 : this.all) {
         StackKey var5 = TerminalList.keyOf(var4);
         boolean var6 = var5 == null ? var1.isEmpty() : var1.matches(var5);
         if (var6 || var4.kind() == TerminalSnapshotPayload.KIND_FLUID && var2 != null && fluidText(var4).contains(var2)) {
            this.shown.add(var4);
         }
      }

      this.shown.sort(this.sort.comparator());
      int var7 = Math.max(0, (this.shown.size() + COLS - 1) / COLS - ROWS);
      this.scroll = Math.max(0, Math.min(this.scroll, var7));
   }

   private static String fluidText(TerminalSnapshotPayload.Entry var0) {
      return (fluidName(var0).getString() + " " + var0.variantKey()).toLowerCase(Locale.ROOT);
   }

   private static Component fluidName(TerminalSnapshotPayload.Entry var0) {
      ItemStack var1 = var0.display();
      if (!var1.isEmpty()) {
         return var1.getHoverName();
      }

      return Component.literal(var0.label().isEmpty() ? var0.variantKey() : var0.label());
   }

   private int gridX() {
      return this.left + PAD;
   }

   private int gridY() {
      return this.top + HEADER;
   }

   private int searchW() {
      return 162;
   }

   private boolean overSearch(double var1, double var3) {
      return var1 >= this.gridX() && var1 < this.gridX() + this.searchW() && var3 >= this.top + SEARCH_Y && var3 < this.top + SEARCH_Y + SEARCH_H;
   }

   @Override
   protected void sccInit() {
      this.panelW = 184;
      this.panelH = 168;
      this.left = (this.width - this.panelW) / 2;
      this.top = (this.height - this.panelH) / 2;
      this.search = new SearchBox(this.font, this.gridX() + 3, this.top + SEARCH_Y + 3, this.searchW() - 6, 11, Component.translatable("scc.gui.terminal.search"));
      this.search.setMaxLength(48);
      this.search.setValue(this.query);
      this.search.history();
      this.search.setResponder(var1 -> {
         this.query = var1;
         this.scroll = 0;
         if (SccConfig.get().rememberSearch) {
            SccConfig.get().lastSearch = var1;
         }

         this.filter();
      });
      this.addWidget(this.search);
      this.search.setFocused(false);
      this.setFocused(null);
      this.buildTabs();
   }

   private void buildTabs() {
      this.tabs.clear();
      int var1 = this.left - TAB_W + 1;
      int var2 = this.top + HEADER;
      SccButton var3 = new SccButton(this.sort.shortLabel(), () -> {
         this.sort = this.sort.next();
         if (this.sort == SortMode.RECENT) {
            this.sort = this.sort.next();
         }

         SccConfig.get().terminalSort = this.sort.key();
         SccConfig.save();
         this.filter();
         this.buildTabs();
      }).bounds(var1, var2, TAB_W, TAB_H).tooltip(Component.translatable("scc.sort.tip").getString() + "  (" + this.sort.label().getString() + ")");
      var3.tabStyle = true;
      var3.glyph("sort");
      this.tabs.add(var3);
      SccButton var4 = new SccButton("S", () -> {
         SccConfig var1x = SccConfig.get();
         var1x.rememberSearch = !var1x.rememberSearch;
         var1x.lastSearch = var1x.rememberSearch ? this.query : "";
         SccConfig.save();
         this.buildTabs();
      }).bounds(var1, var2 + TAB_H + TAB_GAP, TAB_W, TAB_H).tooltip(Component.translatable("scc.gui.terminal.remember.tip").getString());
      var4.tabStyle = true;
      var4.glyph("pin");
      var4.selected = SccConfig.get().rememberSearch;
      this.tabs.add(var4);
   }

   @Override
   public void tick() {
      super.tick();
      // Original ScannerScreen.tick(): re-request the scanned block every 20 ticks (ScannerScreen.java:233-238).
      if (++this.ticks % 20 == 0) {
         PlatformNetworkClient.requestTerminalSnapshot(this.pos);
      }
   }

   @Override
   public void removed() {
      if (this.search != null) {
         this.search.remember();
      }

      super.removed();
      if (SccConfig.get().rememberSearch) {
         SccConfig.save();
      }
   }

   @Override
   protected void sccRender(GuiGraphics var1, int var2, int var3, float var4) {
      if (SearchQuery.refilterDue(this.textSlow, this.textGen, this.textAt)) {
         this.filter();
      }

      this.renderBackground(var1, var2, var3, var4);
      SccGui.panel(var1, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
      String var5 = this.pos.getX() + " " + this.pos.getY() + " " + this.pos.getZ();
      SccGui.clipped(var1, this.font, this.blockName, this.left + PAD, this.top + 6, this.panelW - 16 - this.font.width(var5) - 6, SccGui.ACCENT);
      var1.drawString(this.font, var5, this.left + this.panelW - 8 - this.font.width(var5), this.top + 6, SccGui.MUTED, false);
      this.search.renderInto(var1, this.font, this.gridX(), this.top + SEARCH_Y, this.searchW(), SEARCH_H, Component.translatable("scc.gui.terminal.search").getString());
      String var6 = Component.translatable("scc.gui.scanner.summary", SccGui.num(this.kinds), SccGui.num(this.totalItems)).getString();
      SccGui.clipped(var1, this.font, var6, this.gridX(), this.top + 36, this.panelW - 16, SccGui.MUTED);

      for (int var7 = 0; var7 < ROWS; var7++) {
         for (int var8 = 0; var8 < COLS; var8++) {
            SccGui.slot(var1, this.gridX() + var8 * CELL, this.gridY() + var7 * CELL);
         }
      }

      SccGui.renderItemGrid(var1, this.font, this.shown, this.gridX(), this.gridY(), COLS, ROWS, this.scroll, var2, var3);
      SccGui.verticalScrollbar(var1, this.gridX() + COLS * CELL + 1, this.gridY(), ROWS * CELL, this.shown.size(), COLS, ROWS, this.scroll);
      if (this.all.isEmpty()) {
         String var9 = Component.translatable("scc.gui.scanner.empty").getString();
         var1.drawString(this.font, var9, this.left + (this.panelW - this.font.width(var9)) / 2, this.gridY() + 54 - 4, SccGui.MUTED, false);
      }

      SccButton.renderAll(this.tabs, var1, this.font, var2, var3);
      this.renderTooltips(var1, var2, var3);
   }

   private void renderTooltips(GuiGraphics var1, int var2, int var3) {
      for (SccButton var5 : this.tabs) {
         if (var5.tooltip != null && var5.isOver(var2, var3)) {
            SccGui.tooltip(var1, this.font, var5.tooltip, var2, var3);
            return;
         }
      }

      if (this.overSearch(var2, var3)) {
         SccGui.tooltip(var1, this.font, SearchQuery.help(true), var2, var3);
      } else {
         TerminalSnapshotPayload.Entry var7 = this.hovered(var2, var3);
         if (var7 != null) {
            ArrayList<Component> var8 = new ArrayList<>();
            if (var7.kind() == TerminalSnapshotPayload.KIND_FLUID) {
               var8.add(fluidName(var7));
               var8.add(Component.literal(SccGui.num(var7.count()) + " mB  (" + SccGui.num(var7.count() / 1000L) + " x bucket)").withStyle(ChatFormatting.GRAY));
            } else {
               if (this.minecraft != null) {
                  var8.addAll(SccGui.itemTooltip(this.minecraft, var7.display()));
               } else {
                  var8.add(var7.display().getHoverName());
               }

               StackKey var9 = TerminalList.keyOf(var7);
               String var6 = var9 == null ? "" : SccGui.stacks(var9, var7.count());
               var8.add(
                  Math.min(1, var8.size()),
                  Component.literal(SccGui.num(var7.count()) + (var6.isEmpty() ? "" : "  (" + var6 + ")")).withStyle(ChatFormatting.GRAY)
               );
            }

            SccGui.tooltip(var1, this.font, var8, var2, var3);
         }
      }
   }

   private TerminalSnapshotPayload.Entry hovered(double var1, double var3) {
      int var5 = SccGui.gridIndexAt(var1, var3, this.gridX(), this.gridY(), COLS, ROWS, this.scroll);
      return var5 >= 0 && var5 < this.shown.size() ? this.shown.get(var5) : null;
   }

   @Override
   protected boolean sccMouseClicked(double var1, double var3, int var5) {
      for (SccButton var7 : this.tabs) {
         if (var7.click(var1, var3)) {
            return true;
         }
      }

      if (this.overSearch(var1, var3)) {
         if (var5 == 1) {
            this.search.setValue("");
         }

         this.search.setFocused(true);
         this.setFocused(this.search);
         if (var5 == 0) {
            this.search.clickAt(this.font, var1, this.gridX(), this.searchW(), hasShiftDown());
            this.dragSearch = true;
         }

         return true;
      } else {
         this.search.setFocused(false);
         if (this.getFocused() == this.search) {
            this.setFocused(null);
         }

         return super.sccMouseClicked(var1, var3, var5);
      }
   }

   @Override
   protected boolean sccMouseDragged(double var1, double var3, int var5, double var6, double var8) {
      if (this.dragSearch && var5 == 0) {
         this.search.clickAt(this.font, var1, this.gridX(), this.searchW(), true);
         return true;
      } else {
         return super.sccMouseDragged(var1, var3, var5, var6, var8);
      }
   }

   @Override
   protected boolean sccMouseReleased(double var1, double var3, int var5) {
      if (var5 == 0) {
         this.dragSearch = false;
      }

      return super.sccMouseReleased(var1, var3, var5);
   }

   @Override
   protected boolean sccMouseScrolled(double var1, double var3, double var5, double var7) {
      int var9 = Math.max(0, (this.shown.size() + COLS - 1) / COLS - ROWS);
      this.scroll = Math.max(0, Math.min(var9, this.scroll - (int)Math.signum(var7)));
      return true;
   }

   @Override
   public boolean keyPressed(int var1, int var2, int var3) {
      if (var1 == 256) {
         if (this.search.isFocused()) {
            this.search.setFocused(false);
            this.setFocused(null);
            return true;
         } else {
            this.onClose();
            return true;
         }
      } else {
         if (this.search.isFocused()) {
            return this.search.keyPressed(var1, var2, var3) || this.search.canConsumeInput();
         }

         if (this.minecraft != null && this.minecraft.options.keyInventory.matches(var1, var2)) {
            this.onClose();
            return true;
         } else {
            return super.keyPressed(var1, var2, var3);
         }
      }
   }

   @Override
   public boolean charTyped(char var1, int var2) {
      return this.search.isFocused() ? this.search.charTyped(var1, var2) : super.charTyped(var1, var2);
   }

   @Override
   public boolean isPauseScreen() {
      return false;
   }
}
