package de.scc.calculator.client.screen;

import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.SccTerminalLayouts;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import de.scc.calculator.network.payload.CraftJobSyncPayload;
import de.scc.calculator.network.payload.NetworkActionResultPayload;
import de.scc.calculator.network.payload.OrderBookSyncPayload;
import de.scc.calculator.network.payload.StorageOverviewPayload;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Fabric reconstruction of the original resizable SCC network terminal.
 *
 * <p>The shared storage shell lives in {@link SccNetworkTerminalScreen}; this
 * screen adds the order book and craft job overlays plus the action feedback
 * that the 1.6.5 terminal rendered in its header and grid area.</p>
 */
public final class SccTerminalScreen extends SccNetworkTerminalScreen<SccTerminalMenu> {
    private List<OrderBookSyncPayload.Summary> orders = List.of();
    private boolean ordersAvailable;
    private int orderPage;
    private Component orderNotice;
    private List<CraftJobSyncPayload.Summary> jobs = List.of();
    private boolean jobsAvailable;
    private Component jobNotice;

    private Overlay overlay = Overlay.NONE;
    private int jobPage;
    private UpgradeConfirmPanel upgrade;

    private final SccButton ordersButton = new SccButton("", this::openOrders)
            .glyph("orders").tooltip(Component.translatable("screen.scc.terminal.orders_short").getString());
    private final SccButton jobsButton = new SccButton("", this::openJobs)
            .glyph("clock").tooltip(Component.translatable("screen.scc.terminal.jobs_short").getString());
    private final SccButton upgradeButton = new SccButton("", this::openUpgrade)
            .glyph("controller").tooltip(Component.translatable("scc.gui.controller.upgrade").getString());
    private final SccButton closeButton = new SccButton("", this::closeOverlay)
            .glyph("back").tooltip(Component.translatable("scc.gui.order.back").getString());
    private final List<SccButton> controls = List.of(filterButton, sortButton, ordersButton, jobsButton, upgradeButton);

    public SccTerminalScreen(SccTerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        applyLayoutGeometry();
    }

    @Override
    protected int layoutKind() {
        return TerminalLayoutPayload.PLAIN;
    }

    @Override
    protected int minRows() {
        return SccTerminalLayouts.MIN_ROWS;
    }

    @Override
    protected int maxRows() {
        return SccTerminalLayouts.MAX_ROWS;
    }

    @Override
    protected int minCols() {
        return SccTerminalLayouts.MIN_COLS;
    }

    @Override
    protected int maxCols() {
        return SccTerminalLayouts.MAX_COLS;
    }

    @Override
    protected void init() {
        super.init();
        PlatformNetworkClient.requestOrderBook(menu.pos());
        PlatformNetworkClient.requestCraftJobs(menu.pos());
    }

    @Override
    protected void applyLayoutGeometry() {
        imageWidth = SccTerminalMenu.widthOf(menu.cols());
        imageHeight = 228 + menu.shift();
        inventoryLabelX = SccTerminalMenu.invX(menu.cols());
        inventoryLabelY = 135 + menu.shift();
        titleLabelX = 8;
        titleLabelY = 4;
        leftPos = Math.max(0, (width - imageWidth) / 2);
        topPos = Math.max(0, (height - imageHeight) / 2);
        if (search != null) {
            search.setX(leftPos + GRID_X + 3);
            search.setY(topPos + SEARCH_Y + 3);
            search.setWidth(searchFieldW() - 6);
        }
        layoutCols = menu.cols();
        layoutRows = menu.rows();
        applyButtonBounds();
    }

    @Override
    protected void applyButtonBounds() {
        super.applyButtonBounds();
        upgradeButton.bounds(leftPos + imageWidth - 6 - TAB * 3 - 4, topPos + 2, TAB, TAB);
        ordersButton.bounds(leftPos + imageWidth - 6 - TAB * 2 - 2, topPos + 2, TAB, TAB);
        jobsButton.bounds(leftPos + imageWidth - 6 - TAB, topPos + 2, TAB, TAB);
    }

    /** The bounded snapshot supersedes the original eight-entry overview page. */
    public static void accept(StorageOverviewPayload payload) {
        // Kept for the shared secondary receiver registration; the terminal no longer renders pages.
    }

    public static void acceptOrderBook(OrderBookSyncPayload payload) {
        if (Minecraft.getInstance().screen instanceof SccTerminalScreen screen
                && screen.menu.pos().equals(payload.pos())) {
            screen.ordersAvailable = payload.available();
            screen.orders = payload.lists();
            int pageCount = screen.pages(screen.orders.size());
            if (screen.orderPage >= pageCount) screen.orderPage = 0;
            if (!payload.available()) {
                screen.orderNotice = Component.translatable("screen.scc.terminal.order_book_unavailable");
            } else if (payload.lists().isEmpty()) {
                screen.orderNotice = Component.translatable("screen.scc.terminal.order_book_empty");
            } else {
                screen.orderNotice = null;
            }
        }
    }

    public static void acceptCraftJobs(CraftJobSyncPayload payload) {
        if (Minecraft.getInstance().screen instanceof SccTerminalScreen screen
                && screen.menu.pos().equals(payload.pos())) {
            screen.jobsAvailable = payload.available();
            screen.jobs = payload.jobs();
            if (!payload.available()) screen.jobNotice = Component.translatable("screen.scc.terminal.jobs_unavailable");
            else if (payload.jobs().isEmpty()) screen.jobNotice = Component.translatable("screen.scc.terminal.jobs_empty");
            else screen.jobNotice = null;
        }
    }

    private void openUpgrade() {
        if (upgrade == null) {
            upgrade = newUpgradePanel();
            upgrade.layout(width, height);
        }
        PlatformNetworkClient.sendToServer(
                ControllerUpgradePayload.preview(menu.pos(), SccTier.RED_DWARF));
        blurSearch();
    }

    private UpgradeConfirmPanel newUpgradePanel() {
        return new UpgradeConfirmPanel(new UpgradeConfirmPanel.Host() {
            @Override public void requestUpgradePreview(SccTier tier) {
                PlatformNetworkClient.sendToServer(ControllerUpgradePayload.preview(menu.pos(), tier));
            }

            @Override public void startUpgrade(SccTier tier, String budget, String priority) {
                PlatformNetworkClient.sendToServer(
                        ControllerUpgradePayload.start(menu.pos(), tier, budget, priority));
            }

            @Override public void stopUpgrade() {
                PlatformNetworkClient.sendToServer(ControllerUpgradePayload.stop(menu.pos()));
            }

            @Override public void closeUpgrade() {
                upgrade = null;
            }
        });
    }

    public static void acceptUpgradePreview(UpgradePreviewPayload payload) {
        if (!(Minecraft.getInstance().screen instanceof SccTerminalScreen screen)
                || !screen.menu.pos().equals(payload.pos())) return;
        // A late response must not reopen a panel the player already closed.
        if (screen.upgrade == null) return;
        screen.upgrade.accept(payload);
        screen.upgrade.layout(screen.width, screen.height);
    }

    public static void acceptActionResult(NetworkActionResultPayload payload) {
        if (!(Minecraft.getInstance().screen instanceof SccTerminalScreen screen)
                || !screen.menu.pos().equals(payload.pos())) return;
        String prefix = payload.status().startsWith("order_") || payload.status().startsWith("job_")
                ? "screen.scc.terminal." : "screen.scc.network.deposit.";
        screen.showStorageNotice(Component.translatable(prefix + payload.status(), payload.amount()));
        if (payload.status().startsWith("order_")) {
            screen.orderNotice = Component.translatable("screen.scc.terminal." + payload.status());
            if ("order_saved".equals(payload.status()) || "order_removed".equals(payload.status())) {
                PlatformNetworkClient.requestOrderBook(payload.pos());
            }
        } else if (payload.status().startsWith("job_")) {
            screen.jobNotice = Component.translatable("screen.scc.terminal." + payload.status());
            if ("job_created".equals(payload.status()) || "job_cancelled".equals(payload.status())) {
                PlatformNetworkClient.requestCraftJobs(payload.pos());
            }
        }
        if ("extracted".equals(payload.status()) || "deposited".equals(payload.status())) {
            PlatformNetworkClient.requestTerminalSnapshot(payload.pos());
        }
    }

    private int pages(int entries) {
        int perPage = Math.max(1, overlayPerPage());
        return Math.max(1, (entries + perPage - 1) / perPage);
    }

    private void openOrders() {
        overlay = Overlay.ORDERS;
        orderPage = 0;
        ordersAvailable = false;
        blurSearch();
        PlatformNetworkClient.requestOrderBook(menu.pos());
    }

    private void openJobs() {
        overlay = Overlay.JOBS;
        jobPage = 0;
        jobsAvailable = false;
        blurSearch();
        PlatformNetworkClient.requestCraftJobs(menu.pos());
    }

    private void blurSearch() {
        if (search != null) {
            search.setFocused(false);
            setFocused(null);
        }
    }

    private void closeOverlay() {
        overlay = Overlay.NONE;
    }

    /** The modal order/job overlay covers the storage grid, so it hides the hovered entry from REI. */
    @Override
    public @Nullable TerminalSnapshotPayload.Entry storageEntryAt(double mouseX, double mouseY) {
        return overlay == Overlay.NONE && upgrade == null ? super.storageEntryAt(mouseX, mouseY) : null;
    }

    @Override
    protected int headerRight() {
        // Leave room for the upgrade/orders/jobs tabs in the header.
        return imageWidth - 8 - 48;
    }

    private int[] overlayBox() {
        return new int[]{leftPos + 6, topPos + 20, imageWidth - 12, Math.min(160, imageHeight - 34)};
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);

        int inventoryX = leftPos + SccTerminalMenu.invX(menu.cols());
        int inventoryY = topPos + 146 + menu.shift();
        renderStorageBackground(graphics);
        SccGui.well(graphics, inventoryX - 1, inventoryY - 1, 9, 3);
        SccGui.slotsAround(graphics, inventoryX, inventoryY, 9, 3);
        SccGui.well(graphics, inventoryX - 1, inventoryY + 57, 9, 1);
        SccGui.slotsAround(graphics, inventoryX, inventoryY + 58, 9, 1);

        renderStorageGrid(graphics, mouseX, mouseY);

        if (overlay == Overlay.NONE) {
            SccButton.renderAll(List.of(ordersButton, jobsButton), graphics, font, mouseX, mouseY);
            renderStorageControls(graphics, mouseX, mouseY);
            renderResizeGrip(graphics, mouseX, mouseY);
            renderResizePreview(graphics, mouseX, mouseY);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        if (overlay != Overlay.NONE) return;
        String notice = headerNoticeText();
        String status = null;
        if (notice == null && snapshot != null && snapshot.available()) {
            status = snapshot.energyStored() > 0L
                    ? SccGui.shortNumber(snapshot.energyStored()) + " FE"
                    : SccGui.shortNumber(snapshot.entries().size()) + " / " + snapshot.totalEntries();
            if (font.width(status) >= headerRight() - 8 - 60) status = null;
        }
        SccGui.clipped(graphics, font, title.getString(), titleLabelX, titleLabelY,
                titleWidth(notice != null ? notice : status), SccGui.ACCENT);
        if (status != null) {
            SccGui.rightAligned(graphics, font, status, headerRight(), 4, SccGui.MUTED);
        }
        renderStorageStatus(graphics);
    }

    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (overlay != Overlay.NONE || upgrade != null) return;
        super.renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (upgrade != null) {
            graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, SccGui.MODAL_VEIL);
            upgrade.render(graphics, font, mouseX, mouseY);
            return;
        }
        if (overlay == Overlay.NONE) {
            renderTooltip(graphics, mouseX, mouseY);
            SccButton.renderTooltips(controls, graphics, font, mouseX, mouseY);
        } else {
            // Draw the modal after the container slots so inventory items cannot
            // show through it, then keep its own tooltip on top.
            renderOverlay(graphics, mouseX, mouseY);
            SccButton.renderTooltips(List.of(closeButton), graphics, font, mouseX, mouseY);
        }
    }

    private void renderOverlay(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, SccGui.MODAL_VEIL);
        int[] box = overlayBox();
        int x = box[0];
        int y = box[1];
        int width = box[2];
        int height = box[3];
        SccGui.panel(graphics, x, y, width, height, SccGui.PANEL);
        SccGui.header(graphics, x + 1, y + 1, width - 2, 14);
        String titleText = overlay == Overlay.ORDERS
                ? Component.translatable("screen.scc.terminal.orders_short").getString()
                : Component.translatable("screen.scc.terminal.jobs_short").getString();
        graphics.drawString(font, titleText, x + 6, y + 4, SccGui.ACCENT, false);
        closeButton.bounds(x + width - TAB - 3, y + 2, TAB, 12);
        closeButton.render(graphics, font, mouseX, mouseY);

        int lineY = y + 20;
        int perPage = overlayPerPage();
        if (overlay == Overlay.ORDERS) {
            if (!ordersAvailable) {
                graphics.drawString(font, orderNotice == null
                        ? Component.translatable("screen.scc.terminal.order_book_unavailable")
                        : orderNotice, x + 6, lineY, SccGui.MUTED, false);
                return;
            }
            int pageCount = pages(orders.size());
            orderPage = Math.max(0, Math.min(pageCount - 1, orderPage));
            int first = orderPage * perPage;
            int shown = Math.min(perPage, Math.max(0, orders.size() - first));
            for (int index = 0; index < shown; index++) {
                OrderBookSyncPayload.Summary summary = orders.get(first + index);
                String label = (summary.topUp() ? "* " : "") + summary.name() + " (" + summary.lineCount() + ")";
                SccGui.clipped(graphics, font, label, x + 6, lineY + index * 10, width - 12,
                        SccGui.TEXT);
            }
            if (orders.isEmpty()) {
                graphics.drawString(font, Component.translatable("screen.scc.terminal.order_book_empty"),
                        x + 6, lineY, SccGui.MUTED, false);
            } else if (orders.size() > perPage) {
                graphics.drawString(font, Component.literal((orderPage + 1) + "/" + pageCount),
                        x + width - 30, y + height - 12, SccGui.MUTED, false);
            }
        } else {
            if (!jobsAvailable) {
                graphics.drawString(font, jobNotice == null
                        ? Component.translatable("screen.scc.terminal.jobs_unavailable")
                        : jobNotice, x + 6, lineY, SccGui.MUTED, false);
                return;
            }
            int pageCount = pages(jobs.size());
            jobPage = Math.max(0, Math.min(pageCount - 1, jobPage));
            int first = jobPage * perPage;
            int shown = Math.min(perPage, Math.max(0, jobs.size() - first));
            for (int index = 0; index < shown; index++) {
                CraftJobSyncPayload.Summary job = jobs.get(first + index);
                String label = "#" + job.id() + " " + job.display() + " x" + job.amount()
                        + " - " + job.status() + " " + job.completedSteps() + "/" + job.stepCount();
                if (job.canCancel()) label += " [x]";
                SccGui.clipped(graphics, font, label, x + 6, lineY + index * 10, width - 12,
                        job.canCancel() ? SccGui.WARN : SccGui.TEXT);
            }
            if (jobs.isEmpty()) {
                graphics.drawString(font, Component.translatable("screen.scc.terminal.jobs_empty"),
                        x + 6, lineY, SccGui.MUTED, false);
            } else if (jobs.size() > perPage) {
                graphics.drawString(font, Component.literal((jobPage + 1) + "/" + pageCount),
                        x + width - 30, y + height - 12, SccGui.MUTED, false);
            }
        }

        String hint = overlay == Overlay.ORDERS
                ? "[R] " + Component.translatable("screen.scc.terminal.reserve_short").getString()
                : "[P] " + Component.translatable("screen.scc.terminal.plan_short").getString();
        graphics.drawString(font, hint, x + 6, y + height - 12, SccGui.MUTED, false);
        if (overlay == Overlay.ORDERS && orders.stream().anyMatch(OrderBookSyncPayload.Summary::topUp)) {
            graphics.drawString(font, Component.translatable("screen.scc.terminal.reserve_hint"),
                    x + 6, y + height - 22, SccGui.WARN, false);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (upgrade != null) {
            upgrade.mouseClicked(mouseX, mouseY);
            return true;
        }
        if (overlay != Overlay.NONE) {
            // Right click and clicks outside the modal are the quick way back.
            if (button == 1) {
                closeOverlay();
                return true;
            }
            int[] box = overlayBox();
            if (mouseX < box[0] || mouseX >= box[0] + box[2]
                    || mouseY < box[1] || mouseY >= box[1] + box[3]) {
                closeOverlay();
                return true;
            }
            if (closeButton.click(mouseX, mouseY)) return true;
            int perPage = overlayPerPage();
            if (overlay == Overlay.ORDERS && button == 0) {
                int index = overlayLineAt(mouseX, mouseY);
                int target = orderPage * perPage + index;
                if (index >= 0 && target >= 0 && target < orders.size()) {
                    OrderBookSyncPayload.Summary order = orders.get(target);
                    PlatformNetworkClient.planOrderList(menu.pos(), order.id());
                    orderNotice = Component.translatable("screen.scc.terminal.order_plan_sent", order.name());
                    return true;
                }
            } else if (overlay == Overlay.JOBS && button == 0) {
                int index = overlayLineAt(mouseX, mouseY);
                int target = jobPage * perPage + index;
                if (index >= 0 && target >= 0 && target < jobs.size()) {
                    CraftJobSyncPayload.Summary job = jobs.get(target);
                    if (job.canCancel()) {
                        PlatformNetworkClient.cancelCraftJob(menu.pos(), job.id());
                        jobNotice = Component.translatable("screen.scc.terminal.job_cancel_sent");
                        return true;
                    }
                }
            }
            return true;
        }
        if (button == 0 && (ordersButton.click(mouseX, mouseY) || jobsButton.click(mouseX, mouseY)
                || upgradeButton.click(mouseX, mouseY))) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (upgrade != null) return upgrade.mouseScrolled(scrollY);
        int perPage = overlayPerPage();
        if (overlay == Overlay.ORDERS && orders.size() > perPage) {
            int pageCount = pages(orders.size());
            orderPage = (orderPage + (scrollY > 0 ? -1 : 1) + pageCount) % pageCount;
            return true;
        }
        if (overlay == Overlay.JOBS && jobs.size() > perPage) {
            int pageCount = pages(jobs.size());
            jobPage = (jobPage + (scrollY > 0 ? -1 : 1) + pageCount) % pageCount;
            return true;
        }
        if (overlay != Overlay.NONE) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (upgrade != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                upgrade = null;
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (overlay != Overlay.NONE) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeOverlay();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (search != null && search.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_R) {
            boolean saved = PlatformNetworkClient.reserveHeldItem(menu.pos());
            showStorageNotice(Component.translatable(saved
                    ? "screen.scc.terminal.reserve_sent" : "screen.scc.terminal.reserve_empty"));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_P) {
            boolean planned = PlatformNetworkClient.planHeldItem(menu.pos());
            showStorageNotice(Component.translatable(planned
                    ? "screen.scc.terminal.job_plan_sent" : "screen.scc.terminal.job_plan_empty"));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_O) {
            openOrders();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_J) {
            openJobs();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        var level = Minecraft.getInstance().level;
        if (level != null && level.getGameTime() % 100L == 0L) {
            PlatformNetworkClient.requestCraftJobs(menu.pos());
            PlatformNetworkClient.requestOrderBook(menu.pos());
        }
    }

    private int overlayPerPage() {
        return Math.max(1, (overlayBox()[3] - 42) / 10);
    }

    private int overlayLineAt(double mouseX, double mouseY) {
        int[] box = overlayBox();
        int x = box[0];
        int y = box[1];
        int width = box[2];
        int perPage = overlayPerPage();
        if (mouseX < x + 6 || mouseX >= x + width - 6) return -1;
        int relative = (int) (mouseY - (y + 20));
        if (relative < 0) return -1;
        int line = relative / 10;
        return line < perPage ? line : -1;
    }

    private enum Overlay { NONE, ORDERS, JOBS }
}
