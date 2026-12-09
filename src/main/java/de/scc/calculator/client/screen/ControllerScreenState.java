package de.scc.calculator.client.screen;

import de.scc.calculator.network.AsleepAreas;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.NetworkUpgrade;
import de.scc.calculator.network.PowerLedger;
import de.scc.calculator.network.RecipeRules;
import de.scc.calculator.network.SccNetworkCache;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccPower;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.StandingOrders;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data and extension state of {@link CalculatorControllerScreen}.
 *
 * <p>Split from the screen so both files stay under the project's 500-line
 * limit. It resolves the controller (local block entity or the remote shell fed
 * by {@code ControllerRemotePayload}), parses the strings the controller already
 * synchronizes, and owns the four panel extension points reserved for G2-6b:
 * {@code ControllerMaterialPanel}, {@code ControllerPowerPanel},
 * {@code ControllerRulesPanel} and {@code ControllerRecipeRulesPanel}.</p>
 */
public final class ControllerScreenState {
    public static final int TAB_BLOCKS = 0;
    public static final int TAB_MAP = 1;
    public static final int TAB_POWER = 2;
    public static final int TAB_RULES = 3;
    public static final int TAB_RECIPES = 4;
    public static final int TAB_COUNT = 5;

    public static final int PANEL_MATERIAL = 0;
    public static final int PANEL_POWER = 1;
    public static final int PANEL_RULES = 2;
    public static final int PANEL_RECIPE_RULES = 3;
    public static final int PANEL_COUNT = 4;

    static int tab;
    private final CalculatorControllerMenu menu;
    private final ControllerPanel[] panels = new ControllerPanel[PANEL_COUNT];
    @Nullable private CalculatorControllerBlockEntity remote;
    private int scroll;
    private double mapOffsetX;
    private double mapOffsetY;
    private double mapZoom = 1.0D;

    public ControllerScreenState(CalculatorControllerMenu menu) {
        this.menu = menu;
    }

    // ---- Session -----------------------------------------------------------------

    public CalculatorControllerMenu menu() { return menu; }

    public int tab() { return tab; }

    public void setTab(int value) {
        int next = Math.max(0, Math.min(TAB_COUNT - 1, value));
        // Leaving the rules tab closes its editor, like the original screen.
        if (tab == TAB_RULES && next != TAB_RULES && panel(PANEL_RULES) instanceof ControllerRulesPanel rules) {
            rules.close();
        }
        tab = next;
        scroll = 0;
    }

    public int scroll() { return scroll; }

    public void setScroll(int value) { scroll = Math.max(0, value); }

    public double mapOffsetX() { return mapOffsetX; }
    public double mapOffsetY() { return mapOffsetY; }
    public double mapZoom() { return mapZoom; }

    public void panMap(double dx, double dy) {
        mapOffsetX += dx;
        mapOffsetY += dy;
    }

    public void zoomMap(double delta) {
        mapZoom = Math.max(0.35D, Math.min(4.0D, mapZoom * (delta > 0 ? 1.15D : 1.0D / 1.15D)));
    }

    public void resetMap() {
        mapOffsetX = 0.0D;
        mapOffsetY = 0.0D;
        mapZoom = 1.0D;
    }

    /** Local controller, or the shell rebuilt from the remote update tag. */
    @Nullable
    public CalculatorControllerBlockEntity controller() {
        if (menu.remote()) return remote;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        return CalculatorControllerBlockEntity.findAt(minecraft.level, menu.pos());
    }

    /**
     * Installs a remote update tag. The original created a controller shell with
     * the controller block's default state and called loadWithComponents.
     */
    public void acceptRemote(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        if (tag == null || registries == null) return;
        if (remote == null) {
            remote = new CalculatorControllerBlockEntity(menu.pos(),
                    ControllerRegistry.CONTROLLER_BLOCK.get().defaultBlockState());
        }
        remote.loadWithComponents(tag, registries);
    }

    // ---- Panel extension points (G2-6b) ------------------------------------------

    /**
     * Contract for the deferred controller panels. Each panel draws inside the
     * content rect and may claim mouse/key input. The screen keeps tab chrome,
     * scrolling and upgrade footer around it.
     */
    public interface ControllerPanel {
        default void render(GuiGraphics graphics, Font font, ControllerScreenState state,
                            int x, int y, int width, int height, int mouseX, int mouseY) { }

        default List<Component> tooltip() { return List.of(); }

        default boolean mouseClicked(double mouseX, double mouseY, int button) { return false; }

        default boolean mouseScrolled(double delta) { return false; }

        default boolean keyPressed(int keyCode, int scanCode, int modifiers) { return false; }
    }

    public void installPanel(int id, ControllerPanel panel) {
        if (id >= 0 && id < PANEL_COUNT) panels[id] = panel;
    }

    /** Optional editor surface a rules/recipes panel may expose to the rail buttons. */
    public interface RuleEditor {
        void startNew();
    }

    /** Opens the full constellation screen; installed by G2-6b. */
    public interface MapExpander {
        void open(BlockPos pos);
    }

    @Nullable private MapExpander mapExpander;

    public void setMapExpander(@Nullable MapExpander expander) {
        mapExpander = expander;
    }

    public boolean hasMapExpander() {
        return mapExpander != null;
    }

    public void openMap() {
        if (mapExpander != null) mapExpander.open(menu.pos());
    }

    @Nullable
    public ControllerPanel panel(int id) {
        return id >= 0 && id < PANEL_COUNT ? panels[id] : null;
    }

    /** Panel belonging to a tab, or null for the map tab and unregistered panels. */
    @Nullable
    public ControllerPanel panelForTab(int tabIndex) {
        return switch (tabIndex) {
            case TAB_BLOCKS -> panel(PANEL_MATERIAL);
            case TAB_POWER -> panel(PANEL_POWER);
            case TAB_RULES -> panel(PANEL_RULES);
            case TAB_RECIPES -> panel(PANEL_RECIPE_RULES);
            default -> null;
        };
    }

    // ---- Parsed synchronized strings ----------------------------------------------

    public record Row(String name, long count, long cost) { }

    public List<Row> rows() {
        List<Row> result = new ArrayList<>();
        CalculatorControllerBlockEntity controller = controller();
        if (controller == null || controller.breakdown().isEmpty()) return result;
        for (String line : controller.breakdown().split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length < 3) continue;
            try {
                result.add(new Row(blockName(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2])));
            } catch (NumberFormatException ignored) {
                // One malformed row only loses that row.
            }
        }
        return result;
    }

    /** Tier id to {blocks, stones} from the controller survey. */
    public Map<String, int[]> survey() {
        Map<String, int[]> result = new LinkedHashMap<>();
        CalculatorControllerBlockEntity controller = controller();
        if (controller == null || controller.upgradeSurvey().isEmpty()) return result;
        for (String line : controller.upgradeSurvey().split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length < 3) continue;
            try {
                result.put(parts[0], new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2])});
            } catch (NumberFormatException ignored) {
                // Ignore one malformed survey line.
            }
        }
        return result;
    }

    public record MapPoint(int x, int z, boolean origin, boolean cable) { }

    /** Constellation points from the loaded client-side network component. */
    public List<MapPoint> mapPoints() {
        Minecraft minecraft = Minecraft.getInstance();
        if (menu.remote() || minecraft.level == null) return List.of();
        SccNetworkView view = SccNetworkCache.view(minecraft.level, menu.pos());
        List<MapPoint> points = new ArrayList<>();
        BlockPos origin = menu.pos();
        for (BlockPos node : view.nodes()) {
            if (points.size() >= 160) break;
            points.add(new MapPoint(node.getX() - origin.getX(), node.getZ() - origin.getZ(),
                    node.equals(origin), view.cables().contains(node)));
        }
        return points;
    }

    // ---- Upgrade confirmation -----------------------------------------------------

    /**
     * Builds the preview the confirm panel consumes from real controller data.
     * The original received it from the server; the Fabric port can compute the
     * same survey on the client.
     */
    public UpgradePreviewPayload preview(SccTier tier, long[] budget, String priority) {
        CalculatorControllerBlockEntity controller = controller();
        SccNetworkView view = controller == null || controller.getLevel() == null ? null
                : SccNetworkCache.view(controller.getLevel(), menu.pos());
        NetworkUpgrade.Plan plan = NetworkUpgrade.survey(view, tier);
        List<NetworkUpgrade.Candidate> candidates = NetworkUpgrade.candidates(view, tier,
                controller == null ? null : controller.getLevel(), menu.pos());
        boolean active = menu.upgradeActive() && tier == menu.upgradeTarget();
        int done = active ? menu.upgradeDone() : 0;
        int total = active ? menu.upgradeTotal() : plan.blocks();
        int reached = active && controller != null ? controller.upgradeReached() : 0;
        String result = controller == null ? "" : controller.upgradeResult();
        return new UpgradePreviewPayload(menu.pos(), tier.id(), plan.blocks(),
                UpgradePreviewPayload.rows(view, plan), controller != null,
                NetworkUpgrade.groupRows(candidates), priority,
                ControllerUpgradePayload.writeBudget(budget), active, done, total, reached, result);
    }

    // ---- Tab content rendering ------------------------------------------------

    /**
     * Draws the active tab's content and returns its tooltip. The screen keeps
     * the tab chrome, rail and footer around this rect.
     */
    @Nullable
    public List<Component> renderContent(GuiGraphics graphics, Font font, int x, int y,
                                         int width, int height, int mouseX, int mouseY) {
        // The rail sits outside the panel on the left, so the content keeps the full width.
        int contentWidth = width;
        ControllerPanel panel = panelForTab(tab);
        switch (tab) {
            case TAB_BLOCKS -> {
                if (panel != null) {
                    panel.render(graphics, font, this, x, y, contentWidth, height, mouseX, mouseY);
                    return panel.tooltip();
                }
                return renderRows(graphics, font, x, y, contentWidth, height);
            }
            case TAB_MAP -> {
                renderMap(graphics, font, x, y, contentWidth, height, mouseX, mouseY);
                return mapTip;
            }
            default -> {
                if (panel != null) {
                    panel.render(graphics, font, this, x, y, contentWidth, height, mouseX, mouseY);
                    return panel.tooltip();
                }
                return renderPanelSummary(graphics, font, x, y, contentWidth, height);
            }
        }
    }

    @Nullable private List<Component> mapTip;

    @Nullable
    private List<Component> renderRows(GuiGraphics graphics, Font font, int x, int y, int width, int height) {
        List<Row> rows = rows();
        int rowHeight = 12;
        int visible = Math.max(1, height / rowHeight);
        setScroll(Math.min(scroll, Math.max(0, rows.size() - visible)));
        for (int index = 0; index < visible && index + scroll < rows.size(); index++) {
            Row row = rows.get(index + scroll);
            int rowY = y + index * rowHeight;
            SccUiTheme.clipped(graphics, font, row.count() + "× " + row.name(), x, rowY, width - 60, SccUiTheme.TEXT);
            SccGui.rightAligned(graphics, font, SccPower.format(row.cost()), x + width, rowY, SccUiTheme.MUTED);
        }
        if (rows.isEmpty()) {
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.empty").getString(),
                    x, y, width, SccUiTheme.MUTED);
        }
        renderScrollbar(graphics, x + width - 4, y, visible * rowHeight, rows.size(), visible, scroll);
        return null;
    }

    private void renderMap(GuiGraphics graphics, Font font, int x, int y, int width, int height,
                           int mouseX, int mouseY) {
        mapTip = null;
        SccGui.inset(graphics, x, y, width, height);
        List<MapPoint> points = mapPoints();
        if (points.isEmpty()) {
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.map.empty").getString(),
                    x + 4, y + 4, width - 8, SccUiTheme.MUTED);
            return;
        }
        int centerX = x + width / 2 + (int) mapOffsetX;
        int centerY = y + height / 2 + (int) mapOffsetY;
        int scale = Math.max(2, (int) Math.round(6.0D * mapZoom));
        for (MapPoint point : points) {
            int px = centerX + point.x() * scale;
            int py = centerY + point.z() * scale;
            if (px < x + 2 || px >= x + width - 2 || py < y + 2 || py >= y + height - 2) continue;
            mapLine(graphics, centerX, centerY, px, py, 0x30FFFFFF);
            int color = point.origin() ? SccUiTheme.ACCENT : point.cable() ? SccUiTheme.MUTED : SccUiTheme.TEXT;
            graphics.fill(px - 1, py - 1, px + 2, py + 2, color);
        }
        graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, SccUiTheme.ACCENT);
        if (mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height) {
            mapTip = List.of(
                    Component.translatable("scc.gui.controller.map.nodes", points.size()).withStyle(ChatFormatting.AQUA),
                    Component.translatable("scc.gui.controller.map.tip").withStyle(ChatFormatting.GRAY));
        }
    }

    private static void mapLine(GuiGraphics graphics, int x0, int y0, int x1, int y1, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps <= 0) return;
        for (int step = 0; step <= steps; step += 2) {
            int px = x0 + (x1 - x0) * step / steps;
            int py = y0 + (y1 - y0) * step / steps;
            graphics.fill(px, py, px + 1, py + 1, color);
        }
    }

    @Nullable
    private List<Component> renderPanelSummary(GuiGraphics graphics, Font font, int x, int y, int width, int height) {
        CalculatorControllerBlockEntity controller = controller();
        int line = y;
        if (tab == TAB_POWER) {
            PowerLedger.View power = controller == null ? PowerLedger.View.EMPTY : controller.powerView();
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.power.shed").getString()
                    + ": " + (power.enabled() ? "on" : "off"), x, line, width, SccUiTheme.TEXT);
            line += 12;
            SccUiTheme.clipped(graphics, font, "gen " + SccPower.format(power.generation())
                    + "  use " + SccPower.format(power.consumption()), x, line, width, SccUiTheme.MUTED);
            line += 12;
            if (controller != null) {
                int shown = 0;
                for (Map.Entry<String, Long> entry : controller.groupCost().entrySet()) {
                    if (shown++ >= 6) break;
                    SccUiTheme.clipped(graphics, font, entry.getKey() + "  " + SccPower.format(entry.getValue()),
                            x, line, width, controller.ledger().isShed(entry.getKey())
                                    ? SccUiTheme.BAD : SccUiTheme.MUTED);
                    line += 11;
                }
            }
        } else if (tab == TAB_RULES) {
            List<StandingOrders.Rule> rules = controller == null ? List.of() : controller.orders().rules();
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.rules.count", rules.size()).getString(),
                    x, line, width, SccUiTheme.TEXT);
            line += 12;
            int shown = 0;
            for (StandingOrders.Rule rule : rules) {
                if (shown++ >= 7) break;
                SccUiTheme.clipped(graphics, font, StandingOrders.describe(rule), x, line, width - 40, SccUiTheme.MUTED);
                SccUiTheme.clipped(graphics, font, rule.status(), x + width - 36, line, 36, SccUiTheme.WARN);
                line += 11;
            }
        } else if (tab == TAB_RECIPES) {
            int rules = controller == null ? 0 : controller.recipeRules().size();
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.reciperules.count", rules).getString(),
                    x, line, width, SccUiTheme.TEXT);
            line += 12;
            int shown = 0;
            for (RecipeRules.Rule rule : controller == null ? List.<RecipeRules.Rule>of() : controller.recipeRules().all()) {
                if (shown++ >= 7) break;
                SccUiTheme.clipped(graphics, font, rule.key(), x, line, width, SccUiTheme.MUTED);
                line += 11;
            }
        }
        if (line == y) line += 12;
        SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.panel.pending").getString(),
                x, y + height - 10, width, SccUiTheme.MUTED);
        return null;
    }

    /** Star core with orbiting nodes and the energy bar. */
    public void renderCore(GuiGraphics graphics, int x, int y, int width, int height,
                           boolean online, float fill, int rgb) {
        int color = rgb & 0xFFFFFF;
        int centerX = x + width / 2;
        int centerY = y + height / 2;
        for (int radius = 24; radius >= 12; radius -= 6) {
            int ring = (radius == 12 ? 0x66 : 0x2A) << 24 | color;
            graphics.fill(centerX - radius, centerY, centerX + radius, centerY + 1, ring);
            graphics.fill(centerX, centerY - radius, centerX + 1, centerY + radius, ring);
        }
        CalculatorControllerBlockEntity controller = controller();
        int nodes = Math.min(12, controller != null ? controller.nodeCount() : menu.nodes());
        for (int index = 0; index < nodes; index++) {
            double angle = index * Math.PI * 2.0 / Math.max(1, nodes);
            int px = centerX + (int) Math.round(Math.cos(angle) * 16.0);
            int py = centerY + (int) Math.round(Math.sin(angle) * 16.0);
            graphics.fill(px, py, px + 2, py + 2, 0xFFE8EDF5);
        }
        graphics.fill(centerX - 8, centerY - 8, centerX + 9, centerY + 9, 0x55 << 24 | color);
        graphics.fill(centerX - 4, centerY - 4, centerX + 5, centerY + 5,
                0xFF000000 | (online ? SccUiTheme.GOOD : SccUiTheme.MUTED));
        if (fill > 0.0F) {
            graphics.fill(x, y + height + 2, x + width, y + height + 4, SccGui.BAR_BG);
            graphics.fill(x, y + height + 2, x + (int) (width * fill), y + height + 4, SccGui.BAR_FILL);
        }
    }

    private static void renderScrollbar(GuiGraphics graphics, int x, int y, int height,
                                        int total, int visible, int scroll) {
        if (total <= visible) return;
        graphics.fill(x, y, x + 2, y + height, SccGui.SCROLL_TRACK);
        int thumb = Math.max(8, height * visible / Math.max(1, total));
        int offset = (height - thumb) * scroll / Math.max(1, total - visible);
        graphics.fill(x, y + offset, x + 2, y + offset + thumb, SccGui.SCROLL_THUMB);
    }

    // ---- Text helpers --------------------------------------------------------------

    public static String blockName(String raw) {
        ResourceLocation id = raw.indexOf(':') > 0 ? ResourceLocation.tryParse(raw) : null;
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return raw;
        Block block = BuiltInRegistries.BLOCK.get(id);
        return block.getName().getString();
    }
}
