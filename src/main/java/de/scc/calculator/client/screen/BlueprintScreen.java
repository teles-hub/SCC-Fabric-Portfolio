package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.BlueprintText;
import de.scc.calculator.client.OrderBookClient;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.compat.blueprint.BlueprintFiles;
import de.scc.calculator.compat.blueprint.BlueprintMaterials;
import de.scc.calculator.compat.blueprint.GadgetBlueprint;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;

/**
 * Blueprint import window, ported from SCC 1.6.5 {@code BlueprintScreen}.
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code NetworkTerminalScreen} becomes {@link SccNetworkTerminalScreen};
 *       its {@code terminalPos()} is the menu position and its {@code stock()}
 *       is rebuilt here from the bounded {@link TerminalSnapshotPayload}.</li>
 *   <li>{@code TerminalBlockEntity} is not consulted; the port's terminal
 *       screen only carries the storage snapshot.</li>
 *   <li>{@code AnalysisManager} lives in {@code de.scc.calculator.client}.</li>
 * </ul>
 */
public class BlueprintScreen extends SccPanelScreen {
    private static final int LEFT_W = 150;
    private static final int ROW_H = 18;
    private static final int SRC_ROW = 12;
    private static final int MAX_FILES = 300;

    private final OrderListScreen parent;
    private final SccNetworkTerminalScreen<?> terminalScreen;
    private final BlockPos terminal;
    private final List<SccButton> buttons = new ArrayList<>();
    private final List<Source> sources = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private int scrollSources;
    private int scrollRows;
    private int selected = -1;
    @Nullable
    private CompletableFuture<BlueprintMaterials.Result> loading;
    private long gadgetAskedAt;
    private String planName = "";
    private final Map<StackKey, Long> plan = new LinkedHashMap<>();
    private long planBlocks;
    private long planFluids;
    private int planDropped;
    private final List<String> planNoItem = new ArrayList<>();
    private final List<String> planUnknown = new ArrayList<>();
    private int planUnknownCount;
    @Nullable
    private TerminalSnapshotPayload rowsSnapshot;
    private long rowsAt;
    @Nullable
    private String status;
    private int statusColor = SccGui.MUTED;

    public BlueprintScreen(OrderListScreen parent, SccNetworkTerminalScreen<?> terminalScreen) {
        super(Component.translatable("scc.gui.blueprint.title"));
        this.parent = parent;
        this.terminalScreen = terminalScreen;
        this.terminal = terminalScreen.getMenu().pos();
    }

    public static void openFromTerminal(SccNetworkTerminalScreen<?> terminalScreen) {
        OrderBookClient.refresh(terminalScreen.getMenu().pos(), true);
        Minecraft.getInstance().setScreen(new BlueprintScreen(new OrderListScreen(terminalScreen), terminalScreen));
    }

    @Override
    protected void sccInit() {
        this.panelW = Math.min(this.width - 24, 460);
        this.panelH = Math.min(this.height - 16, 276);
        this.left = (this.width - this.panelW) / 2;
        this.top = (this.height - this.panelH) / 2;
        if (this.sources.isEmpty()) {
            this.scan();
        }
        this.rebuild();
    }

    private void rebuild() {
        this.buttons.clear();
        int x = this.left + 6;
        int y = this.top + 19;
        int first = 74;
        this.buttons.add(new SccButton(Component.translatable("scc.gui.blueprint.paste").getString(), this::fromClipboard)
                .bounds(x, y, first, 15)
                .icon("copy")
                .tooltip(Component.translatable("scc.gui.blueprint.paste.tip").getString()));
        SccButton gadget = new SccButton(Component.translatable("scc.gui.blueprint.gadget").getString(), this::fromGadget)
                .bounds(x + first + 2, y, 150 - first - 2, 15)
                .icon("wand")
                .tooltip(Component.translatable("scc.gui.blueprint.gadget.tip").getString());
        gadget.active = GadgetBlueprint.available();
        this.buttons.add(gadget);
        this.buttons.add(new SccButton(Component.translatable("scc.gui.blueprint.folder").getString(), this::openFolder)
                .bounds(x, this.areaBottom() + 4, first, 15)
                .icon("chest")
                .tooltip(Component.translatable("scc.gui.blueprint.folder.tip").getString()));
        this.buttons.add(new SccButton(Component.translatable("scc.gui.blueprint.rescan").getString(), () -> {
            this.scan();
            this.rebuild();
        })
                .bounds(x + first + 2, this.areaBottom() + 4, 150 - first - 2, 15)
                .icon("cycle")
                .tooltip(Component.translatable("scc.gui.blueprint.rescan.tip").getString()));
        int bottom = this.top + this.panelH - 20;
        int right = this.left + this.panelW - 6;
        this.buttons.add(new SccButton(Component.translatable("scc.gui.orderlist.back").getString(), this::onClose)
                .bounds(right - 50, bottom, 50, 15));
        SccButton order = new SccButton(Component.translatable("scc.gui.blueprint.order").getString(), () -> this.save(true))
                .bounds(right - 52 - 106, bottom, 104, 15)
                .icon("play")
                .tooltip(Component.translatable("scc.gui.blueprint.order.tip").getString());
        order.active = !this.plan.isEmpty();
        this.buttons.add(order);
        SccButton save = new SccButton(Component.translatable("scc.gui.blueprint.save").getString(), () -> this.save(false))
                .bounds(right - 52 - 106 - 92, bottom, 90, 15)
                .icon("add")
                .tooltip(Component.translatable("scc.gui.blueprint.save.tip", 256).getString());
        save.active = !this.plan.isEmpty();
        this.buttons.add(save);
    }

    private int areaBottom() {
        return this.top + this.panelH - 44;
    }

    private int srcTop() {
        return this.top + 48;
    }

    private int srcRows() {
        return Math.max(1, (this.areaBottom() - this.srcTop()) / SRC_ROW);
    }

    private int rx() {
        return this.left + LEFT_W + 12;
    }

    private int rw() {
        return this.left + this.panelW - 6 - this.rx();
    }

    private int rowTop() {
        return this.top + 48;
    }

    private int rowCount() {
        return Math.max(1, (this.areaBottom() - 12 - this.rowTop()) / ROW_H);
    }

    private int colRecipe() {
        return this.rx() + this.rw() - 4;
    }

    private int colMissing() {
        return this.colRecipe() - 58;
    }

    private int colHave() {
        return this.colMissing() - 46;
    }

    private int colNeed() {
        return this.colHave() - 46;
    }

    static Path ownFolder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("scc_blueprints");
    }

    private void scan() {
        this.sources.clear();
        Path game = Minecraft.getInstance().gameDirectory.toPath();
        try {
            Files.createDirectories(ownFolder());
        } catch (Exception ignored) {
        }
        this.collect(ownFolder(), "scc_blueprints", 3, false);
        this.collect(game.resolve("schematics"), "schematics", 3, false);
        this.collect(game.resolve("config").resolve("litematica"), "litematica", 1, true);
        IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        if (server != null) {
            try {
                this.collect(server.getWorldPath(LevelResource.GENERATED_DIR), "world", 4, false);
            } catch (Exception ignored) {
            }
        }
        this.sources.sort((a, b) -> Long.compare(b.modified(), a.modified()));
        while (this.sources.size() > MAX_FILES) {
            this.sources.remove(this.sources.size() - 1);
        }
        this.scrollSources = 0;
        if (this.selected >= this.sources.size()) {
            this.selected = -1;
        }
        SccLog.info("blueprint", this.sources.size() + " blueprint file(s) found");
    }

    private void collect(Path root, String where, int depth, boolean listsOnly) {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> files = Files.walk(root, depth)) {
            files.filter(Files::isRegularFile).limit(2000L).forEach(path -> {
                String kind = BlueprintFiles.kind(path);
                if (kind == null || (listsOnly && !kind.equals("list"))) {
                    return;
                }
                long modified = 0L;
                try {
                    modified = Files.getLastModifiedTime(path).toMillis();
                } catch (Exception ignored) {
                }
                this.sources.add(new Source(path, kind, where, modified));
            });
        } catch (Exception error) {
            SccLog.caught("blueprint", "listing " + root, error);
        }
    }

    private void openFolder() {
        try {
            Files.createDirectories(ownFolder());
            Util.getPlatform().openFile(ownFolder().toFile());
        } catch (Exception error) {
            SccLog.caught("blueprint", "opening the blueprint folder", error);
        }
    }

    private void loadFile(int index) {
        if (index < 0 || index >= this.sources.size()) {
            return;
        }
        this.selected = index;
        Source source = this.sources.get(index);
        this.status = Component.translatable("scc.gui.blueprint.reading", source.path().getFileName().toString()).getString();
        this.statusColor = SccGui.MUTED;
        this.loading = CompletableFuture.supplyAsync(() -> {
            try {
                if (source.kind().equals("list")) {
                    String name = source.path().getFileName().toString();
                    int dot = name.lastIndexOf(46);
                    if (dot > 0) {
                        name = name.substring(0, dot);
                    }
                    if (Files.size(source.path()) > 67108864L) {
                        throw new IOException("file too large");
                    }
                    return BlueprintText.parse(Files.readString(source.path(), StandardCharsets.UTF_8), name);
                }
                return BlueprintFiles.read(source.path());
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        }, Util.backgroundExecutor());
    }

    private void fromClipboard() {
        this.selected = -1;
        String clipboard = Minecraft.getInstance().keyboardHandler.getClipboard();
        if (clipboard != null && !clipboard.isBlank()) {
            String name = Component.translatable("scc.gui.blueprint.paste.name").getString();
            String text = clipboard.length() > 2000000 ? clipboard.substring(0, 2000000) : clipboard;
            this.loading = CompletableFuture.supplyAsync(() -> BlueprintText.parse(text, name), Util.backgroundExecutor());
            this.status = Component.translatable("scc.gui.blueprint.reading", name).getString();
            this.statusColor = SccGui.MUTED;
        } else {
            this.status = Component.translatable("scc.gui.blueprint.paste.empty").getString();
            this.statusColor = SccGui.WARN;
        }
    }

    private void fromGadget() {
        this.selected = -1;
        OrderBookClient.takeBlueprint();
        OrderBookClient.send(this.terminal, "blueprint", new CompoundTag());
        this.gadgetAskedAt = Util.getMillis();
        this.status = Component.translatable("scc.gui.blueprint.gadget.search").getString();
        this.statusColor = SccGui.MUTED;
    }

    private void accept(BlueprintMaterials.Result result) {
        CompoundTag tag = result.write(256);
        this.planUnknown.clear();
        this.planUnknown.addAll(result.unknown());
        this.accept(tag);
    }

    private void accept(CompoundTag tag) {
        this.plan.clear();
        this.planName = tag.getString("name").strip();
        if (this.planName.length() > 32) {
            this.planName = this.planName.substring(0, 32);
        }
        ListTag lines = tag.getList("lines", 10);
        for (int index = 0; index < lines.size(); index++) {
            CompoundTag line = lines.getCompound(index);
            StackKey key = StackKey.decode(line.getString("k"));
            if (key != null) {
                this.plan.merge(key, Math.max(1L, Math.min(1000000L, line.getLong("n"))), Long::sum);
            }
        }
        this.planBlocks = tag.getLong("blocks");
        this.planFluids = tag.getLong("fluids");
        this.planDropped = tag.getInt("dropped");
        this.planUnknownCount = tag.getInt("unknown");
        this.planNoItem.clear();
        ListTag noItems = tag.getList("noitem", 10);
        for (int index = 0; index < noItems.size(); index++) {
            CompoundTag block = noItems.getCompound(index);
            this.planNoItem.add(block.getString("b") + " x" + block.getLong("n"));
        }
        this.scrollRows = 0;
        this.computeRows();
        if (this.plan.isEmpty()) {
            this.status = Component.translatable("scc.gui.blueprint.empty").getString();
            this.statusColor = SccGui.WARN;
        } else {
            this.status = null;
        }
        SccLog.info("blueprint", "\"" + this.planName + "\": " + this.planBlocks + " block(s) -> "
                + this.plan.size() + " item type(s), " + this.planFluids + " fluid, "
                + this.planNoItem.size() + " without item, " + this.planUnknownCount + " unknown, "
                + this.planDropped + " over the limit");
        this.rebuild();
    }

    private void computeRows() {
        this.rows.clear();
        Map<StackKey, Long> stock = stockOf(this.terminalScreen);
        this.rowsSnapshot = this.terminalScreen.snapshot;
        this.rowsAt = Util.getMillis();
        RecipeBook book = AnalysisManager.get().book();
        for (Map.Entry<StackKey, Long> entry : this.plan.entrySet()) {
            StackKey key = entry.getKey();
            long have = stock.getOrDefault(key, 0L);
            long missing = Math.max(0L, entry.getValue() - have);
            boolean recipe = (book != null && book.orderKeyFor(key) != null) || TradeBook.offerFor(key) != null;
            this.rows.add(new Row(key, entry.getValue(), have, missing, recipe));
        }
    }

    /**
     * Items available in the terminal storage, rebuilt from the bounded
     * snapshot the port's terminal screen keeps (the original read the
     * terminal block entity's stock cache directly).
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

    public void tick() {
        super.tick();
        if (this.loading != null && this.loading.isDone()) {
            CompletableFuture<BlueprintMaterials.Result> done = this.loading;
            this.loading = null;
            try {
                this.accept(done.join());
            } catch (Exception error) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                this.status = Component.translatable("scc.gui.blueprint.failed", String.valueOf(cause.getMessage())).getString();
                this.statusColor = SccGui.BAD;
                SccLog.caught("blueprint", "reading a blueprint", cause);
            }
        }
        if (this.gadgetAskedAt != 0L) {
            CompoundTag reply = OrderBookClient.takeBlueprint();
            if (!reply.isEmpty()) {
                this.gadgetAskedAt = 0L;
                this.planUnknown.clear();
                switch (reply.getString("r")) {
                    case "ok", "empty" -> this.accept(reply);
                    case "nomod" -> this.warn("scc.gui.blueprint.gadget.nomod");
                    case "none" -> this.warn("scc.gui.blueprint.gadget.none");
                    default -> this.status = "";
                }
            } else if (Util.getMillis() - this.gadgetAskedAt > 5000L) {
                this.gadgetAskedAt = 0L;
                this.warn("scc.gui.blueprint.gadget.none");
            }
        }
        if (!this.plan.isEmpty() && Util.getMillis() - this.rowsAt > 2000L
                && this.terminalScreen.snapshot != this.rowsSnapshot) {
            this.computeRows();
        }
    }

    private void warn(String key) {
        this.status = Component.translatable(key).getString();
        this.statusColor = SccGui.WARN;
    }

    private void save(boolean order) {
        if (this.plan.isEmpty()) {
            return;
        }
        ArrayList<OrderBookClient.Line> lines = new ArrayList<>();
        for (Map.Entry<StackKey, Long> entry : this.plan.entrySet()) {
            if (lines.size() >= 256) {
                break;
            }
            lines.add(new OrderBookClient.Line(entry.getKey(), entry.getValue()));
        }
        String name = this.planName.isEmpty()
                ? Component.translatable("scc.gui.blueprint.title").getString()
                : this.planName;
        OrderBookClient.send(this.terminal, "save", OrderBookClient.encode("", name, true, lines));
        OrderListScreen.orderOnSelect = order;
        SccLog.info("blueprint", "saved \"" + name + "\" as order list (" + lines.size() + " line(s))"
                + (order ? ", ordering the missing items" : ""));
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
        String title = Component.translatable("scc.gui.blueprint.title").getString();
        graphics.drawString(this.font, title, this.left + 6, this.top + 4, SccGui.ACCENT, false);
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.blueprint.hint").getString(),
                this.left + 12 + this.font.width(title), this.top + 4,
                this.panelW - 24 - this.font.width(title), SccGui.MUTED);
        List<Component> tip = this.renderSources(graphics, mouseX, mouseY);
        List<Component> rowsTip = this.renderRows(graphics, mouseX, mouseY);
        if (rowsTip != null) {
            tip = rowsTip;
        }
        if (this.status != null) {
            SccGui.clipped(graphics, this.font, this.status,
                    this.left + 6, this.top + this.panelH - 16, this.panelW - 270, this.statusColor);
        } else if (!this.plan.isEmpty()) {
            long missing = 0L;
            int lacking = 0;
            for (Row row : this.rows) {
                if (row.missing() > 0L) {
                    lacking++;
                }
                missing += row.missing();
            }
            String summary = Component.translatable("scc.gui.blueprint.summary",
                    this.plan.size(), lacking, SccGui.shortNumber(missing)).getString();
            SccGui.clipped(graphics, this.font, summary,
                    this.left + 6, this.top + this.panelH - 16, this.panelW - 270,
                    lacking > 0 ? SccGui.WARN : SccGui.GOOD);
        }
        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (tip != null) {
                SccGui.tooltip(graphics, this.font, tip, mouseX, mouseY);
            }
        }
    }

    @Nullable
    private List<Component> renderSources(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.left + 6;
        graphics.drawString(this.font, Component.translatable("scc.gui.blueprint.files").getString(),
                x, this.top + 38, SccGui.MUTED, false);
        int top = this.srcTop();
        SccGui.inset(graphics, x, top - 1, LEFT_W, this.areaBottom() - top + 1);
        if (this.sources.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.blueprint.nofiles"),
                    x + 4, top + 3, LEFT_W - 8, 12, SccGui.MUTED);
            return null;
        }
        List<Component> tip = null;
        int visible = this.srcRows();
        for (int row = 0; row < visible; row++) {
            int index = this.scrollSources + row;
            if (index >= this.sources.size()) {
                break;
            }
            Source source = this.sources.get(index);
            int y = top + row * SRC_ROW;
            boolean hover = mouseX >= x && mouseX < x + LEFT_W && mouseY >= y && mouseY < y + SRC_ROW;
            if (index == this.selected) {
                graphics.fill(x + 1, y, x + LEFT_W - 1, y + SRC_ROW, SccGui.ROW_SELECTED);
            } else if (hover) {
                graphics.fill(x + 1, y, x + LEFT_W - 1, y + SRC_ROW, SccGui.ROW_HOVER);
            }
            String kind = Component.translatable("scc.gui.blueprint.kind." + source.kind()).getString();
            SccGui.clipped(graphics, this.font, source.path().getFileName().toString(),
                    x + 4, y + 2, LEFT_W - 12 - this.font.width(kind),
                    index == this.selected ? SccGui.TEXT : SccGui.LIGHT_TEXT);
            SccGui.rightAligned(graphics, this.font, kind, x + LEFT_W - 4, y + 2, SccGui.MUTED);
            if (hover) {
                Path game = Minecraft.getInstance().gameDirectory.toPath();
                String relative;
                try {
                    relative = game.relativize(source.path()).toString();
                } catch (Exception error) {
                    relative = source.path().getFileName().toString();
                }
                tip = List.of(
                        Component.literal(source.path().getFileName().toString()),
                        Component.literal(relative).withStyle(ChatFormatting.DARK_GRAY),
                        Component.translatable("scc.gui.blueprint.kind." + source.kind() + ".tip").withStyle(ChatFormatting.GRAY),
                        Component.translatable("scc.gui.blueprint.load.tip").withStyle(ChatFormatting.AQUA));
            }
        }
        if (this.sources.size() > visible) {
            SccGui.rightAligned(graphics, this.font,
                    this.scrollSources + 1 + "-" + Math.min(this.sources.size(), this.scrollSources + visible)
                            + "/" + this.sources.size(),
                    x + LEFT_W, this.areaBottom() + 1, SccGui.MUTED);
        }
        return tip;
    }

    @Nullable
    private List<Component> renderRows(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.rx();
        int width = this.rw();
        if (this.plan.isEmpty()) {
            SccGui.wrapped(graphics, this.font,
                    Component.translatable(this.loading == null && this.gadgetAskedAt == 0L
                            ? "scc.gui.blueprint.pick" : "scc.gui.blueprint.loading"),
                    x + 4, this.top + 40, width - 8, 8, SccGui.MUTED);
            return null;
        }
        String header = this.planName + "  "
                + Component.translatable("scc.gui.blueprint.blocks", SccGui.num(this.planBlocks)).getString();
        SccGui.clipped(graphics, this.font, header, x + 2, this.top + 22, width - 4, SccGui.TEXT);
        int columns = this.top + 36;
        graphics.drawString(this.font, Component.translatable("scc.gui.orderlist.col.item").getString(),
                x + 2, columns, SccGui.MUTED, false);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.blueprint.col.need").getString(),
                this.colNeed(), columns, SccGui.MUTED);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.blueprint.col.have").getString(),
                this.colHave(), columns, SccGui.MUTED);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.blueprint.col.missing").getString(),
                this.colMissing(), columns, SccGui.MUTED);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.blueprint.col.craft").getString(),
                this.colRecipe(), columns, SccGui.MUTED);
        SccGui.hLine(graphics, x, columns + 9, width, SccGui.HEADER_LINE);
        List<Component> tip = null;
        int visible = this.rowCount();
        for (int row = 0; row < visible; row++) {
            int index = this.scrollRows + row;
            if (index >= this.rows.size()) {
                break;
            }
            Row entry = this.rows.get(index);
            int y = this.rowTop() + row * ROW_H;
            if (index % 2 == 1) {
                graphics.fill(x, y, x + width, y + ROW_H, SccGui.ROW_ALT);
            }
            SccGui.slot(graphics, x, y);
            graphics.renderItem(entry.key().display(), x + 1, y + 1);
            SccGui.clipped(graphics, this.font, TerminalList.nameOf(entry.key()),
                    x + 21, y + 5, this.colNeed() - 40 - x - 21, SccGui.TEXT);
            SccGui.rightAligned(graphics, this.font, SccGui.shortNumber(entry.need()),
                    this.colNeed(), y + 5, SccGui.TEXT);
            SccGui.rightAligned(graphics, this.font, SccGui.shortNumber(entry.have()),
                    this.colHave(), y + 5, entry.have() >= entry.need() ? SccGui.GOOD : SccGui.MUTED);
            SccGui.rightAligned(graphics, this.font,
                    entry.missing() > 0L ? SccGui.shortNumber(entry.missing()) : "-",
                    this.colMissing(), y + 5, entry.missing() > 0L ? SccGui.WARN : SccGui.GOOD);
            String craft = entry.missing() <= 0L
                    ? Component.translatable("scc.gui.blueprint.craft.none").getString()
                    : Component.translatable(entry.recipe()
                            ? "scc.gui.blueprint.craft.yes" : "scc.gui.blueprint.craft.no").getString();
            SccGui.rightAligned(graphics, this.font, craft, this.colRecipe(), y + 5,
                    entry.missing() <= 0L ? SccGui.MUTED : (entry.recipe() ? SccGui.GOOD : SccGui.BAD));
            if (mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + ROW_H) {
                ArrayList<Component> lines = new ArrayList<>(
                        SccGui.itemTooltip(Minecraft.getInstance(), entry.key().display()));
                lines.add(Component.translatable("scc.gui.blueprint.row.tip",
                        SccGui.num(entry.need()), SccGui.num(entry.have()), SccGui.num(entry.missing()))
                        .withStyle(ChatFormatting.GRAY));
                tip = lines;
            }
        }
        String notes = this.notes();
        if (!notes.isEmpty()) {
            int y = this.areaBottom() - 10;
            boolean hover = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 10;
            SccGui.clipped(graphics, this.font, notes, x + 2, y, width - 4, SccGui.WARN);
            if (hover) {
                tip = this.noteTip();
            }
        }
        return tip;
    }

    private String notes() {
        ArrayList<String> notes = new ArrayList<>();
        if (this.planFluids > 0L) {
            notes.add(Component.translatable("scc.gui.blueprint.note.fluids", SccGui.num(this.planFluids)).getString());
        }
        if (!this.planNoItem.isEmpty()) {
            notes.add(Component.translatable("scc.gui.blueprint.note.noitem", this.planNoItem.size()).getString());
        }
        if (this.planUnknownCount > 0) {
            notes.add(Component.translatable("scc.gui.blueprint.note.unknown", this.planUnknownCount).getString());
        }
        if (this.planDropped > 0) {
            notes.add(Component.translatable("scc.gui.blueprint.note.cut", this.planDropped, 256).getString());
        }
        return String.join(" Â· ", notes);
    }

    private List<Component> noteTip() {
        ArrayList<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("scc.gui.blueprint.note.title"));
        if (this.planFluids > 0L) {
            lines.add(Component.translatable("scc.gui.blueprint.note.fluids.tip", SccGui.num(this.planFluids))
                    .withStyle(ChatFormatting.GRAY));
        }
        if (!this.planNoItem.isEmpty()) {
            lines.add(Component.translatable("scc.gui.blueprint.note.noitem.tip").withStyle(ChatFormatting.GRAY));
            for (String item : this.planNoItem) {
                lines.add(Component.literal("  " + item).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        if (this.planUnknownCount > 0) {
            lines.add(Component.translatable("scc.gui.blueprint.note.unknown.tip").withStyle(ChatFormatting.GRAY));
            for (int index = 0; index < Math.min(10, this.planUnknown.size()); index++) {
                lines.add(Component.literal("  " + this.planUnknown.get(index)).withStyle(ChatFormatting.DARK_GRAY));
            }
        }
        if (this.planDropped > 0) {
            lines.add(Component.translatable("scc.gui.blueprint.note.cut", this.planDropped, 256)
                    .withStyle(ChatFormatting.GRAY));
        }
        return lines;
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : new ArrayList<>(this.buttons)) {
            if (widget.click(mouseX, mouseY)) {
                return true;
            }
        }
        int x = this.left + 6;
        if (mouseX >= x && mouseX < x + LEFT_W
                && mouseY >= this.srcTop() && mouseY < this.srcTop() + this.srcRows() * SRC_ROW) {
            int index = this.scrollSources + (int) ((mouseY - this.srcTop()) / (double) SRC_ROW);
            if (index < this.sources.size()) {
                SccButton.clickSound();
                this.loadFile(index);
                return true;
            }
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int step = (int) (-Math.signum(scrollY));
        if (mouseX < this.left + 6 + LEFT_W) {
            this.scrollSources = Math.max(0, Math.min(
                    Math.max(0, this.sources.size() - this.srcRows()), this.scrollSources + step));
        } else {
            this.scrollRows = Math.max(0, Math.min(
                    Math.max(0, this.rows.size() - this.rowCount()), this.scrollRows + step));
        }
        return true;
    }

    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        } else {
            super.onClose();
        }
    }

    public boolean isPauseScreen() {
        return false;
    }

    static void dev(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        String[] parts = command.split(",", 2);
        if (parts[0].equals("open")) {
            if (minecraft.screen instanceof OrderListScreen orderList) {
                orderList.openBlueprint();
            } else if (minecraft.screen instanceof SccNetworkTerminalScreen<?> terminal) {
                openFromTerminal(terminal);
            }
        } else if (minecraft.screen instanceof BlueprintScreen blueprint) {
            switch (parts[0]) {
                case "file" -> {
                    String needle = parts.length > 1 ? parts[1].toLowerCase(Locale.ROOT) : "";
                    for (int index = 0; index < blueprint.sources.size(); index++) {
                        if (blueprint.sources.get(index).path().getFileName().toString()
                                .toLowerCase(Locale.ROOT).contains(needle)) {
                            blueprint.loadFile(index);
                            return;
                        }
                    }
                    SuperCoolCalculator.LOGGER.info("[ui] blueprint: no file '{}'", needle);
                }
                case "rescan" -> {
                    blueprint.scan();
                    blueprint.rebuild();
                }
                case "paste" -> blueprint.fromClipboard();
                case "gadget" -> blueprint.fromGadget();
                case "save" -> blueprint.save(false);
                case "order" -> blueprint.save(true);
                case "log" -> {
                    SuperCoolCalculator.LOGGER.info(
                            "[ui] blueprint \"{}\": {} block(s), {} line(s), fluids {}, noitem {}, unknown {} {}, status {}",
                            blueprint.planName, blueprint.planBlocks, blueprint.rows.size(),
                            blueprint.planFluids, blueprint.planNoItem, blueprint.planUnknownCount,
                            blueprint.planUnknown, blueprint.status);
                    for (Row row : blueprint.rows) {
                        SuperCoolCalculator.LOGGER.info(
                                "[ui] blueprint row {} need={} have={} missing={} recipe={}",
                                row.key(), row.need(), row.have(), row.missing(), row.recipe());
                    }
                }
                default -> SuperCoolCalculator.LOGGER.info("[ui] blueprint: unknown " + command);
            }
        } else {
            SuperCoolCalculator.LOGGER.info("[ui] blueprint: window not open");
        }
    }

    private record Row(StackKey key, long need, long have, long missing, boolean recipe) {
    }

    private record Source(Path path, String kind, String where, long modified) {
    }
}
