package de.scc.calculator.client.screen;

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
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Calculator Controller screen, ported from SCC 1.6.5
 * {@code CalculatorControllerScreen}.
 *
 * <p>Keeps the five tabs (blocks, map, power, rules, recipes), the upgrade
 * confirmation and footer, the constellation map interactions and the visual
 * states. The four detail panels are extension points for G2-6b through
 * {@link ControllerScreenState.ControllerPanel}; the upgrade footer lives in
 * {@link ControllerUpgradeFooter}.</p>
 */
public final class CalculatorControllerScreen extends SccPanelScreen implements MenuAccess<CalculatorControllerMenu> {
    private static final int LIST_TOP = 92;
    private static final int TABS_Y = 76;
    private static final int FOOT = 30, CORE_W = 56;

    private final CalculatorControllerMenu menu;
    private final ControllerScreenState state;
    private final List<SccButton> tabButtons = new ArrayList<>();
    private final List<SccButton> railButtons = new ArrayList<>();
    private final long[] upgradeBudget = new long[SccTier.values().length];
    private ControllerUpgradeFooter footer;
    @Nullable private UpgradeConfirmPanel confirm;
    @Nullable private List<Component> panelTip, energyTip, idleTip;
    private boolean draggingMap;

    public CalculatorControllerScreen(CalculatorControllerMenu menu, Inventory inventory, Component title) {
        super(title);
        this.menu = menu;
        this.state = new ControllerScreenState(menu);
        ControllerRemotePayload.clientHandler = CalculatorControllerScreen::receiveRemote;
    }

    public static void openOnRecipeRules() { ControllerScreenState.tab = ControllerScreenState.TAB_RECIPES; }

    /** Called by the remote payload receiver once it is registered. */
    public static void receiveRemote(ControllerRemotePayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof CalculatorControllerScreen screen && minecraft.level != null
                && screen.menu.remote() && screen.menu.pos().equals(payload.pos())) {
            screen.state.acceptRemote(payload.tag(), minecraft.level.registryAccess());
        }
    }

    /** Called by the upgrade-preview receiver once it is registered. */
    public static void receivePreview(UpgradePreviewPayload payload) {
        if (Minecraft.getInstance().screen instanceof CalculatorControllerScreen screen
                && screen.menu.pos().equals(payload.pos())) screen.openConfirm(payload);
    }

    private CalculatorControllerBlockEntity controller() { return state.controller(); }

    @Override public CalculatorControllerMenu getMenu() { return menu; }

    @Override
    protected void sccInit() {
        panelW = 230;
        panelH = 268;
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        state.installPanel(ControllerScreenState.PANEL_MATERIAL, new ControllerMaterialPanel(font, state));
        state.installPanel(ControllerScreenState.PANEL_POWER, new ControllerPowerPanel(font, state));
        state.installPanel(ControllerScreenState.PANEL_RULES, new ControllerRulesPanel(font, state));
        state.installPanel(ControllerScreenState.PANEL_RECIPE_RULES, new ControllerRecipeRulesPanel(font, state));
        buildTabs();
        footer = new ControllerUpgradeFooter(font, menu, upgradeBudget, this::requestUpgrade,
                () -> send("upgrade:stop"));
        footer.build(left, top, panelW, panelH);
        buildRail();
    }

    private void buildTabs() {
        tabButtons.clear();
        String[] keys = {"scc.gui.controller.tab.blocks", "scc.gui.controller.tab.map",
                "scc.gui.controller.tab.power", "scc.gui.controller.tab.rules",
                "scc.gui.controller.tab.recipes"};
        int width = (panelW - 16 - (keys.length - 1)) / keys.length;
        for (int index = 0; index < keys.length; index++) {
            int tab = index;
            SccButton button = new SccButton(Component.translatable(keys[index]).getString(), () -> {
                state.setTab(tab);
                buildRail();
            }).bounds(left + 8 + index * (width + 1), top + TABS_Y, width, 13);
            button.tabStyle = true;
            tabButtons.add(button);
        }
    }

    private void buildRail() {
        railButtons.clear();
        CalculatorControllerBlockEntity controller = controller();
        if (state.tab() == ControllerScreenState.TAB_POWER) {
            boolean enabled = controller == null || controller.powerView().enabled();
            SccButton shed = new SccButton("", () -> send("power:" + (enabled ? "off" : "on"))).glyph("bolt")
                    .describe(Component.translatable("scc.gui.power.shed"),
                            Component.translatable("scc.gui.power.shed.tip"), null);
            shed.toggled(enabled);
            addRail(lock(shed));
            addRail(lock(new SccButton("", () -> send("power:reset")).glyph("refresh")
                    .describe(Component.translatable("scc.gui.power.reset"), null, null)));
        } else if (state.tab() == ControllerScreenState.TAB_MAP) {
            SccButton map = new SccButton("", state.hasMapExpander() ? state::openMap : state::resetMap)
                    .glyph("netcheck");
            map.describe(Component.translatable(state.hasMapExpander()
                    ? "scc.constellation.btn.full" : "scc.gui.controller.map.center"), null, null);
            addRail(lock(map));
        } else if (state.tab() == ControllerScreenState.TAB_RULES) {
            addRail(lock(new SccButton("", () -> startNew(ControllerScreenState.PANEL_RULES)).glyph("orders")
                    .describe(Component.translatable("scc.gui.rules.add"), null,
                            Component.translatable("scc.gui.rules.add.tip"))));
            int compress = controller == null ? 0 : controller.compressMode();
            SccButton button = new SccButton("", () -> send("compress:" + ((compress + 1) % 4))).glyph("funnel");
            button.toggled(compress != 0);
            button.describe(Component.translatable("scc.gui.compress"),
                    Component.translatable("scc.gui.compress.mode." + compress),
                    Component.translatable("scc.gui.compress.tip"));
            addRail(lock(button));
        } else if (state.tab() == ControllerScreenState.TAB_RECIPES) {
            addRail(lock(new SccButton("", () -> startNew(ControllerScreenState.PANEL_RECIPE_RULES)).glyph("orders")
                    .describe(Component.translatable("scc.gui.reciperules.add"), null,
                            Component.translatable("scc.gui.reciperules.add.tip"))));
        }
        int timeout = controller == null ? 0 : controller.orderTimeout();
        SccButton timeoutButton = new SccButton("", () -> stepTimeout(false)).glyph("clock");
        timeoutButton.toggled(timeout != 0);
        timeoutButton.describe(Component.translatable("scc.gui.controller.timeout"),
                Component.translatable("scc.settings.orderTimeout." + OrderTimeouts.nameOf(timeout)),
                Component.translatable("scc.gui.controller.timeout.tip"));
        addRail(lock(timeoutButton));
    }

    private void addRail(SccButton button) {
        button.bounds(Math.max(2, left - 21), top + LIST_TOP + railButtons.size() * 18, 16, 16);
        railButtons.add(button);
    }

    private SccButton lock(SccButton button) {
        if (!menu.remote()) return button;
        button.active = false;
        List<Component> lines = new ArrayList<>();
        if (button.tipLines != null) lines.addAll(button.tipLines);
        else if (button.tooltip != null) lines.add(Component.literal(button.tooltip));
        lines.add(Component.translatable("scc.gui.controller.remote.locked").withStyle(ChatFormatting.RED));
        button.tipLines = lines;
        return button;
    }

    private void startNew(int panelId) {
        ControllerScreenState.ControllerPanel panel = state.panel(panelId);
        if (panel instanceof ControllerScreenState.RuleEditor editor) editor.startNew();
    }

    private void stepTimeout(boolean backwards) {
        CalculatorControllerBlockEntity controller = controller();
        send("timeout:" + OrderTimeouts.next(controller == null ? 0 : controller.orderTimeout(), backwards));
    }

    private void requestUpgrade(SccTier tier) { openConfirm(state.preview(tier, upgradeBudget, "")); }

    private void openConfirm(UpgradePreviewPayload preview) {
        confirm = new UpgradeConfirmPanel(new UpgradeConfirmPanel.Host() {
            @Override public void requestUpgradePreview(SccTier tier) { requestUpgrade(tier); }
            @Override public void startUpgrade(SccTier tier, String budget, String priority) {
                send("upgrade:!" + tier.id() + ";" + budget + ";" + priority);
                confirm = null;
            }
            @Override public void stopUpgrade() { send("upgrade:stop"); confirm = null; }
            @Override public void closeUpgrade() { confirm = null; }
        });
        confirm.accept(preview);
        confirm.layout(width, height);
    }

    private void send(String operation) {
        if (ClientPlayNetworking.canSend(ControllerConfigPayload.TYPE)) {
            ClientPlayNetworking.send(new ControllerConfigPayload(menu.pos(), operation));
        }
    }

    // ---- Rendering -----------------------------------------------------------

    @Override protected boolean modalOpen() { return confirm != null; }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        SccUiTheme.panel(graphics, left, top, panelW, panelH);
        SccUiTheme.header(graphics, left + 1, top + 1, panelW - 2, 14);
        SccUiTheme.clipped(graphics, font, title.getString(), left + 8, top + 5, panelW - 60, SccUiTheme.ACCENT);
        SccUiTheme.clipped(graphics, font, frameBadge(), left + panelW - 48, top + 5, 40, SccUiTheme.MUTED);

        drawStatus(graphics, mouseX, mouseY);
        for (int index = 0; index < tabButtons.size(); index++) {
            tabButtons.get(index).selected = index == state.tab();
            tabButtons.get(index).render(graphics, font, mouseX, mouseY);
        }
        int contentX = left + 8;
        int contentY = top + LIST_TOP;
        int contentW = panelW - 16;
        int contentH = panelH - LIST_TOP - 4 - (showFoot() ? FOOT : 0);
        panelTip = state.renderContent(graphics, font, contentX, contentY, contentW, contentH, mouseX, mouseY);

        int railX = Math.max(2, left - 24);
        SccGui.rail(graphics, railX, top + LIST_TOP - 4, 20, Math.max(20, railButtons.size() * 18 + 8));
        SccButton.renderAll(railButtons, graphics, font, mouseX, mouseY);
        if (showFoot()) {
            long gameTime = minecraft == null || minecraft.level == null ? 0L : minecraft.level.getGameTime();
            footer.render(graphics, state, mouseX, mouseY, left, top, panelW, panelH, gameTime);
        }

        if (confirm != null) {
            confirm.render(graphics, font, mouseX, mouseY);
            return;
        }
        String upgradeTip = footer.tooltip();
        if (upgradeTip != null) SccGui.tooltip(graphics, font, upgradeTip, mouseX, mouseY);
        if (energyTip != null) SccGui.tooltip(graphics, font, energyTip, mouseX, mouseY);
        if (idleTip != null) SccGui.tooltip(graphics, font, idleTip, mouseX, mouseY);
        if (panelTip != null && !panelTip.isEmpty()) SccGui.tooltip(graphics, font, panelTip, mouseX, mouseY);
        SccButton.renderTooltips(railButtons, graphics, font, mouseX, mouseY);
    }

    private void drawStatus(GuiGraphics graphics, int mouseX, int mouseY) {
        CalculatorControllerBlockEntity controller = controller();
        boolean power = ControllerRegistry.powerEnabled();
        boolean online = controller != null ? controller.online() : menu.online();
        int x = left + 68;
        int width = left + panelW - 8 - x;
        int y = top + 20;

        String lead = controller == null ? "" : controller.leadAt();
        String status = lead.isEmpty()
                ? Component.translatable(!power ? "scc.gui.controller.nopowermode"
                        : online ? "scc.gui.controller.running" : "scc.gui.controller.stopped").getString()
                : Component.translatable("scc.gui.controller.idle.short").getString();
        idleTip = null;
        if (!lead.isEmpty() && ControllerPanelSupport.over(mouseX, mouseY, x, y - 1, width, 10)) {
            idleTip = List.of(Component.translatable("scc.gui.controller.idle", lead).withStyle(ChatFormatting.YELLOW),
                    Component.translatable("scc.gui.controller.idle.tip", lead));
        }
        int colour = !lead.isEmpty() ? SccUiTheme.WARN
                : (!power ? SccUiTheme.MUTED : online ? SccUiTheme.GOOD : SccUiTheme.BAD);
        statusDot(graphics, x, y + 2, colour, online && lead.isEmpty());
        SccUiTheme.clipped(graphics, font, status, x + 8, y, width - 8, colour);

        long rate = controller != null ? controller.ratePerTick() : menu.rateHundredths();
        SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.draw",
                SccPower.format(rate)).getString(), x, y + 12, width, SccUiTheme.TEXT);
        int nodes = controller != null ? controller.nodeCount() : menu.nodes();
        SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.blocks",
                nodes).getString(), x, y + 24, width, SccUiTheme.MUTED);
        y += 38;

        long stored = controller != null ? controller.totalStored() : menu.energy();
        long capacity = controller != null ? Math.max(1L, controller.totalCapacity()) : Math.max(1L, menu.capacity());
        float fill = power && stored > 0L ? (float) Math.min(1.0D, (double) stored / capacity) : 0.0F;
        energyTip = null;
        SccGui.inset(graphics, x, y, width, 9);
        if (fill > 0.0F) {
            graphics.fill(x + 1, y + 1, x + 1 + (int) ((width - 2) * fill), y + 8,
                    online ? SccGui.BAR_FILL : SccGui.BAR_IDLE);
        }
        if (power && controller != null && ControllerPanelSupport.over(mouseX, mouseY, x, y, width, 9)) {
            energyTip = new ArrayList<>();
            energyTip.add(Component.translatable("scc.gui.controller.energy.buffer",
                    SccGui.num(controller.stored()), SccGui.capacity(controller.capacity())));
            energyTip.add(controller.networkCapacity() > 0L
                    ? Component.translatable("scc.gui.controller.energy.storages",
                            SccGui.num(controller.networkStored()), SccGui.capacity(controller.networkCapacity()))
                    : Component.translatable("scc.gui.controller.energy.nostorage").withStyle(ChatFormatting.GRAY));
            energyTip.add(Component.translatable("scc.gui.controller.energy.feed").withStyle(ChatFormatting.DARK_GRAY));
        }
        String energyLine = power
                ? SccGui.num(stored) + " / " + SccGui.capacity(capacity) + " FE"
                : Component.translatable("scc.gui.controller.off").getString();
        SccGui.fitted(graphics, font, energyLine, x + 3, y + 1, width - 6, power ? SccGui.TEXT : SccGui.MUTED);

        state.renderCore(graphics, left + 8, top + 18, CORE_W, CORE_W, online, fill, frameRgb());
        SccGui.hLine(graphics, left + 8, top + 74, panelW - 16, SccGui.BORDER);
    }

    private static void statusDot(GuiGraphics graphics, int x, int y, int color, boolean pulsing) {
        int alpha = pulsing
                ? Math.round(0x30 + 0x60 * (0.5F + 0.5F * (float) Math.sin(System.currentTimeMillis() / 250.0)))
                : 0x30;
        graphics.fill(x - 1, y + 1, x + 5, y + 7, alpha << 24 | color & 0xFFFFFF);
        graphics.fill(x, y + 2, x + 4, y + 6, color);
    }

    private boolean showFoot() {
        return state.tab() == ControllerScreenState.TAB_BLOCKS || state.tab() == ControllerScreenState.TAB_MAP;
    }

    private int frameRgb() {
        CalculatorControllerBlockEntity controller = controller();
        return 0xFF000000 | (controller == null ? SccTier.BASIC : controller.tier()).color();
    }

    private String frameBadge() {
        CalculatorControllerBlockEntity controller = controller();
        return controller == null ? ""
                : Component.translatable("scc.tier.short." + controller.tier().id()).getString();
    }

    // ---- Input ---------------------------------------------------------------

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (confirm != null) return confirm.mouseClicked(mouseX, mouseY);
        if (button == 1 && !railButtons.isEmpty()) {
            SccButton timeout = railButtons.get(railButtons.size() - 1);
            if (timeout.active && timeout.isOver(mouseX, mouseY)) { stepTimeout(true); return true; }
        }
        for (SccButton rail : railButtons) if (rail.click(mouseX, mouseY)) return true;
        if (showFoot() && !menu.remote()) {
            if (footer.active()) {
                if (footer.clickStop(mouseX, mouseY)) return true;
            } else if (footer.clickTier(mouseX, mouseY)) {
                return true;
            }
        }
        for (SccButton tab : tabButtons) if (tab.click(mouseX, mouseY)) return true;
        if (button == 0 && showFoot() && footer.overAsleep(mouseX, mouseY, left, panelW)) {
            if (minecraft != null && minecraft.player != null) {
                for (Component line : AsleepAreas.markerTooltip(footer.asleep(), false, minecraft.player)) {
                    minecraft.player.displayClientMessage(line, false);
                }
            }
            return true;
        }
        if (state.tab() == ControllerScreenState.TAB_MAP && button == 0) {
            draggingMap = true;
            return true;
        }
        ControllerScreenState.ControllerPanel panel = state.panelForTab(state.tab());
        if (panel != null && !menu.remote() && panel.mouseClicked(mouseX, mouseY, button)) return true;
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingMap && button == 0) { state.panMap(dragX, dragY); return true; }
        return super.sccMouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    protected boolean sccMouseReleased(double mouseX, double mouseY, int button) {
        if (draggingMap && button == 0) { draggingMap = false; return true; }
        return super.sccMouseReleased(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (confirm != null) return confirm.mouseScrolled(scrollY);
        if (state.tab() == ControllerScreenState.TAB_MAP) { state.zoomMap(scrollY); return true; }
        ControllerScreenState.ControllerPanel panel = state.panelForTab(state.tab());
        if (panel != null && panel.mouseScrolled(scrollY)) return true;
        state.setScroll(state.scroll() - (int) Math.signum(scrollY));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (confirm != null) {
            if (keyCode == 256) confirm = null;
            return true;
        }
        ControllerScreenState.ControllerPanel panel = state.panelForTab(state.tab());
        if (panel != null && panel.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
