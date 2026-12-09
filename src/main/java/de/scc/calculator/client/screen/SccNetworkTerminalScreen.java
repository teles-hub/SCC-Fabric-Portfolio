package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.SccTerminalView;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Shared network-terminal shell for the storage and crafting screens.
 *
 * <p>1.6.5 derived both screens from {@code NetworkTerminalScreen}: search at
 * y=16, a 9..18 by 3..18 storage grid at (8,32), 18 px cells, filter/sort
 * controls and the bounded server snapshot. This base restores that shared
 * layer; each screen only supplies its own geometry and any extra workspace
 * drawn below the storage grid.</p>
 */
public abstract class SccNetworkTerminalScreen<T extends AbstractContainerMenu & SccTerminalView>
        extends SccResizableTerminalScreen<T> {
    protected static final int GRID_X = 8;
    protected static final int GRID_Y = 32;
    protected static final int SEARCH_Y = 16;
    protected static final int TAB = 14;

    protected TerminalSnapshotPayload snapshot;
    private List<TerminalSnapshotPayload.Entry> filtered = List.of();
    private long filteredSignature = Long.MIN_VALUE;
    protected SearchBox search;
    protected String query;
    protected int scroll;
    protected Category category;
    protected SortMode sort;

    private Component storageNotice;
    private int storageNoticeTicks;
    private int refreshTicks;

    protected final SccButton filterButton = new SccButton("", this::cycleCategory)
            .glyph("category").tooltip("Filter");
    protected final SccButton sortButton = new SccButton("", this::cycleSort)
            .glyph("sort").tooltip("Sort");

    protected SccNetworkTerminalScreen(T menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.query = SccConfig.get().rememberSearch ? SccConfig.get().lastSearch : "";
        this.category = Category.byId(SccConfig.get().terminalCategory);
        this.sort = SortMode.byId(SccConfig.get().terminalSort);
    }

    @Override
    protected void init() {
        super.init();
        applyLayoutGeometry();
        search = new SearchBox(font, leftPos + GRID_X + 3, topPos + SEARCH_Y + 3,
                searchFieldW() - 6, 11, Component.translatable("scc.gui.terminal.search"));
        search.setMaxLength(48);
        search.setValue(query);
        search.history();
        search.setResponder(value -> {
            query = value == null ? "" : value;
            scroll = 0;
            if (SccConfig.get().rememberSearch) SccConfig.get().lastSearch = query;
        });
        addWidget(search);
        search.setFocused(false);
        setFocused(null);
        if (SccConfig.get().focusSearchOnOpen) {
            search.setFocused(true);
            setFocused(search);
        }
        applyButtonBounds();
        PlatformNetworkClient.requestTerminalSnapshot(menu.pos());
    }

    /** Positions the shared filter/sort controls; subclasses add their own buttons. */
    protected void applyButtonBounds() {
        filterButton.bounds(leftPos + filterX(), topPos + SEARCH_Y + 1, TAB, TAB);
        sortButton.bounds(leftPos + sortX(), topPos + SEARCH_Y + 1, TAB, TAB);
        filterButton.glyph = category.glyph;
        filterButton.tooltip = category.title;
        sortButton.tooltip = sort.title;
    }

    protected int searchW() {
        return menu.cols() * 18 + 16;
    }

    /** Right edge of the shared search row, inside the panel's right border. */
    protected int controlsRight() {
        return GRID_X + searchW();
    }

    protected int sortX() {
        return controlsRight() - TAB;
    }

    protected int filterX() {
        return sortX() - TAB - 1;
    }

    protected int searchFieldW() {
        return Math.max(32, filterX() - GRID_X - 3);
    }

    /** Right edge available to header text; subclasses reserve room for header buttons. */
    protected int headerRight() {
        return imageWidth - 8;
    }

    /** Width the title may use while {@code rightText} is drawn on the right. */
    protected int titleWidth(@Nullable String rightText) {
        int right = headerRight();
        int reserved = rightText == null ? 0 : Math.min(right - 20, font.width(rightText) + 6);
        return Math.max(20, right - reserved - titleLabelX);
    }

    /** Transient notice first, then the persistent truncation warning. */
    @Nullable
    protected String headerNoticeText() {
        if (storageNotice != null) return storageNotice.getString();
        if (snapshot != null && snapshot.truncated()) {
            return Component.translatable("screen.scc.network.truncated").getString();
        }
        return null;
    }

    protected void renderStorageBackground(GuiGraphics graphics) {
        SccGui.well(graphics, leftPos + GRID_X, topPos + GRID_Y, menu.cols(), menu.rows());
        SccGui.slotGridLight(graphics, leftPos + GRID_X, topPos + GRID_Y, menu.cols(), menu.rows());
    }

    protected void renderStorageGrid(GuiGraphics graphics, int mouseX, int mouseY) {
        List<TerminalSnapshotPayload.Entry> visible = filtered();
        scroll = Math.max(0, Math.min(maxScroll(visible), scroll));
        SccGui.renderItemGrid(graphics, font, visible, leftPos + GRID_X, topPos + GRID_Y,
                menu.cols(), menu.rows(), scroll, mouseX, mouseY);
        SccGui.verticalScrollbar(graphics, leftPos + GRID_X + menu.cols() * 18 + 2,
                topPos + GRID_Y, menu.rows() * 18, visible.size(), menu.cols(), menu.rows(), scroll);
    }

    /** Draws the shared search field and filter/sort controls. */
    protected void renderStorageControls(GuiGraphics graphics, int mouseX, int mouseY) {
        SccButton.renderAll(List.of(filterButton, sortButton), graphics, font, mouseX, mouseY);
        if (search != null) {
            search.renderInto(graphics, font, leftPos + GRID_X, topPos + SEARCH_Y,
                    searchFieldW(), 15,
                    Component.translatable("scc.gui.terminal.search").getString());
        }
    }

    /** Renders storage state and notices in label space (leftPos/topPos already applied). */
    protected void renderStorageStatus(GuiGraphics graphics) {
        List<TerminalSnapshotPayload.Entry> visible = filtered();
        if (snapshot == null) {
            centerStorageMessage(graphics,
                    Component.translatable("screen.scc.storage_overview.waiting").getString(), SccGui.WARN);
        } else if (!snapshot.available()) {
            centerStorageMessage(graphics,
                    Component.translatable("scc.gui.terminal.nonetwork").getString(), SccGui.BAD);
        } else if (visible.isEmpty()) {
            centerStorageMessage(graphics,
                    snapshot.entries().isEmpty()
                            ? Component.translatable("scc.gui.terminal.empty.storage").getString()
                            : Component.translatable("scc.gui.terminal.empty.search").getString(),
                    SccGui.MUTED);
        }
        drawHeaderNotice(graphics);
    }

    /**
     * Shows transient notices and the truncation warning in the header strip.
     *
     * <p>There is no free text row between the storage grid and the player
     * inventory (the original terminals draw warnings in the header), so the
     * notice must not be drawn below the grid or it would cover the inventory
     * frame and the last item row.</p>
     */
    private void drawHeaderNotice(GuiGraphics graphics) {
        String notice = headerNoticeText();
        if (notice == null) return;
        int right = headerRight();
        int color = storageNotice != null ? SccGui.ACCENT : SccGui.WARN;
        String value = font.plainSubstrByWidth(notice,
                Math.max(20, right - titleLabelX - 26));
        if (!value.equals(notice)) value = value + "...";
        SccGui.rightAligned(graphics, font, value, right, 4, color);
    }

    private void centerStorageMessage(GuiGraphics graphics, String text, int color) {
        int x = GRID_X + Math.max(0, (menu.cols() * 18 - font.width(text)) / 2);
        int y = GRID_Y + menu.rows() * 9 - 4;
        graphics.drawString(font, text, x, y, color, false);
    }

    protected final void showStorageNotice(Component notice) {
        this.storageNotice = notice;
        this.storageNoticeTicks = 100;
    }

    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int index = storageIndexAt(mouseX, mouseY);
        List<TerminalSnapshotPayload.Entry> visible = filtered();
        if (index >= 0 && index < visible.size()) {
            TerminalSnapshotPayload.Entry entry = visible.get(index);
            List<Component> lines = new ArrayList<>(3);
            lines.add(Component.literal(entry.label()).withStyle(ChatFormatting.WHITE));
            lines.add(Component.literal(SccGui.num(entry.count()) + " " + unit(entry.kind()))
                    .withStyle(ChatFormatting.AQUA));
            if (entry.kind() == TerminalSnapshotPayload.KIND_ITEM) {
                lines.add(Component.translatable("scc.gui.terminal.order.tip").withStyle(ChatFormatting.GRAY));
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
                lines.add(Component.translatable("scc.gui.terminal.fluid.tip").withStyle(ChatFormatting.GRAY));
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
                lines.add(Component.translatable("scc.gui.terminal.chemical.tip").withStyle(ChatFormatting.GRAY));
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_SOURCE) {
                lines.add(Component.translatable("scc.gui.terminal.source.use").withStyle(ChatFormatting.GRAY));
            } else if (entry.kind() == TerminalSnapshotPayload.KIND_SOUL) {
                lines.add(Component.translatable("scc.gui.terminal.souls.use").withStyle(ChatFormatting.GRAY));
            }
            SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
            return;
        }
        super.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (beginResize(mouseX, mouseY, button)) return true;
        if (button == 0) {
            if (filterButton.click(mouseX, mouseY) || sortButton.click(mouseX, mouseY)) return true;
        }
        if (button == 1 && search != null && search.isMouseOver(mouseX, mouseY)) {
            search.setValue("");
            search.setFocused(true);
            setFocused(search);
            return true;
        }
        if ((button == 0 || button == 1) && SccGui.inGrid(mouseX, mouseY,
                leftPos + GRID_X, topPos + GRID_Y, menu.cols(), menu.rows())) {
            if (!menu.getCarried().isEmpty()) {
                insertCarried(button);
                return true;
            }
            int index = storageIndexAt(mouseX, mouseY);
            List<TerminalSnapshotPayload.Entry> visible = filtered();
            if (index >= 0 && index < visible.size()) {
                activate(visible.get(index), button, hasShiftDown(), hasControlDown());
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * Moves the cursor stack into the network.
     *
     * <p>The storage grid is virtual, so the carried item is first placed in a
     * free player-inventory slot and then quick-moved. That uses the normal
     * container click path, which both terminal menus already implement, so no
     * extra payload is required and the server stays authoritative.</p>
     */
    protected boolean insertCarried(int button) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) return false;
        Slot staging = stagingSlot(carried, button == 0);
        if (staging == null) {
            showStorageNotice(Component.translatable("screen.scc.terminal.no_space"));
            return false;
        }
        slotClicked(staging, staging.index, button == 1 ? 1 : 0, ClickType.PICKUP);
        slotClicked(staging, staging.index, 0, ClickType.QUICK_MOVE);
        return true;
    }

    @Nullable
    private Slot stagingSlot(ItemStack carried, boolean allowMerge) {
        Slot matching = null;
        for (int index = menu.slots.size() - 1; index >= 0; index--) {
            Slot slot = menu.slots.get(index);
            if (!(slot.container instanceof Inventory) || !slot.mayPlace(carried)) continue;
            if (!slot.hasItem()) return slot;
            if (allowMerge && matching == null
                    && ItemStack.isSameItemSameComponents(slot.getItem(), carried)
                    && slot.getItem().getCount() < slot.getMaxStackSize()) {
                matching = slot;
            }
        }
        return matching;
    }

    /** One-shot storage action; the original opens the order dialog for items. */
    protected void activate(TerminalSnapshotPayload.Entry entry) {
        activate(entry, 0, false, false);
    }

    /**
     * Mirrors the requested terminal click contract: left click takes one item,
     * shift+left takes a full stack, right click takes half a stack and
     * control+right takes a single item.
     */
    protected void activate(TerminalSnapshotPayload.Entry entry, int button, boolean shift, boolean control) {
        if (entry.kind() == TerminalSnapshotPayload.KIND_ITEM && entry.isItem()) {
            int maxStack = Math.max(1, entry.display().getMaxStackSize());
            long amount;
            if (button == 0) {
                amount = shift ? maxStack : 1L;
            } else {
                amount = control ? 1L : Math.max(1L, maxStack / 2L);
            }
            amount = Math.min(amount, Math.max(1L, entry.count()));
            PlatformNetworkClient.withdrawItem(menu.pos(), entry.variantKey(), 0, (int) amount);
            return;
        }
        if (entry.kind() == TerminalSnapshotPayload.KIND_FLUID) {
            PlatformNetworkClient.interactFluidContainer(menu.pos(), 0);
            return;
        }
        showStorageNotice(entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL
                ? Component.translatable("scc.gui.terminal.chemical.tip")
                : entry.kind() == TerminalSnapshotPayload.KIND_SOURCE
                ? Component.translatable("scc.gui.terminal.source.use")
                : Component.translatable("scc.gui.terminal.souls.use"));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (SccGui.inGrid(mouseX, mouseY, leftPos + GRID_X, topPos + GRID_Y,
                menu.cols(), menu.rows())) {
            int delta = scrollY > 0 ? -1 : 1;
            scroll = Math.max(0, Math.min(maxScroll(filtered()), scroll + delta));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragResize(mouseX, mouseY, button)) return true;
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (endResize(mouseX, mouseY, button)) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (Minecraft.getInstance().player == null) {
            onClose();
            return;
        }
        if (menu.cols() != layoutCols || menu.rows() != layoutRows) {
            syncLayoutGeometry();
        }
        if (storageNoticeTicks > 0 && --storageNoticeTicks == 0) storageNotice = null;
        if (++refreshTicks >= 20) {
            refreshTicks = 0;
            PlatformNetworkClient.requestTerminalSnapshot(menu.pos());
        }
    }

    protected int storageIndexAt(double mouseX, double mouseY) {
        return SccGui.gridIndexAt(mouseX, mouseY, leftPos + GRID_X, topPos + GRID_Y,
                menu.cols(), menu.rows(), scroll);
    }

    /**
     * Resolves the visible storage entry under the given mouse position.
     *
     * <p>The storage grid is virtual: it is drawn from the filtered snapshot
     * instead of being backed by menu slots, so recipe viewers cannot find the
     * hovered stack through the vanilla focused-slot path. This maps screen
     * coordinates through the grid origin, scroll offset and current filter,
     * returning {@code null} outside the grid or over an empty cell.</p>
     */
    @Nullable
    public TerminalSnapshotPayload.Entry storageEntryAt(double mouseX, double mouseY) {
        int index = storageIndexAt(mouseX, mouseY);
        if (index < 0) return null;
        List<TerminalSnapshotPayload.Entry> visible = filtered();
        return index < visible.size() ? visible.get(index) : null;
    }

    private int maxScroll(List<TerminalSnapshotPayload.Entry> entries) {
        int rows = (entries.size() + menu.cols() - 1) / menu.cols();
        return Math.max(0, rows - menu.rows());
    }

    protected List<TerminalSnapshotPayload.Entry> filtered() {
        if (snapshot == null) return List.of();
        long signature = ((long) snapshot.revision() << 32)
                ^ ((long) query.hashCode() << 16) ^ category.ordinal() << 8 ^ sort.ordinal();
        if (signature == filteredSignature) return filtered;
        List<TerminalSnapshotPayload.Entry> entries = new ArrayList<>();
        String needle = query.strip().toLowerCase(Locale.ROOT);
        for (TerminalSnapshotPayload.Entry entry : snapshot.entries()) {
            if (!category.matches(entry.kind())) continue;
            if (!matches(entry, needle)) continue;
            entries.add(entry);
        }
        entries.sort(sort.comparator);
        filtered = List.copyOf(entries);
        filteredSignature = signature;
        return filtered;
    }

    private static boolean matches(TerminalSnapshotPayload.Entry entry, String query) {
        if (query.isEmpty()) return true;
        String haystack = (entry.label() + " " + entry.variantKey()).toLowerCase(Locale.ROOT);
        for (String token : query.split("\\s+")) {
            if (token.isEmpty()) continue;
            boolean exclude = token.charAt(0) == '-';
            String value = exclude ? token.substring(1) : token;
            if (value.isEmpty()) continue;
            if (haystack.contains(value) == exclude) return false;
        }
        return true;
    }

    private static String unit(int kind) {
        return switch (kind) {
            case TerminalSnapshotPayload.KIND_FLUID -> "mB";
            case TerminalSnapshotPayload.KIND_CHEMICAL -> "mB";
            case TerminalSnapshotPayload.KIND_SOURCE -> "Source";
            case TerminalSnapshotPayload.KIND_SOUL -> "Souls";
            default -> "";
        };
    }

    private void cycleCategory() {
        category = category.next();
        scroll = 0;
        SccConfig.get().terminalCategory = category.id;
        applyButtonBounds();
    }

    private void cycleSort() {
        sort = sort.next();
        scroll = 0;
        SccConfig.get().terminalSort = sort.id;
        applyButtonBounds();
    }

    /** Routes a bounded snapshot to whichever terminal screen is currently open. */
    public static void accept(TerminalSnapshotPayload payload) {
        if (Minecraft.getInstance().screen instanceof SccNetworkTerminalScreen<?> screen
                && screen.menu.pos().equals(payload.pos())) {
            screen.snapshot = payload;
            screen.filteredSignature = Long.MIN_VALUE;
            // Keep the current scroll offset; the original only clamps it to the new list size.
            screen.scroll = Math.max(0, Math.min(screen.maxScroll(screen.filtered()), screen.scroll));
        }
    }

    protected enum SortMode {
        COUNT("count", "Sort: count", Comparator
                .<TerminalSnapshotPayload.Entry>comparingLong(TerminalSnapshotPayload.Entry::count).reversed()
                .thenComparing(entry -> entry.label(), String.CASE_INSENSITIVE_ORDER)),
        NAME("name", "Sort: name", Comparator
                .comparing((TerminalSnapshotPayload.Entry entry) -> entry.label(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Comparator.comparingLong(TerminalSnapshotPayload.Entry::count).reversed())),
        KIND("kind", "Sort: kind", Comparator
                .comparingInt(TerminalSnapshotPayload.Entry::kind)
                .thenComparing(Comparator.comparingLong(TerminalSnapshotPayload.Entry::count).reversed()));

        final String id;
        final String title;
        final Comparator<TerminalSnapshotPayload.Entry> comparator;

        SortMode(String id, String title, Comparator<TerminalSnapshotPayload.Entry> comparator) {
            this.id = id;
            this.title = title;
            this.comparator = comparator;
        }

        static SortMode byId(@Nullable String id) {
            if (id != null) {
                for (SortMode mode : values()) if (mode.id.equalsIgnoreCase(id)) return mode;
            }
            return COUNT;
        }

        SortMode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    protected enum Category {
        ALL("all", "All", "list"),
        ITEMS("items", "Items", "bag"),
        FLUIDS("fluids", "Fluids", "flask"),
        CHEMICALS("chemicals", "Chemicals", "flask"),
        SOURCE("source", "Source", "bolt"),
        SOULS("souls", "Souls", "hidden");

        final String id;
        final String title;
        final String glyph;

        Category(String id, String title, String glyph) {
            this.id = id;
            this.title = title;
            this.glyph = glyph;
        }

        static Category byId(@Nullable String id) {
            if (id != null) {
                for (Category category : values()) if (category.id.equalsIgnoreCase(id)) return category;
            }
            return ALL;
        }

        boolean matches(int kind) {
            return switch (this) {
                case ALL -> true;
                case ITEMS -> kind == TerminalSnapshotPayload.KIND_ITEM;
                case FLUIDS -> kind == TerminalSnapshotPayload.KIND_FLUID;
                case CHEMICALS -> kind == TerminalSnapshotPayload.KIND_CHEMICAL;
                case SOURCE -> kind == TerminalSnapshotPayload.KIND_SOURCE;
                case SOULS -> kind == TerminalSnapshotPayload.KIND_SOUL;
            };
        }

        Category next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }
}
