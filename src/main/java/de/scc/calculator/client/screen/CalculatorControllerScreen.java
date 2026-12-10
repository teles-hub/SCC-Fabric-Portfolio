package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.network.AsleepAreas;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.OrderTimeouts;
import de.scc.calculator.network.SccPower;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.payload.ControllerConfigPayload;
import de.scc.calculator.network.payload.ControllerRemotePayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Calculator Controller screen, ported from SCC 1.6.5
 * {@code client.screen.CalculatorControllerScreen}.
 *
 * <p>Keeps the original 230x268 layout: the status block with the star core and
 * energy bar, the five tabs, the rail, the content rectangles and the upgrade
 * footer, with the same hover tooltips, click order, scroll handling and
 * keyboard routing. The detail panels are the ported
 * {@link ControllerPowerPanel}, {@link ControllerRulesPanel} and
 * {@link ControllerRecipeRulesPanel}; the footer half lives in
 * {@link ControllerUpgradeFooter}.</p>
 *
 * <p>Fabric adaptations and omissions (the port has no equivalent for these):</p>
 * <ul>
 *   <li>{@code SccServerConfig.power} is read through
 *       {@link ControllerRegistry#powerEnabled()}.</li>
 *   <li>{@code PacketDistributor} is replaced by the ported
 *       {@link ControllerPanelSupport#send} with
 *       {@link ControllerConfigPayload}. {@code ControllerUpgradePayload} is
 *       not used from this menu because its server handler is terminal-scoped
 *       in this port, so the upgrade preview is built client-side from
 *       {@link ControllerScreenState#preview}.</li>
 *   <li>{@code ConstellationView}/{@code ConstellationScreen} are not ported:
 *       the map tab draws the ported constellation points through
 *       {@link ControllerScreenState#mapPoints()} with its pan/zoom, and the
 *       rail button opens the map expander when one is installed, otherwise it
 *       recenters the map.</li>
 *   <li>{@code AsleepMarker} is not ported: the hover tooltip comes from
 *       {@link AsleepAreas#markerTooltip} and a click prints its lines in chat.</li>
 *   <li>The rules tab has no {@code SearchBox}: the ported rules panel edits
 *       with the held item, so the search field and its focus handling are
 *       omitted.</li>
 *   <li>{@code WirelessOpenPayload} is ported, but this screen does not send
 *       it, so closing a remote controller does not reopen the wireless
 *       terminal.</li>
 *   <li>{@code UpgradeConfirmPanel} has no {@code close/isOpen/keyPressed/dev}
 *       API: the panel is replaced or dropped instead, ESC closes it, other
 *       modal keys are swallowed and the dev helpers are omitted.</li>
 *   <li>Ghost slots and popup areas are empty/omitted because the ported panels
 *       expose neither area.</li>
 *   <li>{@code CraftSim} is ported, but the footer does not resolve the
 *       machine alias through it and shows the alias verbatim.</li>
 * </ul>
 */
public final class CalculatorControllerScreen extends SccContainerScreen<CalculatorControllerMenu>
        implements ViewerAreas.Ghost {
    private static final int ROW = 12;
    private static final int LIST_TOP = 92;
    private static final int TABS_Y = 76;
    private static final int FOOT = 30;
    private static final int CORE_W = 56;

    private static final int TAB_BLOCKS = 0;
    private static final int TAB_MAP = 1;
    private static final int TAB_POWER = 2;
    private static final int TAB_RULES = 3;
    private static final int TAB_RECIPES = 4;

    /** Tabs are shared between openings, like the original static field. */
    private static int tab;

    private final ControllerScreenState state;
    private final long[] upgradeBudget = new long[SccTier.values().length];
    private final List<SccButton> tabButtons = new ArrayList<>();
    private final List<SccButton> railButtons = new ArrayList<>();

    private int scroll;
    @Nullable private ControllerRecipeRulesPanel recipePanel;
    @Nullable private ControllerPowerPanel powerPanel;
    @Nullable private ControllerRulesPanel rulesPanel;
    private ControllerUpgradeFooter footer;
    @Nullable private SccButton timeoutButton;
    private int shownTimeout = Integer.MIN_VALUE;
    private int shownCompress = -1;
    @Nullable private String upgradeTip;
    @Nullable private List<Component> asleepTip;
    @Nullable private UpgradeConfirmPanel confirm;
    @Nullable private List<Component> energyTip;
    @Nullable private List<Component> idleTip;
    @Nullable private List<Component> mapTip;
    private boolean draggingMap;

    public CalculatorControllerScreen(CalculatorControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.state = new ControllerScreenState(menu);
        this.imageWidth = 230;
        this.imageHeight = 268;
        this.titleLabelX = 8;
        this.titleLabelY = 5;
    }

    public static void openOnRecipeRules() {
        tab = TAB_RECIPES;
    }

    /** Routes a remote controller snapshot into the open controller screen. */
    public static void receiveRemote(ControllerRemotePayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof CalculatorControllerScreen screen && minecraft.level != null
                && screen.menu.remote() && screen.menu.pos().equals(payload.pos())) {
            screen.state.acceptRemote(payload.tag(), minecraft.level.registryAccess());
        }
    }

    /** Opens the upgrade confirmation for a preview sent by the upgrade panel. */
    public static void receivePreview(UpgradePreviewPayload payload) {
        if (Minecraft.getInstance().screen instanceof CalculatorControllerScreen screen
                && screen.menu.pos().equals(payload.pos())) {
            screen.openConfirm(payload);
            SccLog.debug("controller", "upgrade preview tier=" + payload.tier()
                    + " blocks=" + payload.blocks() + " active=" + payload.active()
                    + " done=" + payload.done() + "/" + payload.total());
        }
    }

    @Override
    protected void init() {
        super.init();

        this.tabButtons.clear();
        String[] keys = {
                "scc.gui.controller.tab.blocks", "scc.gui.controller.tab.map",
                "scc.gui.controller.tab.power", "scc.gui.controller.tab.rules",
                "scc.gui.controller.tab.recipes"};
        int tabWidth = (this.imageWidth - 16 - (keys.length - 1)) / keys.length;
        for (int index = 0; index < keys.length; index++) {
            int target = index;
            SccButton button = new SccButton(Component.translatable(keys[index]).getString(), () -> {
                tab = target;
                this.scroll = 0;
                this.buildRail();
            }).bounds(this.leftPos + 8 + index * (tabWidth + 1), this.topPos + TABS_Y, tabWidth, 13);
            button.tabStyle = true;
            this.tabButtons.add(button);
        }

        if (this.powerPanel == null) this.powerPanel = new ControllerPowerPanel(this.font, this.state);
        if (this.rulesPanel == null) this.rulesPanel = new ControllerRulesPanel(this.font, this.state);
        if (this.recipePanel == null) this.recipePanel = new ControllerRecipeRulesPanel(this.font, this.state);

        this.footer = new ControllerUpgradeFooter(this.font, this.menu, this.upgradeBudget,
                this::requestUpgrade, () -> this.send("upgrade:stop"));
        this.footer.build(this.leftPos, this.topPos, this.imageWidth, this.imageHeight);
        this.buildRail();
    }

    @Override
    protected boolean hasRail() {
        return true;
    }

    private void buildRail() {
        this.clearRail();
        this.railButtons.clear();
        CalculatorControllerBlockEntity controller = this.controller();

        if (tab == TAB_POWER && this.powerPanel != null) {
            boolean enabled = controller == null || controller.powerView().enabled();
            SccButton shed = new SccButton(Component.translatable("scc.gui.power.shed").getString(), () -> {
                CalculatorControllerBlockEntity current = this.controller();
                boolean on = current == null || current.powerView().enabled();
                this.send("power:" + (on ? "off" : "on"));
            });
            SccSettings.toggle(shed, "energy", enabled, "scc.gui.power.shed", "scc.gui.power.shed.tip",
                    shed.label);
            this.railButtons.add(this.rail(this.lock(shed)));

            SccButton reset = SccSettings.action(
                    new SccButton(Component.translatable("scc.gui.power.reset").getString(),
                            () -> this.send("power:reset")),
                    "cycle", Component.translatable("scc.gui.power.reset"),
                    Component.translatable("scc.gui.power.reset.tip"));
            this.railButtons.add(this.rail(this.lock(reset)));
        } else if (tab == TAB_MAP) {
            boolean expander = this.state.hasMapExpander();
            SccButton map = new SccButton(
                    Component.translatable(expander ? "scc.constellation.btn.full"
                            : "scc.gui.controller.map.center").getString(),
                    () -> {
                        if (this.state.hasMapExpander()) this.state.openMap();
                        else this.state.resetMap();
                    });
            SccSettings.action(map, "area",
                    Component.translatable(expander ? "scc.constellation.btn.full"
                            : "scc.gui.controller.map.center"),
                    Component.translatable(expander ? "scc.constellation.btn.full.tip"
                            : "scc.gui.controller.map.tip"));
            this.railButtons.add(this.rail(this.lock(map)));
        } else if (tab == TAB_RECIPES && this.recipePanel != null) {
            SccButton add = new SccButton(Component.translatable("scc.gui.reciperules.add").getString(),
                    () -> this.recipePanel.startNew());
            SccSettings.action(add, "add", Component.translatable("scc.gui.reciperules.add"),
                    Component.translatable("scc.gui.reciperules.add.tip"));
            this.railButtons.add(this.rail(this.lock(add)));
        } else if (tab == TAB_RULES && this.rulesPanel != null) {
            SccButton add = new SccButton(Component.translatable("scc.gui.rules.add").getString(),
                    () -> this.rulesPanel.startNew());
            SccSettings.action(add, "add", Component.translatable("scc.gui.rules.add"),
                    Component.translatable("scc.gui.rules.add.tip"));
            this.railButtons.add(this.rail(this.lock(add)));

            int compress = controller == null ? 0 : controller.compressMode();
            this.shownCompress = compress;
            SccButton mode = new SccButton(Component.translatable("scc.gui.compress").getString(), () -> {
                CalculatorControllerBlockEntity current = this.controller();
                int now = current == null ? 0 : current.compressMode();
                this.send("compress:" + (now + 1) % 4);
            });
            mode.icon("matter");
            mode.toggled(compress != 0);
            mode.describe(Component.translatable("scc.gui.compress"),
                    Component.translatable("scc.gui.compress.mode." + compress),
                    Component.translatable("scc.gui.compress.tip"));
            this.railButtons.add(this.rail(this.lock(mode)));
        }

        int timeout = controller == null ? 0 : controller.orderTimeout();
        this.shownTimeout = timeout;
        this.timeoutButton = new SccButton(
                Component.translatable("scc.gui.controller.timeout").getString(),
                () -> this.stepTimeout(false));
        this.timeoutButton.icon("clock");
        this.timeoutButton.toggled(timeout != 0);
        this.timeoutButton.describe(Component.translatable("scc.gui.controller.timeout"),
                Component.translatable("scc.gui.sides.timeout.state",
                        Component.translatable("scc.settings.orderTimeout." + OrderTimeouts.nameOf(timeout))),
                Component.translatable("scc.gui.controller.timeout.tip"));
        this.railButtons.add(this.rail(this.lock(this.timeoutButton)));

        if (tab != TAB_RULES && this.rulesPanel != null && this.rulesPanel.editing()) {
            this.rulesPanel.close();
        }
    }

    private void stepTimeout(boolean backwards) {
        CalculatorControllerBlockEntity controller = this.controller();
        int timeout = controller == null ? 0 : controller.orderTimeout();
        this.send("timeout:" + OrderTimeouts.next(timeout, backwards));
    }

    private boolean showFoot() {
        return tab == TAB_BLOCKS || tab == TAB_MAP;
    }

    @Override
    public List<ViewerAreas.GhostSlot> sccGhostSlots() {
        // The ported rules panel edits with the held item and exposes no ghost slots.
        return List.of();
    }

    private void send(String operation) {
        ControllerPanelSupport.send(this.menu.pos(), operation);
    }

    private SccButton lock(SccButton button) {
        return ControllerPanelSupport.lock(button, this.menu.remote(), ControllerPanelSupport.lockedLine());
    }

    @Nullable
    private CalculatorControllerBlockEntity controller() {
        return this.state.controller();
    }

    private void requestUpgrade(SccTier tier) {
        // The original asked the server for this preview; the Fabric handler is
        // terminal-scoped, so the same payload is surveyed on the client.
        this.openConfirm(this.state.preview(tier, this.upgradeBudget, ""));
    }

    private void openConfirm(UpgradePreviewPayload preview) {
        this.confirm = new UpgradeConfirmPanel(new UpgradeConfirmPanel.Host() {
            @Override public void requestUpgradePreview(SccTier tier) {
                CalculatorControllerScreen.this.requestUpgrade(tier);
            }

            @Override public void startUpgrade(SccTier tier, String budget, String priority) {
                CalculatorControllerScreen.this.send("upgrade:!" + tier.id() + ";" + budget + ";" + priority);
                CalculatorControllerScreen.this.confirm = null;
            }

            @Override public void stopUpgrade() {
                CalculatorControllerScreen.this.send("upgrade:stop");
                CalculatorControllerScreen.this.confirm = null;
            }

            @Override public void closeUpgrade() {
                CalculatorControllerScreen.this.confirm = null;
            }
        });
        this.confirm.accept(preview);
        this.confirm.layout(this.width, this.height);
    }

    // ---- Rendering -----------------------------------------------------------

    @Override
    protected boolean modalOpen() {
        return this.confirm != null;
    }

    @Override
    protected int frameRgb() {
        CalculatorControllerBlockEntity controller = this.controller();
        return controller == null ? super.frameRgb() : tierRgb(controller.tier());
    }

    @Override
    protected String frameBadge() {
        CalculatorControllerBlockEntity controller = this.controller();
        return controller == null ? null : tierName(controller.tier());
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        CalculatorControllerBlockEntity controller = this.controller();
        boolean power = ControllerRegistry.powerEnabled();
        int y = this.topPos + 20;
        int x = this.leftPos + CORE_W + 12;
        int width = this.leftPos + this.imageWidth - 8 - x;
        boolean online = controller != null && controller.online();
        String status = Component.translatable(
                !power ? "scc.gui.controller.nopowermode"
                        : online ? "scc.gui.controller.running" : "scc.gui.controller.stopped").getString();
        String lead = controller == null ? "" : controller.leadAt();
        this.idleTip = null;
        if (!lead.isEmpty()) {
            status = Component.translatable("scc.gui.controller.idle.short").getString();
            if (mouseX >= x && mouseX < this.leftPos + this.imageWidth - 8
                    && mouseY >= y - 1 && mouseY < y + 10) {
                this.idleTip = List.of(
                        Component.translatable("scc.gui.controller.idle", lead).withStyle(ChatFormatting.YELLOW),
                        Component.translatable("scc.gui.controller.idle.tip", lead));
            }
        }

        int colour = !lead.isEmpty() ? SccGui.WARN : (!power ? SccGui.MUTED : (online ? SccGui.GOOD : SccGui.BAD));
        StarFx.statusDot(graphics, x, y + 1, colour & 0xFFFFFF, online && lead.isEmpty());
        SccGui.clipped(graphics, this.font, status, x + 9, y, width - 9, colour);
        y += 12;

        long rate = controller == null ? 0L : controller.ratePerTick();
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.controller.draw", SccPower.format(rate)).getString(),
                x, y, width, SccGui.TEXT);
        y += 12;

        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.controller.blocks",
                        controller == null ? 0 : controller.nodeCount()).getString(),
                x, y, width, SccGui.MUTED);
        y += 14;

        this.energyTip = null;
        long stored = controller == null ? 0L : controller.totalStored();
        long capacity = controller == null ? 1L : Math.max(1L, controller.totalCapacity());
        float fill = power && stored > 0L ? (float) Math.min(1.0D, (double) stored / capacity) : 0.0F;
        StarFx.glassBar(graphics, x, y, width, 9, fill > 0.0F ? Math.max(0.02F, fill) : 0.0F,
                (online ? SccGui.BAR_FILL : SccGui.BAR_IDLE) & 0xFFFFFF);
        this.core(graphics, controller, this.leftPos + 8, this.topPos + 18, CORE_W, CORE_W, online, fill);
        if (power && controller != null && mouseX >= x && mouseX < x + width
                && mouseY >= y && mouseY < y + 9) {
            this.energyTip = List.of(
                    Component.translatable("scc.gui.controller.energy.buffer",
                            SccGui.num(controller.stored()), SccGui.capacity(controller.capacity())),
                    controller.networkCapacity() > 0L
                            ? Component.translatable("scc.gui.controller.energy.storages",
                                    SccGui.num(controller.networkStored()),
                                    SccGui.capacity(controller.networkCapacity()))
                            : Component.translatable("scc.gui.controller.energy.nostorage")
                                    .withStyle(ChatFormatting.GRAY),
                    Component.translatable("scc.gui.controller.energy.feed")
                            .withStyle(ChatFormatting.DARK_GRAY));
        }

        String energyLine = power
                ? SccGui.num(stored) + " / " + SccGui.capacity(capacity) + " FE"
                : Component.translatable("scc.gui.controller.off").getString();
        SccGui.fitted(graphics, this.font, energyLine, x + 3, y + 1, width - 6,
                power ? SccGui.TEXT : SccGui.MUTED);
        y += 16;
        SccGui.hLine(graphics, this.leftPos + 8, y, this.imageWidth - 16, SccGui.BORDER);

        for (int index = 0; index < this.tabButtons.size(); index++) {
            this.tabButtons.get(index).selected = index == tab;
            this.tabButtons.get(index).render(graphics, this.font, mouseX, mouseY);
        }

        if (tab == TAB_POWER && controller != null && !this.railButtons.isEmpty()
                && this.railButtons.get(0).selected != controller.powerView().enabled()) {
            this.buildRail();
        }
        if (tab == TAB_RULES && controller != null && this.shownCompress != controller.compressMode()) {
            this.buildRail();
        }
        if (controller != null && this.shownTimeout != controller.orderTimeout()) {
            this.buildRail();
        }

        this.mapTip = null;
        @Nullable List<Component> panelTip = null;
        int contentHeight = this.imageHeight - LIST_TOP - 4 - (this.showFoot() ? FOOT : 0);
        if (tab == TAB_MAP) {
            this.renderMap(graphics, mouseX, mouseY);
        } else if (tab == TAB_POWER && this.powerPanel != null) {
            this.powerPanel.render(graphics, this.font, this.state, this.leftPos + 8,
                    this.topPos + LIST_TOP, this.imageWidth - 16, contentHeight, mouseX, mouseY);
            panelTip = this.powerPanel.tooltip();
        } else if (tab == TAB_RULES && this.rulesPanel != null) {
            this.rulesPanel.render(graphics, this.font, this.state, this.leftPos + 8,
                    this.topPos + LIST_TOP, this.imageWidth - 16, contentHeight, mouseX, mouseY);
            panelTip = this.rulesPanel.tooltip();
        } else if (tab == TAB_RECIPES && this.recipePanel != null) {
            this.recipePanel.render(graphics, this.font, this.state, this.leftPos + 8,
                    this.topPos + LIST_TOP, this.imageWidth - 16, contentHeight, mouseX, mouseY);
            panelTip = this.recipePanel.tooltip();
        } else {
            this.renderRows(graphics);
        }

        SccButton.renderAll(this.railButtons, graphics, this.font, mouseX, mouseY);
        this.upgradeTip = null;
        this.asleepTip = null;
        if (this.showFoot()) {
            long gameTime = this.minecraft == null || this.minecraft.level == null
                    ? 0L : this.minecraft.level.getGameTime();
            this.footer.render(graphics, this.state, mouseX, mouseY, this.leftPos, this.topPos,
                    this.imageWidth, this.imageHeight, gameTime);
            this.upgradeTip = this.footer.tooltip();
            if (this.footer.overAsleep(mouseX, mouseY, this.leftPos, this.imageWidth)
                    && this.footer.asleep().total() > 0) {
                this.asleepTip = AsleepAreas.markerTooltip(this.footer.asleep(), true,
                        this.minecraft == null ? null : this.minecraft.player);
            }
        }

        if (this.confirm != null) {
            this.confirm.render(graphics, this.font, mouseX, mouseY);
        } else {
            if (this.upgradeTip != null) {
                SccGui.tooltip(graphics, this.font, this.upgradeTip, mouseX, mouseY);
            }
            if (this.asleepTip != null) {
                SccGui.tooltip(graphics, this.font, this.asleepTip, mouseX, mouseY);
            }
            if (this.mapTip != null && this.upgradeTip == null) {
                SccGui.tooltip(graphics, this.font, this.mapTip, mouseX, mouseY);
            }
            if (this.energyTip != null) {
                SccGui.tooltip(graphics, this.font, this.energyTip, mouseX, mouseY);
            }
            if (this.idleTip != null) {
                SccGui.tooltip(graphics, this.font, this.idleTip, mouseX, mouseY);
            }
            if (panelTip != null && !panelTip.isEmpty()) {
                SccGui.tooltip(graphics, this.font, panelTip, mouseX, mouseY);
            }
            SccButton.renderTooltips(this.railButtons, graphics, this.font, mouseX, mouseY);
            this.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    /** The original star core: stage, glow, rings, orbit nodes and the fill arc. */
    private void core(GuiGraphics graphics, @Nullable CalculatorControllerBlockEntity controller,
                      int x, int y, int width, int height, boolean online, float fill) {
        int rgb = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, rgb, this.worldSeed());
        float time = StarFx.time();
        int centerX = x + width / 2;
        int centerY = y + height / 2;
        float glow = online ? 0.75F + 0.25F * (float) Math.sin(time * 0.15F) : 0.3F;
        StarFx.glow(graphics, centerX, centerY, 20, rgb, glow);
        StarFx.ring(graphics, centerX, centerY, 21, StarFx.argb(rgb, 0.18F));
        StarFx.ring(graphics, centerX, centerY, 16, StarFx.argb(rgb, 0.3F));
        if (fill > 0.0F) {
            StarFx.arc(graphics, centerX, centerY, 21, 0.0F, fill, online ? 8116367 : 9081766, 1.0F);
        }

        int nodes = controller == null ? 0 : Math.min(12, controller.nodeCount());
        for (int index = 0; index < nodes; index++) {
            double angle = index * Math.PI * 2.0 / Math.max(1, nodes) + (online ? time * 0.03 : 0.0);
            int px = centerX + (int) Math.round(Math.cos(angle) * 16.0);
            int py = centerY + (int) Math.round(Math.sin(angle) * 16.0);
            StarFx.disc(graphics, px, py, 1, StarFx.argb(0xFFFFFF, online ? 0.9F : 0.4F));
        }

        StarFx.disc(graphics, centerX, centerY, 7, StarFx.argb(rgb, 0.35F + 0.25F * glow));
        StarFx.disc(graphics, centerX, centerY, 4,
                StarFx.argb(StarFx.blend(0xFF000000 | rgb, -1, 0.6F) & 0xFFFFFF, 0.6F + 0.4F * glow));
        if (online) {
            int head = nodes > 0 ? (int) (time / 20.0F % nodes) : -1;
            if (head >= 0) {
                double angle = head * Math.PI * 2.0 / nodes + time * 0.03;
                float progress = time % 20.0F / 20.0F;
                int px = centerX + (int) Math.round(Math.cos(angle) * 16.0 * progress);
                int py = centerY + (int) Math.round(Math.sin(angle) * 16.0 * progress);
                StarFx.disc(graphics, px, py, 1, StarFx.argb(rgb, 1.0F - progress * 0.5F));
            }
        }
    }

    private long worldSeed() {
        CalculatorControllerBlockEntity controller = this.controller();
        return controller == null ? 7L : controller.getBlockPos().asLong();
    }

    private void renderRows(GuiGraphics graphics) {
        List<ControllerScreenState.Row> rows = this.state.rows();
        int y = this.topPos + LIST_TOP;
        int visible = (this.imageHeight - LIST_TOP - FOOT - 4) / ROW;
        if (this.scroll > Math.max(0, rows.size() - visible)) {
            this.scroll = Math.max(0, rows.size() - visible);
        }
        for (int index = 0; index < visible && index + this.scroll < rows.size(); index++) {
            ControllerScreenState.Row row = rows.get(index + this.scroll);
            int rowY = y + index * ROW;
            SccGui.clipped(graphics, this.font, row.count() + "× " + row.name(),
                    this.leftPos + 8, rowY, this.imageWidth - 90, SccGui.TEXT);
            SccGui.rightAligned(graphics, this.font, SccPower.format(row.cost()),
                    this.leftPos + this.imageWidth - 12, rowY, SccGui.MUTED);
        }
        if (rows.isEmpty()) {
            SccGui.clipped(graphics, this.font,
                    Component.translatable("scc.gui.controller.empty").getString(),
                    this.leftPos + 8, y, this.imageWidth - 16, SccGui.MUTED);
        }
        SccGui.verticalScrollbar(graphics, this.leftPos + this.imageWidth - 9, y,
                visible * ROW, rows.size(), 1, visible, this.scroll);
    }

    /**
     * Ported stand-in for the original constellation view: the network points
     * from {@link ControllerScreenState#mapPoints()} with its pan and zoom.
     */
    private void renderMap(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.leftPos + 8;
        int y = this.topPos + LIST_TOP;
        int width = this.imageWidth - 16;
        int height = this.imageHeight - LIST_TOP - FOOT - 4 - 1;
        SccGui.inset(graphics, x, y, width, height);
        List<ControllerScreenState.MapPoint> points = this.state.mapPoints();
        if (points.isEmpty()) {
            SccGui.clipped(graphics, this.font,
                    Component.translatable("scc.gui.controller.map.empty").getString(),
                    x + 4, y + 4, width - 8, SccGui.MUTED);
            return;
        }
        int centerX = x + width / 2 + (int) this.state.mapOffsetX();
        int centerY = y + height / 2 + (int) this.state.mapOffsetY();
        int scale = Math.max(2, (int) Math.round(6.0D * this.state.mapZoom()));
        for (ControllerScreenState.MapPoint point : points) {
            int px = centerX + point.x() * scale;
            int py = centerY + point.z() * scale;
            if (px < x + 2 || px >= x + width - 2 || py < y + 2 || py >= y + height - 2) continue;
            mapLine(graphics, centerX, centerY, px, py, 0x30FFFFFF);
            int colour = point.origin() ? SccGui.ACCENT : point.cable() ? SccGui.MUTED : SccGui.TEXT;
            graphics.fill(px - 1, py - 1, px + 2, py + 2, colour);
        }
        graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, SccGui.ACCENT);
        if (mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height) {
            this.mapTip = List.of(
                    Component.translatable("scc.gui.controller.map.nodes", points.size())
                            .withStyle(ChatFormatting.AQUA),
                    Component.translatable("scc.gui.controller.map.tip")
                            .withStyle(ChatFormatting.GRAY));
        }
    }

    private static void mapLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int colour) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps <= 0) return;
        for (int step = 0; step <= steps; step += 2) {
            int px = x0 + (x1 - x0) * step / steps;
            int py = y0 + (y1 - y0) * step / steps;
            graphics.fill(px, py, px + 1, py + 1, colour);
        }
    }

    // ---- Input ---------------------------------------------------------------

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (this.confirm != null) {
            return this.confirm.mouseClicked(mouseX, mouseY);
        }
        if (button == 1 && this.timeoutButton != null && this.timeoutButton.active
                && this.timeoutButton.isOver(mouseX, mouseY)) {
            this.stepTimeout(true);
            return true;
        }
        for (SccButton rail : this.railButtons) {
            if (rail.click(mouseX, mouseY)) return true;
        }
        if (this.showFoot() && !this.menu.remote()) {
            if (this.footer.active()) {
                if (this.footer.clickStop(mouseX, mouseY)) return true;
            } else if (this.footer.clickTier(mouseX, mouseY)) {
                return true;
            }
        }
        for (SccButton tabButton : this.tabButtons) {
            if (tabButton.click(mouseX, mouseY)) return true;
        }
        if (button == 0 && this.showFoot()
                && this.footer.overAsleep(mouseX, mouseY, this.leftPos, this.imageWidth)) {
            if (this.minecraft != null && this.minecraft.player != null) {
                for (Component line : AsleepAreas.markerTooltip(this.footer.asleep(), false,
                        this.minecraft.player)) {
                    this.minecraft.player.displayClientMessage(line, false);
                }
            }
            return true;
        }
        if (tab == TAB_POWER && this.powerPanel != null && !this.menu.remote()
                && this.powerPanel.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (tab == TAB_MAP && button == 0 && this.overMap(mouseX, mouseY)) {
            this.draggingMap = true;
            return true;
        }
        if (tab == TAB_RECIPES && this.recipePanel != null
                && this.recipePanel.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (tab == TAB_RULES && this.rulesPanel != null && !this.menu.remote()
                && this.rulesPanel.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    private boolean overMap(double mouseX, double mouseY) {
        int height = this.imageHeight - LIST_TOP - FOOT - 4 - 1;
        return mouseX >= this.leftPos + 8 && mouseX < this.leftPos + this.imageWidth - 8
                && mouseY >= this.topPos + LIST_TOP && mouseY < this.topPos + LIST_TOP + height;
    }

    @Override
    protected boolean sccMouseDragged(double mouseX, double mouseY, int button,
                                      double dragX, double dragY) {
        if (tab == TAB_MAP && this.draggingMap && button == 0) {
            this.state.panMap(dragX, dragY);
            return true;
        }
        return super.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
        if (tab == TAB_MAP && this.draggingMap && button == 0) {
            this.draggingMap = false;
            return true;
        }
        return super.sccMouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.confirm != null) {
            return this.confirm.mouseScrolled(scrollY);
        }
        if (tab == TAB_MAP) {
            this.state.zoomMap(scrollY);
            return true;
        }
        if (tab == TAB_POWER && this.powerPanel != null) {
            return this.powerPanel.mouseScrolled(scrollY);
        }
        if (tab == TAB_RULES && this.rulesPanel != null) {
            return this.rulesPanel.mouseScrolled(scrollY);
        }
        if (tab == TAB_RECIPES && this.recipePanel != null) {
            return this.recipePanel.mouseScrolled(scrollY);
        }
        this.scroll = Math.max(0, this.scroll - (int) Math.signum(scrollY));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.confirm != null) {
            // The ported confirm panel has no key API; ESC is the one modal key kept.
            if (keyCode == 256) this.confirm = null;
            return true;
        }
        if (tab == TAB_RULES && this.rulesPanel != null
                && this.rulesPanel.keyPressed(keyCode, scanCode, modifiers)) {
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
