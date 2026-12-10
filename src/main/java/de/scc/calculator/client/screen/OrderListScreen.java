package de.scc.calculator.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.CalcResult;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.OrderBookClient;
import de.scc.calculator.client.PinStore;
import de.scc.calculator.client.RecipeViewers;
import de.scc.calculator.client.RequesterPlanner;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.client.UiHooks;
import de.scc.calculator.network.CraftStep;
import de.scc.calculator.network.StockWatch;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.registry.SccSounds;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

/**
 * Order-list and stock-watch window, ported from SCC 1.6.5 {@code OrderListScreen}.
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code NetworkTerminalScreen} becomes {@link SccNetworkTerminalScreen};
 *       {@code terminalPos()} is the menu position, and the terminal stock is
 *       rebuilt from the bounded {@link TerminalSnapshotPayload}.</li>
 *   <li>{@code TerminalBlockEntity} is not consulted for the job report: the
 *       port terminal only exposes the storage snapshot, so "on order" counts
 *       and free job slots fall back to their neutral values.</li>
 *   <li>{@code CraftSim} and {@code Ae2Book} are ported but not used for the
 *       plan column, which uses {@link TradeBook#plan}; the missing-material
 *       hint uses {@link RequesterPlanner#plan}.</li>
 *   <li>{@code CreateClipboard} is not part of the port, so the Create
 *       clipboard import button is never shown; the server-side
 *       {@code clipboard} operation is kept for the dev command.</li>
 *   <li>{@code FMLPaths.CONFIGDIR} becomes {@link FabricLoader#getConfigDir()};
 *       {@code NetworkTerminalScreen.wantOrder} has no port equivalent.</li>
 * </ul>
 */
public class OrderListScreen extends SccPanelScreen {
    private static boolean watchPage;
    private static boolean longRange;
    private static String selectedId = "";
    private final SccNetworkTerminalScreen<?> parent;
    private final BlockPos terminal;
    private final List<SccButton> buttons = new ArrayList<>();
    private final List<SccButton> tabs = new ArrayList<>();
    private int seenRevision = -1;
    private String editId = "";
    private String editName = "";
    private boolean editTopUp = true;
    private final List<OrderBookClient.Line> editLines = new ArrayList<>();
    private SearchBox nameBox;
    private SearchBox amountBox;
    private SearchBox pickBox;
    private SearchBox minBox;
    private int editRow = -1;
    private boolean picking;
    private final List<StackKey> pickResults = new ArrayList<>();
    private String pickQuery = "\u0000";
    private int pickGen;
    private long pickAt;
    private boolean pickSlow;
    private boolean deleteArmed;
    private int scrollLists;
    private int scrollLines;
    private int scrollWatch;
    private int scrollPick;
    private final List<Row> preview = new ArrayList<>();
    private Map<StackKey, Long> previewStock = Map.of();
    private Map<StackKey, Long> runningStock = new HashMap<>();
    private Map<StackKey, Long> previewOnOrder = Map.of();
    private int previewAt;
    private long previewStamp = Long.MIN_VALUE;
    private long previewBuiltAt;
    @Nullable
    private String status;
    private int statusColor = SccGui.MUTED;
    private boolean orderPending;
    private final Set<StackKey> sentKeys = new HashSet<>();
    private int waitingLines;
    private long lastSent;
    private int sentTotal;
    static boolean orderOnSelect;
    private boolean create;
    private static final int TAB_W = 14;
    private static final int ROW_H = 18;
    private static final int WATCH_H = 30;
    private static final int LIST_ROW = 12;
    private static final int LEFT_W = 108;
    private long slowestRow;
    public static int devBatchCap;
    private static final int PAYLOAD_CHARS = 400000;
    @Nullable
    private List<Component> summaryTip;
    private long wheelSave;

    public OrderListScreen(SccNetworkTerminalScreen<?> parent) {
        super(Component.translatable("scc.gui.orderlist.title"));
        this.parent = parent;
        this.terminal = parent.getMenu().pos();
    }

    public static void open(SccNetworkTerminalScreen<?> terminalScreen) {
        OrderBookClient.refresh(terminalScreen.getMenu().pos(), true);
        Minecraft.getInstance().setScreen(new OrderListScreen(terminalScreen));
    }

    @Override
    protected void sccInit() {
        this.panelW = Math.min(this.width - 40, 440);
        this.panelH = Math.min(this.height - 16, 276);
        // CreateClipboard is not part of the port, so the Create import button stays hidden.
        this.create = false;
        this.left = (this.width - this.panelW) / 2 + 7;
        this.top = (this.height - this.panelH) / 2;
        String name = this.nameBox == null ? this.editName : this.nameBox.getValue();
        this.nameBox = new SearchBox(this.font, 0, 0, 100, 12, Component.translatable("scc.gui.orderlist.name"));
        this.nameBox.setMaxLength(32);
        this.nameBox.setValue(name);
        this.amountBox = new SearchBox(this.font, 0, 0, 40, 12, Component.translatable("scc.gui.orderlist.amount"));
        this.amountBox.setMaxLength(24);
        this.amountBox.setFilter(AmountMath::allowedText);
        this.minBox = new SearchBox(this.font, 0, 0, 40, 12, Component.translatable("scc.gui.watch.min"));
        this.minBox.setMaxLength(24);
        this.minBox.setFilter(AmountMath::allowedText);
        this.pickBox = new SearchBox(this.font, 0, 0, 100, 12, Component.translatable("scc.gui.orderlist.search"));
        this.pickBox.setMaxLength(48);
        this.pickBox.setResponder(value -> this.scrollPick = 0);
        this.addWidget(this.nameBox);
        this.addWidget(this.amountBox);
        this.addWidget(this.minBox);
        this.addWidget(this.pickBox);
        this.rebuild();
    }

    private int areaBottom() {
        return this.top + this.panelH - 44;
    }

    private int rx() {
        return watchPage ? this.left + 6 : this.left + LEFT_W + 12;
    }

    private int rw() {
        return this.left + this.panelW - 6 - this.rx();
    }

    private void rebuild() {
        this.buttons.clear();
        this.tabs.clear();
        this.placeBoxes();
        int tabX = this.left - 14 + 1;
        int tabY = this.top + 20;
        SccButton orders = new SccButton(Component.translatable("scc.gui.orderlist.tab").getString(),
                () -> this.switchPage(false))
                .bounds(tabX, tabY, TAB_W, TAB_W)
                .tooltip(Component.translatable("scc.gui.orderlist.tab.tip").getString());
        orders.tabStyle = true;
        orders.glyph("orders");
        orders.selected = !watchPage;
        this.tabs.add(orders);
        SccButton watch = new SccButton(Component.translatable("scc.gui.watch.tab").getString(),
                () -> this.switchPage(true))
                .bounds(tabX, tabY + 15, TAB_W, TAB_W)
                .tooltip(Component.translatable("scc.gui.watch.tab.tip").getString());
        watch.tabStyle = true;
        watch.glyph("history");
        watch.selected = watchPage;
        this.tabs.add(watch);
        this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.back").getString(), this::onClose)
                .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15)
                .icon("close"));
        if (!OrderBookClient.noController()) {
            if (this.picking) {
                this.buildPickerButtons();
            } else if (watchPage) {
                this.buildWatchButtons();
            } else {
                this.buildListButtons();
            }
        }
    }

    private void placeBoxes() {
        if (this.nameBox == null) {
            return;
        }
        boolean showName = !watchPage && !this.picking && !this.editId.isEmpty();
        this.nameBox.setRectangle(this.rw() - 102, 14, showName ? this.rx() : -2000, this.top + 19);
        this.pickBox.setRectangle(this.rw() - 76, 14, this.picking ? this.rx() : -2000, this.top + 19);
        if (this.editRow < 0) {
            this.amountBox.setX(-2000);
            this.minBox.setX(-2000);
        }
    }

    private void switchPage(boolean watch) {
        this.commitEdits();
        watchPage = watch;
        this.picking = false;
        this.editRow = -1;
        this.rebuild();
    }

    private void buildListButtons() {
        int x = this.left + 6;
        int bottom = this.areaBottom() + 4;
        int first = 53;
        if (this.create) {
            this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.clipboard").getString(),
                    this::importClipboard)
                    .bounds(x, this.listBottom() + 2, LEFT_W, 15)
                    .icon("copy")
                    .tooltip(Component.translatable("scc.gui.orderlist.clipboard.tip").getString()));
        }
        this.buttons.add(new SccButton(Component.translatable("scc.gui.blueprint.open").getString(),
                this::openBlueprint)
                .bounds(x, this.listBottom() + 2 + (this.create ? 17 : 0), LEFT_W, 15)
                .icon("place")
                .tooltip(Component.translatable("scc.gui.blueprint.open.tip").getString()));
        this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.new").getString(), this::newList)
                .bounds(x, bottom, first, 15)
                .icon("add")
                .tooltip(Component.translatable("scc.gui.orderlist.new.tip", 24).getString()));
        SccButton delete = new SccButton(Component.translatable(this.deleteArmed
                ? "scc.gui.orderlist.delete.sure" : "scc.gui.orderlist.delete").getString(), this::deleteList)
                .bounds(x + first + 2, bottom, LEFT_W - first - 2, 15)
                .icon("trash")
                .tooltip(Component.translatable("scc.gui.orderlist.delete.tip").getString());
        delete.active = !this.editId.isEmpty();
        delete.alert = this.deleteArmed;
        this.buttons.add(delete);
        if (this.editId.isEmpty()) {
            return;
        }
        int right = this.rx();
        int width = this.rw();
        SccButton mode = new SccButton(Component.translatable(this.editTopUp
                ? "scc.gui.orderlist.mode.topup" : "scc.gui.orderlist.mode.extra").getString(), () -> {
            this.editTopUp = !this.editTopUp;
            this.save();
            this.restartPreview();
            this.rebuild();
        })
                .bounds(right + width - 96, this.top + 19, 96, 14)
                .icon(this.editTopUp ? "at_least" : "plus");
        mode.describe(
                Component.translatable("scc.gui.orderlist.mode"),
                Component.translatable(this.editTopUp
                        ? "scc.gui.orderlist.mode.topup" : "scc.gui.orderlist.mode.extra"),
                Component.translatable(this.editTopUp
                        ? "scc.gui.orderlist.mode.topup.tip" : "scc.gui.orderlist.mode.extra.tip"));
        this.buttons.add(mode);
        int third = (width - 4) / 3;
        int rowY = this.areaBottom() + 4;
        SccButton add = new SccButton(Component.translatable("scc.gui.orderlist.add").getString(), this::openPicker)
                .bounds(right, rowY, third, 15)
                .icon("add")
                .tooltip(Component.translatable("scc.gui.orderlist.add.tip").getString());
        add.active = this.editLines.size() < 256;
        this.buttons.add(add);
        this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.inventory").getString(),
                this::importInventory)
                .bounds(right + third + 2, rowY, third, 15)
                .icon("chest")
                .tooltip(Component.translatable("scc.gui.orderlist.inventory.tip").getString()));
        SccButton bookmarks = new SccButton(Component.translatable("scc.gui.orderlist.bookmarks").getString(),
                this::importBookmarks)
                .bounds(right + (third + 2) * 2, rowY, width - (third + 2) * 2, 15)
                .icon("pattern")
                .tooltip(Component.translatable("scc.gui.orderlist.bookmarks.tip").getString());
        bookmarks.active = RecipeViewers.jei();
        this.buttons.add(bookmarks);
        SccButton order = new SccButton(Component.translatable("scc.gui.orderlist.order").getString(),
                this::orderAll)
                .bounds(this.left + this.panelW - 66 - 4 - 100, this.top + this.panelH - 20, 100, 15)
                .icon("play")
                .tooltip(Component.translatable("scc.gui.orderlist.order.tip").getString());
        order.active = !this.editLines.isEmpty();
        this.buttons.add(order);
        int rows = this.lineRows();
        for (int row = 0; row < rows; row++) {
            int index = this.scrollLines + row;
            if (index >= this.editLines.size()) {
                break;
            }
            int y = this.lineY(row);
            int target = index;
            this.buttons.add(new SccButton("x", () -> {
                if (target < this.editLines.size()) {
                    this.editLines.remove(target);
                }
                this.editRow = -1;
                this.save();
                this.restartPreview();
                this.rebuild();
            })
                    .bounds(right + width - 12, y + 3, 12, 12)
                    .icon("close")
                    .tooltip(Component.translatable("scc.gui.orderlist.remove").getString()));
        }
    }

    private void buildWatchButtons() {
        int x = this.rx();
        int width = this.rw();
        int y = this.top + 19;
        SccButton add = new SccButton(Component.translatable("scc.gui.watch.add").getString(), this::openPicker)
                .bounds(x + width - 276 - 4, y, 92, 14)
                .icon("add")
                .tooltip(Component.translatable("scc.gui.watch.add.tip", 32).getString());
        add.active = OrderBookClient.watches().size() < 32;
        this.buttons.add(add);
        SccButton pinned = new SccButton(Component.translatable("scc.gui.watch.pinned").getString(),
                this::watchPinned)
                .bounds(x + width - 184 - 2, y, 92, 14)
                .icon("eye")
                .tooltip(Component.translatable("scc.gui.watch.pinned.tip").getString());
        pinned.active = add.active && !PinStore.get().pinned.isEmpty();
        this.buttons.add(pinned);
        SccButton range = new SccButton(Component.translatable(longRange
                ? "scc.gui.watch.range.day" : "scc.gui.watch.range.hour").getString(), () -> {
            longRange = !longRange;
            this.rebuild();
        }).bounds(x + width - 92, y, 92, 14).icon("chart");
        range.describe(
                Component.translatable("scc.gui.watch.range"),
                Component.translatable(longRange ? "scc.gui.watch.range.day" : "scc.gui.watch.range.hour"),
                Component.translatable("scc.gui.watch.range.tip"));
        this.buttons.add(range);
        List<OrderBookClient.Watch> watches = OrderBookClient.watches();
        int rows = this.watchRows();
        for (int row = 0; row < rows; row++) {
            int index = this.scrollWatch + row;
            if (index >= watches.size()) {
                break;
            }
            OrderBookClient.Watch watch = watches.get(index);
            int yRow = this.watchY(row);
            int right = x + width - 16;
            this.buttons.add(new SccButton(Component.translatable("scc.gui.watch.remove").getString(),
                    () -> this.sendWatch(watch.key(), false))
                    .bounds(right, yRow + 7, 16, 16)
                    .icon("trash")
                    .tooltip(Component.translatable("scc.gui.watch.remove").getString()));
            SccButton stall = new SccButton(watch.stallMinutes() + "m",
                    () -> this.configure(watch, watch.alarm(), watch.threshold(), nextStall(watch.stallMinutes())))
                    .bounds(right - 32, yRow + 7, 30, 16);
            stall.tooltip(Component.translatable("scc.gui.watch.stall.tip", watch.stallMinutes()).getString());
            this.buttons.add(stall);
            SccButton alarm = new SccButton(Component.translatable("scc.gui.watch.alarm").getString(),
                    () -> this.configure(watch, !watch.alarm(), watch.threshold(), watch.stallMinutes()))
                    .bounds(right - 50, yRow + 7, 16, 16)
                    .icon("sound")
                    .toggled(watch.alarm());
            alarm.describe(
                    Component.translatable("scc.gui.watch.alarm"),
                    Component.translatable(watch.alarm()
                            ? "scc.gui.watch.alarm.on" : "scc.gui.watch.alarm.off"),
                    Component.translatable("scc.gui.watch.alarm.tip"));
            this.buttons.add(alarm);
        }
    }

    private void buildPickerButtons() {
        this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.pick.done").getString(), () -> {
            this.picking = false;
            this.rebuild();
        }).bounds(this.rx() + this.rw() - 70, this.top + 19, 70, 14).icon("check"));
    }

    private static int nextStall(int current) {
        for (int step : StockWatch.STALL_STEPS) {
            if (step > current) {
                return step;
            }
        }
        return StockWatch.STALL_STEPS[0];
    }

    private int lineTop() {
        return this.top + 48;
    }

    private int lineRows() {
        return Math.max(1, (this.areaBottom() - this.lineTop()) / ROW_H);
    }

    private int lineY(int row) {
        return this.lineTop() + row * ROW_H;
    }

    private int watchTop() {
        return this.top + 38;
    }

    private int watchRows() {
        return Math.max(1, (this.areaBottom() - this.watchTop()) / WATCH_H);
    }

    private int watchY(int row) {
        return this.watchTop() + row * WATCH_H;
    }

    private int colStatus() {
        return this.rx() + this.rw() - 16 - 86;
    }

    private int colStock() {
        return this.colStatus() - 6;
    }

    private int colAmount() {
        return this.colStock() - 50;
    }

    private void load(String id) {
        OrderBookClient.ListView list = OrderBookClient.list(id);
        String previous = this.editId;
        String next = list == null ? "" : list.id();
        if (!next.equals(previous)) {
            this.orderPending = false;
            this.waitingLines = 0;
            this.sentKeys.clear();
        }
        this.editLines.clear();
        if (list == null) {
            this.editId = "";
            this.editName = "";
            this.editTopUp = true;
        } else {
            this.editId = list.id();
            this.editName = list.name();
            this.editTopUp = list.topUp();
            this.editLines.addAll(list.lines());
        }
        selectedId = this.editId;
        if (this.nameBox != null && !this.nameBox.isFocused()) {
            this.nameBox.setValue(this.editName);
        }
        this.restartPreview();
    }

    public void tick() {
        super.tick();
        if (OrderBookClient.revision() != this.seenRevision && OrderBookClient.settled()) {
            this.seenRevision = OrderBookClient.revision();
            String select = OrderBookClient.takeSelect();
            if (!select.isEmpty()) {
                selectedId = select;
            }
            CompoundTag clip = OrderBookClient.takeClip();
            if (!clip.isEmpty()) {
                this.showClip(clip);
            }
            if (this.editRow < 0 && (this.nameBox == null || !this.nameBox.isFocused())) {
                if (OrderBookClient.list(selectedId) == null && !OrderBookClient.lists().isEmpty()) {
                    selectedId = OrderBookClient.lists().get(0).id();
                }
                this.load(selectedId);
            }
            this.clampScroll();
            this.rebuild();
            if (orderOnSelect) {
                orderOnSelect = false;
                if (!select.isEmpty() && select.equals(this.editId)) {
                    this.orderAll();
                }
            }
        }
        OrderBookClient.refresh(this.terminal, false);
        if (this.wheelSave != 0L && Util.getMillis() - this.wheelSave > 500L) {
            this.wheelSave = 0L;
            this.save();
        }
        this.stepPreview();
        this.stepOrder();
    }

    private void clampScroll() {
        this.scrollLists = Math.max(0, Math.min(this.scrollLists, OrderBookClient.lists().size() - this.listRowsLeft()));
        this.scrollLines = Math.max(0, Math.min(this.scrollLines, this.editLines.size() - this.lineRows()));
        this.scrollWatch = Math.max(0, Math.min(this.scrollWatch, OrderBookClient.watches().size() - this.watchRows()));
    }

    private int listRowsLeft() {
        return Math.max(1, (this.listBottom() - (this.top + 32)) / LIST_ROW);
    }

    private int listBottom() {
        return this.create ? this.areaBottom() - 34 : this.areaBottom() - 17;
    }

    void openBlueprint() {
        this.commitEdits();
        this.deleteArmed = false;
        if (this.minecraft != null) {
            this.minecraft.setScreen(new BlueprintScreen(this, this.parent));
        }
    }

    private void newList() {
        this.commitEdits();
        String name = Component.translatable("scc.gui.orderlist.defaultname",
                OrderBookClient.lists().size() + 1).getString();
        OrderBookClient.send(this.terminal, "save", OrderBookClient.encode("", name, true, List.of()));
        this.deleteArmed = false;
    }

    private void deleteList() {
        if (this.editId.isEmpty()) {
            return;
        }
        if (!this.deleteArmed) {
            this.deleteArmed = true;
            this.rebuild();
        } else {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", this.editId);
            OrderBookClient.send(this.terminal, "delete", tag);
            this.deleteArmed = false;
            selectedId = "";
        }
    }

    private void save() {
        if (!this.editId.isEmpty()) {
            OrderBookClient.send(this.terminal, "save",
                    OrderBookClient.encode(this.editId, this.editName, this.editTopUp, this.editLines));
        }
    }

    private void commitEdits() {
        if (this.nameBox != null && this.nameBox.isFocused()) {
            this.nameBox.setFocused(false);
            String name = this.nameBox.getValue().strip();
            if (!name.isEmpty() && !name.equals(this.editName)) {
                this.editName = name;
                this.save();
            }
        }
        if (this.editRow >= 0) {
            if (watchPage) {
                this.commitMin();
            } else {
                this.commitAmount();
            }
        }
        this.setFocused(null);
    }

    private void commitAmount() {
        int row = this.editRow;
        this.editRow = -1;
        this.amountBox.setFocused(false);
        if (row < 0 || row >= this.editLines.size()) {
            return;
        }
        long amount = AmountMath.eval(this.amountBox.getValue());
        if (amount == Long.MIN_VALUE) {
            return;
        }
        amount = Math.max(1L, Math.min(1000000L, amount));
        OrderBookClient.Line line = this.editLines.get(row);
        if (amount != line.amount()) {
            this.editLines.set(row, new OrderBookClient.Line(line.key(), amount));
            this.save();
            this.restartPreview();
        }
    }

    private void commitMin() {
        int row = this.editRow;
        this.editRow = -1;
        this.minBox.setFocused(false);
        List<OrderBookClient.Watch> watches = OrderBookClient.watches();
        if (row < 0 || row >= watches.size()) {
            return;
        }
        long min = this.minBox.getValue().isBlank() ? 0L : AmountMath.eval(this.minBox.getValue());
        if (min == Long.MIN_VALUE) {
            return;
        }
        min = Math.max(0L, min);
        OrderBookClient.Watch watch = watches.get(row);
        if (min != watch.threshold()) {
            this.configure(watch, watch.alarm(), min, watch.stallMinutes());
        }
    }

    private boolean addLine(StackKey key, long amount) {
        if (key == null || this.editId.isEmpty()) {
            return false;
        }
        for (int index = 0; index < this.editLines.size(); index++) {
            if (this.editLines.get(index).key().equals(key)) {
                this.editLines.set(index, new OrderBookClient.Line(key,
                        Math.min(1000000L, this.editLines.get(index).amount() + amount)));
                return true;
            }
        }
        if (this.editLines.size() >= 256) {
            return false;
        }
        this.editLines.add(new OrderBookClient.Line(key, Math.max(1L, Math.min(1000000L, amount))));
        return true;
    }

    private static long stackOf(StackKey key) {
        try {
            return Math.max(1, key.display().getMaxStackSize());
        } catch (Throwable error) {
            return 64L;
        }
    }

    private void importInventory() {
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        LinkedHashMap<StackKey, Long> counts = new LinkedHashMap<>();
        Inventory inventory = this.minecraft.player.getInventory();
        for (int index = 0; index < inventory.items.size(); index++) {
            ItemStack stack = inventory.items.get(index);
            if (stack.isEmpty()) {
                continue;
            }
            StackKey key = stack.isDamageableItem() ? StackKey.of(stack.getItem()) : StackKey.of(stack);
            if (key != null) {
                counts.merge(key, (long) stack.getCount(), Long::sum);
            }
        }
        int added = 0;
        for (Map.Entry<StackKey, Long> entry : counts.entrySet()) {
            if (this.addLine(entry.getKey(), entry.getValue())) {
                added++;
            }
        }
        this.finishImport(added);
    }

    private void importBookmarks() {
        int added = 0;
        for (StackKey key : readBookmarks()) {
            if (this.addLine(key, stackOf(key))) {
                added++;
            }
        }
        this.finishImport(added);
    }

    private void importClipboard() {
        this.commitEdits();
        this.deleteArmed = false;
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        CompoundTag tag = new CompoundTag();
        String name = Component.translatable("create.materialChecklist").getString();
        if (name.equals("create.materialChecklist")) {
            name = Component.translatable("scc.gui.orderlist.clipboard").getString();
        }
        tag.putString("name", name);
        OrderBookClient.send(this.terminal, "clipboard", tag);
        this.status = Component.translatable("scc.gui.orderlist.clipboard.search").getString();
        this.statusColor = SccGui.MUTED;
        this.rebuild();
    }

    private void showClip(CompoundTag tag) {
        String reply = tag.getString("r");
        int checked = tag.getInt("checked");
        switch (reply) {
            case "none" -> {
                this.status = Component.translatable("scc.gui.orderlist.clipboard.none").getString();
                this.statusColor = SccGui.WARN;
            }
            case "done" -> {
                this.status = Component.translatable("scc.gui.orderlist.clipboard.done", checked).getString();
                this.statusColor = SccGui.GOOD;
            }
            case "full" -> {
                this.status = Component.translatable("scc.msg.orderlist.full", 24).getString();
                this.statusColor = SccGui.WARN;
            }
            case "cut" -> {
                this.status = Component.translatable("scc.gui.orderlist.clipboard.cut",
                        tag.getInt("lines"), tag.getInt("dropped")).getString();
                this.statusColor = SccGui.WARN;
            }
            case "imported" -> {
                this.status = Component.translatable("scc.gui.orderlist.clipboard.imported",
                        tag.getInt("lines"), checked).getString();
                this.statusColor = SccGui.GOOD;
            }
            default -> {
                this.status = "";
                return;
            }
        }
        if (tag.getBoolean("net")) {
            this.status = this.status + " "
                    + Component.translatable("scc.gui.orderlist.clipboard.net").getString();
        }
    }

    private void finishImport(int added) {
        this.status = Component.translatable(added > 0
                ? "scc.gui.orderlist.imported" : "scc.gui.orderlist.imported.none", added).getString();
        this.statusColor = added > 0 ? SccGui.GOOD : SccGui.WARN;
        if (added > 0) {
            this.save();
            this.restartPreview();
        }
        this.rebuild();
    }

    static List<StackKey> readBookmarks() {
        ArrayList<StackKey> bookmarks = new ArrayList<>();
        try {
            Path root = FabricLoader.getInstance().getConfigDir().resolve("jei").resolve("world");
            if (!Files.isDirectory(root)) {
                return bookmarks;
            }
            List<Path> files;
            try (var stream = Files.walk(root, 4)) {
                files = stream.filter(path -> path.getFileName().toString().equals("bookmarks.json")).toList();
            }
            if (files.isEmpty()) {
                return bookmarks;
            }
            Path chosen = null;
            String world = worldName();
            if (world != null) {
                for (Path file : files) {
                    String name = file.getParent().getFileName().toString();
                    if (name.equals(world) || name.equals(world.replaceAll("[^A-Za-z0-9_ ()-]", "_"))) {
                        chosen = file;
                    }
                }
            }
            if (chosen == null) {
                long newest = Long.MIN_VALUE;
                for (Path file : files) {
                    long modified = Files.getLastModifiedTime(file).toMillis();
                    if (modified > newest) {
                        newest = modified;
                        chosen = file;
                    }
                }
            }
            if (chosen == null) {
                return bookmarks;
            }
            JsonElement parsed;
            try (BufferedReader reader = Files.newBufferedReader(chosen, StandardCharsets.UTF_8)) {
                parsed = JsonParser.parseReader(reader);
            }
            if (!parsed.isJsonArray()) {
                return bookmarks;
            }
            LinkedHashSet<StackKey> unique = new LinkedHashSet<>();
            for (JsonElement element : (JsonArray) parsed) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject object = element.getAsJsonObject();
                if (!object.has("ingredient") || !object.get("ingredient").isJsonObject()
                        || (object.has("type") && !"item_stack".equals(object.get("type").getAsString()))) {
                    continue;
                }
                JsonObject ingredient = object.getAsJsonObject("ingredient");
                if (!ingredient.has("id")) {
                    continue;
                }
                ResourceLocation id = ResourceLocation.tryParse(ingredient.get("id").getAsString());
                if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) {
                    continue;
                }
                Item item = BuiltInRegistries.ITEM.get(id);
                if (item == Items.AIR) {
                    continue;
                }
                StackKey key = StackKey.of(item);
                if (key != null) {
                    unique.add(key);
                }
            }
            bookmarks.addAll(unique);
            SccLog.info("orderlist", "JEI bookmarks from " + root.relativize(chosen) + ": " + bookmarks.size() + " item(s)");
        } catch (Exception error) {
            SccLog.caught("orderlist", "reading JEI bookmarks", error);
        }
        return bookmarks;
    }

    @Nullable
    private static String worldName() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSingleplayerServer() == null) {
            return null;
        }
        try {
            return minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT)
                    .toAbsolutePath().normalize().getFileName().toString();
        } catch (Throwable error) {
            return null;
        }
    }

    private void sendWatch(StackKey key, boolean watching) {
        CompoundTag tag = new CompoundTag();
        tag.putString("k", key.encode());
        tag.putBoolean("on", watching);
        OrderBookClient.send(this.terminal, "watch", tag);
    }

    private void configure(OrderBookClient.Watch watch, boolean alarm, long min, int stall) {
        CompoundTag tag = new CompoundTag();
        tag.putString("k", watch.key().encode());
        tag.putBoolean("alarm", alarm);
        tag.putLong("min", Math.max(0L, min));
        tag.putInt("stall", stall);
        OrderBookClient.send(this.terminal, "watchcfg", tag);
    }

    private void watchPinned() {
        int room = 32 - OrderBookClient.watches().size();
        int added = 0;
        for (String encoded : PinStore.get().pinned) {
            if (added >= room) {
                break;
            }
            StackKey key = StackKey.decode(encoded);
            if (key != null && OrderBookClient.watch(key) == null) {
                this.sendWatch(key, true);
                added++;
            }
        }
        this.status = Component.translatable("scc.gui.watch.pinned.done", added).getString();
        this.statusColor = added > 0 ? SccGui.GOOD : SccGui.MUTED;
    }

    private void openPicker() {
        this.commitEdits();
        this.picking = true;
        this.pickBox.setValue("");
        this.pickQuery = "\u0000";
        this.scrollPick = 0;
        this.setFocused(this.pickBox);
        this.pickBox.setFocused(true);
        this.rebuild();
    }

    private void refreshPick() {
        String query = this.pickBox.getValue().trim().toLowerCase(Locale.ROOT);
        boolean due = SearchQuery.refilterDue(this.pickSlow, this.pickGen, this.pickAt);
        if (!query.equals(this.pickQuery) || due) {
            if (!query.equals(this.pickQuery)) {
                SearchQuery.dropPending();
            }
            this.pickQuery = query;
            this.pickGen = SearchQuery.generation();
            this.pickAt = Util.getMillis();
            SearchQuery.allowInline(3000000L);
            try {
                this.refreshPickNow(query);
            } finally {
                SearchQuery.endInline();
            }
        }
    }

    /**
     * Rebuilds the picker from the terminal storage snapshot. The original
     * walked {@code TerminalBlockEntity.snapshot()}; the Fabric terminal screen
     * only keeps the bounded {@link TerminalSnapshotPayload}, which carries the
     * same item entries.
     */
    private void refreshPickNow(String query) {
        SearchQuery parsed = SearchQuery.parse(query);
        this.pickSlow = parsed.isSlow();
        String plain = parsed.isPlainText() ? String.join(" ", parsed.plainWords()) : "";
        this.pickResults.clear();
        LinkedHashSet<StackKey> stored = new LinkedHashSet<>();
        if (this.parent.snapshot != null) {
            for (TerminalSnapshotPayload.Entry entry : this.parent.snapshot.entries()) {
                if (entry.kind() != TerminalSnapshotPayload.KIND_ITEM || !entry.isItem()) {
                    continue;
                }
                StackKey key = TerminalList.keyOf(entry);
                if (key != null) {
                    stored.add(key);
                }
            }
        }
        for (StackKey key : stored) {
            if (parsed.matches(key)) {
                this.pickResults.add(key);
            }
        }
        if (!plain.isEmpty()) {
            this.pickResults.sort(Comparator.comparing(key -> !TerminalList.lowerName(key).startsWith(plain)));
        }
        RecipeBook book = AnalysisManager.get().book();
        if (book != null) {
            ArrayList<StackKey> craftable = new ArrayList<>();
            for (StackKey key : book.craftableItems()) {
                if (!stored.contains(key) && parsed.matches(key)) {
                    craftable.add(key);
                }
            }
            craftable.sort(Comparator.<StackKey, Boolean>comparing(
                            key -> !plain.isEmpty() && !TerminalList.lowerName(key).startsWith(plain))
                    .thenComparing(TerminalList::lowerName));
            this.pickResults.addAll(craftable);
        }
        if (this.pickResults.size() > 2000) {
            this.pickResults.subList(2000, this.pickResults.size()).clear();
        }
    }

    private int pickCols() {
        return Math.max(1, (this.rw() - 8) / 18);
    }

    private int pickRows() {
        return Math.max(1, (this.areaBottom() - (this.top + 56)) / 18);
    }

    private void picked(StackKey key) {
        if (watchPage) {
            if (OrderBookClient.watch(key) == null) {
                this.sendWatch(key, true);
            }
            this.status = Component.translatable("scc.gui.watch.added", TerminalList.nameOf(key)).getString();
            this.statusColor = SccGui.GOOD;
        } else if (this.addLine(key, stackOf(key))) {
            this.save();
            this.restartPreview();
            this.status = Component.translatable("scc.gui.orderlist.added", TerminalList.nameOf(key)).getString();
            this.statusColor = SccGui.GOOD;
        }
    }

    private void restartPreview() {
        this.preview.clear();
        this.previewAt = 0;
        this.previewStamp = Long.MIN_VALUE;
    }

    /**
     * Items available in the terminal storage, rebuilt from the bounded
     * snapshot (the original read {@code NetworkTerminalScreen.stock()}).
     */
    private static Map<StackKey, Long> stockOf(SccNetworkTerminalScreen<?> screen) {
        Map<StackKey, Long> stock = new HashMap<>();
        if (screen.snapshot != null) {
            for (TerminalSnapshotPayload.Entry entry : screen.snapshot.entries()) {
                if (entry.kind() != TerminalSnapshotPayload.KIND_ITEM || !entry.isItem()) {
                    continue;
                }
                StackKey key = TerminalList.keyOf(entry);
                if (key != null) {
                    stock.merge(key, entry.count(), Long::sum);
                }
            }
        }
        return stock;
    }

    /**
     * Advances the plan preview one slice at a time.
     *
     * <p>The original also merged the terminal job report into the stamp and
     * the "on order" map; that report is server-side only in the port, so the
     * snapshot identity is the stamp and "on order" stays empty.</p>
     */
    private void stepPreview() {
        if (watchPage || this.editId.isEmpty()) {
            return;
        }
        long now = Util.getMillis();
        Map<StackKey, Long> stock = stockOf(this.parent);
        long stamp = System.identityHashCode(this.parent.snapshot);
        if (this.previewStamp == Long.MIN_VALUE
                || (stamp != this.previewStamp && now - this.previewBuiltAt > 5000L
                        && this.previewAt >= this.editLines.size())) {
            this.previewStamp = stamp;
            this.previewBuiltAt = now;
            this.preview.clear();
            this.previewAt = 0;
            this.previewStock = stock;
            this.previewOnOrder = Map.of();
            this.runningStock = new HashMap<>(stock);
            if (this.editTopUp) {
                for (OrderBookClient.Line line : this.editLines) {
                    long have = stock.getOrDefault(line.key(), 0L);
                    long covered = Math.min(have, line.amount());
                    if (covered > 0L) {
                        this.runningStock.merge(line.key(), -covered, Long::sum);
                    }
                }
            }
        }
        for (long deadline = System.nanoTime() + 4000000L;
                this.previewAt < this.editLines.size() && System.nanoTime() < deadline;
                this.previewAt++) {
            OrderBookClient.Line line = this.editLines.get(this.previewAt);
            long started = System.nanoTime();
            Row row = this.computeRow(line);
            this.slowestRow = Math.max(this.slowestRow, System.nanoTime() - started);
            this.preview.add(row);
        }
    }

    /**
     * Plans one order line.
     *
     * <p>Adaptation: the original tried {@code Ae2Book}, then the incremental
     * {@code CraftSim} review (with a time budget) and finally
     * {@code TradeBook}. This row does not use AE2 or CraftSim, so it tries
     * {@link TradeBook#plan} and, when that finds nothing, asks
     * {@link RequesterPlanner} only for its missing materials.</p>
     */
    private Row computeRow(OrderBookClient.Line line) {
        StackKey key = line.key();
        long have = this.previewStock.getOrDefault(key, 0L);
        long coming = this.previewOnOrder.getOrDefault(key, 0L);
        long toOrder = this.editTopUp ? Math.max(0L, line.amount() - have - coming) : line.amount();
        if (toOrder <= 0L) {
            return new Row(key, line.amount(), have, coming, 0L, State.STOCKED, null, Map.of());
        }
        RecipeBook book = AnalysisManager.get().book();
        StackKey orderKey = book == null ? null : book.orderKeyFor(key);
        StackKey target = orderKey != null ? orderKey : key;
        int amount = (int) Math.min(Integer.MAX_VALUE, toOrder);
        try {
            List<CraftStep> steps = TradeBook.plan(target, amount, this.runningStock);
            if (steps != null && !steps.isEmpty()) {
                this.consume(steps);
                return new Row(key, line.amount(), have, coming, toOrder, State.CRAFT, steps, Map.of());
            }
        } catch (Throwable error) {
            SccLog.caught("orderlist", "plan for " + RecipeUtil.nameOf(target), error);
        }
        if (orderKey == null && TradeBook.offerFor(key) == null) {
            return new Row(key, line.amount(), have, coming, toOrder, State.NORECIPE, null, Map.of());
        }
        Map<StackKey, Long> missing = new LinkedHashMap<>();
        try {
            RequesterPlanner.Plan plan = RequesterPlanner.plan(target, amount, this.runningStock);
            for (CalcResult.Entry entry : plan.missing()) {
                missing.merge(entry.item(), entry.amount(), Long::sum);
            }
        } catch (Throwable error) {
            SccLog.caught("orderlist", "review for " + RecipeUtil.nameOf(target), error);
        }
        return new Row(key, line.amount(), have, coming, toOrder, State.MISSING, null, missing);
    }

    private void consume(List<CraftStep> steps) {
        HashMap<StackKey, Long> used = new HashMap<>();
        for (CraftStep step : steps) {
            for (CraftStep.Ing input : step.inputs()) {
                if (input.consumed()) {
                    used.merge(input.item(), input.count() * step.crafts(), Long::sum);
                }
            }
            used.merge(step.output(), -step.promised(), Long::sum);
        }
        used.forEach((key, amount) -> {
            if (amount > 0L) {
                this.runningStock.merge(key, -amount, Long::sum);
            }
        });
    }

    private void orderAll() {
        this.commitEdits();
        if (this.editLines.isEmpty()) {
            return;
        }
        this.sentKeys.clear();
        this.sentTotal = 0;
        this.waitingLines = 0;
        this.status = null;
        SccSoundGate.uiThrottled(SccSounds.ORDER_PLACED, 0.6F, 1.0F, 150L);
        this.startOrderRound();
    }

    private void startOrderRound() {
        this.restartPreview();
        this.orderPending = true;
    }

    private void stepOrder() {
        if (watchPage || this.editId.isEmpty()) {
            return;
        }
        boolean ready = this.previewStamp != Long.MIN_VALUE && this.previewAt >= this.editLines.size();
        if (this.orderPending) {
            if (ready) {
                this.orderPending = false;
                this.sendOrders();
            }
        } else if (this.waitingLines > 0 && Util.getMillis() - this.lastSent > 5000L && this.freeSlots() > 0) {
            this.startOrderRound();
        }
    }

    /**
     * Free slots in the terminal job queue. The port terminal does not expose
     * the server job report to this screen, so the original 44-slot cap is used.
     */
    private int freeSlots() {
        return devBatchCap > 0 ? Math.min(44, devBatchCap) : 44;
    }

    private void sendOrders() {
        int free = this.freeSlots();
        ArrayList<String> plans = new ArrayList<>();
        int notBuildable = 0;
        int stocked = 0;
        int waiting = 0;
        for (Row row : this.preview) {
            if (this.sentKeys.contains(row.key())) {
                continue;
            }
            if (row.state() == State.STOCKED) {
                stocked++;
            } else if (row.plan() == null) {
                notBuildable++;
            } else if (plans.size() >= free) {
                waiting++;
            } else {
                plans.add(encode(row.plan()));
                this.sentKeys.add(row.key());
            }
        }
        boolean firstRound = this.sentTotal == 0;
        this.waitingLines = waiting;
        if (plans.isEmpty()) {
            if (waiting > 0) {
                this.status = Component.translatable("scc.gui.orderlist.queuefull", waiting).getString();
                this.statusColor = SccGui.WARN;
                this.lastSent = Util.getMillis();
            } else if (firstRound) {
                this.status = Component.translatable(notBuildable > 0
                        ? "scc.gui.orderlist.nothing.buildable" : "scc.gui.orderlist.nothing", stocked).getString();
                this.statusColor = notBuildable > 0 ? SccGui.BAD : SccGui.GOOD;
            }
            return;
        }
        ListTag chunk = new ListTag();
        int chars = 0;
        int skipped = firstRound ? notBuildable : 0;
        for (String plan : plans) {
            if (!chunk.isEmpty() && chars + plan.length() > PAYLOAD_CHARS) {
                this.sendChunk(chunk, skipped);
                skipped = 0;
                chunk = new ListTag();
                chars = 0;
            }
            chunk.add(StringTag.valueOf(plan));
            chars += plan.length();
        }
        this.sendChunk(chunk, skipped);
        this.sentTotal += plans.size();
        this.lastSent = Util.getMillis();
        SccLog.info("orderlist", "\"" + this.editName + "\": " + plans.size() + " plan(s) sent, "
                + notBuildable + " line(s) not buildable, " + stocked + " already in stock, "
                + waiting + " waiting for room in the job queue");
        if (waiting > 0) {
            this.status = Component.translatable("scc.gui.orderlist.sent.wave", this.sentTotal, waiting).getString();
            this.statusColor = SccGui.ACCENT;
        } else {
            this.status = Component.translatable("scc.gui.orderlist.sent", this.sentTotal).getString();
            this.statusColor = SccGui.GOOD;
        }
        this.previewBuiltAt = Util.getMillis() - 3000L;
    }

    /** Same wire format as the original {@code CraftSim.encode}. */
    private static String encode(List<CraftStep> steps) {
        StringBuilder encoded = new StringBuilder(steps.size() * 80);
        for (CraftStep step : steps) {
            encoded.append(step.encode()).append('\n');
        }
        return encoded.toString();
    }

    private void sendChunk(ListTag plans, int skipped) {
        CompoundTag tag = new CompoundTag();
        tag.putString("name", this.editName);
        tag.put("plans", plans);
        tag.putInt("skipped", skipped);
        OrderBookClient.send(this.terminal, "order", tag);
    }

    private void devDump() {
        SuperCoolCalculator.LOGGER.info(
                "[ui] orderlist \"{}\": {} line(s), preview {}/{}, pending={}, sent={}, waiting={}, free={}, slowest row {} ms, status={}",
                this.editName, this.editLines.size(), this.previewAt, this.editLines.size(),
                this.orderPending, this.sentTotal, this.waitingLines, this.freeSlots(),
                this.slowestRow / 1000000L, this.status);
        for (Row row : this.preview) {
            SuperCoolCalculator.LOGGER.info(
                    "[ui]   {} x{} have={} coming={} order={} -> {}{}",
                    row.key(), row.amount(), row.have(), row.onOrder(), row.toOrder(), row.state(),
                    row.missing().isEmpty() ? "" : " missing " + row.missing());
        }
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.summaryTip = null;
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        SccGui.rail(graphics, this.left - 14 - 2, this.top + 16, 17, 36);
        SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
        String title = Component.translatable(watchPage
                ? "scc.gui.watch.title" : "scc.gui.orderlist.title").getString();
        graphics.drawString(this.font, title, this.left + 6, this.top + 4, SccGui.ACCENT, false);
        String shared = Component.translatable("scc.gui.orderlist.shared").getString();
        SccGui.clipped(graphics, this.font, shared, this.left + 12 + this.font.width(title),
                this.top + 4, this.panelW - 24 - this.font.width(title), SccGui.MUTED);
        SccButton.renderAll(this.tabs, graphics, this.font, mouseX, mouseY);
        StackKey hoveredPick = null;
        List<Component> tip = null;
        if (OrderBookClient.noController()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.orderlist.nocontroller"),
                    this.left + 14, this.top + 40, this.panelW - 28, 4, SccGui.WARN);
        } else if (!OrderBookClient.known(this.terminal)) {
            graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.loading").getString(),
                    this.left + 14, this.top + 40, SccGui.MUTED, false);
        } else if (this.picking) {
            if (!watchPage) {
                this.renderListColumn(graphics, mouseX, mouseY);
            }
            hoveredPick = this.renderPicker(graphics, mouseX, mouseY);
        } else if (watchPage) {
            tip = this.renderWatch(graphics, mouseX, mouseY);
        } else {
            this.renderListColumn(graphics, mouseX, mouseY);
            tip = this.renderLines(graphics, mouseX, mouseY);
        }
        if (this.status != null) {
            SccGui.clipped(graphics, this.font, this.status,
                    this.left + 6, this.top + this.panelH - 16, this.panelW - 186, this.statusColor);
        } else if (!watchPage && !this.picking && !this.editId.isEmpty()) {
            this.renderSummary(graphics, mouseX, mouseY);
        }
        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (!SccButton.renderTooltips(this.tabs, graphics, this.font, mouseX, mouseY)
                && !SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (this.summaryTip != null) {
                SccGui.tooltip(graphics, this.font, this.summaryTip, mouseX, mouseY);
            } else if (tip != null) {
                SccGui.tooltip(graphics, this.font, tip, mouseX, mouseY);
            } else if (hoveredPick != null) {
                ArrayList<Component> lines = new ArrayList<>(
                        SccGui.itemTooltip(this.minecraft, hoveredPick.display()));
                lines.add(Component.translatable(watchPage
                        ? "scc.gui.watch.pick.tip" : "scc.gui.orderlist.pick.tip").withStyle(ChatFormatting.AQUA));
                SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            }
        }
    }

    private void renderListColumn(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.left + 6;
        graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.lists").getString(),
                x, this.top + 20, SccGui.MUTED, false);
        int top = this.top + 32;
        SccGui.inset(graphics, x, top - 1, LEFT_W, this.listBottom() - top + 1);
        List<OrderBookClient.ListView> lists = OrderBookClient.lists();
        if (lists.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.orderlist.empty"),
                    x + 4, top + 3, LEFT_W - 8, 6, SccGui.MUTED);
            return;
        }
        int rows = this.listRowsLeft();
        for (int row = 0; row < rows; row++) {
            int index = this.scrollLists + row;
            if (index >= lists.size()) {
                break;
            }
            OrderBookClient.ListView list = lists.get(index);
            int y = top + row * LIST_ROW;
            boolean selected = list.id().equals(this.editId);
            boolean hover = mouseX >= x && mouseX < x + LEFT_W && mouseY >= y && mouseY < y + LIST_ROW;
            if (selected) {
                graphics.fill(x + 1, y, x + LEFT_W - 1, y + LIST_ROW, SccGui.ROW_SELECTED);
            } else if (hover) {
                graphics.fill(x + 1, y, x + LEFT_W - 1, y + LIST_ROW, SccGui.ROW_HOVER);
            }
            String count = String.valueOf(list.lines().size());
            SccGui.clipped(graphics, this.font, list.name(), x + 4, y + 2,
                    LEFT_W - 12 - this.font.width(count), selected ? SccGui.TEXT : SccGui.LIGHT_TEXT);
            SccGui.rightAligned(graphics, this.font, count, x + LEFT_W - 4, y + 2, SccGui.MUTED);
        }
    }

    @Nullable
    private List<Component> renderLines(GuiGraphics graphics, int mouseX, int mouseY) {
        if (this.editId.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.orderlist.pickone"),
                    this.rx() + 4, this.top + 40, this.rw() - 8, 4, SccGui.MUTED);
            return null;
        }
        int x = this.rx();
        int width = this.rw();
        this.nameBox.renderInto(graphics, this.font, x, this.top + 19, width - 102, 14,
                Component.translatable("scc.gui.orderlist.name").getString());
        int columns = this.top + 38;
        graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.col.item").getString(),
                x + 2, columns, SccGui.MUTED, false);
        SccGui.rightAligned(graphics, this.font, Component.translatable(this.editTopUp
                        ? "scc.gui.orderlist.col.target" : "scc.gui.orderlist.col.amount").getString(),
                this.colAmount(), columns, SccGui.MUTED);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.orderlist.col.stock").getString(),
                this.colStock(), columns, SccGui.MUTED);
        graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.col.state").getString(),
                this.colStatus() + 4, columns, SccGui.MUTED, false);
        SccGui.hLine(graphics, x, columns + 9, width, SccGui.HEADER_LINE);
        if (this.editLines.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.orderlist.nolines"),
                    x + 4, this.lineTop() + 4, width - 8, 4, SccGui.MUTED);
            return null;
        }
        List<Component> tip = null;
        int rows = this.lineRows();
        for (int row = 0; row < rows; row++) {
            int index = this.scrollLines + row;
            if (index >= this.editLines.size()) {
                break;
            }
            OrderBookClient.Line line = this.editLines.get(index);
            int y = this.lineY(row);
            if (index % 2 == 1) {
                graphics.fill(x, y, x + width, y + ROW_H, SccGui.ROW_ALT);
            }
            SccGui.slot(graphics, x, y);
            graphics.renderItem(line.key().display(), x + 1, y + 1);
            Row preview = index < this.preview.size() ? this.preview.get(index) : null;
            int nameRight = this.colAmount() - 46;
            boolean overName = mouseX >= x && mouseX < nameRight && mouseY >= y && mouseY < y + ROW_H;
            SccGui.clipped(graphics, this.font, TerminalList.nameOf(line.key()), x + 21, y + 5,
                    nameRight - x - 23, overName ? SccGui.ACCENT : SccGui.TEXT);
            int amountX = this.colAmount() - 44;
            if (this.editRow == index) {
                this.amountBox.renderInto(graphics, this.font, amountX, y + 2, 44, 14, "");
                Component hint = AmountMath.hint(this.amountBox.getValue(), 1L, 1000000L);
                if (hint != null) {
                    int hintWidth = this.font.width(hint);
                    graphics.fill(amountX - hintWidth - 6, y + 2, amountX - 1, y + 16, SccGui.BG);
                    AmountMath.drawHint(graphics, this.font, this.amountBox.getValue(),
                            1L, 1000000L, amountX - 3, y + 5);
                }
            } else {
                boolean overAmount = mouseX >= amountX && mouseX < this.colAmount()
                        && mouseY >= y && mouseY < y + ROW_H;
                if (overAmount) {
                    graphics.fill(amountX, y + 2, this.colAmount(), y + 16, SccGui.ROW_HOVER);
                }
                SccGui.rightAligned(graphics, this.font, SccGui.num(line.amount()),
                        this.colAmount() - 3, y + 5, SccGui.TEXT);
                if (overAmount) {
                    tip = List.of(
                            Component.translatable("scc.gui.orderlist.amount.tip").withStyle(ChatFormatting.GRAY),
                            Component.translatable("scc.gui.amount.math.tip").withStyle(ChatFormatting.DARK_GRAY));
                }
            }
            long have = preview != null ? preview.have() : this.previewStock.getOrDefault(line.key(), 0L);
            SccGui.rightAligned(graphics, this.font, SccGui.shortNumber(have),
                    this.colStock(), y + 5, have >= line.amount() ? SccGui.GOOD : SccGui.MUTED);
            String stateText;
            int stateColor;
            if (preview == null) {
                stateText = "â€¦";
                stateColor = SccGui.MUTED;
            } else {
                switch (preview.state()) {
                    case STOCKED -> {
                        stateText = Component.translatable(preview.onOrder() > 0L && preview.have() < preview.amount()
                                ? "scc.gui.orderlist.state.coming" : "scc.gui.orderlist.state.stocked").getString();
                        stateColor = SccGui.GOOD;
                    }
                    case CRAFT -> {
                        stateText = Component.translatable("scc.gui.orderlist.state.craft",
                                SccGui.shortNumber(preview.toOrder())).getString();
                        stateColor = SccGui.ACCENT;
                    }
                    case MISSING -> {
                        stateText = Component.translatable("scc.gui.orderlist.state.missing",
                                SccGui.shortNumber(preview.toOrder())).getString();
                        stateColor = SccGui.BAD;
                    }
                    case SLOW -> {
                        stateText = Component.translatable("scc.gui.orderlist.state.slow").getString();
                        stateColor = SccGui.MUTED;
                    }
                    case NORECIPE, PENDING -> {
                        stateText = Component.translatable("scc.gui.orderlist.state.norecipe").getString();
                        stateColor = SccGui.WARN;
                    }
                    default -> {
                        stateText = Component.translatable("scc.gui.orderlist.state.norecipe").getString();
                        stateColor = SccGui.WARN;
                    }
                }
            }
            SccGui.clipped(graphics, this.font, stateText, this.colStatus() + 4, y + 5, 84, stateColor);
            boolean overState = mouseX >= this.colStatus() && mouseX < this.colStatus() + 88
                    && mouseY >= y && mouseY < y + ROW_H;
            if (overState && preview != null) {
                tip = this.rowTip(preview);
            }
            if (overName) {
                ArrayList<Component> lines = new ArrayList<>(
                        SccGui.itemTooltip(this.minecraft, line.key().display()));
                lines.add(Component.translatable("scc.gui.orderlist.row.tip").withStyle(ChatFormatting.AQUA));
                tip = lines;
            }
        }
        if (this.editLines.size() > rows) {
            int top = this.lineTop();
            int track = rows * ROW_H;
            int thumb = Math.max(10, track * rows / this.editLines.size());
            int offset = top + (track - thumb) * this.scrollLines / Math.max(1, this.editLines.size() - rows);
            graphics.fill(x + width + 2, top, x + width + 4, top + track, SccGui.SCROLL_TRACK);
            graphics.fill(x + width + 2, offset, x + width + 4, offset + thumb, SccGui.SCROLL_THUMB);
        }
        return tip;
    }

    private List<Component> rowTip(Row row) {
        ArrayList<Component> tip = new ArrayList<>();
        tip.add(Component.literal(TerminalList.nameOf(row.key())).withStyle(ChatFormatting.WHITE));
        tip.add(Component.translatable("scc.gui.orderlist.tip.have",
                SccGui.num(row.have())).withStyle(ChatFormatting.GRAY));
        if (row.onOrder() > 0L) {
            tip.add(Component.translatable("scc.gui.orderlist.tip.coming",
                    SccGui.num(row.onOrder())).withStyle(ChatFormatting.GRAY));
        }
        tip.add(Component.translatable("scc.gui.orderlist.tip.order",
                SccGui.num(row.toOrder())).withStyle(ChatFormatting.AQUA));
        if (row.state() == State.CRAFT && row.plan() != null) {
            tip.add(Component.translatable("scc.gui.orderlist.tip.steps",
                    row.plan().size()).withStyle(ChatFormatting.GRAY));
        }
        if (row.state() == State.NORECIPE) {
            tip.add(Component.translatable("scc.gui.orderlist.tip.norecipe").withStyle(ChatFormatting.GOLD));
        }
        if (row.state() == State.SLOW) {
            tip.add(Component.translatable("scc.gui.orderlist.tip.slow").withStyle(ChatFormatting.GRAY));
        }
        if (row.state() == State.MISSING) {
            tip.add(Component.translatable("scc.gui.orderlist.tip.missing").withStyle(ChatFormatting.RED));
            int shown = 0;
            for (Map.Entry<StackKey, Long> entry : row.missing().entrySet()) {
                if (shown++ >= 6) {
                    break;
                }
                tip.add(Component.literal("  " + SccGui.num(entry.getValue()) + " x "
                        + TerminalList.nameOf(entry.getKey())).withStyle(ChatFormatting.GRAY));
            }
        }
        return tip;
    }

    private void renderSummary(GuiGraphics graphics, int mouseX, int mouseY) {
        this.summaryTip = null;
        if (this.preview.size() < this.editLines.size()) {
            String text = this.orderPending
                    ? Component.translatable("scc.gui.orderlist.ordering",
                            this.preview.size(), this.editLines.size()).getString()
                    : Component.translatable("scc.gui.orderlist.computing.count",
                            this.preview.size(), this.editLines.size()).getString();
            SccGui.clipped(graphics, this.font, text, this.left + 6, this.top + this.panelH - 16,
                    this.panelW - 186, this.orderPending ? SccGui.ACCENT : SccGui.MUTED);
            return;
        }
        int stocked = 0;
        int craft = 0;
        int lacking = 0;
        LinkedHashMap<StackKey, Long> missing = new LinkedHashMap<>();
        for (Row row : this.preview) {
            switch (row.state()) {
                case STOCKED -> stocked++;
                case CRAFT, SLOW -> craft++;
                case MISSING, NORECIPE, PENDING -> {
                    lacking++;
                    row.missing().forEach((key, amount) -> missing.merge(key, amount, Long::sum));
                }
                default -> {
                    lacking++;
                    row.missing().forEach((key, amount) -> missing.merge(key, amount, Long::sum));
                }
            }
        }
        String text = Component.translatable("scc.gui.orderlist.summary", stocked, craft, lacking).getString();
        int color = lacking > 0 ? SccGui.WARN : SccGui.GOOD;
        int x = this.left + 6;
        int y = this.top + this.panelH - 16;
        SccGui.clipped(graphics, this.font, text, x, y, this.panelW - 186, color);
        if (mouseX >= x && mouseX < x + Math.min(this.font.width(text), this.panelW - 186)
                && mouseY >= y - 2 && mouseY < y + 10 && !missing.isEmpty()) {
            ArrayList<Component> tip = new ArrayList<>();
            tip.add(Component.translatable("scc.gui.orderlist.tip.lacking").withStyle(ChatFormatting.RED));
            int shown = 0;
            for (Map.Entry<StackKey, Long> entry : missing.entrySet()) {
                if (shown++ >= 10) {
                    break;
                }
                tip.add(Component.literal("  " + SccGui.num(entry.getValue()) + " x "
                        + TerminalList.nameOf(entry.getKey())).withStyle(ChatFormatting.GRAY));
            }
            this.summaryTip = tip;
        }
    }

    /**
     * Watch rows: item, count, rate, state, sparkline, minimum editing and the
     * chart/threshold tooltips, like the original.
     */
    @Nullable
    private List<Component> renderWatch(GuiGraphics graphics, int mouseX, int mouseY) {
        this.summaryTip = null;
        int x = this.rx();
        int width = this.rw();
        List<OrderBookClient.Watch> watches = OrderBookClient.watches();
        graphics.drawString(this.font, Component.translatable("scc.gui.watch.count",
                watches.size(), 32).getString(), x, this.top + 22, SccGui.MUTED, false);
        if (watches.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.watch.empty"),
                    x + 4, this.watchTop() + 6, width - 8, 6, SccGui.MUTED);
            return null;
        }
        List<Component> tip = null;
        int rows = this.watchRows();
        int chartX = x + 150;
        int chartWidth = Math.max(40, width - 150 - 72);
        int ticksPerMinute = Math.max(1, OrderBookClient.ticksPerMinute());
        for (int row = 0; row < rows; row++) {
            int index = this.scrollWatch + row;
            if (index >= watches.size()) {
                break;
            }
            OrderBookClient.Watch watch = watches.get(index);
            int y = this.watchY(row);
            if (index % 2 == 1) {
                graphics.fill(x, y, x + width, y + WATCH_H, SccGui.ROW_ALT);
            }
            SccGui.slot(graphics, x, y + 6);
            graphics.renderItem(watch.key().display(), x + 1, y + 7);
            SccGui.clipped(graphics, this.font, TerminalList.nameOf(watch.key()), x + 21, y + 3,
                    126, SccGui.TEXT);
            String count = SccGui.shortNumber(watch.count()) + "  " + StockChart.rateText(watch.ratePerHour());
            graphics.drawString(this.font, count, x + 21, y + 12, SccGui.LIGHT_TEXT, false);
            Component state = StockChart.stateText(watch);
            SccGui.clipped(graphics, this.font, state.getString(), x + 21, y + 21, 126,
                    !watch.stalled() && !watch.low()
                            ? (watch.flowing() ? SccGui.GOOD : SccGui.MUTED) : SccGui.WARN);
            long[] values = longRange ? watch.coarse() : watch.fine();
            StockChart.draw(graphics, chartX, y + 3, chartWidth, 24, values, watch.threshold(),
                    StockChart.colorOf(watch));
            if (this.editRow == index) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 300.0F);
                graphics.fill(x + 19, y + 1, chartX - 2, y + WATCH_H - 1, SccGui.BG);
                graphics.drawString(this.font, Component.translatable("scc.gui.watch.min").getString(),
                        x + 21, y + 3, SccGui.MUTED, false);
                this.minBox.renderInto(graphics, this.font, x + 21, y + 13, chartX - x - 26, 14,
                        Component.translatable("scc.gui.watch.min.hint").getString());
                AmountMath.drawHint(graphics, this.font, this.minBox.getValue(), 0L,
                        2305843009213693951L, chartX - 5, y + 3);
                graphics.pose().popPose();
            }
            if (mouseX >= chartX && mouseX < chartX + chartWidth
                    && mouseY >= y + 3 && mouseY < y + WATCH_H - 3) {
                tip = this.watchTip(watch, values, ticksPerMinute);
            }
            if (mouseX >= x && mouseX < chartX && mouseY >= y && mouseY < y + WATCH_H) {
                tip = new ArrayList<>(List.of(
                        Component.literal(TerminalList.nameOf(watch.key())).withStyle(ChatFormatting.WHITE),
                        Component.translatable("scc.gui.watch.min.tip",
                                watch.threshold() > 0L ? SccGui.num(watch.threshold()) : "-")
                                .withStyle(ChatFormatting.GRAY)));
            }
        }
        return tip;
    }

    private List<Component> watchTip(OrderBookClient.Watch watch, long[] values, int ticksPerMinute) {
        ArrayList<Component> tip = new ArrayList<>();
        tip.add(Component.literal(TerminalList.nameOf(watch.key())).withStyle(ChatFormatting.WHITE));
        tip.add(Component.translatable(longRange
                ? "scc.gui.watch.range.day" : "scc.gui.watch.range.hour").withStyle(ChatFormatting.AQUA));
        long low = Long.MAX_VALUE;
        long high = Long.MIN_VALUE;
        for (long value : values) {
            if (value != Long.MIN_VALUE) {
                low = Math.min(low, value);
                high = Math.max(high, value);
            }
        }
        if (low != Long.MAX_VALUE) {
            tip.add(Component.translatable("scc.gui.watch.minmax", SccGui.num(low), SccGui.num(high))
                    .withStyle(ChatFormatting.GRAY));
        }
        tip.add(Component.translatable("scc.gui.watch.rate", StockChart.rateText(watch.ratePerHour()))
                .withStyle(ChatFormatting.GRAY));
        if (watch.sinceIn() >= 0L && watch.flowing()) {
            tip.add(Component.translatable("scc.gui.watch.last", watch.sinceIn() / ticksPerMinute)
                    .withStyle(ChatFormatting.GRAY));
        }
        if (watch.threshold() > 0L) {
            tip.add(Component.translatable("scc.gui.watch.min.line", SccGui.num(watch.threshold()))
                    .withStyle(ChatFormatting.RED));
        }
        return tip;
    }

    @Nullable
    private StackKey renderPicker(GuiGraphics graphics, int mouseX, int mouseY) {
        this.refreshPick();
        int x = this.rx();
        int width = this.rw();
        this.pickBox.renderInto(graphics, this.font, x, this.top + 19, width - 76, 14,
                Component.translatable("scc.gui.orderlist.search").getString());
        graphics.drawString(this.font, Component.translatable(watchPage
                        ? "scc.gui.watch.pick" : "scc.gui.orderlist.pick").getString(),
                x, this.top + 40, SccGui.MUTED, false);
        int columns = this.pickCols();
        int rows = this.pickRows();
        int gridX = x + (width - columns * 18) / 2;
        int gridY = this.top + 52;
        SccGui.slotGrid(graphics, gridX, gridY, columns, rows);
        StackKey hovered = null;
        for (int cell = 0; cell < columns * rows; cell++) {
            int index = this.scrollPick * columns + cell;
            if (index >= this.pickResults.size()) {
                break;
            }
            StackKey key = this.pickResults.get(index);
            int cellX = gridX + cell % columns * 18;
            int cellY = gridY + cell / columns * 18;
            graphics.renderItem(key.display(), cellX + 1, cellY + 1);
            boolean present = watchPage ? OrderBookClient.watch(key) != null : this.hasLine(key);
            if (present) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 260.0F);
                SccGui.outline(graphics, cellX, cellY, 18, 18, SccGui.GOOD);
                graphics.pose().popPose();
            }
            if (mouseX >= cellX && mouseX < cellX + 18 && mouseY >= cellY && mouseY < cellY + 18) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 260.0F);
                graphics.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 17, SccGui.GRID_HOVER);
                graphics.pose().popPose();
                hovered = key;
            }
        }
        if (this.pickResults.isEmpty()) {
            graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.pick.none").getString(),
                    gridX + 4, gridY + 5, SccGui.MUTED, false);
        }
        return hovered;
    }

    private boolean hasLine(StackKey key) {
        for (OrderBookClient.Line line : this.editLines) {
            if (line.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton tab : this.tabs) {
            if (tab.click(mouseX, mouseY)) {
                return true;
            }
        }
        for (SccButton widget : new ArrayList<>(this.buttons)) {
            if (widget.click(mouseX, mouseY)) {
                if (!widget.label.equals(Component.translatable("scc.gui.orderlist.delete").getString())
                        && !widget.label.equals(Component.translatable("scc.gui.orderlist.delete.sure").getString())
                        && this.deleteArmed) {
                    this.deleteArmed = false;
                    this.rebuild();
                }
                return true;
            }
        }
        if (OrderBookClient.noController()) {
            return super.sccMouseClicked(mouseX, mouseY, button);
        }
        this.status = null;
        if (this.picking) {
            if (this.clickBox(this.pickBox, mouseX, mouseY, this.rx(), this.top + 19, this.rw() - 76, 14)) {
                return true;
            }
            int columns = this.pickCols();
            int rows = this.pickRows();
            int gridX = this.rx() + (this.rw() - columns * 18) / 2;
            int gridY = this.top + 52;
            if (mouseX >= gridX && mouseX < gridX + columns * 18
                    && mouseY >= gridY && mouseY < gridY + rows * 18) {
                int index = this.scrollPick * columns + (int) ((mouseY - gridY) / 18.0) * columns
                        + (int) ((mouseX - gridX) / 18.0);
                if (index >= 0 && index < this.pickResults.size()) {
                    SccButton.clickSound();
                    this.picked(this.pickResults.get(index));
                    return true;
                }
            }
            return !watchPage && this.clickListColumn(mouseX, mouseY)
                    || super.sccMouseClicked(mouseX, mouseY, button);
        }
        if (watchPage) {
            return this.clickWatch(mouseX, mouseY, button) || super.sccMouseClicked(mouseX, mouseY, button);
        }
        if (this.clickListColumn(mouseX, mouseY)) {
            return true;
        }
        if (!this.editId.isEmpty()) {
            if (this.clickBox(this.nameBox, mouseX, mouseY, this.rx(), this.top + 19, this.rw() - 102, 14)) {
                return true;
            }
            if (this.nameBox.isFocused()) {
                this.commitEdits();
            }
            int rows = this.lineRows();
            for (int row = 0; row < rows; row++) {
                int index = this.scrollLines + row;
                if (index >= this.editLines.size()) {
                    break;
                }
                int y = this.lineY(row);
                if (mouseY < y || mouseY >= y + ROW_H) {
                    continue;
                }
                int amountX = this.colAmount() - 44;
                if (mouseX >= amountX && mouseX < this.colAmount()) {
                    if (this.editRow == index) {
                        this.amountBox.clickAt(this.font, mouseX, amountX, 44, false);
                        return true;
                    }
                    this.commitEdits();
                    this.editRow = index;
                    this.amountBox.setRectangle(44, 14, amountX, y + 2);
                    this.amountBox.setValue(String.valueOf(this.editLines.get(index).amount()));
                    this.amountBox.moveCursorToEnd(false);
                    this.amountBox.setHighlightPos(0);
                    this.setFocused(this.amountBox);
                    this.amountBox.setFocused(true);
                    return true;
                }
                if (mouseX >= this.rx() && mouseX < this.colAmount() - 46) {
                    SccButton.clickSound();
                    this.commitEdits();
                    // NetworkTerminalScreen.wantOrder has no equivalent in the port terminal.
                    if (this.minecraft != null) {
                        this.minecraft.setScreen(this.parent);
                    }
                    return true;
                }
            }
        }
        if (this.editRow >= 0) {
            this.commitEdits();
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    private boolean clickBox(SearchBox box, double mouseX, double mouseY,
                             int x, int y, int width, int height) {
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) {
            return false;
        }
        if (box != this.nameBox) {
            this.commitEdits();
        }
        this.setFocused(box);
        box.setFocused(true);
        box.clickAt(this.font, mouseX, x, width, false);
        return true;
    }

    private boolean clickListColumn(double mouseX, double mouseY) {
        int x = this.left + 6;
        int top = this.top + 32;
        if (mouseX < x || mouseX >= x + LEFT_W || mouseY < top || mouseY >= this.listBottom()) {
            return false;
        }
        int index = this.scrollLists + (int) ((mouseY - top) / (double) LIST_ROW);
        List<OrderBookClient.ListView> lists = OrderBookClient.lists();
        if (index >= 0 && index < lists.size()) {
            SccButton.clickSound();
            this.commitEdits();
            this.picking = false;
            this.deleteArmed = false;
            this.scrollLines = 0;
            this.editRow = -1;
            this.load(lists.get(index).id());
            this.rebuild();
        }
        return true;
    }

    private boolean clickWatch(double mouseX, double mouseY, int button) {
        List<OrderBookClient.Watch> watches = OrderBookClient.watches();
        int rows = this.watchRows();
        int x = this.rx();
        int chartX = x + 150;
        for (int row = 0; row < rows; row++) {
            int index = this.scrollWatch + row;
            if (index >= watches.size()) {
                break;
            }
            int y = this.watchY(row);
            if (mouseY < y || mouseY >= y + WATCH_H || mouseX < x || mouseX >= chartX) {
                continue;
            }
            this.commitEdits();
            this.editRow = index;
            this.minBox.setRectangle(chartX - x - 26, 14, x + 21, y + 13);
            long min = watches.get(index).threshold();
            this.minBox.setValue(min > 0L ? String.valueOf(min) : "");
            this.minBox.moveCursorToEnd(false);
            this.minBox.setHighlightPos(0);
            this.setFocused(this.minBox);
            this.minBox.setFocused(true);
            return true;
        }
        if (this.editRow >= 0) {
            this.commitEdits();
        }
        return false;
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = (int) (-Math.signum(scrollY));
        if (this.picking) {
            int max = Math.max(0, (this.pickResults.size() + this.pickCols() - 1) / this.pickCols() - this.pickRows());
            this.scrollPick = Math.max(0, Math.min(max, this.scrollPick + step));
            return true;
        }
        if (!watchPage && mouseX < this.left + 6 + LEFT_W) {
            this.scrollLists = Math.max(0, Math.min(
                    Math.max(0, OrderBookClient.lists().size() - this.listRowsLeft()), this.scrollLists + step));
            return true;
        }
        if (watchPage) {
            this.scrollWatch = Math.max(0, Math.min(
                    Math.max(0, OrderBookClient.watches().size() - this.watchRows()), this.scrollWatch + step));
            this.rebuild();
            return true;
        }
        int rows = this.lineRows();
        for (int row = 0; row < rows; row++) {
            int index = this.scrollLines + row;
            if (index >= this.editLines.size()) {
                break;
            }
            int y = this.lineY(row);
            if (mouseY >= y && mouseY < y + ROW_H && mouseX >= this.colAmount() - 44
                    && mouseX < this.colAmount() && this.editRow != index) {
                OrderBookClient.Line line = this.editLines.get(index);
                long unit = hasShiftDown() ? stackOf(line.key()) : 1L;
                long amount = Math.max(1L, Math.min(1000000L, line.amount() + (scrollY > 0.0 ? unit : -unit)));
                if (amount != line.amount()) {
                    this.editLines.set(index, new OrderBookClient.Line(line.key(), amount));
                    this.wheelSave = Util.getMillis();
                    this.restartPreview();
                }
                return true;
            }
        }
        this.scrollLines = Math.max(0, Math.min(
                Math.max(0, this.editLines.size() - rows), this.scrollLines + step));
        this.rebuild();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == 257 || keyCode == 335;
        if (this.editRow >= 0 && keyCode == 256) {
            this.editRow = -1;
            this.amountBox.setFocused(false);
            this.minBox.setFocused(false);
            this.setFocused(null);
            return true;
        }
        if (!enter || this.editRow < 0 && !this.nameBox.isFocused()) {
            if (this.picking && keyCode == 256) {
                this.picking = false;
                this.setFocused(null);
                this.rebuild();
                return true;
            }
            if (this.getFocused() instanceof SearchBox box && box.isFocused() && keyCode != 256) {
                box.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        this.commitEdits();
        this.rebuild();
        return true;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        return this.getFocused() instanceof SearchBox box && box.isFocused()
                ? box.charTyped(character, modifiers)
                : super.charTyped(character, modifiers);
    }

    public void onClose() {
        this.commitEdits();
        if (this.wheelSave != 0L) {
            this.save();
        }
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    public boolean isPauseScreen() {
        return false;
    }

    public static void dev(String command) {
        if (command.startsWith("bp,")) {
            BlueprintScreen.dev(command.substring(3));
            return;
        }
        if (!(Minecraft.getInstance().screen instanceof OrderListScreen screen)) {
            SuperCoolCalculator.LOGGER.info("[ui] orderlist: no order list window open");
            return;
        }
        String[] parts = command.split(",");
        switch (parts[0]) {
            case "new" -> {
                String name = parts.length > 1 ? parts[1] : "List";
                OrderBookClient.send(screen.terminal, "save", OrderBookClient.encode("", name, true, List.of()));
            }
            case "add" -> {
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(parts[1]));
                StackKey key = StackKey.of(item);
                if (screen.addLine(key, parts.length > 2 ? Long.parseLong(parts[2]) : stackOf(key))) {
                    screen.save();
                    screen.restartPreview();
                    screen.rebuild();
                }
            }
            case "rename" -> {
                screen.setFocused(screen.nameBox);
                screen.nameBox.setFocused(true);
                screen.nameBox.setValue(parts.length > 1 ? parts[1] : "");
                screen.commitEdits();
                screen.rebuild();
            }
            case "amount" -> {
                int index = Integer.parseInt(parts[1]);
                if (index < 0 || index >= screen.editLines.size()) {
                    return;
                }
                screen.editRow = index;
                screen.amountBox.setValue(parts.length > 2 ? parts[2] : "");
                screen.amountBox.moveCursorToEnd(false);
                screen.setFocused(screen.amountBox);
                screen.amountBox.setFocused(true);
                if (parts.length > 3 && "commit".equals(parts[3])) {
                    screen.commitEdits();
                }
            }
            case "inventory" -> screen.importInventory();
            case "bookmarks" -> screen.importBookmarks();
            case "clipboard" -> screen.importClipboard();
            case "dump" -> screen.devDump();
            case "select" -> {
                int index = Integer.parseInt(parts[1]);
                if (index < OrderBookClient.lists().size()) {
                    screen.load(OrderBookClient.lists().get(index).id());
                    screen.rebuild();
                }
            }
            case "mode" -> {
                screen.editTopUp = !screen.editTopUp;
                screen.save();
                screen.restartPreview();
                screen.rebuild();
            }
            case "order" -> screen.orderAll();
            case "watch" -> screen.sendWatch(
                    StackKey.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(parts[1]))), true);
            case "min" -> {
                StackKey key = StackKey.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(parts[1])));
                OrderBookClient.Watch watch = OrderBookClient.watch(key);
                if (watch != null) {
                    screen.configure(watch, watch.alarm(), Long.parseLong(parts[2]), watch.stallMinutes());
                }
            }
            case "stall" -> {
                StackKey key = StackKey.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(parts[1])));
                OrderBookClient.Watch watch = OrderBookClient.watch(key);
                if (watch != null) {
                    screen.configure(watch, watch.alarm(), watch.threshold(), Integer.parseInt(parts[2]));
                }
            }
            case "page" -> screen.switchPage(parts.length > 1 && parts[1].equals("watch"));
            case "range" -> {
                longRange = !longRange;
                screen.rebuild();
            }
            case "pick" -> {
                screen.openPicker();
                if (parts.length > 1) {
                    screen.pickBox.setValue(parts[1]);
                }
            }
            case "hoverrow" -> {
                int row = Integer.parseInt(parts[1]) - screen.scrollLines;
                int y = screen.lineY(row) + 9;
                int x = switch (parts.length > 2 ? parts[2] : "state") {
                    case "name" -> screen.rx() + 30;
                    case "amount" -> screen.colAmount() - 20;
                    default -> screen.colStatus() + 20;
                };
                UiHooks.hoverX = x;
                UiHooks.hoverY = y;
            }
            case "hoverchart" -> {
                int row = Integer.parseInt(parts[1]) - screen.scrollWatch;
                UiHooks.hoverX = screen.rx() + 150 + 20;
                UiHooks.hoverY = screen.watchY(row) + 15;
            }
            case "hoversummary" -> {
                UiHooks.hoverX = screen.left + 20;
                UiHooks.hoverY = screen.top + screen.panelH - 13;
            }
            case "log" -> {
                for (Row row : screen.preview) {
                    SuperCoolCalculator.LOGGER.info("[ui] orderlist preview: " + TerminalList.nameOf(row.key())
                            + " amount=" + row.amount() + " have=" + row.have()
                            + " coming=" + row.onOrder() + " order=" + row.toOrder()
                            + " state=" + row.state()
                            + (row.missing().isEmpty() ? "" : " missing=" + row.missing().size()));
                }
                for (OrderBookClient.Watch watch : OrderBookClient.watches()) {
                    SuperCoolCalculator.LOGGER.info("[ui] orderlist watch: " + TerminalList.nameOf(watch.key())
                            + " count=" + watch.count() + " rate=" + watch.ratePerHour()
                            + "/h flowing=" + watch.flowing() + " stalled=" + watch.stalled()
                            + " low=" + watch.low());
                }
            }
            default -> SuperCoolCalculator.LOGGER.info("[ui] orderlist: unknown " + command);
        }
    }

    private record Row(
            StackKey key,
            long amount,
            long have,
            long onOrder,
            long toOrder,
            State state,
            @Nullable List<CraftStep> plan,
            Map<StackKey, Long> missing) {
    }

    enum State {
        PENDING,
        STOCKED,
        CRAFT,
        MISSING,
        NORECIPE,
        SLOW
    }
}
