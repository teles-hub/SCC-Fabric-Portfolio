package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.api.SccTerminal;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.AutocraftNotices;
import de.scc.calculator.client.ClientBudget;
import de.scc.calculator.client.ClientTerminalCache;
import de.scc.calculator.client.JeiTransfer;
import de.scc.calculator.client.OrderBookClient;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.RecentOrdersClient;
import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.client.SccClientRegistry;
import de.scc.calculator.client.SccNotice;
import de.scc.calculator.client.SccSettingsScreen;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.client.StorageWarnings;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.client.UiHooks;
import de.scc.calculator.client.WirelessClient;
import de.scc.calculator.compat.villagers.VillagerTrades;
import de.scc.calculator.network.CraftOrders;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.FluidBuckets;
import de.scc.calculator.network.RestockConfig;
import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.payload.CraftJobSyncPayload;
import de.scc.calculator.network.payload.LocatePayload;
import de.scc.calculator.network.payload.LocateSearchPayload;
import de.scc.calculator.network.payload.NetworkActionResultPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.WirelessToolPayload;
import de.scc.calculator.registry.SccSounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Map.Entry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

/**
 * Faithful port of SCC 1.7.1 {@code NetworkTerminalScreen} (NeoForge) to the
 * Fabric 1.21.1 port.
 *
 * <p><b>Name mapping (port convention keeps the original structure):</b></p>
 * <ul>
 *   <li>{@code NetworkTerminalScreen} &rarr; {@link SccNetworkTerminalScreen}</li>
 *   <li>{@code TerminalMenu}/{@code CraftingTerminalMenu} &rarr;
 *       {@code SccTerminalMenu}/{@code SccCraftingTerminalMenu} (both implement
 *       {@link SccTerminalView})</li>
 *   <li>{@code TerminalBlockEntity} &rarr; {@link SccTerminalBlockEntity}, and its
 *       synced {@code Entry} rows &rarr; {@link TerminalSnapshotPayload.Entry}</li>
 *   <li>{@code PacketDistributor.sendToServer} &rarr;
 *       {@link PlatformNetworkClient}</li>
 *   <li>{@code ModList.get().isLoaded} &rarr; {@code FabricLoader.getInstance().isModLoaded}</li>
 *   <li>{@code CraftingTerminalMenu.wide()} &rarr; the static geometry of
 *       {@link SccCraftingTerminalMenu}</li>
 * </ul>
 *
 * <p><b>Adaptations (only what the Fabric model makes necessary):</b></p>
 * <ul>
 *   <li>{@code terminal()} resolves {@link SccTerminalBlockEntity#findAt}; the original
 *       {@code terminalSide()} and {@code ClientTerminalCache} fallback do not exist in the
 *       port, so a remote/wireless terminal has no local block entity data.</li>
 *   <li>Stock, fluids, network signature and list signature are rebuilt from
 *       {@link TerminalSnapshotPayload} instead of the block entity's live maps.</li>
 *   <li>The job line and the {@link JobStrip} report are rebuilt from
 *       {@link SccCraftJobQueue}; the original read {@code TerminalBlockEntity.jobReport()}.</li>
 *   <li>{@code TerminalItemPayload} modes are mapped onto
 *       {@link PlatformNetworkClient#withdrawItem}/{@link PlatformNetworkClient#depositHeldItem}
 *       and the fluid-container request.</li>
 *   <li>{@code SccConfig} terminal options (show craftable, viewer search sync,
 *       recent row) are read from and written back to the config instead of
 *       living only for the session. Craftable rows are always checked against
 *       the network stock, so the "only available" button now selects the
 *       craftable-only mode instead of a second, redundant availability flag.</li>
 *   <li>The original top-level {@code CategoryMenu} is ported nested at the end of this class.</li>
 *   <li>{@code StorageWarnings} reads {@link TerminalSnapshotPayload} occupancy
 *       metrics instead of the terminal block entity's synced fill fields.</li>
 *   <li>{@link SccTerminal.Handle} has no {@code screen()} accessor in the port's API, so the
 *       addon handle implements only its five server-safe methods.</li>
 * </ul>
 *
 * <p><b>Omitted because the dependency does not exist in the Fabric port</b>
 * (each omission is also marked at the original call site below):</p>
 * <ul>
 *   <li>{@code HoleDialog} is ported ({@link HoleDialog}), but its dump
 *       request/answer ({@code HoleDumpPayload}/{@code HoleInfoPayload},
 *       {@code HoleDialog.java:105-123,201-211}) and the Stellar Cradle server
 *       side are not part of the port: the dialog opens, renders and handles
 *       input, but never leaves the "looking for a black hole" state.</li>
 *   <li>{@code AsleepMarker} ({@code :2202-2207,2223-2225,2240-2250}): unloaded-area
 *       markers have no data source in the bounded snapshot. The storage warning
 *       half of the header slot is ported from {@link StorageWarnings}.</li>
 *   <li>{@code TerminalItemPayload} ({@code :1472-1476,1507-1530,1532-1539}):
 *       the port has no cursor-extraction payload; clicks are mapped onto the
 *       inventory withdraw/deposit requests in {@link #sendItem} and
 *       {@link #sendFluid}.</li>
 *   <li>{@code FluidOrderPayload} ({@code :946-958}): the port has no
 *       client-to-server payload for it.</li>
 *   <li>{@code ArsSourceJars} interactions ({@code :1811-1813,2450-2456,2477-2479}).</li>
 *   <li>{@code simBudget} ({@code :111,264,708}): {@link TerminalList#build} no
 *       longer takes a simulation budget.</li>
 * </ul>
 */
public abstract class SccNetworkTerminalScreen<T extends AbstractContainerMenu & SccTerminalView>
        extends SccContainerScreen<T> implements ViewerAreas.Extra, SccTextInput {
   private static final int WORLD_W = 14;
   private static final int FILTER_W = 14;
   protected final SccButton filterButton = new SccButton("", this::openFilters);
   private final TerminalFilters filterMenu = new TerminalFilters();
   protected final SccButton worldSearch = new SccButton("", this::searchInWorld);
   protected static final int CELL = 18;
   protected static final int GRID_X = 8;
   protected static final int GRID_Y = 32;
   protected static final int SEARCH_Y = 16;
   protected static final int TAB_W = 14;
   protected static final int TAB_H = 14;
   protected final List<TerminalSnapshotPayload.Entry> visible = new ArrayList<>();
   /**
    * Last bounded snapshot received from the server. Kept protected because the
    * order-list and blueprint screens in this package read it directly
    * (port replacement for the original terminal block entity inventory).
    */
   protected TerminalSnapshotPayload snapshot;
   protected final OrderDialog orderDialog = new OrderDialog();
   protected final JobsPanel jobsPanel = new JobsPanel();
   protected final HoleDialog holeDialog = new HoleDialog();
   protected final JobStrip jobStrip = JobStrip.shared();
   protected final PinRow pinRow = new PinRow();
   protected final List<SccButton> tabs = new ArrayList<>();
   protected SearchBox search;
   private boolean dragSearch;
   protected String query = "";
   private static TerminalCategory category = savedCategory();
   private final CategoryMenu categoryMenu = new CategoryMenu();
   protected int scroll;
   private SortMode sort = SortMode.byKey(SccConfig.get().terminalSort);
   /*
    * Terminal options mirrored from SccConfig (original SccConfig.java:62,69,71,130).
    * The screen keeps its own copy while open, like the original.
    */
   private boolean jeiSync = SccConfig.get().jeiSearchSync;
   private boolean showCraftable;
   private boolean rememberSearch;
   private long craftStockHash = Long.MIN_VALUE;
   private long lastSignature;
   private long lastBuildMillis;
   private int builtAnswers;
   private Map<StackKey, Long> stockCache = Map.of();
   private long stockStamp = Long.MIN_VALUE;
   @Nullable
   private TerminalSnapshotPayload reservedFrom;
   private Map<StackKey, Long> reservedCache = Map.of();
   protected int lastMouseX;
   protected int lastMouseY;
   private long openedAt;
   private boolean stopTabShown;
   private boolean openSound;
   @Nullable
   private static SccNetworkTerminalScreen<?> lastOpen;
   public final TerminalBar bar;
   private boolean frozen;
   private int builtGeneration;
   private static final long TEXT_PUMP_NANOS = 5000000L;
   private String frozenView = "";
   private long lastListLog;
   @Nullable
   private TerminalSnapshotPayload fluidsFrom;
   private Map<String, Long> fluidsMap = Map.of();
   @Nullable
   private TerminalSnapshotPayload netSigFrom;
   private long netSig;
   private static final long CLIENT_NETWORK_MS = 500L;
   private SccNetworkView clientNetwork;
   private long clientNetworkAt;
   private String clientMachines = "";
   private int clientCrafters;
   private TerminalSnapshotPayload amountFrom;
   private long amountSource;
   private long amountSoul;
   private static final long JOB_REPORT_MS = 100L;
   @Nullable
   private CraftJobSyncPayload jobReportFrom;
   private long jobReportAt;
   private String jobReportCache = "";
   /** Last bounded craft-job summary for this screen; kept across screen rebuilds until disconnect. */
   @Nullable
   private CraftJobSyncPayload craftJobSync;
   @Nullable
   private static CraftJobSyncPayload lastCraftJobSync;
   @Nullable
   private static StackKey pendingOrder;
   private static long pendingAt;
   private List<StackKey> serverRecent = List.of();
   private int serverRecentRevision = -1;
   private List<StackKey> recentCache = List.of();
   @Nullable
   private List<String> recentSource;
   private int recentHash = -1;
   private static final Set<String> BAD_STATUS = Set.of("missing", "nomachine", "nocrafter", "notrader", "novillager", "soldout", "traderspent");
   private static final int SOURCE_SWATCH = 10;
   private static final int SOURCE_COLOR = -4158465;
   @Nullable
   private Component sourceTip;
   private static final long TIP_HOVER_MILLIS = 250L;
   private static final long TIP_FRAME_NANOS = 4000000L;
   private static final long[] TIP_LADDER = new long[]{4L, 8L, 16L};
   @Nullable
   private StackKey tipFor;
   private long tipSince;
   private int maxPhase;
   private long maxLow;
   private long maxHigh;
   private int maxTries;
   private boolean whyDone;
   private int whyTries;
   private List<Component> whyCache = List.of();
   private boolean tipTouched;
   protected static final float FULL_WARN = 0.9F;
   private int warnTipX;
   private int warnTipY;
   private int warnTipW;
   /** True when the warning slot shows the port's truncation notice instead of the storage tooltip. */
   private boolean truncationTip;
   private int lastShiftSlot = -1;
   private ItemStack lastShiftItem = ItemStack.EMPTY;
   private long lastShiftTime;
   private ItemStack bulkItem = ItemStack.EMPTY;
   private long bulkTime;
   private boolean scrollDrag;
   private boolean resizing;
   private int resizeFrom;
   private int resizeFromCols;
   private double resizeX;
   private double resizeY;
   private int resizeWant;
   private int resizeWantCols;
   @Nullable
   private Set<StackKey> shiftDrag;
   /*
    * Port necessity: the original block entity synced its inventory continuously.
    * The Fabric terminal only receives the bounded snapshot on request, so the
    * screen asks once on open and then every 20 ticks, like the previous shell.
    */
   private int refreshTicks;
   /*
    * Transient action feedback (job/order results) from NetworkActionResultPayload.
    * The faithful base had dropped it together with the secondary receiver wiring;
    * the header notice slot shows it for 100 ticks, like the pre-migration shell.
    */
   @Nullable
   private Component headerNotice;
   private int headerNoticeTicks;

   protected int cols() {
      return 9;
   }

   protected static int widthOf(int columns) {
      return 8 + columns * 18 + 24;
   }

   protected int searchW() {
      return this.cols() * 18 + 16;
   }

   private int searchFieldW() {
      return this.searchW() - 14 - 14 - 2;
   }

   @Override
   protected boolean modalOpen() {
      return this.orderDialog.isOpen() || this.jobsPanel.isOpen() || this.holeDialog.isOpen();
   }

   @Override
   public boolean sccTyping() {
      return this.holeDialog.isOpen();
   }

   private boolean openHoleAtMouse() {
      if (!this.menu.getCarried().isEmpty()) {
         this.holeDialog.openCarried(this.terminalPos(), this.menu.getCarried(), this.width, this.height);
         return true;
      }

      StackKey key = null;
      long count = -1L;
      if (this.pinRows() > 0) {
         key = this.pinRow.itemAt(this.pinRow.at(this.lastMouseX, this.lastMouseY));
      }

      if (key == null) {
         int index = SccGui.gridIndexAt(this.lastMouseX, this.lastMouseY, this.leftPos + 8,
               this.listY(), this.cols(), this.listRows(), this.scroll);
         if (index < 0 || index >= this.visible.size()) {
            return false;
         }

         TerminalSnapshotPayload.Entry entry = this.visible.get(index);
         if (!entry.isItem()) {
            return false;
         }

         key = TerminalList.keyOf(entry);
         count = entry.count();
      }

      if (key != null && !SubstanceItem.is(key)) {
         this.holeDialog.openNetwork(this.terminalPos(), key, count, this.width, this.height);
         return true;
      } else {
         return false;
      }
   }

   private static TerminalCategory savedCategory() {
      TerminalCategory value = TerminalCategory.byId(SccConfig.get().terminalCategory);
      return value == null ? TerminalCategory.ALL : value;
   }

   private String effectiveQuery() {
      return category == TerminalCategory.ALL ? this.query : "%" + category.id() + " " + this.query;
   }

   protected SccNetworkTerminalScreen(T menu, Inventory inventory, Component title) {
      super(menu, inventory, title);
      this.showCraftable = SccConfig.get().showCraftable;
      this.rememberSearch = SccConfig.get().rememberSearch;
      this.lastSignature = Long.MIN_VALUE;
      this.bar = new TerminalBar(this.tabs);
      this.imageWidth = widthOf(9);
      this.titleLabelX = 8;
      this.titleLabelY = 4;
      if (this.rememberSearch) {
         this.query = SccConfig.get().lastSearch;
      }
   }

   protected abstract BlockPos terminalPos();

   protected boolean wireless() {
      return this.menu.wireless();
   }

   protected abstract int gridRows();

   @Override
   protected void init() {
      super.init();
      if (!this.openSound) {
         this.openSound = true;
         SccSoundGate.ui(SccSounds.TERMINAL_OPEN, 0.55F, 1.0F);
      }

      this.search = new SearchBox(
            this.font, this.leftPos + 8 + 3, this.topPos + 16 + 3, this.searchFieldW() - 6, 11,
            Component.translatable("scc.gui.terminal.search"));
      this.search.setMaxLength(48);
      this.search.setValue(this.query);
      this.search.history();
      this.search.setResponder(value -> {
         this.query = value;
         this.scroll = 0;
         if (this.rememberSearch) {
            SccConfig.get().lastSearch = value;
         }
         this.syncJei();
      });
      this.addWidget(this.search);
      this.search.setFocused(false);
      this.setFocused(null);
      if (SccConfig.get().focusSearchOnOpen) {
         this.search.setFocused(true);
         this.setFocused(this.search);
      }

      this.craftJobSync = lastCraftJobSync != null
            && lastCraftJobSync.pos().equals(this.terminalPos()) ? lastCraftJobSync : null;
      this.buildTabs();
      this.takePendingOrder();
      OrderBookClient.refresh(this.terminalPos(), false);
      RecentOrdersClient.request();
      PlatformNetworkClient.requestTerminalSnapshot(this.terminalPos(), this.baseRevision());
      PlatformNetworkClient.requestCraftJobs(this.terminalPos());
      this.openedAt = Util.getMillis();
      lastOpen = this;
   }

   /**
    * The screen behind an open recipe viewer, if its menu is still the player's
    * container menu (original {@code behindRecipeScreen}).
    */
   @Nullable
   public static SccNetworkTerminalScreen<?> behindRecipeScreen() {
      Minecraft minecraft = Minecraft.getInstance();
      if (lastOpen != null && minecraft.player != null && minecraft.screen != lastOpen) {
         return minecraft.player.containerMenu == lastOpen.getMenu() ? lastOpen : null;
      }
      return null;
   }

   private static Component tr(String key) {
      return Component.translatable(key);
   }

   /**
    * Quick actions of the wireless terminal (original {@code addRadioEntries},
    * {@code NetworkTerminalScreen.java:359-439}).
    */
   private void addRadioEntries(List<TerminalBar.Entry> entries) {
      RestockConfig restock = RestockConfig.of(WirelessClient.heldTerminal());
      entries.add(TerminalBar.entry("keep", "bag", tr("scc.gui.restock.title"), () -> {
         RestockScreen.returnToTerminal(this.menu instanceof SccCraftingTerminalMenu);
         PlatformNetworkClient.sendToServer(new WirelessToolPayload(WirelessToolPayload.OPEN_RESTOCK));
      }).state(TerminalBar.onOff(restock.restocks())).selected(restock.restocks())
            .help(tr("scc.gui.terminal.keep.tip")).radio());
      entries.add(TerminalBar.entry("magnet", "magnet", tr("scc.gui.restock.magnet"), () -> {
         PlatformNetworkClient.sendToServer(new WirelessToolPayload(WirelessToolPayload.TOGGLE_MAGNET));
         ItemStack terminal = WirelessClient.heldTerminal();
         if (!terminal.isEmpty()) {
            RestockConfig held = RestockConfig.of(terminal);
            held.withMagnet(!held.magnet(), held.magnetBlacklist(), held.magnetFilter()).saveTo(terminal);
         }
         this.buildTabs();
      }).state(TerminalBar.onOff(restock.magnet())).selected(restock.magnet())
            .help(tr("scc.gui.terminal.magnet.tip")).keepOpen().radio());
      entries.add(TerminalBar.entry("feed", "food", tr("scc.gui.restock.feed"), () -> {
         PlatformNetworkClient.sendToServer(new WirelessToolPayload(WirelessToolPayload.TOGGLE_FEED));
         ItemStack terminal = WirelessClient.heldTerminal();
         if (!terminal.isEmpty()) {
            RestockConfig held = RestockConfig.of(terminal);
            held.withFeed(!held.feed(), held.feedBlacklist(), held.feedFilter()).saveTo(terminal);
         }
         this.buildTabs();
      }).state(TerminalBar.onOff(restock.feed())).selected(restock.feed())
            .help(tr("scc.gui.restock.feed.tip")).keepOpen().radio());
      boolean crafting = this.menu instanceof SccCraftingTerminalMenu;
      entries.add(TerminalBar.entry("controller", "controller", tr("scc.gui.terminal.controller"),
            () -> PlatformNetworkClient.sendToServer(new WirelessToolPayload(
                  crafting ? WirelessToolPayload.OPEN_CONTROLLER_CRAFTING
                        : WirelessToolPayload.OPEN_CONTROLLER)))
            .help(tr("scc.gui.terminal.controller.tip")).radio());
      SccConfig config = SccConfig.get();
      entries.add(TerminalBar.entry("pick", "mouse", tr("scc.gui.terminal.bar.pick"), () -> {
         SccConfig current = SccConfig.get();
         current.wirelessPick = !current.wirelessPick;
         SccConfig.save();
         this.buildTabs();
      }).state(TerminalBar.onOff(config.wirelessPick)).selected(config.wirelessPick)
            .help(tr("scc.gui.terminal.pick.tip")).keepOpen().radio());
      entries.add(TerminalBar.entry("pickorder", "mouse_plus", tr("scc.gui.terminal.bar.pickorder"), () -> {
         SccConfig current = SccConfig.get();
         current.wirelessPickOrder = !current.wirelessPickOrder;
         SccConfig.save();
         this.buildTabs();
      }).state(TerminalBar.onOff(config.wirelessPick && config.wirelessPickOrder))
            .selected(config.wirelessPick && config.wirelessPickOrder).active(config.wirelessPick)
            .help(tr("scc.gui.terminal.pickorder.tip")).keepOpen().radio());
      entries.add(TerminalBar.entry("picktools", "lock", tr("scc.gui.terminal.bar.picktools"), () -> {
         SccConfig current = SccConfig.get();
         current.pickKeepTools = !current.pickKeepTools;
         SccConfig.save();
         this.buildTabs();
      }).state(TerminalBar.onOff(config.wirelessPick && config.pickKeepTools))
            .selected(config.wirelessPick && config.pickKeepTools).active(config.wirelessPick)
            .help(tr("scc.gui.terminal.picktools.tip")).keepOpen().radio());
   }

   protected void buildExtraEntries(List<TerminalBar.Entry> entries) {
   }

   private void buildTabs() {
      ArrayList<TerminalBar.Entry> entries = new ArrayList<>();
      SccConfig config = SccConfig.get();
      if (AnalysisManager.get().isDirty()) {
         entries.add(TerminalBar.entry("reanalyse", "refresh", tr("scc.gui.terminal.bar.reanalyse"), () -> {
            AnalysisManager.get().reanalyse();
            CraftSim.invalidate();
            TerminalList.invalidate();
            this.invalidateList();
            this.buildTabs();
         }).help(tr("scc.gui.terminal.reanalyse.tip")).alert(true));
      }

      boolean hasJob = this.activeJob() != null || this.queuedJobs() > 0;
      if (hasJob) {
         entries.add(TerminalBar.entry("stop", "cross", tr("scc.gui.terminal.bar.stop"), () -> {
            this.send(2000008);
            this.buildTabs();
         }).help(tr("scc.gui.crafting_terminal.stop.tip")));
         entries.add(TerminalBar.entry("explain", "question", tr("scc.gui.terminal.bar.explain"), () -> {
            this.send(2000010);
            this.onClose();
         }).help(tr("scc.gui.terminal.explain.tip")));
      }

      entries.add(TerminalBar.entry("sort", "sort", tr("scc.gui.terminal.bar.sort"), () -> {
         this.sort = this.sort.next();
         SccConfig.get().terminalSort = this.sort.key();
         SccConfig.save();
         this.invalidateList();
         this.buildTabs();
      }).state(this.sort.label()).help(tr("scc.sort.tip")).keepOpen());
      entries.add(
            TerminalBar.entry("category", "category", tr("scc.gui.terminal.bar.category"),
                  () -> this.categoryMenu.open(this.leftPos + 2, this.topPos + 20, category, picked -> {
                     category = picked;
                     SccConfig.get().terminalCategory = picked.id();
                     SccConfig.save();
                     this.invalidateList();
                     this.buildTabs();
                  }))
                  .state(category == TerminalCategory.ALL ? null : Component.literal(category.label()))
                  .selected(category != TerminalCategory.ALL)
                  .help(tr("scc.gui.terminal.category.tip")));
      entries.add(TerminalBar.entry("craftable", "hammer", tr("scc.gui.terminal.bar.craftable"), () -> {
         this.showCraftable = !this.showCraftable;
         SccConfig.get().showCraftable = this.showCraftable;
         SccConfig.save();
         TerminalList.invalidate();
         this.invalidateList();
         this.buildTabs();
      }).state(TerminalBar.onOff(this.showCraftable)).selected(this.showCraftable)
            .help(tr("scc.gui.terminal.craftable.tip")).keepOpen());
      entries.add(TerminalBar.entry("available", "check", tr("scc.gui.terminal.bar.available"), () -> {
         // The third real mode of the terminal: stored + craftable, or only
         // what the network can build. Every craftable row is already checked
         // against the stock, so this just flips the availability filter.
         SccConfig.get().terminalFilterAvail = TerminalFilters.CRAFTABLE.equals(TerminalFilters.avail())
               ? "" : TerminalFilters.CRAFTABLE;
         SccConfig.save();
         this.invalidateList();
         this.buildTabs();
      }).state(TerminalBar.onOff(TerminalFilters.CRAFTABLE.equals(TerminalFilters.avail())))
            .selected(TerminalFilters.CRAFTABLE.equals(TerminalFilters.avail()))
            .help(tr("scc.gui.terminal.available.tip")).keepOpen());
      entries.add(TerminalBar.entry("jeisync", "search",
            Component.translatable("scc.gui.terminal.bar.jeisync", RecipeViewers.name()), () -> {
               this.jeiSync = !this.jeiSync;
               SccConfig.get().jeiSearchSync = this.jeiSync;
               SccConfig.save();
               this.syncJei();
               this.buildTabs();
            }).state(TerminalBar.onOff(this.jeiSync)).selected(this.jeiSync).active(RecipeViewers.searchSync())
            .help(tr("scc.jeisync.tip")).keepOpen());
      entries.add(TerminalBar.entry("remember", "pin", tr("scc.gui.terminal.bar.remember"), () -> {
         this.rememberSearch = !this.rememberSearch;
         SccConfig cfg = SccConfig.get();
         cfg.rememberSearch = this.rememberSearch;
         cfg.lastSearch = this.rememberSearch ? this.query : "";
         SccConfig.save();
         this.buildTabs();
      }).state(TerminalBar.onOff(this.rememberSearch)).selected(this.rememberSearch)
            .help(tr("scc.gui.terminal.remember.tip")).keepOpen());
      entries.add(TerminalBar.entry("jobs", "list", tr("scc.gui.terminal.bar.jobs"), this::openJobs)
            .selected(hasJob).help(tr("scc.gui.jobs.tip")));
      entries.add(
            TerminalBar.entry("netcheck", "netcheck", tr("scc.netcheck.open"),
                  () -> NetCheckScreen.openFromTerminal(this, this.terminalPos()))
                  .help(tr("scc.netcheck.open.tip")));
      entries.add(
            TerminalBar.entry("machines", "craft", tr("scc.gui.machines.title"),
                  () -> MachineOverviewScreen.open(this)).help(tr("scc.gui.machines.open.tip")));

      for (SccTerminal.Entry addon : SccTerminal.entries()) {
         Component help = null;
         try {
            help = addon.help().get();
         } catch (Throwable ignored) {
         }

         entries.add(TerminalBar.entry(addon.id(), addon.glyph(), addon.title().get(), () -> {
            try {
               addon.open().accept(this.addonHandle());
            } catch (Throwable error) {
               SccLog.caught("terminal", "add-on entry " + addon.id(), error);
            }
         }).help(help));
      }

      entries.add(TerminalBar.entry("lists", "orders", tr("scc.gui.orderlist.title"),
            () -> OrderListScreen.open(this)).help(tr("scc.gui.orderlist.open.tip")));
      entries.add(
            TerminalBar.entry("blueprint", "layout", tr("scc.gui.blueprint.open"),
                  () -> BlueprintScreen.openFromTerminal(this))
                  .help(tr("scc.gui.blueprint.open.tip")));
      entries.add(TerminalBar.entry("recentlist", "history", tr("scc.gui.recent.title"),
            () -> RecentOrdersScreen.open(this)).help(tr("scc.gui.recent.open.tip")));
      String notices = AutocraftNotices.level();
      entries.add(TerminalBar.entry("notices", switch (notices) {
         case "errors" -> "bell_errors";
         case "off" -> "bell_off";
         default -> "bell";
      }, tr("scc.settings.autocraftNotices"), () -> {
         AutocraftNotices.cycle();
         this.buildTabs();
      }).state(AutocraftNotices.label(notices)).selected(!"off".equals(notices))
            .help(tr("scc.gui.terminal.notices.tip")).keepOpen());
      this.buildExtraEntries(entries);
      entries.add(TerminalBar.entry("recentrow", "history", tr("scc.gui.terminal.bar.recentrow"), () -> {
         config.terminalRecentRow = !config.terminalRecentRow;
         SccConfig.save();
         this.scroll = 0;
         this.buildTabs();
      }).state(TerminalBar.onOff(config.terminalRecentRow)).selected(config.terminalRecentRow)
            .help(tr("scc.gui.terminal.bar.recentrow.tip")).keepOpen());
      entries.add(
            TerminalBar.entry("storeinv", "flow_in", tr("scc.gui.terminal.bar.storeinv"),
                  () -> this.send(2000014))
                  .help(tr("scc.gui.terminal.bar.storeinv.tip"))
                  .keepOpen());
      // The "hole" entry is restored with the ported HoleDialog; its key hint
      // comes from the registered SccKeyMappings.HOLE equivalent
      // (original NetworkTerminalScreen.java:571-577).
      entries.add(TerminalBar.entry("hole", "hole", tr("scc.gui.terminal.bar.hole"), () -> {
         if (!this.menu.getCarried().isEmpty()) {
            this.holeDialog.openCarried(this.terminalPos(), this.menu.getCarried(), this.width, this.height);
         } else {
            this.holeDialog.openHint(this.terminalPos(), this.width, this.height);
         }
      }).help(Component.translatable("scc.gui.terminal.bar.hole.tip", HoleDialog.holeKeyName())));
      int hidden = config.hiddenCraftables == null ? 0 : config.hiddenCraftables.size();
      entries.add(TerminalBar.entry("hidden", "hidden", tr("scc.gui.terminal.bar.hidden"), () -> {
         if (this.minecraft != null) {
            this.minecraft.setScreen(new HiddenItemsScreen(this));
         }
      }).state(Component.literal(String.valueOf(hidden))).help(tr("scc.gui.terminal.bar.hidden.tip")));
      int scale = SccWindows.guiScale(this.windowKey());
      entries.add(
            TerminalBar.entry("scale", "scale", tr("scc.gui.terminal.bar.scale"), () -> {
                  int now = SccWindows.guiScale(this.windowKey());
                  int next = now >= SccGuiScale.max() ? 0 : now + 1;
                  SccWindows.guiScale(this.windowKey(), next);
                  SccWindows.commit();
                  this.buildTabs();
               })
               .state(scale <= 0 ? tr("scc.gui.terminal.bar.scale.auto") : Component.literal("x" + scale))
               .selected(scale > 0)
               .help(tr("scc.gui.terminal.bar.scale.tip"))
               .keepOpen());
      entries.add(TerminalBar.entry("settings", "gear", tr("scc.gui.terminal.bar.settings"), () -> {
         if (this.minecraft != null) {
            this.minecraft.setScreen(new SccSettingsScreen(this));
         }
      }).help(tr("scc.gui.terminal.bar.settings.tip")));
      if (this.wireless()) {
         this.addRadioEntries(entries);
      }

      int x = this.leftPos - 14 + 1;
      this.bar.layout(entries, this.font, x, this.stripY(),
            Math.min(this.height - 2, this.topPos + this.imageHeight), this.width, this.height,
            this::buildTabs);
   }

   protected void openJobs() {
      this.jobsPanel.setActionSink(this::send);
      this.jobsPanel.setSource(0, this.terminalPos());
      // SccTerminalBlockEntity exposes no jobSpeedPercent() (original NetworkTerminalScreen.java:616).
      this.jobsPanel.open(this.width / 2, this.height / 2, () -> this.send(2000008));
   }

   @Nullable
   protected SccTerminalBlockEntity terminal() {
      Minecraft minecraft = this.minecraft;
      if (minecraft != null && minecraft.level != null) {
         // Original: SccParts.at(level, pos, side) or ClientTerminalCache (:620-628).
         return SccTerminalBlockEntity.findAt(minecraft.level, this.terminalPos());
      }
      return null;
   }

   private long stockRevision() {
      return this.snapshot == null ? 0L : this.snapshot.revision();
   }

   /** Base revision for the next request: 0 when this screen has no complete snapshot yet. */
   private int baseRevision() {
      return this.snapshot == null ? 0 : this.snapshot.revision();
   }

   public Map<StackKey, Long> devStock() {
      return this.stock();
   }

   /**
    * Stock rebuilt from the bounded snapshot.
    *
    * <p>The original read the terminal block entity's live stock map
    * ({@code NetworkTerminalScreen.java:653-667}); the port only has the
    * snapshot, so every entry is resolved through
    * {@link TerminalList#keyOf(TerminalSnapshotPayload.Entry)} and fed to the
    * same {@link CraftSim#stockOf(Map)} preparation.</p>
    */
   protected Map<StackKey, Long> stock() {
      long revision = this.stockRevision();
      if (revision != this.stockStamp) {
         this.stockStamp = revision;
         this.stockCache = CraftSim.stockOf(this.rawStock());
      }
      TerminalStock.update(this.stockCache);
      return this.stockCache;
   }

   private Map<StackKey, Long> rawStock() {
      if (this.snapshot == null) {
         return Map.of();
      }
      HashMap<StackKey, Long> stock = new HashMap<>();
      for (TerminalSnapshotPayload.Entry entry : this.snapshot.entries()) {
         StackKey key = TerminalList.keyOf(entry);
         if (key != null) {
            stock.merge(key, entry.count(), Long::sum);
         }
      }
      return stock;
   }

   protected Map<StackKey, Long> reservedMap() {
      if (this.snapshot != this.reservedFrom) {
         this.reservedFrom = this.snapshot;
         this.reservedCache = TerminalList.reservedMap(this.snapshot);
      }
      return this.reservedCache;
   }

   protected long reservedOf(@Nullable StackKey key) {
      return key == null ? 0L : this.reservedMap().getOrDefault(key, 0L);
   }

   protected void rebuild() {
      if (SimTask.parked() && !CraftSim.deepOnly()) {
         return;
      }
      if (SearchQuery.pending() && TerminalList.querySlow()) {
         SearchQuery.pump(TEXT_PUMP_NANOS);
      }

      if (this.snapshot == null) {
         this.visible.clear();
         this.lastSignature = Long.MIN_VALUE;
         return;
      }

      SccTerminalBlockEntity terminal = this.terminal();
      if (terminal != null) {
         this.clientNetwork();
         CraftSim.setNetworkText(this.clientMachines, this.clientCrafters > 0);
      } else {
         CraftSim.setNetworkText("", false);
      }
      // TradeBook/CustomRecipeBook/Ae2Book had no data source on the port's terminal
      // block entity (original NetworkTerminalScreen.java:682-684).
      if (this.snapshot != this.fluidsFrom) {
         this.fluidsFrom = this.snapshot;
         this.fluidsMap = this.fluidsOf();
      }
      CraftSim.setFluids(this.fluidsMap);

      long signature = this.signatureOf();
      long now = Util.getMillis();
      boolean shift = hasShiftDown();
      boolean craftable = TerminalFilters.wantsCraftables(this.showCraftable);
      boolean changed = signature != this.lastSignature || this.frozen && !shift;
      boolean craftChanged = craftable && (CraftSim.devOldCatchUp != 0
            ? CraftSim.devOldPending()
            : CraftSim.answerGeneration() != this.builtAnswers)
            && now - this.lastBuildMillis >= 250L;
      boolean searchChanged = SearchQuery.generation() != this.builtGeneration
            && now - this.lastBuildMillis >= (SearchQuery.pending() ? 200 : 0);
      if (!changed && !craftChanged && !searchChanged) {
         return;
      }
      if (changed && now - this.lastBuildMillis < 60L) {
         return;
      }

      this.lastSignature = signature;
      this.lastBuildMillis = now;
      this.builtGeneration = SearchQuery.generation();
      this.builtAnswers = CraftSim.answerGeneration();
      CraftSim.devListBuilds++;
      long started = System.nanoTime();
      if (craftable) {
         this.beginCraftPass();
      }
      List<TerminalSnapshotPayload.Entry> rows = TerminalList.build(
            this.snapshot, this.effectiveQuery(), this.sort, craftable, craftable);
      rows = TerminalFilters.apply(rows);
      if (craftable) {
         rows = craftableRows(rows);
      }
      CraftSim.devListNanos += System.nanoTime() - started;
      String view = this.effectiveQuery()
            + "|" + this.sort
            + "|" + showCraftable
            + "|" + TerminalFilters.signature();
      if (shift && view.equals(this.frozenView) && !this.visible.isEmpty()) {
         List<TerminalSnapshotPayload.Entry> kept = keepPositions(this.visible, rows);
         this.visible.clear();
         this.visible.addAll(kept);
         this.frozen = true;
      } else {
         this.visible.clear();
         this.visible.addAll(rows);
         this.frozen = false;
      }

      this.frozenView = view;
      this.logList(now);
      int max = Math.max(0, (this.visible.size() + this.cols() - 1) / this.cols() - this.listRows());
      this.scroll = Math.max(0, Math.min(this.scroll, max));
   }

   /**
    * Seeds {@link CraftSim} with the stock this list is built from. Its answers
    * are cached per stock contents and stepped with a time budget in
    * {@link #containerTick()}, so asking for a row is one map lookup - no
    * recipe scan on the render thread.
    */
   private void beginCraftPass() {
      CraftSim.focus(this.effectiveQuery());
      Map<StackKey, Long> stock = this.stock();
      long hash = stockHash(stock);
      if (hash != this.craftStockHash) {
         this.craftStockHash = hash;
         // A changed stock must not keep cached "craftable" answers for up to
         // the normal 4 s sweep: emptying the storage has to empty the view.
         CraftSim.sweepSoon();
      }
      CraftSim.beginPass(stock);
   }

   /**
    * Craftable rows are recipe outputs, never stock: keep one only when
    * CraftSim has proven the network can build it from what it stores (the
    * original "only with ingredients" filter).
    */
   private static List<TerminalSnapshotPayload.Entry> craftableRows(List<TerminalSnapshotPayload.Entry> rows) {
      ArrayList<TerminalSnapshotPayload.Entry> kept = new ArrayList<>(rows.size());
      for (TerminalSnapshotPayload.Entry entry : rows) {
         if (entry.kind() == TerminalSnapshotPayload.KIND_ITEM && entry.count() <= 0L
               && !Boolean.TRUE.equals(CraftSim.ask(TerminalList.keyOf(entry)))) {
            continue;
         }
         kept.add(entry);
      }
      return kept;
   }

   private static long stockHash(Map<StackKey, Long> stock) {
      // Order-independent: the same contents must not force a sweep just
      // because the snapshot rebuilt the map.
      long hash = stock.size();
      for (Entry<StackKey, Long> entry : stock.entrySet()) {
         hash += entry.getKey().hashCode() * 31L + entry.getValue();
      }
      return hash;
   }

   private static List<TerminalSnapshotPayload.Entry> keepPositions(
         List<TerminalSnapshotPayload.Entry> previous, List<TerminalSnapshotPayload.Entry> next) {
      LinkedHashMap<String, TerminalSnapshotPayload.Entry> byKey = new LinkedHashMap<>();
      for (TerminalSnapshotPayload.Entry entry : next) {
         byKey.putIfAbsent(keyOf(entry), entry);
      }

      ArrayList<TerminalSnapshotPayload.Entry> kept = new ArrayList<>(Math.max(previous.size(), next.size()));
      for (TerminalSnapshotPayload.Entry entry : previous) {
         TerminalSnapshotPayload.Entry replacement = byKey.remove(keyOf(entry));
         kept.add(replacement != null ? replacement : withCount(entry, 0L));
      }

      kept.addAll(byKey.values());
      return kept;
   }

   private static TerminalSnapshotPayload.Entry withCount(TerminalSnapshotPayload.Entry entry, long count) {
      return new TerminalSnapshotPayload.Entry(entry.variantKey(), entry.label(), count,
            entry.kind(), entry.display());
   }

   private static String keyOf(TerminalSnapshotPayload.Entry entry) {
      // Original prefix per kind plus the encoded stack (:760-766); the snapshot
      // variant key is already unique per kind.
      return entry.kind() + ":" + entry.variantKey();
   }

   private static String chemicalBuckets(long amount) {
      String whole = SccGui.num(amount / 1000L);
      long rest = amount % 1000L;
      if (rest == 0L) {
         return whole;
      }
      String fraction = String.format(Locale.ROOT, "%03d", rest).replaceAll("0+$", "");
      return whole + "." + fraction;
   }

   @Nullable
   private String searchProgress() {
      if (SearchQuery.pending() && TerminalList.querySlow() && this.query != null && !this.query.isBlank()) {
         int done = SearchQuery.doneCount();
         int total = done + SearchQuery.pendingCount();
         return Component.translatable(
               SearchQuery.pendingTooltips() > 0 ? "scc.gui.terminal.search.tooltips" : "scc.gui.terminal.search.tags",
               SccGui.num(done), SccGui.num(total)).getString();
      }
      return null;
   }

   private void logList(long now) {
      if (!SccLog.on()) {
         return;
      }
      if (this.query == null || this.query.isBlank()) {
         return;
      }
      if (now - this.lastListLog < 3000L) {
         return;
      }
      this.lastListLog = now;
      SccLog.info("list",
            "search \"" + this.query + "\": " + this.visible.size()
                  + " rows visible, " + TerminalList.lastCandidates
                  + " craftable candidates, of them " + TerminalList.lastPending
                  + " not yet computed and " + TerminalList.lastRejected
                  + " discarded as not craftable"
                  + (SearchQuery.pending() ? ", " + SearchQuery.pendingCount() + " tooltip/tag texts still being read" : ""));
      if (!TerminalList.lastRejectedNames.isEmpty()) {
         SccLog.info("list", "  discarded among others: " + String.join(", ", TerminalList.lastRejectedNames) + "   (* = vanilla)");
      }
   }

   private Map<String, Long> fluidsOf() {
      if (this.snapshot == null) {
         return Map.of();
      }
      HashMap<String, Long> fluids = new HashMap<>();
      for (TerminalSnapshotPayload.Entry entry : this.snapshot.entries()) {
         if (entry.kind() != TerminalSnapshotPayload.KIND_FLUID) {
            continue;
         }
         String id = TerminalList.fluidId(entry);
         if (id != null) {
            fluids.merge(id, entry.count(), Long::sum);
         }
      }
      return fluids;
   }

   private long networkSignature() {
      TerminalSnapshotPayload from = this.snapshot;
      if (from == this.netSigFrom) {
         return this.netSig;
      }
      this.netSigFrom = from;
      long hash = 17L;
      if (from != null) {
         hash = hash * 31L + from.revision();
         for (TerminalSnapshotPayload.Entry entry : from.entries()) {
            hash = hash * 31L + entry.variantKey().hashCode();
            hash = hash * 31L + entry.count();
         }
         for (TerminalSnapshotPayload.Reservation reservation : from.reservations()) {
            hash = hash * 31L + reservation.variantKey().hashCode();
            hash = hash * 31L + reservation.amount();
         }
      }
      this.netSig = hash;
      return hash;
   }

   private long signatureOf() {
      long hash = 1469598103934665603L;
      hash = hash * 31L + this.query.hashCode();
      hash = hash * 31L + this.sort.ordinal();
      hash = hash * 31L + (showCraftable ? 1 : 2);
      List<String> hidden = SccConfig.get().hiddenCraftables;
      hash = hash * 31L + (hidden == null ? 0 : hidden.hashCode());
      hash = hash * 31L + this.crafterCount();
      hash = hash * 31L + this.networkSignature();
      long source = this.cachedAmountOf(TerminalSnapshotPayload.KIND_SOURCE);
      hash = hash * 31L + source / 100L;
      hash = hash * 31L + (source > 0L ? 1 : 2);
      long souls = this.cachedAmountOf(TerminalSnapshotPayload.KIND_SOUL);
      hash = hash * 31L + Long.hashCode(souls);
      hash = hash * 31L + (souls > 0L ? 1 : 2);
      RecipeBook book = AnalysisManager.get().book();
      hash = hash * 31L + (book == null ? 0 : book.craftableItems().size());
      return hash * 31L + this.stockRevision();
   }

   private long amountOf(int kind) {
      if (this.snapshot == null) {
         return 0L;
      }
      long amount = 0L;
      for (TerminalSnapshotPayload.Entry entry : this.snapshot.entries()) {
         if (entry.kind() == kind) {
            amount += entry.count();
         }
      }
      return amount;
   }

   /** Source/soul totals are rebuilt only when a new snapshot arrives. */
   private long cachedAmountOf(int kind) {
      if (this.snapshot != this.amountFrom) {
         this.amountFrom = this.snapshot;
         this.amountSource = this.snapshot == null
               ? 0L : this.amountOf(TerminalSnapshotPayload.KIND_SOURCE);
         this.amountSoul = this.snapshot == null
               ? 0L : this.amountOf(TerminalSnapshotPayload.KIND_SOUL);
      }
      if (kind == TerminalSnapshotPayload.KIND_SOURCE) return this.amountSource;
      if (kind == TerminalSnapshotPayload.KIND_SOUL) return this.amountSoul;
      return this.amountOf(kind);
   }

   /**
    * The client has no server-side network cache: {@code terminal.network()}
    * rescans the graph on every call. The craftable flag only needs the crafter
    * set at snapshot cadence, so keep one scan per half second.
    */
   SccNetworkView clientNetwork() {
      long now = Util.getMillis();
      if (now - this.clientNetworkAt < CLIENT_NETWORK_MS) return this.clientNetwork;
      this.clientNetworkAt = now;
      SccTerminalBlockEntity terminal = this.terminal();
      this.clientNetwork = terminal == null ? null : terminal.network();
      this.clientMachines = this.clientNetwork == null ? "" : machinesText(this.clientNetwork);
      this.clientCrafters = this.clientNetwork == null ? 0 : this.clientNetwork.crafters().size();
      return this.clientNetwork;
   }

   private int crafterCount() {
      this.clientNetwork();
      return this.clientCrafters;
   }

   /** Machine tokens for {@link CraftSim#setNetworkText(String, boolean)}. */
   private static String machinesText(SccNetworkView view) {
      StringBuilder text = new StringBuilder();
      for (SccNetworkView.MachineEndpoint machine : view.machines()) {
         if (machine.alias() == null) {
            continue;
         }
         if (text.length() > 0) {
            text.append(' ');
         }
         text.append(machine.alias());
      }
      return text.toString();
   }

   /** Original {@code addReservedLine} (:894-902). */
   protected void addReservedLine(List<Component> lines, @Nullable StackKey key) {
      long reserved = this.reservedOf(key);
      if (reserved > 0L) {
         lines.add(Component.translatable("scc.gui.terminal.reserved", SccGui.num(reserved))
               .withStyle(ChatFormatting.GOLD));
      }
   }

   protected void invalidateList() {
      this.lastSignature = Long.MIN_VALUE;
      this.lastBuildMillis = 0L;
   }

   protected boolean isCraftable(StackKey key) {
      return this.orderKey(key) != null;
   }

   @Nullable
   protected StackKey orderKey(@Nullable StackKey key) {
      RecipeBook book = AnalysisManager.get().book();
      return book == null ? null : book.orderKeyFor(key);
   }

   public static void wantOrder(@Nullable StackKey key) {
      pendingOrder = key;
      pendingAt = Util.getMillis();
   }

   public static void orderHint(int itemId) {
      Item item = BuiltInRegistries.ITEM.byId(itemId);
      if (item != null) {
         StackKey key = StackKey.of(item);
         if (key != null) {
            if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen) {
               screen.openOrderFor(key);
            } else {
               wantOrder(key);
            }
         }
      }
   }

   private void takePendingOrder() {
      StackKey key = pendingOrder;
      pendingOrder = null;
      if (key != null && Util.getMillis() - pendingAt <= 2000L) {
         this.openOrder(key);
      }
   }

   /**
    * Orders the bucket for a fluid row.
    *
    * <p>The original sent a {@code FluidOrderPayload}
    * ({@code NetworkTerminalScreen.java:946-958}); that payload is not part of
    * the port, so the confirmed amount orders the matching bucket item instead.</p>
    */
   private void orderFluid(Fluid fluid) {
      StackKey bucket = bucketKey(fluid);
      if (bucket == null) {
         return;
      }
      ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
      if (id == null) {
         return;
      }
      this.orderDialog.open(bucket, this.width / 2, this.height / 2, this::stock, amount -> this.order(bucket, amount),
            this.terminalPos(), false);
   }

   @Nullable
   private static StackKey bucketKey(@Nullable Fluid fluid) {
      if (fluid == null) {
         return null;
      }
      // FluidBuckets.filledBucket is not part of the port; the bucket item is the same lookup.
      Item bucket = fluid.getBucket();
      return bucket == null || bucket == Items.AIR ? null : StackKey.of(bucket);
   }

   public void openOrderFor(StackKey key) {
      if (key == null) {
         return;
      }
      StackKey ordered = this.orderKey(key);
      if (SccLog.on()) {
         SccLog.info("order", "order window for " + RecipeUtil.nameOf(key)
               + (ordered == null ? " - no recipe under this key, opened as is"
               : (ordered == key ? "" : " - ordered as " + RecipeUtil.nameOf(ordered))));
      }
      this.openOrder(ordered != null ? ordered : key);
   }

   public void reopenOrder(StackKey key, long amount, boolean showPlan) {
      if (key == null) {
         return;
      }
      this.openOrder(key);
      if (amount > 0L) {
         this.orderDialog.presetAmount(amount);
      }
      if (showPlan) {
         this.orderDialog.showPlan();
      }
   }

   protected void openOrder(StackKey key) {
      this.orderDialog.open(key, this.width / 2, this.height / 2, this::stock,
            amount -> this.order(this.orderDialog.confirmedItem() != null ? this.orderDialog.confirmedItem() : key, amount),
            this.terminalPos());
   }

   private void order(StackKey key, int amount) {
      RecentOrdersClient.wish(key, amount);
      OrderClient.order(this.terminalPos(), key, amount, this.stock(), this.menu.containerId,
            this.orderDialog.confirmedPlan());
      SccConfig.get().noteOrder(key.encode());
   }

   private List<StackKey> recentOrders() {
      if (RecentOrdersClient.received() && !RecentOrdersClient.lines().isEmpty()) {
         if (this.serverRecentRevision != RecentOrdersClient.revision()) {
            this.serverRecentRevision = RecentOrdersClient.revision();
            ArrayList<StackKey> keys = new ArrayList<>();
            for (RecentOrdersClient.Line line : RecentOrdersClient.lines()) {
               keys.add(line.item());
            }
            this.serverRecent = List.copyOf(keys);
         }
         return this.serverRecent;
      }
      List<String> local = SccConfig.get().recentOrders;
      if (local == null) {
         return List.of();
      }
      int hash = local.hashCode();
      if (local != this.recentSource || hash != this.recentHash) {
         this.recentSource = local;
         this.recentHash = hash;
         ArrayList<StackKey> keys = new ArrayList<>(8);
         for (String encoded : local) {
            StackKey key = StackKey.decode(encoded);
            if (key != null) {
               keys.add(key);
            }
         }
         this.recentCache = List.copyOf(keys);
      }
      return this.recentCache;
   }

   protected int recentRows() {
      if (SccConfig.get().terminalRecentRow && !this.recentOrders().isEmpty()) {
         return this.gridRows() - this.pinRows() >= 2 ? 1 : 0;
      }
      return 0;
   }

   private int recentX() {
      return this.leftPos + 8;
   }

   private int recentY() {
      return this.topPos + 32;
   }

   private int recentShown() {
      return this.recentRows() > 0 ? Math.min(this.recentOrders().size(), this.cols()) : 0;
   }

   private boolean inRecentRow(double mouseX, double mouseY) {
      return this.recentRows() > 0
            && mouseY >= this.recentY()
            && mouseY < this.recentY() + 18
            && mouseX >= this.recentX()
            && mouseX < this.recentX() + this.cols() * 18;
   }

   private int recentAt(double mouseX, double mouseY) {
      if (!this.inRecentRow(mouseX, mouseY)) {
         return -1;
      }
      int index = (int) ((mouseX - this.recentX()) / 18.0);
      return index < this.recentShown() ? index : -1;
   }

   private void renderRecent(GuiGraphics graphics, int mouseX, int mouseY) {
      if (this.recentRows() <= 0) {
         return;
      }
      List<StackKey> orders = this.recentOrders();
      int shown = this.recentShown();
      int x = this.recentX();
      int y = this.recentY();
      SccGui.begin();
      for (int column = 0; column < this.cols(); column++) {
         SccGui.slot(graphics, x + column * 18, y);
      }
      SccGui.end(graphics);

      for (int index = 0; index < shown; index++) {
         graphics.renderItem(orders.get(index).display(), x + index * 18 + 1, y + 1);
      }

      graphics.pose().pushPose();
      graphics.pose().translate(0.0F, 0.0F, 260.0F);
      for (int index = 0; index < shown; index++) {
         int cell = x + index * 18;
         graphics.fill(cell + 1, y + 1, cell + 17, y + 2, SccGui.MUTED);
         if (mouseX >= cell && mouseX < cell + 18 && mouseY >= y && mouseY < y + 18) {
            graphics.fill(cell + 1, y + 1, cell + 17, y + 17, SccGui.GRID_HOVER);
         }
      }
      graphics.fill(x, y + 18 - 1, x + this.cols() * 18, y + 18, SccGui.WELL_HI);
      graphics.pose().popPose();
   }

   private boolean recentTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
      int index = this.recentAt(mouseX, mouseY);
      if (index < 0) {
         return false;
      }
      StackKey key = this.recentOrders().get(index);
      ArrayList<Component> lines = new ArrayList<>(3);
      lines.add(key.display().getHoverName());
      long amount = RecentOrdersClient.amountOf(key);
      if (amount > 0L) {
         lines.add(Component.translatable("scc.gui.recent.amount", SccGui.num(amount)).withStyle(ChatFormatting.AQUA));
         lines.add(Component.translatable("scc.gui.recent.shift").withStyle(ChatFormatting.GRAY));
      }
      lines.add(Component.translatable("scc.gui.terminal.recent.tip").withStyle(ChatFormatting.GRAY));
      lines.add(Component.translatable("scc.gui.terminal.recent.remove").withStyle(ChatFormatting.DARK_GRAY));
      SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
      return true;
   }

   private boolean recentClick(double mouseX, double mouseY, int button) {
      if (!this.inRecentRow(mouseX, mouseY)) {
         return false;
      }
      if (!this.menu.getCarried().isEmpty()) {
         // TerminalMenu.drainAction is not part of the port (original NetworkTerminalScreen.java:1153).
         this.send(button == 1 ? SccTerminalMenu.drainAction(hasShiftDown(), hasControlDown()) : 2000005);
         return true;
      }
      int index = this.recentAt(mouseX, mouseY);
      if (index < 0) {
         return true;
      }
      StackKey key = this.recentOrders().get(index);
      if (button == 1) {
         SccConfig.get().forgetOrder(key.encode());
         RecentOrdersClient.forget(key);
         return true;
      }
      this.reorder(key, RecentOrdersClient.amountOf(key), hasShiftDown());
      return true;
   }

   public SccTerminal.Handle addonHandle() {
      final SccNetworkTerminalScreen<T> screen = this;
      return new SccTerminal.Handle() {
         @Override
         public BlockPos terminalPos() {
            return screen.terminalPos();
         }

         @Override
         public Map<StackKey, Long> stock() {
            return screen.stock();
         }

         @Override
         public boolean order(StackKey item, long amount, boolean simulate) {
            if (simulate && screen.orderNow(item, amount)) {
               return true;
            }
            Minecraft.getInstance().setScreen(screen);
            screen.reorder(item, amount, false);
            return false;
         }

         @Override
         public boolean craftable(StackKey item) {
            return screen.isCraftable(item);
         }

         @Override
         public void back() {
            Minecraft.getInstance().setScreen(screen);
         }
      };
   }

   public boolean orderNow(StackKey item, long amount) {
      if (item != null && amount > 0L) {
         int count = (int) Math.max(1L, Math.min(CraftOrders.limit(item), amount));
         List<CraftStep> steps = OrderClient.planOnly(item, count, this.stock());
         if (steps == null) {
            return false;
         }
         RecentOrdersClient.wish(item, count);
         OrderClient.order(this.terminalPos(), item, count, this.stock(), this.menu.containerId,
               new OrderClient.Planned(item, count, steps, List.of()));
         SccConfig.get().noteOrder(item.encode());
         return true;
      }
      return false;
   }

   public void reorder(StackKey item, long amount, boolean orderNow) {
      if (item == null) {
         return;
      }
      if (orderNow && amount > 0L) {
         int count = (int) Math.max(1L, Math.min(CraftOrders.limit(item), amount));
         List<CraftStep> steps = OrderClient.planOnly(item, count, this.stock());
         if (steps != null) {
            RecentOrdersClient.wish(item, count);
            OrderClient.order(this.terminalPos(), item, count, this.stock(), this.menu.containerId,
                  new OrderClient.Planned(item, count, steps, List.of()));
            SccConfig.get().noteOrder(item.encode());
            return;
         }
      }
      this.openOrder(item);
      if (amount > 0L) {
         this.orderDialog.presetAmount(amount);
      }
   }

   @Override
   protected void containerTick() {
      super.containerTick();
      if (ClientBudget.screenAllow()) {
         long started = System.nanoTime();
         CraftSim.step(this.stock(), 1500000L);
         ClientBudget.screenSpent(System.nanoTime() - started);
      }
      if (!OrderBookClient.watches().isEmpty()) {
         OrderBookClient.refresh(this.terminalPos(), false);
      }
      if (this.headerNoticeTicks > 0 && --this.headerNoticeTicks == 0) {
         this.headerNotice = null;
      }
      // Port necessity: periodic snapshot refresh replaces the original live sync.
      // The craft-job summary rides the same 20-tick cadence (1/s, under the
      // server's 500 ms request throttle).
      if (++this.refreshTicks >= 20) {
         this.refreshTicks = 0;
         PlatformNetworkClient.requestTerminalSnapshot(this.terminalPos(), this.baseRevision());
         PlatformNetworkClient.requestCraftJobs(this.terminalPos());
      }
      JeiTransfer.Recipe recipe = JeiTransfer.take(this.menu.containerId);
      if (recipe != null && !recipe.mainOutput().isEmpty()) {
         this.openOrderFor(StackKey.of(recipe.mainOutput()));
      }
   }

   @Nullable
   protected String jobLine() {
      CraftJobSyncPayload.Summary job = this.activeJob();
      if (job == null) {
         return null;
      }
      SccCraftJobQueue.Status status = statusOf(job.status());
      String reason = jobReason(status);
      String line = Component.translatable("scc.gui.terminal.job",
            Math.min(job.completedSteps() + 1, job.stepCount()), job.stepCount(),
            Component.translatable("scc.msg.job.reason." + reason).getString()).getString();
      long queued = this.queuedJobs();
      if (queued > 0L) {
         line = line + "  " + Component.translatable("scc.gui.terminal.job.queued", queued).getString();
      }
      return line;
   }

   /** Bounded summaries of the latest craft jobs, sent by the server for this terminal. */
   private List<CraftJobSyncPayload.Summary> syncedJobs() {
      CraftJobSyncPayload payload = this.craftJobSync;
      return payload == null ? List.of() : payload.jobs();
   }

   @Nullable
   private CraftJobSyncPayload.Summary activeJob() {
      for (CraftJobSyncPayload.Summary job : this.syncedJobs()) {
         SccCraftJobQueue.Status status = statusOf(job.status());
         if (status != SccCraftJobQueue.Status.COMPLETED
               && status != SccCraftJobQueue.Status.CANCELLED
               && status != SccCraftJobQueue.Status.FAILED) {
            return job;
         }
      }
      return null;
   }

   private long queuedJobs() {
      long queued = 0L;
      for (CraftJobSyncPayload.Summary job : this.syncedJobs()) {
         SccCraftJobQueue.Status status = statusOf(job.status());
         if (status == SccCraftJobQueue.Status.PLANNED || status == SccCraftJobQueue.Status.READY) {
            queued++;
         }
      }
      return queued;
   }

   private static SccCraftJobQueue.Status statusOf(String status) {
      SccCraftJobQueue.Status parsed = SccCraftJobQueue.Status.from(status);
      return parsed == null ? SccCraftJobQueue.Status.FAILED : parsed;
   }

   private static String jobReason(SccCraftJobQueue.Status status) {
      return switch (status) {
         case WAITING_FOR_MATERIALS -> "missing";
         case WAITING_FOR_MACHINE -> "nomachine";
         case RUNNING -> "processing";
         default -> "start";
      };
   }

   /**
    * Job report consumed by {@link JobStrip#update(String)} and {@link PinRow}.
    *
    * <p>The original read {@code TerminalBlockEntity.jobReport()} (a server-built
    * text); the port consumes the bounded {@link CraftJobSyncPayload} summary,
    * so the same grammar is rebuilt here. The summary carries no per-step
    * craft/done counters, so {@code step} lines (and their within-step progress
    * fraction) are omitted and the bars stop at step granularity.</p>
    */
   private String jobReport() {
      long now = Util.getMillis();
      CraftJobSyncPayload payload = this.craftJobSync;
      if (payload == this.jobReportFrom && now - this.jobReportAt < JOB_REPORT_MS) {
         return this.jobReportCache;
      }
      this.jobReportFrom = payload;
      this.jobReportAt = now;
      this.jobReportCache = buildJobReport(payload);
      return this.jobReportCache;
   }

   private static String buildJobReport(@Nullable CraftJobSyncPayload payload) {
      if (payload == null) {
         return "";
      }
      StringBuilder report = new StringBuilder(256);
      for (CraftJobSyncPayload.Summary job : payload.jobs()) {
         SccCraftJobQueue.Status status = statusOf(job.status());
         if (status == SccCraftJobQueue.Status.COMPLETED
               || status == SccCraftJobQueue.Status.CANCELLED
               || status == SccCraftJobQueue.Status.FAILED) {
            report.append("end|").append(job.display()).append('|').append(job.amount()).append('|')
                  .append(status == SccCraftJobQueue.Status.COMPLETED ? 1 : 0).append('|')
                  .append(status.key()).append('\n');
         }
      }
      for (CraftJobSyncPayload.Summary job : payload.jobs()) {
         SccCraftJobQueue.Status status = statusOf(job.status());
         if (status != SccCraftJobQueue.Status.WAITING_FOR_MATERIALS
               && status != SccCraftJobQueue.Status.WAITING_FOR_MACHINE
               && status != SccCraftJobQueue.Status.RUNNING) {
            continue;
         }
         report.append("job|").append(job.display()).append('|').append(job.amount()).append('|')
               .append(Math.min(job.completedSteps() + 1, job.stepCount())).append('|')
               .append(job.stepCount()).append('|').append(jobReason(status)).append('\n');
      }
      for (CraftJobSyncPayload.Summary job : payload.jobs()) {
         SccCraftJobQueue.Status status = statusOf(job.status());
         if (status == SccCraftJobQueue.Status.PLANNED || status == SccCraftJobQueue.Status.READY) {
            report.append("q|").append(job.display()).append('|').append(job.amount()).append('\n');
         }
      }
      return report.toString();
   }

   protected void renderJobLine(GuiGraphics graphics) {
      String line = this.jobLine();
      if (line == null) {
         return;
      }
      CraftJobSyncPayload.Summary job = this.activeJob();
      String state = job == null ? "" : jobReason(statusOf(job.status()));
      int color = BAD_STATUS.contains(state) ? SccGui.BAD : SccGui.GOOD;
      int reserve = this.headerNoticeWidth() + this.sourceReserve();
      String clipped = this.font.plainSubstrByWidth(line, this.jobLineRoom(reserve));
      graphics.drawString(this.font, clipped,
            this.leftPos + this.imageWidth - 6 - 17 - reserve - this.font.width(clipped),
            this.topPos + 4, color, false);
   }

   private int jobLineRoom(int reserved) {
      int title = this.titleLabelX + this.font.width(this.canonicalTitle()) + 10;
      return Math.max(0, this.imageWidth - title - reserved - 17);
   }

   protected void renderStepBar(GuiGraphics graphics) {
      String line = this.jobStrip.stepLine();
      if (line == null) {
         return;
      }
      int color = this.jobStrip.stepColor();
      int height = 14;
      int y = this.topPos - height - 2;
      int x = this.leftPos;
      int width = this.imageWidth;
      if (y >= 2) {
         SccGui.panel(graphics, x, y, width, height, SccGui.PANEL);
         graphics.fill(x + 1, y + 1, x + 2, y + height - 1, color);
         int textX = x + 5;
         StackKey icon = this.jobStrip.stepIcon();
         if (icon != null) {
            graphics.pose().pushPose();
            graphics.pose().scale(0.75F, 0.75F, 1.0F);
            graphics.renderItem(icon.display(), (int) ((x + 4) / 0.75F), (int) ((y + 3) / 0.75F));
            graphics.pose().popPose();
            textX = x + 18;
         }
         String text = this.font.plainSubstrByWidth(line, x + width - 4 - textX);
         graphics.drawString(this.font, text, textX, y + 3, color, false);
      }
   }

   public int sccPanelLeft() {
      return 14 + (this.jobStrip.isEmpty() ? 0 : 58);
   }

   public int sccPanelRight() {
      return 0;
   }

   @Override
   public List<Rect2i> sccExtraAreas() {
      ArrayList<Rect2i> areas = new ArrayList<>(4);
      if (this.orderDialog.isOpen()) {
         areas.add(new Rect2i(this.orderDialog.left(), this.orderDialog.top(),
               this.orderDialog.widthNow(), this.orderDialog.heightNow()));
         if (this.orderDialog.treeOpen()) {
            areas.add(new Rect2i(this.orderDialog.treeLeft(), this.orderDialog.treeTop(), 320, 218));
         }
      }
      if (this.jobsPanel.isOpen()) {
         areas.add(new Rect2i(0, 0, this.width, this.height));
      }
      Rect2i menu = this.bar.menuArea();
      if (menu != null) {
         areas.add(menu);
      }
      return areas;
   }

   protected int stripY() {
      return this.topPos + 32;
   }

   @Override
   protected int leftGutter() {
      return 72;
   }

   protected int pinRows() {
      return !this.pinRow.isEmpty() && this.gridRows() >= 3 ? 1 : 0;
   }

   protected int listY() {
      return this.topPos + 32 + (this.recentRows() + this.pinRows()) * 18;
   }

   protected int listRows() {
      return Math.max(1, this.gridRows() - this.pinRows() - this.recentRows());
   }

   protected void togglePin(StackKey key) {
      if (key != null) {
         boolean pinned = this.pinRow.toggle(key);
         SccNotice.show(key.display(), Component.translatable(
            pinned ? "scc.msg.pin.on" : "scc.msg.pin.off", RecipeUtil.nameOf(key)), pinned);
      }
   }

   protected boolean handlePinClick(double mouseX, double mouseY, int button) {
      if (this.pinRows() <= 0) {
         return false;
      }
      int index = this.pinRow.at(mouseX, mouseY);
      if (index < 0) {
         return false;
      }
      StackKey key = this.pinRow.itemAt(index);
      if (key == null) {
         return true;
      }
      if (!this.menu.getCarried().isEmpty()) {
         // TerminalMenu.drainAction is not part of the port (original NetworkTerminalScreen.java:1422).
         this.send(button == 1 ? SccTerminalMenu.drainAction(hasShiftDown(), hasControlDown()) : 2000005);
         return true;
      }
      if (button == 1) {
         if (hasShiftDown()) {
            this.togglePin(key);
         } else {
            this.pinRow.release(index);
         }
         return true;
      }
      if (button == 2) {
         StackKey ordered = this.orderKey(key);
         if (ordered != null) {
            this.openOrder(ordered);
         }
         return true;
      }
      long amount = this.stock().getOrDefault(key, 0L);
      if (amount <= 0L) {
         this.openOrder(key);
      } else {
         this.sendItem(key, hasShiftDown() ? 1 : 0, 0);
      }
      return true;
   }

   @Override
   public void removed() {
      if (this.search != null) {
         this.search.remember();
      }
      if (lastOpen == this) {
         lastOpen = null;
      }
      super.removed();
   }

   /** Drops the retained terminal screen on disconnect. */
   public static void resetLastOpen() {
      lastOpen = null;
   }

   @Override
   public void onClose() {
      if (this.rememberSearch) {
         SccConfig.get().lastSearch = this.query;
         SccConfig.save();
      }
      this.jobsPanel.close();
      this.jobStrip.closed();
      SccSoundGate.ui(SccSounds.TERMINAL_CLOSE, 0.5F, 1.0F);
      super.onClose();
   }

   /**
    * Takes or stores items for the storage grid, pin row, job strip and recent
    * row.
    *
    * <p>The original sent {@code TerminalItemPayload} with a cursor mode
    * ({@code NetworkTerminalScreen.java:1472-1476}); that payload is not part of
    * the port. Modes are mapped onto the port's inventory requests: taking uses
    * {@link PlatformNetworkClient#withdrawItem}, storing uses
    * {@link PlatformNetworkClient#depositHeldItem}. {@code amount} is the slot
    * index for the wheel modes in the original and is only kept for the store
    * mode here.</p>
    */
   protected void sendItem(@Nullable StackKey key, int mode, int amount) {
      if (key == null) {
         return;
      }
      int maxStack = Math.max(1, key.display().getMaxStackSize());
      if (mode == 21) {
         PlatformNetworkClient.depositHeldItem(this.terminalPos(), 0);
         return;
      }
      int count = switch (mode) {
         case 1 -> maxStack;
         case 6 -> Math.max(1, maxStack / 2);
         default -> 1;
      };
      PlatformNetworkClient.withdrawItem(this.terminalPos(), key.encode(), 0, count);
   }

   protected void toggleBlocked(StackKey key) {
      boolean blocked = toggleBlockedItem(key.item());
      AnalysisManager.get().markDirty();
      this.buildTabs();
      SccLog.warn("locked", RecipeUtil.nameOf(key) + (blocked ? " locked by hand" : " released again"));
      SccNotice.show(key.display(), Component.translatable(
         blocked ? "scc.msg.blocked.on" : "scc.msg.blocked.off", RecipeUtil.nameOf(key)), !blocked);
   }

   protected void explainItem(StackKey key) {
      if (this.minecraft != null) {
         String name = RecipeUtil.nameOf(key);
         SccLog.block("request", "report on " + name, CraftSim.diagnose(key, this.stock()));
         ReportScreen.open(this, key, this.stock());
      }
   }

   protected static Component fluidName(Fluid fluid) {
      try {
         Item bucket = fluid.getBucket();
         if (bucket != null && bucket != Items.AIR) {
            return new ItemStack(bucket).getHoverName();
         }
      } catch (Throwable ignored) {
      }
      ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
      return Component.literal(id == null ? "?" : id.toString());
   }

   /** Original {@code sendFillCarried} (:1507-1530) is omitted: FluidBuckets cannot fill in the port. */

   /**
    * Fluid container interaction.
    *
    * <p>The original sent {@code TerminalItemPayload} modes 4/5
    * ({@code NetworkTerminalScreen.java:1532-1539}); the port's equivalent is the
    * fluid-container request handled by {@link PlatformNetworkClient}.</p>
    */
   protected void sendFluid(Fluid fluid, boolean shift) {
      if (fluid != null) {
         PlatformNetworkClient.interactFluidContainer(this.terminalPos(), 0);
      }
   }

   protected void send(int action) {
      // The stop tab and the jobs panel share this id; ignore repeats until a job is synced again.
      if (action == 2000008 && this.activeJob() == null && this.queuedJobs() == 0) {
         return;
      }
      if (this.minecraft != null && this.minecraft.gameMode != null) {
         this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, action);
      }
      if (action == 2000005 || action == 2000014) {
         CraftSim.sweepSoon();
      }
   }

   private void syncJei() {
      if (jeiSync && RecipeViewers.searchSync()) {
         RecipeViewers.setFilterText(this.query);
      }
   }

   protected void renderCommon(GuiGraphics graphics, int mouseX, int mouseY) {
      this.lastMouseX = mouseX;
      this.lastMouseY = mouseY;
      this.renderGrip(graphics, mouseX, mouseY);
      SccTerminalBlockEntity terminal = this.terminal();
      boolean hasJob = this.activeJob() != null || this.queuedJobs() > 0;
      if (hasJob != this.stopTabShown) {
         this.stopTabShown = hasJob;
         this.buildTabs();
      }
      this.jobStrip.update(this.jobReport());
      this.stock();
      this.pinRow.cols(this.cols());
      this.pinRow.update(this.jobReport());
      this.jobStrip.render(graphics, this.font, this.leftPos - 14 - 58, this.stripY(), mouseX, mouseY);
      this.renderJobLine(graphics);
      this.renderStepBar(graphics);
      if (this.jobsPanel.isOpen() && this.minecraft != null) {
         this.jobsPanel.refresh(this.minecraft.level, this.terminalPos());
      }

      SccButton.renderAll(this.tabs, graphics, this.font, mouseX, mouseY);
      this.renderSource(graphics, mouseX, mouseY);
      this.search.renderInto(graphics, this.font, this.leftPos + 8, this.topPos + 16,
            this.searchFieldW(), 15, Component.translatable("scc.gui.terminal.search").getString());
      this.renderWorldSearch(graphics, mouseX, mouseY);
      this.renderFilterButton(graphics, mouseX, mouseY);
      this.renderNoNetwork(graphics, terminal);
   }

   private void renderSource(GuiGraphics graphics, int mouseX, int mouseY) {
      this.sourceTip = null;
      String text = this.sourceText();
      if (text != null) {
         int width = this.font.width(text);
         int x = this.leftPos + this.imageWidth - 6 - 17 - width;
         int y = this.topPos + 4;
         graphics.drawString(this.font, text, x, y, SOURCE_COLOR, false);
         int swatch = SccGui.sourceSwatch(graphics, x - 10, y - 1, 8) ? SOURCE_SWATCH : 0;
         if (mouseX >= x - swatch && mouseX < x + width && mouseY >= y - 1 && mouseY < y + 9) {
            // Source capacity is not carried by the snapshot; "?" is the unknown max.
            this.sourceTip = Component.translatable("scc.gui.terminal.source.tip",
                  SccGui.num(this.cachedAmountOf(TerminalSnapshotPayload.KIND_SOURCE)), "?");
         }
      }
   }

   @Nullable
   private String sourceText() {
      long amount = this.cachedAmountOf(TerminalSnapshotPayload.KIND_SOURCE);
      if (amount <= 0L) {
         return null;
      }
      String text = Component.translatable("scc.gui.terminal.source", SccGui.shortNumber(amount)).getString();
      String job = this.jobLine();
      if (job == null) {
         return text;
      }
      String warning = this.headerNoticeText();
      int reserve = (warning == null ? 0 : this.font.width(warning) + 6)
            + this.font.width(text) + 6 + swatchWidth();
      return this.jobLineRoom(reserve) >= this.font.width(job) ? text : null;
   }

   private int sourceReserve() {
      String text = this.sourceText();
      return text == null ? 0 : this.font.width(text) + 6 + swatchWidth();
   }

   private static int swatchWidth() {
      return SccGui.sourceSprite() != null ? 10 : 0;
   }

   private void renderNoNetwork(GuiGraphics graphics, @Nullable SccTerminalBlockEntity terminal) {
      // A snapshot without a local block entity is a working wireless terminal,
      // so the message only appears when neither source has answered.
      if (terminal == null && this.snapshot == null && Util.getMillis() - this.openedAt >= 500L) {
         String text = Component.translatable("scc.gui.terminal.nonetwork").getString();
         int x = this.leftPos + 8 + (this.cols() * 18 - this.font.width(text)) / 2;
         int y = this.listY() + this.listRows() * 18 / 2 - 4;
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 220.0F);
         graphics.drawString(this.font, text, x, y, SccGui.MUTED, false);
         graphics.pose().popPose();
      }
   }

   protected ItemStack renderGrid(GuiGraphics graphics, int mouseX, int mouseY) {
      this.renderRecent(graphics, mouseX, mouseY);
      if (this.pinRows() > 0) {
         this.pinRow.cols(this.cols());
         this.pinRow.render(graphics, this.font, this.leftPos + 8,
               this.topPos + 32 + this.recentRows() * 18, mouseX, mouseY, this.stock());
      }

      ItemStack hovered = SccGui.renderItemGrid(
            graphics,
            this.font,
            this.visible,
            this.leftPos + 8,
            this.listY(),
            this.cols(),
            this.listRows(),
            this.scroll,
            mouseX,
            mouseY,
            true,
            SccConfig.get().showReservedSeparately ? this.reservedMap() : null);
      String progress = this.searchProgress();
      // A snapshot without a local block entity is a working wireless terminal.
      if (this.visible.isEmpty() && (this.terminal() != null || this.snapshot != null)) {
         String text = progress != null
               ? progress
               : (TerminalFilters.any()
                     ? Component.translatable("scc.gui.terminal.empty.filter", TerminalFilters.summary()).getString()
                     : (category != TerminalCategory.ALL
                           ? Component.translatable("scc.gui.terminal.empty.category", category.label()).getString()
                           : (!this.query.isBlank()
                                 ? Component.translatable("scc.gui.terminal.empty.search").getString()
                                 : Component.translatable("scc.gui.terminal.empty.storage").getString())));
         int wrapWidth = this.cols() * 18 - 8;
         boolean plain = progress == null && !TerminalFilters.any()
               && category == TerminalCategory.ALL && this.query.isBlank();
         int gridX = this.leftPos + 8;
         int gridY = this.listY();
         int gridW = this.cols() * 18;
         int gridH = this.listRows() * 18;
         if (plain && gridH >= 90) {
            graphics.fill(gridX, gridY, gridX + gridW, gridY + gridH, SccGui.PLATE_BG);
            SccGui.outline(graphics, gridX, gridY, gridW, gridH, SccGui.BORDER);
            StarFx.emptyState(graphics, this.font, gridX, gridY, gridW, gridH, text, 6277624);
         }
         List<FormattedCharSequence> lines = this.font.split(Component.literal(text), wrapWidth);
         int lineCount = plain && gridH >= 90 ? -1 : lines.size();
         if (lineCount >= 0) {
            int textY = gridY + (gridH - lineCount * 10) / 2;
            int widest = 0;
            for (FormattedCharSequence line : lines) {
               widest = Math.max(widest, this.font.width(line));
            }
            int centerX = gridX + gridW / 2;
            graphics.fill(centerX - widest / 2 - 4, textY - 4, centerX + widest / 2 + 4,
                  textY + lineCount * 10 + 2, SccGui.PLATE_BG);
            SccGui.outline(graphics, centerX - widest / 2 - 4, textY - 4, widest + 8,
                  lineCount * 10 + 6, SccGui.BORDER);
            for (FormattedCharSequence line : lines) {
               graphics.drawString(this.font, line,
                     gridX + (gridW - this.font.width(line)) / 2, textY,
                     SccGui.MUTED, false);
               textY += 10;
            }
         }
      }

      if (progress != null && !this.visible.isEmpty()) {
         int boxWidth = Math.min(this.cols() * 18 - 4, this.font.width(progress) + 8);
         int boxX = this.leftPos + 8 + (this.cols() * 18 - boxWidth) / 2;
         int boxY = this.listY() + this.listRows() * 18 - 14;
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 250.0F);
         graphics.fill(boxX, boxY, boxX + boxWidth, boxY + 12, SccGui.PLATE_BG);
         SccGui.outline(graphics, boxX, boxY, boxWidth, 12, SccGui.BORDER);
         graphics.drawString(this.font, this.font.plainSubstrByWidth(progress, boxWidth - 8),
               boxX + 4, boxY + 2, SccGui.MUTED, false);
         graphics.pose().popPose();
      }

      SccGui.verticalScrollbar(graphics, this.leftPos + 8 + this.cols() * 18 + 2, this.listY(),
            this.listRows() * 18, this.visible.size(), this.cols(), this.listRows(), this.scroll);
      return hovered;
   }

   protected boolean renderCommonTooltips(GuiGraphics graphics, int mouseX, int mouseY, ItemStack hovered) {
      if (this.holeDialog.isOpen()) {
         this.holeDialog.render(graphics, this.font, mouseX, mouseY);
         return true;
      }
      if (this.bar.isOpen()) {
         this.bar.renderMenu(graphics, mouseX, mouseY);
         return true;
      }
      if (this.categoryMenu.isOpen()) {
         this.categoryMenu.render(graphics, this.font, mouseX, mouseY);
         return true;
      }
      if (this.filterMenu.isOpen()) {
         this.filterMenu.render(graphics, this.font, mouseX, mouseY);
         return true;
      }
      if (this.jobsPanel.isOpen()) {
         this.jobsPanel.render(graphics, this.font, mouseX, mouseY);
         return true;
      }
      if (this.orderDialog.isOpen()) {
         this.orderDialog.render(graphics, this.font, mouseX, mouseY);
         return true;
      }
      if (this.sourceTip != null) {
         graphics.renderTooltip(this.font, this.sourceTip, mouseX, mouseY);
         return true;
      }
      if (this.storageWarnTip(graphics, mouseX, mouseY)) {
         return true;
      }
      if (this.overGrip(mouseX, mouseY)) {
         SccGui.tooltip(graphics, this.font, Component.translatable("scc.gui.terminal.resize.tip"), mouseX, mouseY);
         return true;
      }
      if (this.jobStrip.tooltip(graphics, this.font, mouseX, mouseY)) {
         return true;
      }
      if (this.pinRows() > 0 && this.pinRow.tooltip(graphics, this.font, mouseX, mouseY, this.stock())) {
         return true;
      }
      if (this.recentTooltip(graphics, mouseX, mouseY)) {
         return true;
      }
      if (this.bar.tooltip(graphics, mouseX, mouseY)) {
         return true;
      }
      if (SccButton.renderTooltips(List.of(this.worldSearch, this.filterButton), graphics, this.font, mouseX, mouseY)) {
         return true;
      }
      if (mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 8 + this.searchW()
            && mouseY >= this.topPos + 16 && mouseY < this.topPos + 16 + 15) {
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.terminal.search.tip").withStyle(ChatFormatting.AQUA));
         for (int index = 1; index <= 8; index++) {
            lines.add(Component.translatable("scc.gui.terminal.search.tip" + index).withStyle(ChatFormatting.GRAY));
         }
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }

      int index = SccGui.gridIndexAt(mouseX, mouseY, this.leftPos + 8, this.listY(),
            this.cols(), this.listRows(), this.scroll);
      if (index < 0 || index >= this.visible.size()) {
         if (!hovered.isEmpty()) {
            ArrayList<Component> lines = new ArrayList<>(SccGui.itemTooltip(this.minecraft, hovered));
            this.addReservedLine(lines, StackKey.of(hovered));
            this.addPinLine(lines, StackKey.of(hovered));
            this.addBlockedLines(lines, StackKey.of(hovered));
            if (this.isCraftable(StackKey.of(hovered))) {
               lines.add(Component.translatable("scc.gui.terminal.order.middle").withStyle(ChatFormatting.AQUA));
               lines.add(Component.translatable("scc.gui.terminal.why.tip").withStyle(ChatFormatting.DARK_GRAY));
            }
            SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            return true;
         }
         return false;
      }

      TerminalSnapshotPayload.Entry entry = this.visible.get(index);
      if (entry.kind() == TerminalSnapshotPayload.KIND_SOURCE) {
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.terminal.source.row").withStyle(ChatFormatting.LIGHT_PURPLE));
         // Source capacity is not carried by the snapshot; "?" is the unknown max.
         lines.add(Component.translatable("scc.gui.terminal.source.tip", SccGui.num(entry.count()), "?")
               .withStyle(ChatFormatting.GRAY));
         // ArsSourceJars hint is not part of the port.
         lines.add(Component.translatable("scc.gui.terminal.source.use").withStyle(ChatFormatting.AQUA));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(Component.translatable("scc.gui.terminal.souls.row").withStyle(ChatFormatting.DARK_AQUA));
         // Soul capacity is not carried by the snapshot; "?" is the unknown max.
         lines.add(Component.translatable("scc.gui.terminal.souls.tip", SccGui.num(entry.count()), "?")
               .withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.terminal.souls.use").withStyle(ChatFormatting.AQUA));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(Component.literal(TerminalList.chemicalName(TerminalList.chemicalId(entry))).withStyle(ChatFormatting.WHITE));
         lines.add(Component.translatable("scc.gui.terminal.chemical.amount",
               SccGui.num(entry.count()), chemicalBuckets(entry.count())).withStyle(ChatFormatting.GRAY));
         lines.add(Component.literal(TerminalList.chemicalId(entry)).withStyle(ChatFormatting.DARK_GRAY));
         lines.add(Component.translatable("scc.gui.terminal.chemical.tip").withStyle(ChatFormatting.AQUA));
         lines.add(Component.translatable("scc.gui.terminal.fluid.tank").withStyle(ChatFormatting.GRAY));
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
         Fluid fluid = fluidOf(entry);
         ArrayList<Component> lines = new ArrayList<>();
         lines.add(fluid == null ? Component.literal(entry.label()) : fluidName(fluid));
         lines.add(Component.literal(SccGui.num(entry.count()) + " mB  ("
               + SccGui.num(entry.count() / 1000L) + " x bucket)").withStyle(ChatFormatting.GRAY));
         lines.add(Component.translatable("scc.gui.terminal.fluid.tip").withStyle(ChatFormatting.AQUA));
         lines.add(Component.translatable("scc.gui.terminal.fluid.tank").withStyle(ChatFormatting.GRAY));
         if (bucketKey(fluid) != null) {
            lines.add(Component.translatable("scc.gui.terminal.fluid.order").withStyle(ChatFormatting.GREEN));
         }
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }

      StackKey key = TerminalList.keyOf(entry);
      if (entry.count() <= 0L) {
         ItemStack display = entry.display();
         ArrayList<Component> lines = new ArrayList<>(SccGui.itemTooltip(this.minecraft, display));
         VillagerTrades.Offer offer = key == null ? null : TradeBook.offerFor(key);
         if (offer != null) {
            lines.add(Component.translatable("scc.gui.terminal.trade.tip").withStyle(ChatFormatting.GREEN));
            lines.add(Component.literal("  " + offer.countA() + "x " + RecipeUtil.nameOf(offer.costA())
                  + (offer.costB() != null && offer.countB() > 0 ? "  +  " + offer.countB() + "x " + RecipeUtil.nameOf(offer.costB()) : ""))
                  .withStyle(ChatFormatting.GRAY));
            if (offer.needsCycle()) {
               lines.add(Component.translatable("scc.gui.terminal.trade.cycle").withStyle(ChatFormatting.YELLOW));
            }
         }
         if (offer == null) {
            this.addBuildableLine(lines, key);
         }
         this.addWhyLines(lines, key);
         this.addActions(lines, key, true);
         SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
         return true;
      }

      ArrayList<Component> lines = new ArrayList<>(SccGui.itemTooltip(this.minecraft, entry.display()));
      String amount = SccGui.num(entry.count());
      String stacks = SccGui.stacks(key == null ? StackKey.of(entry.display()) : key, entry.count());
      long reserved = SccConfig.get().showReservedSeparately ? this.reservedOf(key) : 0L;
      if (reserved > 0L) {
         long left = Math.max(0L, entry.count() - reserved);
         lines.add(1, Component.translatable("scc.gui.terminal.stock.total",
               amount + (stacks.isEmpty() ? "" : "  (" + stacks + ")")).withStyle(ChatFormatting.GRAY));
         lines.add(2, Component.translatable("scc.gui.terminal.stock.reserved", SccGui.num(reserved))
               .withStyle(ChatFormatting.GOLD));
         lines.add(3, left > 0L
               ? Component.translatable("scc.gui.terminal.stock.free", SccGui.num(left)).withStyle(ChatFormatting.GREEN)
               : Component.translatable("scc.gui.terminal.stock.none").withStyle(ChatFormatting.RED));
         lines.add(4, Component.translatable("scc.gui.terminal.stock.locked").withStyle(ChatFormatting.DARK_GRAY));
      } else {
         lines.add(1, Component.literal(amount + (stacks.isEmpty() ? "" : "  (" + stacks + ")")).withStyle(ChatFormatting.GRAY));
         this.addReservedLine(lines, key);
      }
      this.addPinLine(lines, key);
      this.addBlockedLines(lines, key);
      lines.add(Component.translatable("scc.gui.terminal.locate.tip").withStyle(ChatFormatting.DARK_GRAY));
      if (this.isCraftable(key)) {
         lines.add(Component.translatable("scc.gui.terminal.order.middle").withStyle(ChatFormatting.AQUA));
         lines.add(Component.translatable("scc.gui.terminal.why.tip").withStyle(ChatFormatting.DARK_GRAY));
      }
      StockChart.tooltip(graphics, this.font, lines, key, mouseX, mouseY);
      return true;
   }

   private boolean tipReady(StackKey key) {
      long now = Util.getMillis();
      if (key != this.tipFor) {
         this.tipFor = key;
         this.tipSince = now;
         this.maxPhase = 0;
         this.maxLow = 0L;
         this.maxHigh = 0L;
         this.maxTries = 0;
         this.whyDone = false;
         this.whyTries = 0;
         this.whyCache = List.of();
         return false;
      }
      if (now - this.tipSince < TIP_HOVER_MILLIS) {
         return false;
      }
      if (this.maxPhase == 3 && this.whyDone) {
         return true;
      }

      long started = System.nanoTime();
      try {
         Map<StackKey, Long> stock = this.stock();
         while (System.nanoTime() - started < TIP_FRAME_NANOS && (this.maxPhase != 3 || !this.whyDone)) {
            if (this.maxPhase != 3) {
               this.stepMax(key, stock);
            } else {
               this.stepWhy(key, stock);
            }
         }
      } catch (Throwable error) {
         this.maxPhase = 3;
         this.whyDone = true;
      }
      ClientBudget.noteCraft(System.nanoTime() - started);
      return this.maxPhase == 3 && this.whyDone;
   }

   private void stepMax(StackKey key, Map<StackKey, Long> stock) {
      long amount = switch (this.maxPhase) {
         case 0 -> 1L;
         case 1 -> Math.min(9999L, this.maxLow * 2L);
         default -> this.maxLow + (this.maxHigh - this.maxLow + 1L) / 2L;
      };
      Boolean fits = CraftSim.fitsWithin(key, amount, stock, TIP_LADDER[Math.min(this.maxTries, TIP_LADDER.length - 1)]);
      if (fits == null) {
         if (++this.maxTries >= TIP_LADDER.length) {
            this.maxPhase = 3;
         }
      } else {
         this.maxTries = 0;
         switch (this.maxPhase) {
            case 0:
               if (!fits) {
                  this.maxPhase = 3;
               } else {
                  this.maxLow = 1L;
                  this.maxPhase = 1;
               }
               break;
            case 1:
               if (fits) {
                  this.maxLow = amount;
                  if (this.maxLow >= 9999L) {
                     this.maxPhase = 3;
                  }
               } else {
                  this.maxHigh = amount - 1L;
                  this.maxPhase = this.maxLow >= this.maxHigh ? 3 : 2;
               }
               break;
            default:
               if (fits) {
                  this.maxLow = amount;
               } else {
                  this.maxHigh = amount - 1L;
               }
               if (this.maxLow >= this.maxHigh) {
                  this.maxPhase = 3;
               }
         }
      }
   }

   private void stepWhy(StackKey key, Map<StackKey, Long> stock) {
      CraftSim.Result result = CraftSim.reviewWithin(key, 1L, stock,
            TIP_LADDER[Math.min(this.whyTries, TIP_LADDER.length - 1)]);
      if (result == null) {
         if (++this.whyTries >= TIP_LADDER.length) {
            this.whyCache = List.of(Component.translatable("scc.gui.terminal.why.complex").withStyle(ChatFormatting.GOLD));
            this.whyDone = true;
         }
      } else {
         this.whyCache = this.buildWhyLines(result);
         this.whyDone = true;
      }
   }

   private void addBuildableLine(List<Component> lines, @Nullable StackKey key) {
      if (key == null) {
         return;
      }
      boolean ready = this.tipReady(key);
      this.tipTouched = true;
      if (!ready && Util.getMillis() - this.tipSince >= TIP_HOVER_MILLIS) {
         lines.add(Math.min(1, lines.size()), Component.translatable("scc.gui.order.preview.wait").withStyle(ChatFormatting.DARK_GRAY));
      } else if (this.maxPhase == 3 && this.maxLow > 0L) {
         lines.add(Math.min(1, lines.size()),
               Component.translatable("scc.gui.terminal.buildable", SccGui.num(this.maxLow)).withStyle(ChatFormatting.GREEN));
      }
   }

   protected void addWhyLines(List<Component> lines, @Nullable StackKey key) {
      if (key == null) {
         return;
      }
      if (!this.tipTouched) {
         this.tipReady(key);
      }
      this.tipTouched = false;
      if (this.whyDone && !this.whyCache.isEmpty()) {
         lines.add(Component.empty());
         lines.addAll(this.whyCache);
      }
   }

   protected void addActions(List<Component> lines, @Nullable StackKey key, boolean order) {
      lines.add(Component.empty());
      if (order) {
         lines.add(Component.translatable("scc.gui.terminal.order.tip").withStyle(ChatFormatting.AQUA));
         if (TerminalList.isFamilyRow(key)) {
            lines.add(Component.translatable("scc.gui.terminal.tiers.tip").withStyle(ChatFormatting.AQUA));
         }
      }
      lines.add(Component.translatable("scc.gui.terminal.why.tip").withStyle(ChatFormatting.DARK_GRAY));
      lines.add(Component.translatable("scc.gui.terminal.hide.tip").withStyle(ChatFormatting.DARK_GRAY));
      this.addPinLine(lines, key);
      this.addBlockedLines(lines, key);
   }

   protected void addPinLine(List<Component> lines, @Nullable StackKey key) {
      if (key != null) {
         lines.add(Component.translatable(this.pinRow.isPinned(key) ? "scc.gui.pin.tip.off" : "scc.gui.pin.tip")
               .withStyle(ChatFormatting.DARK_GRAY));
      }
   }

   private List<Component> buildWhyLines(CraftSim.Result result) {
      ArrayList<Component> lines = new ArrayList<>();
      try {
         if (result.isOk()) {
            return List.of();
         }
         if (result.truncated()) {
            lines.add(Component.translatable("scc.gui.terminal.why.complex").withStyle(ChatFormatting.GOLD));
            return List.copyOf(lines);
         }
         if (result.needsMachine()) {
            List<Component> machineLines = CraftSim.machineLines(result, 2);
            for (Component line : machineLines) {
               lines.add(line.copy().withStyle(ChatFormatting.GOLD));
            }
            if (!machineLines.isEmpty() && result.machines().keySet().containsAll(result.missing().keySet())) {
               return List.copyOf(lines);
            }
         }
         for (Component line : CraftSim.seedLines(result, 1)) {
            lines.add(line.copy().withStyle(ChatFormatting.GOLD));
         }
         if (result.missing().size() == 1) {
            Entry<StackKey, Long> only = result.missing().entrySet().iterator().next();
            lines.add(Component.translatable("scc.gui.terminal.why.one", only.getValue(), RecipeUtil.nameOf(only.getKey()))
                  .withStyle(ChatFormatting.GOLD));
            return List.copyOf(lines);
         }
         lines.add(Component.translatable("scc.gui.terminal.why.head").withStyle(ChatFormatting.GOLD));
         int shown = 0;
         for (Entry<StackKey, Long> missing : result.missing().entrySet()) {
            if (shown++ >= 3) {
               lines.add(Component.literal("  ")
                     .append(Component.translatable("scc.gui.order.missing.more", result.missing().size() - 3))
                     .withStyle(ChatFormatting.DARK_GRAY));
               break;
            }
            lines.add(Component.literal("  \u2022 " + missing.getValue() + "x " + RecipeUtil.nameOf(missing.getKey()))
                  .withStyle(ChatFormatting.RED));
         }
      } catch (Throwable ignored) {
      }
      return List.copyOf(lines);
   }

   protected void addBlockedLines(List<Component> lines, @Nullable StackKey key) {
      if (key == null) {
         return;
      }
      if (isBlockedByHand(key.item())) {
         lines.add(Component.translatable("scc.gui.terminal.blocked").withStyle(ChatFormatting.GOLD));
         lines.add(Component.translatable("scc.gui.terminal.blocked.off").withStyle(ChatFormatting.DARK_GRAY));
      } else {
         lines.add(Component.translatable("scc.gui.terminal.blocked.on").withStyle(ChatFormatting.DARK_GRAY));
      }
   }

   @Override
   protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
      // Canonical English interface name: never localized, never job/status text.
      graphics.drawString(this.font, this.canonicalTitle(), this.titleLabelX, this.titleLabelY,
            SccGui.ACCENT, false);
      this.renderHeaderNotice(graphics);
   }

   /** Fixed English name of this interface, independent of the game language. */
   protected String canonicalTitle() {
      return this.menu instanceof SccCraftingTerminalMenu ? "Crafting Terminal" : "Terminal";
   }

   /** Transient action notice first, then the persistent truncation warning. */
   @Nullable
   protected String headerNoticeText() {
      if (this.headerNotice != null) {
         return this.headerNotice.getString();
      }
      return this.fullWarningText();
   }

   /** Shows a transient action result in the header for five seconds. */
   protected final void showNotice(Component notice) {
      this.headerNotice = notice;
      this.headerNoticeTicks = 100;
   }

   private int noticeRoom() {
      // Reserve the whole title so a job-sync notice can never overwrite it.
      return Math.max(0, this.imageWidth - 25 - this.sourceReserve() - this.titleLabelX
            - this.font.width(this.canonicalTitle()) - 10);
   }

   private int headerNoticeWidth() {
      String text = this.headerNoticeText();
      if (text == null) {
         return 0;
      }
      // Every header text is clipped to the room left of the canonical title.
      String shown = this.font.plainSubstrByWidth(text, this.noticeRoom());
      return this.font.width(shown) + 6;
   }

   protected void renderHeaderNotice(GuiGraphics graphics) {
      this.warnTipW = 0;
      this.truncationTip = false;
      if (this.headerNotice != null) {
         String text = this.headerNotice.getString();
         String value = this.font.plainSubstrByWidth(text, this.noticeRoom());
         if (!value.equals(text)) {
            value = value + "...";
         }
         int x = this.imageWidth - 25 - this.sourceReserve() - this.font.width(value);
         graphics.drawString(this.font, value, x, this.titleLabelY, SccGui.ACCENT, false);
         return;
      }
      this.renderFullWarning(graphics);
   }

   /**
    * Original {@code NetworkTerminalScreen.renderFullWarning} (:2187-2209).
    * The asleep marker has no data source in the bounded snapshot, so a
    * truncated snapshot keeps the third fallback instead.
    */
   protected void renderFullWarning(GuiGraphics graphics) {
      String text = this.fullWarningText();
      if (text == null) {
         return;
      }
      TerminalSnapshotPayload snapshot = this.snapshot;
      int level = StorageWarnings.level(snapshot);
      int color = level < 2 && (snapshot == null || !(snapshot.storageFill() >= 0.99F)) ? SccGui.WARN : SccGui.BAD;
      String shown = this.font.plainSubstrByWidth(text, this.noticeRoom());
      int x = this.imageWidth - 25 - this.sourceReserve() - this.font.width(shown);
      graphics.drawString(this.font, shown, x, this.titleLabelY, color, false);
      if (level > 0) {
         StorageWarnings.drawIcon(graphics, this.font, x, this.titleLabelY - 1, level);
         this.warnTipX = this.leftPos + x;
         this.warnTipY = this.topPos + this.titleLabelY - 1;
         this.warnTipW = this.font.width(shown);
      } else if (snapshot != null && snapshot.truncated()) {
         this.warnTipX = this.leftPos + x;
         this.warnTipY = this.topPos + this.titleLabelY - 1;
         this.warnTipW = this.font.width(shown);
         this.truncationTip = true;
      }
   }

   @Nullable
   public int[] anchor(String name) {
      if ("jobstrip".equals(name)) {
         return this.jobStrip.isEmpty() ? null : new int[]{this.leftPos - 14 - 58 + 11, this.stripY() + 20};
      }
      if ("storagewarn".equals(name)) {
         return this.warnTipW > 0 ? new int[]{this.warnTipX + 4, this.warnTipY + 4} : null;
      }
      // The "asleep" anchor is not part of the port: asleep areas are not in the bounded snapshot.
      return null;
   }

   private boolean storageWarnTip(GuiGraphics graphics, int mouseX, int mouseY) {
      if (this.warnTipW <= 0) {
         return false;
      }
      if (mouseX >= this.warnTipX && mouseX < this.warnTipX + this.warnTipW
            && mouseY >= this.warnTipY && mouseY < this.warnTipY + 10) {
         TerminalSnapshotPayload snapshot = this.snapshot;
         if (this.truncationTip || snapshot == null) {
            SccGui.tooltip(graphics, this.font,
                  Component.translatable("screen.scc.network.truncated"), mouseX, mouseY);
         } else {
            SccGui.tooltip(graphics, this.font, StorageWarnings.tooltip(snapshot), mouseX, mouseY);
         }
         return true;
      }
      return false;
   }

   /**
    * Original {@code NetworkTerminalScreen.fullWarningText} (:2253-2268), read
    * from the snapshot instead of the terminal block entity. The asleep fallback
    * (:2265) is replaced by the port's truncation notice, since asleep areas are
    * not carried by the bounded snapshot.
    */
   @Nullable
   protected String fullWarningText() {
      TerminalSnapshotPayload snapshot = this.snapshot;
      if (snapshot == null) {
         return null;
      }
      float storageFill = snapshot.storageFill();
      float threshold = snapshot.warnThreshold();
      if (storageFill < threshold && snapshot.fluidFill() >= threshold) {
         return StorageWarnings.ICON_GAP + Component.translatable("scc.gui.terminal.full.fluid",
               (int) Math.floor(snapshot.fluidFill() * 100.0F)).getString();
      }
      if (storageFill >= threshold) {
         return StorageWarnings.ICON_GAP + Component.translatable("scc.gui.terminal.full",
               (int) Math.floor(storageFill * 100.0F)).getString();
      }
      return snapshot.truncated() ? Component.translatable("screen.scc.network.truncated").getString() : null;
   }

   @Override
   protected void slotClicked(@Nullable Slot slot, int slotId, int mouseButton, ClickType type) {
      if (type == ClickType.QUICK_MOVE
            && slot != null
            && this.minecraft != null
            && this.minecraft.player != null
            && slot.container == this.minecraft.player.getInventory()) {
         long now = Util.getMillis();
         if (this.bulkItem.isEmpty() || now - this.bulkTime >= 400L
               || !ItemStack.isSameItemSameComponents(slot.getItem(), this.bulkItem)) {
            if (slot.index == this.lastShiftSlot && now - this.lastShiftTime < 250L && !this.lastShiftItem.isEmpty()) {
               this.storeAllLike(this.lastShiftItem);
               this.lastShiftSlot = -1;
               this.lastShiftItem = ItemStack.EMPTY;
            } else {
               this.lastShiftSlot = slot.index;
               this.lastShiftItem = slot.getItem().copy();
               this.lastShiftTime = now;
               super.slotClicked(slot, slotId, mouseButton, type);
            }
         }
      } else {
         super.slotClicked(slot, slotId, mouseButton, type);
      }
   }

   public void storeAllLike(ItemStack stack) {
      if (this.minecraft == null || this.minecraft.player == null || stack.isEmpty()) {
         return;
      }
      this.bulkItem = stack.copy();
      this.bulkTime = Util.getMillis();
      int moved = 0;
      for (Slot slot : this.menu.slots) {
         if (slot.container == this.minecraft.player.getInventory()
               && slot.hasItem()
               && slot.mayPickup(this.minecraft.player)
               && ItemStack.isSameItemSameComponents(slot.getItem(), stack)) {
            super.slotClicked(slot, slot.index, 0, ClickType.QUICK_MOVE);
            moved++;
         }
      }
      SuperCoolCalculator.LOGGER.info("[ui] shift-double-click: {} stacks of {}", moved, stack.getItem());
   }

   @Override
   protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop, int mouseButton) {
      if (this.jobsPanel.isOpen() || this.orderDialog.isOpen()) {
         return false;
      }
      if (this.jobStrip.over(mouseX, mouseY)) {
         return false;
      }
      if (this.inRecentRow(mouseX, mouseY)) {
         return false;
      }
      return this.bar.isOver(mouseX, mouseY) ? false
            : super.hasClickedOutside(mouseX, mouseY, guiLeft, guiTop, mouseButton);
   }

   private boolean overScrollbar(double mouseX, double mouseY) {
      return SccGui.onScrollbar(mouseX, mouseY, this.leftPos + 8 + this.cols() * 18 + 2,
            this.listY(), this.listRows() * 18);
   }

   private void scrollTo(double mouseY) {
      this.scroll = SccGui.scrollFromMouse(mouseY, this.listY(), this.listRows() * 18,
            this.visible.size(), this.cols(), this.listRows());
   }

   protected boolean handleCommonClick(double mouseX, double mouseY, int button) {
      if (this.holeDialog.isOpen()) {
         return this.holeDialog.mouseClicked(mouseX, mouseY, button);
      }
      if (this.bar.isOpen() && this.bar.mouseClicked(mouseX, mouseY, button)) {
         return true;
      }
      if (button == 0 && this.hoveredSlot == null && !this.jobsPanel.isOpen() && !this.orderDialog.isOpen()
            && this.overGrip(mouseX, mouseY)) {
         if (hasControlDown()) {
            this.beginSizing(mouseX, mouseY);
            return true;
         }
         this.resizing = true;
         this.resizeFrom = this.gridRows();
         this.resizeWant = this.gridRows();
         this.resizeFromCols = this.cols();
         this.resizeWantCols = this.cols();
         this.resizeX = mouseX;
         this.resizeY = mouseY;
         return true;
      }
      if (button == 0 && !this.jobsPanel.isOpen() && !this.orderDialog.isOpen()
            && this.overScrollbar(mouseX, mouseY)) {
         this.scrollDrag = true;
         this.scrollTo(mouseY);
         return true;
      }
      if (this.categoryMenu.mouseClicked(mouseX, mouseY)) {
         return true;
      }
      if (this.filterMenu.mouseClicked(mouseX, mouseY)) {
         return true;
      }
      if (this.jobsPanel.isOpen()) {
         this.jobsPanel.mouseClicked(mouseX, mouseY, button);
         return true;
      }
      if (this.orderDialog.isOpen()) {
         this.orderDialog.mouseClicked(mouseX, mouseY, button);
         return true;
      }
      StackKey finished = this.jobStrip.finishedAt(mouseX, mouseY);
      if (finished != null) {
         if (button == 1) {
            this.jobStrip.dismiss(finished);
            return true;
         }
         this.sendItem(finished, hasShiftDown() ? 1 : 0, 0);
         return true;
      }
      if (this.jobStrip.mouseClicked(mouseX, mouseY)) {
         this.openJobs();
         return true;
      }
      if (this.recentClick(mouseX, mouseY, button)) {
         return true;
      }
      if (this.bar.mouseClicked(mouseX, mouseY, button)) {
         return true;
      }
      if (this.worldSearch.active && this.worldSearch.isOver(mouseX, mouseY)) {
         this.worldSearch.click(mouseX, mouseY);
         return true;
      }
      if (this.filterButton.isOver(mouseX, mouseY)) {
         this.filterButton.click(mouseX, mouseY);
         return true;
      }
      boolean overSearch = mouseX >= this.leftPos + 8 && mouseX < this.leftPos + 8 + this.searchW()
            && mouseY >= this.topPos + 16 && mouseY < this.topPos + 16 + 15;
      if (overSearch) {
         if (button == 1) {
            this.search.setValue("");
            this.query = "";
            this.scroll = 0;
         }
         this.search.setFocused(true);
         this.setFocused(this.search);
         if (button == 0) {
            this.search.clickAt(this.font, mouseX, this.leftPos + 8, this.searchFieldW(), hasShiftDown());
            this.dragSearch = true;
         }
         return true;
      }
      this.search.setFocused(false);
      if (this.getFocused() == this.search) {
         this.setFocused(null);
      }
      if (this.handlePinClick(mouseX, mouseY, button)) {
         return true;
      }
      if (!SccGui.inGrid(mouseX, mouseY, this.leftPos + 8, this.listY(), this.cols(), this.listRows())) {
         return false;
      }
      if (!this.menu.getCarried().isEmpty()) {
         // sendFillCarried and TerminalMenu.drainAction are not part of the port.
         this.send(button == 1 ? SccTerminalMenu.drainAction(hasShiftDown(), hasControlDown()) : 2000005);
         return true;
      }

      int index = SccGui.gridIndexAt(mouseX, mouseY, this.leftPos + 8, this.listY(),
            this.cols(), this.listRows(), this.scroll);
      if (index < 0 || index >= this.visible.size()) {
         return true;
      }
      TerminalSnapshotPayload.Entry entry = this.visible.get(index);
      StackKey key = TerminalList.keyOf(entry);
      if (entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_SOURCE) {
         if (button == 0) {
            // ArsSourceJars check is not part of the port; the source action stays available.
            this.send(hasShiftDown() ? 2000012 : 2000011);
         }
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
         if (button == 2) {
            StackKey ordered = this.orderKey(SubstanceItem.chemicalKey(TerminalList.chemicalId(entry)));
            if (ordered != null) {
               this.openOrder(ordered);
            }
         }
         return true;
      }
      if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
         if (button == 2) {
            String fluidId = TerminalList.fluidId(entry);
            StackKey ordered = fluidId == null ? null : this.orderKey(SubstanceItem.fluidKey(fluidId));
            if (ordered != null) {
               this.openOrder(ordered);
            } else {
               this.orderFluid(fluidOf(entry));
            }
            return true;
         }
         this.sendFluid(fluidOf(entry), hasShiftDown());
         return true;
      }
      if (key == null) {
         return true;
      }
      if (button == 2) {
         if (hasControlDown()) {
            this.explainItem(key);
            return true;
         }
         if (!hasShiftDown()) {
            StackKey ordered = this.orderKey(key);
            if (ordered != null) {
               this.openOrder(ordered);
            }
            return true;
         }
         if (SubstanceItem.is(key)) {
            return true;
         }
         toggleHiddenCraftable(key.item());
         TerminalList.invalidate();
         this.invalidateList();
         return true;
      }
      if (button == 1 && hasControlDown() && hasShiftDown()) {
         this.toggleBlocked(key);
         return true;
      }
      if (button == 1 && hasShiftDown()) {
         this.togglePin(key);
         return true;
      }
      if (button == 0 && hasAltDown() && entry.count() > 0L) {
         PlatformNetworkClient.sendToServer(new LocatePayload(this.terminalPos(), key.encode()));
         return true;
      }
      if (entry.count() <= 0L) {
         this.openOrder(key);
         if (TerminalList.isFamilyRow(key)) {
            this.orderDialog.selectRememberedTier();
         }
         return true;
      }
      int mode;
      if (shiftHeld()) {
         mode = 1;
         if (button == 0) {
            this.shiftDrag = new HashSet<>();
            this.shiftDrag.add(key);
         }
      } else if (button == 1) {
         mode = hasControlDown() ? 2 : 6;
      } else {
         mode = 0;
      }
      this.sendItem(key, mode, 0);
      return true;
   }

   private void renderFilterButton(GuiGraphics graphics, int mouseX, int mouseY) {
      this.filterButton.bounds(this.leftPos + 8 + this.searchW() - 14 - 14 - 1, this.topPos + 16, 14, 15);
      this.filterButton.glyph("funnel");
      this.filterButton.label = Component.translatable("scc.gui.terminal.filter.title").getString();
      boolean active = TerminalFilters.any();
      this.filterButton.selected = active;
      if (this.filterButton.isOver(mouseX, mouseY)) {
         List<Component> description = TerminalFilters.describe();
         MutableComponent summary = active ? Component.literal(TerminalFilters.summary())
               : Component.translatable("scc.gui.terminal.filter.none");
         this.filterButton.describe(Component.translatable("scc.gui.terminal.filter.title"), summary,
               Component.translatable("scc.gui.terminal.filter.tip"));
         if (description.size() > 1) {
            this.filterButton.tipLines.set(1, summary.copy().withStyle(ChatFormatting.GOLD));
         }
      }
      this.filterButton.render(graphics, this.font, mouseX, mouseY);
   }

   private void openFilters() {
      if (this.filterMenu.isOpen()) {
         this.filterMenu.close();
      } else {
         this.categoryMenu.close();
         this.filterMenu.open(this.leftPos + 8 + this.searchW(), this.topPos + 16 + 16, this.filterSource(), () -> {
            this.scroll = 0;
            this.invalidateList();
            this.buildTabs();
         });
      }
   }

   private List<TerminalSnapshotPayload.Entry> filterSource() {
      ArrayList<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
      if (this.snapshot != null) {
         for (TerminalSnapshotPayload.Entry entry : this.snapshot.entries()) {
            if (entry.count() > 0L) {
               entries.add(entry);
            }
         }
      }
      for (TerminalSnapshotPayload.Entry entry : this.visible) {
         if (entry.count() <= 0L || entry.kind() == TerminalSnapshotPayload.KIND_FLUID
               || entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL
               || entry.kind() == TerminalSnapshotPayload.KIND_SOURCE
               || entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
            entries.add(entry);
         }
      }
      return entries;
   }

   private void renderWorldSearch(GuiGraphics graphics, int mouseX, int mouseY) {
      this.worldSearch.bounds(this.leftPos + 8 + this.searchW() - 14, this.topPos + 16, 14, 15);
      this.worldSearch.icon("beams");
      this.worldSearch.label = Component.translatable("scc.gui.terminal.world").getString();
      boolean active = false;
      String queryText = this.effectiveQuery().trim();
      if (!queryText.isEmpty()) {
         for (TerminalSnapshotPayload.Entry entry : this.visible) {
            if (entry.count() > 0L) {
               active = true;
               break;
            }
         }
      }
      this.worldSearch.active = active;
      if (this.worldSearch.isOver(mouseX, mouseY)) {
         this.worldSearch.describe(
               Component.translatable("scc.gui.terminal.world"),
               queryText.isEmpty() ? Component.translatable("scc.gui.terminal.world.empty")
                     : Component.literal("\"" + queryText + "\""),
               Component.translatable("scc.gui.terminal.world.tip"));
      }
      this.worldSearch.render(graphics, this.font, mouseX, mouseY);
   }

   private void searchInWorld() {
      ArrayList<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
      for (TerminalSnapshotPayload.Entry entry : this.visible) {
         if (entry.count() > 0L) {
            entries.add(entry);
         }
      }
      if (entries.isEmpty()) {
         return;
      }

      entries.sort((left, right) -> Long.compare(right.count(), left.count()));
      ArrayList<String> keys = new ArrayList<>();
      int chars = 0;
      for (TerminalSnapshotPayload.Entry entry : entries) {
         StackKey key = TerminalList.keyOf(entry);
         if (key == null) {
            continue;
         }
         String encoded = key.encode();
         if (encoded.length() <= 4096 && chars + encoded.length() <= 24000) {
            keys.add(encoded);
            chars += encoded.length() + 3;
            if (keys.size() >= 256) {
               break;
            }
         }
      }

      String queryText = this.effectiveQuery().trim();
      if (queryText.length() > 48) {
         queryText = queryText.substring(0, 48);
      }
      PlatformNetworkClient.sendToServer(
            new LocateSearchPayload(this.terminalPos(), queryText.trim(), keys));
   }

   protected int minRows() {
      return this.gridRows();
   }

   protected int maxRows() {
      return this.gridRows();
   }

   protected int minCols() {
      return this.cols();
   }

   protected int maxCols() {
      return this.cols();
   }

   protected void sendLayout(int rows, int columns) {
   }

   protected int fitRows() {
      int room = SccGuiScale.roomH(SccWindows.guiScale(this.windowKey()), this.imageWidth) - this.imageHeight;
      return Math.max(this.minRows(), Math.min(this.maxRows(), this.gridRows() + room / 18));
   }

   protected int fitCols() {
      int room = SccGuiScale.roomW(SccWindows.guiScale(this.windowKey()), this.imageHeight) - this.imageWidth - 58 - 14;
      return Math.max(this.minCols(), Math.min(this.maxCols(), this.cols() + room / 18));
   }

   private boolean resizable() {
      return this.maxRows() > this.minRows() || this.maxCols() > this.minCols();
   }

   @Override
   protected boolean ownGrip() {
      return true;
   }

   private void renderGrip(GuiGraphics graphics, int mouseX, int mouseY) {
      if (!this.resizable()) {
         return;
      }
      this.renderGripDots(graphics, mouseX, mouseY,
            !this.resizing && !this.overGrip(mouseX, mouseY) ? SccGui.BORDER : SccGui.ACCENT);
      if (this.resizing) {
         this.renderSizePreview(graphics, this.leftPos, this.topPos,
               this.imageWidth + (this.resizeWantCols - this.cols()) * 18,
               this.imageHeight + (this.resizeWant - this.gridRows()) * 18,
               this.resizeWantCols + " x " + this.resizeWant);
      }
   }

   private static boolean shiftHeld() {
      return hasShiftDown() || UiHooks.shiftHeld;
   }

   @Nullable
   private TerminalSnapshotPayload.Entry grabbableAt(double mouseX, double mouseY) {
      if (!SccGui.inGrid(mouseX, mouseY, this.leftPos + 8, this.listY(), this.cols(), this.listRows())) {
         return null;
      }
      int index = SccGui.gridIndexAt(mouseX, mouseY, this.leftPos + 8, this.listY(),
            this.cols(), this.listRows(), this.scroll);
      if (index < 0 || index >= this.visible.size()) {
         return null;
      }
      TerminalSnapshotPayload.Entry entry = this.visible.get(index);
      return entry.kind() == TerminalSnapshotPayload.KIND_ITEM ? entry : null;
   }

   private boolean wheelTweak(double mouseX, double mouseY, double delta) {
      if (!shiftHeld() || delta == 0.0 || !this.menu.getCarried().isEmpty()) {
         return false;
      }
      boolean down = delta < 0.0;
      TerminalSnapshotPayload.Entry entry = this.grabbableAt(mouseX, mouseY);
      if (entry != null) {
         if (down && entry.count() <= 0L) {
            return true;
         }
         this.sendItem(TerminalList.keyOf(entry), down ? 20 : 21, 0);
         return true;
      }
      if (FabricLoader.getInstance().isModLoaded("mousetweaks")) {
         return false;
      }
      Slot slot = this.hoveredSlot;
      if (slot != null && slot.hasItem() && this.minecraft != null && this.minecraft.player != null
            && slot.container == this.minecraft.player.getInventory()) {
         StackKey key = StackKey.of(slot.getItem());
         this.sendItem(key, down ? 21 : 20, down ? slot.index + 1 : 0);
         return true;
      }
      return false;
   }

   @Override
   protected boolean sccMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
      if (this.orderDialog.mouseDragged(mouseX, mouseY, button, dragX, dragY)) {
         return true;
      }
      if (this.shiftDrag != null && button == 0) {
         if (shiftHeld() && this.menu.getCarried().isEmpty()) {
            TerminalSnapshotPayload.Entry entry = this.grabbableAt(mouseX, mouseY);
            StackKey dragged = TerminalList.keyOf(entry);
            if (entry != null && entry.count() > 0L && dragged != null && this.shiftDrag.add(dragged)) {
               this.sendItem(dragged, 1, 0);
            }
         }
         return true;
      }
      if (this.resizing && button == 0) {
         int rows = (int) Math.round((mouseY - this.resizeY) / 18.0);
         int columns = (int) Math.round((mouseX - this.resizeX) / 18.0);
         this.resizeWant = Math.max(this.minRows(), Math.min(this.fitRows(), this.resizeFrom + rows));
         this.resizeWantCols = Math.max(this.minCols(), Math.min(this.fitCols(), this.resizeFromCols + columns));
         return true;
      }
      if (this.scrollDrag && button == 0) {
         this.scrollTo(mouseY);
         return true;
      }
      if (this.dragSearch && button == 0) {
         this.search.clickAt(this.font, mouseX, this.leftPos + 8, this.searchFieldW(), true);
         return true;
      }
      return super.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
   }

   @Override
   protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
      if (this.shiftDrag != null && button == 0) {
         this.shiftDrag = null;
      }
      if (this.resizing && button == 0) {
         this.resizing = false;
         if (this.resizeWant != this.gridRows() || this.resizeWantCols != this.cols()) {
            SccButton.clickSound();
            this.sendLayout(this.resizeWant, this.resizeWantCols);
         }
         return true;
      }
      if (button == 0) {
         this.dragSearch = false;
         this.scrollDrag = false;
      }
      return this.orderDialog.mouseReleased(mouseX, mouseY, button)
            || super.sccMouseReleased(mouseX, mouseY, button);
   }

   @Override
   protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
      if (this.jobsPanel.isOpen()) {
         return this.jobsPanel.mouseScrolled(scrollY);
      }
      if (this.orderDialog.isOpen()) {
         return this.orderDialog.mouseScrolled(mouseX, mouseY, scrollY);
      }
      if (this.filterMenu.mouseScrolled(mouseX, mouseY, scrollY)) {
         return true;
      }
      if (this.wheelTweak(mouseX, mouseY, scrollY)) {
         return true;
      }
      if (mouseY >= this.topPos + 32 - 2 && mouseY <= this.topPos + 32 + this.gridRows() * 18 + 2
            && mouseX >= this.leftPos && mouseX <= this.leftPos + this.imageWidth) {
         int max = Math.max(0, (this.visible.size() + this.cols() - 1) / this.cols() - this.listRows());
         this.scroll -= (int) Math.signum(scrollY);
         this.scroll = Math.max(0, Math.min(this.scroll, max));
         return true;
      }
      return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
   }

   public ItemStack hoveredStack() {
      if (this.pinRows() > 0) {
         StackKey pinned = this.pinRow.itemAt(this.pinRow.at(this.lastMouseX, this.lastMouseY));
         if (pinned != null) {
            return pinned.display();
         }
      }
      int recent = this.recentAt(this.lastMouseX, this.lastMouseY);
      if (recent >= 0) {
         return this.recentOrders().get(recent).display();
      }
      int index = SccGui.gridIndexAt(this.lastMouseX, this.lastMouseY, this.leftPos + 8,
            this.listY(), this.cols(), this.listRows(), this.scroll);
      if (index >= 0 && index < this.visible.size()) {
         TerminalSnapshotPayload.Entry entry = this.visible.get(index);
         return entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL ? ItemStack.EMPTY : entry.display();
      }
      return this.hoveredSlot != null && this.hoveredSlot.hasItem()
            ? this.hoveredSlot.getItem() : ItemStack.EMPTY;
   }

   private boolean handleJeiLookup(int keyCode) {
      if (keyCode != 82 && keyCode != 85) {
         return false;
      }
      if (!RecipeViewers.any()) {
         return false;
      }
      ItemStack stack = this.hoveredStack();
      return !stack.isEmpty() && RecipeViewers.showRecipes(stack, keyCode == 85);
   }

   @Override
   public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
      if (this.holeDialog.isOpen()) {
         return this.holeDialog.keyPressed(keyCode);
      }
      if (this.bar.isOpen() && keyCode == 256) {
         this.bar.close();
         return true;
      }
      if (this.categoryMenu.isOpen() && keyCode == 256) {
         this.categoryMenu.close();
         return true;
      }
      if (this.filterMenu.isOpen() && keyCode == 256) {
         this.filterMenu.close();
         return true;
      }
      if (this.jobsPanel.isOpen()) {
         return this.jobsPanel.keyPressed(keyCode);
      }
      if (this.orderDialog.isOpen()) {
         return this.orderDialog.keyPressed(keyCode, scanCode, modifiers);
      }
      if (!this.search.isFocused() && this.handleJeiLookup(keyCode)) {
         return true;
      }
      // Original NetworkTerminalScreen.java:2943-2945.
      if (!this.search.isFocused() && SccClientRegistry.HOLE_KEY != null
            && SccClientRegistry.HOLE_KEY.matches(keyCode, scanCode) && this.openHoleAtMouse()) {
         return true;
      }
      if (keyCode == 256) {
         if (this.search.isFocused() && !SccConfig.get().focusSearchOnOpen) {
            this.search.setFocused(false);
            this.setFocused(null);
            return true;
         }
         this.onClose();
         return true;
      }
      if (!this.search.isFocused() || keyCode != 257 && keyCode != 335) {
         return !this.search.isFocused() || !this.search.keyPressed(keyCode, scanCode, modifiers) && !this.search.canConsumeInput()
               ? super.keyPressed(keyCode, scanCode, modifiers)
               : true;
      }
      this.search.setFocused(false);
      this.setFocused(null);
      return true;
   }

   @Override
   public boolean charTyped(char character, int modifiers) {
      if (this.holeDialog.isOpen()) {
         return this.holeDialog.charTyped(character);
      }
      if (this.jobsPanel.isOpen()) {
         return true;
      }
      if (this.orderDialog.isOpen()) {
         return this.orderDialog.charTyped(character, modifiers);
      }
      return this.search.isFocused() ? this.search.charTyped(character, modifiers)
            : super.charTyped(character, modifiers);
   }

   // ---- Port integration ---------------------------------------------------

   /** Storage grid origin for recipe-viewer ingredient lookup. */
   public int gridLeft() {
      return this.leftPos + 8;
   }

   /** Storage grid origin for recipe-viewer ingredient lookup. */
   public int gridTop() {
      return this.listY();
   }

   public int panelLeft() {
      return this.leftPos;
   }

   public int panelTop() {
      return this.topPos;
   }

   public int panelWidth() {
      return this.imageWidth;
   }

   public int panelHeight() {
      return this.imageHeight;
   }

   @Nullable
   public Slot hoveredSlot() {
      return this.hoveredSlot;
   }

   /**
    * Snapshot entry under the mouse, for recipe viewers.
    *
    * <p>The storage grid is virtual: it is drawn from the filtered snapshot
    * instead of menu slots, so recipe viewers cannot use the vanilla focused
    * slot path. The pin row and recent row are not storage and return null.</p>
    */
   @Nullable
   public TerminalSnapshotPayload.Entry storageEntryAt(double mouseX, double mouseY) {
      int index = SccGui.gridIndexAt(mouseX, mouseY, this.leftPos + 8, this.listY(),
            this.cols(), this.listRows(), this.scroll);
      return index >= 0 && index < this.visible.size() ? this.visible.get(index) : null;
   }

   /** Routes a bounded snapshot to whichever terminal screen is currently open. */
   public static void accept(TerminalSnapshotPayload payload) {
      // Deltas are resolved by PlatformNetworkClient; only complete payloads
      // may reach the cache and the screen.
      if (payload.baseRevision() > 0) return;
      ClientTerminalCache.accept(payload);
      if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen
            && screen.menu.pos().equals(payload.pos())) {
         screen.snapshot = payload;
         screen.lastSignature = Long.MIN_VALUE;
      }
   }

   /**
    * Complete snapshot the client currently holds for the position, used to
    * resolve an incoming delta: the open terminal screen first, then the
    * per-position cache (original {@code ClientTerminalCache} fallback).
    */
   public static TerminalSnapshotPayload baseSnapshot(BlockPos pos) {
      if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen
            && screen.menu.pos().equals(pos) && screen.snapshot != null) {
         return screen.snapshot;
      }
      return ClientTerminalCache.get(pos);
   }

   /** Routes a bounded action result to the open terminal and shows it in the header. */
   public static void acceptActionResult(NetworkActionResultPayload payload) {
      if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen
            && screen.menu.pos().equals(payload.pos())) {
         String prefix = payload.status().startsWith("order_") || payload.status().startsWith("job_")
               ? "screen.scc.terminal." : "screen.scc.network.deposit.";
         screen.showNotice(Component.translatable(prefix + payload.status(), payload.amount()));
         if ("extracted".equals(payload.status())) {
            PlatformNetworkClient.requestTerminalSnapshot(payload.pos(), screen.baseRevision());
         }
      }
   }

   /**
    * Routes the bounded craft-job summary to the open terminal. The last payload
    * is kept so a rebuilt screen shows it until the next sync arrives.
    */
   public static void acceptCraftJobs(CraftJobSyncPayload payload) {
      lastCraftJobSync = payload;
      if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen
            && screen.menu.pos().equals(payload.pos())) {
         screen.craftJobSync = payload;
      }
   }

   /** Clears the synced craft-job state on disconnect. */
   public static void resetCraftJobs() {
      lastCraftJobSync = null;
      if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen) {
         screen.craftJobSync = null;
      }
   }

   // ---- Port helpers for data the original read from the block entity ---------

   private static Fluid fluidOf(TerminalSnapshotPayload.Entry entry) {
      String key = entry.variantKey();
      return key.startsWith(SubstanceItem.FLUID) ? FluidBuckets.parse(key.substring(SubstanceItem.FLUID.length())) : null;
   }

   private static String idOf(Item item) {
      ResourceLocation id = item == null ? null : BuiltInRegistries.ITEM.getKey(item);
      return id == null ? null : id.toString();
   }

   /** Mirrors {@code SccConfig.isBlockedByHand}, which the port's config does not carry. */
   private static boolean isBlockedByHand(Item item) {
      String id = idOf(item);
      List<String> blocked = SccConfig.get().blockedItems;
      return id != null && blocked != null && blocked.contains(id + "~*");
   }

   /** Mirrors {@code SccConfig.toggleBlockedItem}, which the port's config does not carry. */
   private static boolean toggleBlockedItem(Item item) {
      String id = idOf(item);
      if (id == null) {
         return false;
      }
      List<String> blocked = SccConfig.get().blockedItems;
      if (blocked == null) {
         blocked = new ArrayList<>();
         SccConfig.get().blockedItems = blocked;
      }
      String pattern = id + "~*";
      boolean added = !blocked.remove(pattern);
      if (added) {
         blocked.add(pattern);
      }
      SccConfig.save();
      return added;
   }

   /** Mirrors {@code SccConfig.toggleHiddenCraftable}, which the port's config does not carry. */
   private static void toggleHiddenCraftable(Item item) {
      String id = idOf(item);
      if (id == null) {
         return;
      }
      List<String> hidden = SccConfig.get().hiddenCraftables;
      if (hidden == null) {
         hidden = new ArrayList<>();
         SccConfig.get().hiddenCraftables = hidden;
      }
      if (!hidden.remove(id)) {
         hidden.add(id);
      }
      SccConfig.save();
   }

   /**
    * Category popup, ported from the original top-level {@code CategoryMenu}
    * (kept nested here so the screen stays one file).
    */
   private static final class CategoryMenu {
      private static final int ROW = 18;
      private static final int W = 134;
      private boolean open;
      private int x;
      private int y;
      private TerminalCategory current = TerminalCategory.ALL;
      private java.util.function.Consumer<TerminalCategory> onPick = picked -> { };

      boolean isOpen() {
         return this.open;
      }

      void open(int x, int y, TerminalCategory current, java.util.function.Consumer<TerminalCategory> onPick) {
         this.open = true;
         this.x = x;
         this.y = y;
         this.current = current;
         this.onPick = onPick;
      }

      void close() {
         this.open = false;
      }

      private int height() {
         return TerminalCategory.values().length * 18 + 4;
      }

      void render(GuiGraphics graphics, net.minecraft.client.gui.Font font, int mouseX, int mouseY) {
         if (!this.open) {
            return;
         }
         graphics.pose().pushPose();
         graphics.pose().translate(0.0F, 0.0F, 420.0F);
         SccGui.panel(graphics, this.x, this.y, W, this.height(), SccGui.PANEL);
         TerminalCategory[] categories = TerminalCategory.values();
         for (int index = 0; index < categories.length; index++) {
            TerminalCategory value = categories[index];
            int rowY = this.y + 2 + index * 18;
            boolean hovered = mouseX >= this.x && mouseX < this.x + W && mouseY >= rowY && mouseY < rowY + 18;
            if (value == this.current) {
               graphics.fill(this.x + 1, rowY, this.x + W - 1, rowY + 18, SccGui.ROW_SELECTED);
            } else if (hovered) {
               graphics.fill(this.x + 1, rowY, this.x + W - 1, rowY + 18, SccGui.ROW_HOVER);
            }
            if (value == this.current) {
               graphics.fill(this.x + 1, rowY + 2, this.x + 3, rowY + 18 - 2, SccGui.ACCENT);
            }
            graphics.renderItem(value.icon(), this.x + 5, rowY + 1);
            graphics.drawString(font, value.label(), this.x + 25, rowY + 5,
                  value == this.current ? SccGui.ACCENT : SccGui.TEXT, false);
         }
         graphics.pose().popPose();
      }

      boolean mouseClicked(double mouseX, double mouseY) {
         if (!this.open) {
            return false;
         }
         this.open = false;
         if (mouseX >= this.x && mouseX < this.x + W
               && mouseY >= this.y + 2 && mouseY < this.y + this.height() - 2) {
            int index = (int) ((mouseY - this.y - 2.0) / 18.0);
            TerminalCategory[] categories = TerminalCategory.values();
            if (index >= 0 && index < categories.length) {
               this.onPick.accept(categories[index]);
            }
         }
         return true;
      }
   }
}
