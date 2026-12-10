package de.scc.calculator.client.screen;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.PoseStack;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.calc.CalcSettings;
import de.scc.calculator.calc.ItemGraph;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.client.CustomRecipeBook;
import de.scc.calculator.client.RecipeRulesClient;
import de.scc.calculator.client.TradeBook;
import de.scc.calculator.client.UiHooks;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Interactive craft-tree window, ported from SCC 1.6.5.
 *
 * <p>Fabric adaptations only: {@link AnalysisManager} lives in the port's
 * client package, and the recipe-rule actions go through the ported
 * {@link RecipeRulesClient}. Layout, hit boxes, scrolling, menus and the dev
 * commands keep the original behaviour.</p>
 */
public final class CraftTreePanel {
    public static final int WIDTH = 320;
    public static final int HEIGHT = 218;
    private static final int HEADER = 16;
    private static final int TOP = 22;
    private static final int FOOTER = 20;
    private static final int ROW_H = 18;
    private static final int INDENT = 10;
    @Nullable
    private CraftTree.Node root;
    private int x;
    private int y;
    private int scroll;
    @Nullable
    private RecipePicker menu;
    @Nullable
    private Runnable onChanged;
    private static final int MENU_VISIBLE = 8;
    private static final int SWAP = 12;
    private final Set<String> collapsed = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    @Nullable
    private OptionMenu options;
    private static final int OPTION_ROW = 18;
    private static final int OPTION_W = 220;
    @Nullable
    private Supplier<Map<StackKey, Long>> stock;
    @Nullable
    private StackKey focusItem;
    private long focusSince;
    private static final int OVERLAY_Z = 250;
    private final Map<Row, Optional<String>> variantKeys = new IdentityHashMap<>();
    @Nullable
    private String note;
    private List<StackKey> netPreferred = List.of();

    public void onChanged(Runnable changed) {
        this.onChanged = changed;
    }

    public void stock(@Nullable Supplier<Map<StackKey, Long>> stock) {
        this.stock = stock;
    }

    public boolean isOpen() {
        return this.root != null;
    }

    public void open(CraftTree.Node root, int mouseX, int mouseY) {
        this.root = root;
        this.scroll = 0;
        this.menu = null;
        this.options = null;
        this.note = null;
        this.collapsed.clear();
        this.x = mouseX - 160;
        this.y = mouseY - 109;
        Window window = Minecraft.getInstance().getWindow();
        this.x = Math.max(0, Math.min(this.x, window.getGuiScaledWidth() - WIDTH));
        this.y = Math.max(0, Math.min(this.y, window.getGuiScaledHeight() - HEIGHT));
        this.rebuild();
    }

    public boolean focus(@Nullable StackKey item) {
        this.focusItem = null;
        if (this.root != null && item != null) {
            for (int index = 0; index < this.rows.size(); index++) {
                if (item.equals(this.rows.get(index).node().item())) {
                    this.focusItem = item;
                    this.focusSince = Util.getMillis();
                    int visible = 9;
                    this.scroll = Math.max(0, Math.min(index - 2, this.rows.size() - visible));
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    public void close() {
        this.focusItem = null;
        this.root = null;
        this.menu = null;
        this.options = null;
        this.rows.clear();
        this.variantKeys.clear();
        this.collapsed.clear();
    }

    public void replace(CraftTree.Node root) {
        this.root = root;
        this.rebuild();
        int visible = 9;
        this.scroll = Math.max(0, Math.min(this.scroll, this.rows.size() - visible));
    }

    public int left() {
        return this.x;
    }

    public int top() {
        return this.y;
    }

    private void rebuild() {
        this.rows.clear();
        this.variantKeys.clear();
        if (this.root != null) {
            this.walk(this.root, 0, "0", true, new boolean[0], null);
        }
    }

    private void walk(CraftTree.Node node, int depth, String path, boolean last,
                      boolean[] rails, @Nullable CraftTree.Node parent) {
        this.rows.add(new Row(node, depth, path, last, rails, parent));
        if (!node.children().isEmpty() && !this.collapsed.contains(path)) {
            boolean[] childRails = new boolean[depth + 1];
            System.arraycopy(rails, 0, childRails, 0, rails.length);
            childRails[depth] = !last;
            List<CraftTree.Node> children = node.children();
            for (int index = 0; index < children.size(); index++) {
                this.walk(children.get(index), depth + 1, path + "." + index,
                        index == children.size() - 1, childRails, node);
            }
        }
    }

    public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (this.root == null) {
            return;
        }
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 320.0F);
        SccGui.panel(graphics, this.x, this.y, WIDTH, HEIGHT, SccGui.BG);
        SccGui.header(graphics, this.x + 1, this.y + 1, WIDTH - 2, 14);
        ItemStack icon = this.root.item().display();
        graphics.renderItem(icon, this.x + 5, this.y + 1);
        SccGui.clipped(graphics, font,
                Component.translatable("scc.gui.tree.title",
                        SccGui.num(this.root.amount()), RecipeUtil.nameOf(this.root.item())).getString(),
                this.x + 25, this.y + 5, 286, SccGui.ACCENT);
        int rowsTop = this.y + TOP;
        int listHeight = 176;
        int visibleRows = listHeight / ROW_H;
        SccGui.inset(graphics, this.x + 4, rowsTop - 2, 312, listHeight + 4);
        int maxScroll = Math.max(0, this.rows.size() - visibleRows);
        if (this.scroll > maxScroll) {
            this.scroll = maxScroll;
        }
        if (this.scroll < 0) {
            this.scroll = 0;
        }

        Row hovered = null;
        boolean overSwap = false;
        boolean overVariant = false;
        boolean interactive = this.menu == null && this.options == null;
        for (int row = 0; row < visibleRows && row + this.scroll < this.rows.size(); row++) {
            Row entry = this.rows.get(row + this.scroll);
            int rowY = rowsTop + row * ROW_H;
            boolean over = interactive && mouseX >= this.x + 6 && mouseX < this.x + WIDTH - 10
                    && mouseY >= rowY && mouseY < rowY + ROW_H;
            if (over) {
                hovered = entry;
                overSwap = this.onSwap(entry, rowY, mouseX, mouseY);
                overVariant = this.onVariant(entry, rowY, mouseX, mouseY);
            }

            if (this.focusItem != null && this.focusItem.equals(entry.node().item())) {
                long age = Util.getMillis() - this.focusSince;
                int alpha = age < 2000L
                        ? 34 + (int) (48.0 * (0.5 + 0.5 * Math.sin(age / 120.0)))
                        : 34;
                graphics.fill(this.x + 6, rowY, this.x + WIDTH - 10, rowY + ROW_H,
                        alpha << 24 | SccGui.WARN & 16777215);
                SccGui.outline(graphics, this.x + 6, rowY, WIDTH - 16, ROW_H, SccGui.WARN);
            }

            this.drawRow(graphics, font, entry, rowY, over, over && overSwap, over && overVariant);
        }

        SccGui.verticalScrollbar(graphics, this.x + WIDTH - 9, rowsTop, listHeight,
                this.rows.size(), 1, visibleRows, this.scroll);
        this.drawLegend(graphics, font);
        if (this.menu != null) {
            pose.translate(0.0F, 0.0F, OVERLAY_Z);
            this.menu.draw(graphics, font, mouseX, mouseY);
        }
        if (this.options != null) {
            pose.translate(0.0F, 0.0F, OVERLAY_Z);
            this.drawOptions(graphics, font, mouseX, mouseY);
        }
        pose.popPose();
        pose.pushPose();
        pose.translate(0.0F, 0.0F, 820.0F);
        this.tooltips(graphics, font, hovered, overSwap, overVariant, mouseX, mouseY);
        pose.popPose();
    }

    private void tooltips(GuiGraphics graphics, Font font, @Nullable Row row,
                          boolean overSwap, boolean overVariant, int mouseX, int mouseY) {
        if (this.menu != null) {
            this.menu.tooltip(graphics, font, mouseX, mouseY);
        } else if (row != null && overVariant && this.options == null) {
            String key = this.variantKey(row);
            ItemGraph graph = AnalysisManager.get().graph();
            int count = key != null && graph != null ? graph.optionsOf(key).size() : 0;
            SccGui.tooltip(graphics, font,
                    List.of(
                            Component.translatable("scc.gui.tree.variant.tip", count),
                            Component.translatable("scc.gui.tree.variant.tip2").withStyle(ChatFormatting.GRAY)),
                    mouseX, mouseY);
        } else if (row != null && overSwap) {
            SccGui.tooltip(graphics, font,
                    List.of(
                            Component.translatable("scc.gui.tree.swap.tip", recipesOf(row.node().item()).size()),
                            Component.translatable("scc.gui.tree.swap.tip2").withStyle(ChatFormatting.GRAY)),
                    mouseX, mouseY);
        } else if (row != null && this.options == null) {
            this.tooltip(graphics, font, row, mouseX, mouseY);
        }
    }

    private static boolean hasSwap(CraftTree.Node node) {
        return node.kind() != CraftTree.Kind.STORAGE && recipesOf(node.item()).size() > 1;
    }

    private int swapX() {
        return this.x + WIDTH - 14 - SWAP;
    }

    private boolean hasVariants(Row row) {
        return this.variantKey(row) != null;
    }

    @Nullable
    private String variantKey(Row row) {
        Optional<String> cached = this.variantKeys.get(row);
        if (cached == null) {
            String key;
            try {
                key = ingredientKey(row);
            } catch (Throwable failure) {
                key = null;
            }
            cached = Optional.ofNullable(key);
            this.variantKeys.put(row, cached);
        }
        return cached.orElse(null);
    }

    private int variantX(Row row) {
        return hasSwap(row.node()) ? this.swapX() - SWAP - 3 : this.swapX();
    }

    private boolean onVariant(Row row, int rowY, double mouseX, double mouseY) {
        if (!this.hasVariants(row)) {
            return false;
        }
        int buttonX = this.variantX(row);
        int buttonY = rowY + 3;
        return mouseX >= buttonX && mouseX < buttonX + SWAP
                && mouseY >= buttonY && mouseY < buttonY + SWAP;
    }

    private boolean onSwap(Row row, int rowY, double mouseX, double mouseY) {
        if (!hasSwap(row.node())) {
            return false;
        }
        int buttonX = this.swapX();
        int buttonY = rowY + 3;
        return mouseX >= buttonX && mouseX < buttonX + SWAP
                && mouseY >= buttonY && mouseY < buttonY + SWAP;
    }

    private void drawRow(GuiGraphics graphics, Font font, Row row, int rowY,
                         boolean hovered, boolean swapHover, boolean variantHover) {
        CraftTree.Node node = row.node();
        int colour = colourOf(node.kind());
        if (hovered) {
            graphics.fill(this.x + 6, rowY, this.x + WIDTH - 10, rowY + ROW_H, SccGui.ROW_HOVER);
        }
        graphics.fill(this.x + 6, rowY + 1, this.x + 8, rowY + ROW_H - 1, colour);
        int indentX = this.x + 12;
        int rowMiddle = rowY + ROW_H / 2;
        for (int rail = 0; rail < row.rails().length; rail++) {
            if (row.rails()[rail]) {
                int lineX = indentX + rail * INDENT + 3;
                graphics.fill(lineX, rowY, lineX + 1, rowY + ROW_H, SccGui.TREE_LINE);
            }
        }
        if (row.depth() > 0) {
            int lineX = indentX + (row.depth() - 1) * INDENT + 3;
            graphics.fill(lineX, rowY, lineX + 1, row.last() ? rowMiddle : rowY + ROW_H, SccGui.TREE_LINE);
            graphics.fill(lineX, rowMiddle, lineX + INDENT - 3, rowMiddle + 1, SccGui.TREE_LINE);
        }
        int contentX = indentX + row.depth() * INDENT;
        if (node.expandable()) {
            marker(graphics, contentX, rowMiddle, !this.collapsed.contains(row.path()));
            contentX += 7;
        } else {
            contentX += 7;
        }
        graphics.renderItem(node.item().display(), contentX, rowY + 1);
        int labelX = contentX + 20;
        String label = SubstanceItem.is(node.item())
                ? SccGui.num(node.amount()) + " mB " + RecipeUtil.nameOf(node.item())
                : SccGui.num(node.amount()) + "× " + RecipeUtil.nameOf(node.item());
        if (node.part() > 0) {
            label = label + "  (" + node.part() + "/" + node.parts() + ")";
        }
        if (node.repeat()) {
            label = label + "  ↵";
        }
        if (node.tool()) {
            label = label + "  " + Component.translatable("scc.gui.tree.tool").getString();
        }
        String machine = node.machine();
        int right = this.x + WIDTH - 14;
        if (hasSwap(node)) {
            int buttonY = rowY + 3;
            int buttonX = this.swapX();
            SccGui.raised(graphics, buttonX, buttonY, SWAP, SWAP,
                    swapHover ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                    swapHover ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                    swapHover ? SccGui.ACCENT : SccGui.BORDER);
            SccGui.glyph(graphics, "swap", buttonX, buttonY, SWAP, SWAP,
                    swapHover ? SccGui.GLYPH_ON : SccGui.GLYPH);
            right = buttonX - 3;
        }
        if (this.hasVariants(row)) {
            int buttonY = rowY + 3;
            int buttonX = this.variantX(row);
            SccGui.raised(graphics, buttonX, buttonY, SWAP, SWAP,
                    variantHover ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                    variantHover ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                    variantHover ? SccGui.ACCENT : SccGui.BORDER);
            SccGui.glyph(graphics, "category", buttonX, buttonY, SWAP, SWAP,
                    variantHover ? SccGui.GLYPH_ON : SccGui.GLYPH);
            right = buttonX - 3;
        }
        if (fixedRecipe(node.item()) != null || fixedIngredient(row)) {
            SccGui.glyph(graphics, "pin", right - 8, rowY + 4, 8, 8, SccGui.WARN);
            right -= 11;
        }
        if (!machine.isEmpty()) {
            int width = Math.min(font.width(machine), 96);
            SccGui.clipped(graphics, font, machine, right - width, rowY + 5, width, SccGui.MUTED);
            right -= width + 6;
        }
        SccGui.clipped(graphics, font, label, labelX, rowY + 5,
                Math.max(20, right - labelX),
                node.kind() == CraftTree.Kind.MISSING ? SccGui.BAD : SccGui.TEXT);
    }

    private static void marker(GuiGraphics graphics, int x, int y, boolean open) {
        int colour = SccGui.ACCENT;
        if (open) {
            graphics.fill(x, y - 2, x + 5, y - 1, colour);
            graphics.fill(x + 1, y - 1, x + 4, y, colour);
            graphics.fill(x + 2, y, x + 3, y + 1, colour);
        } else {
            graphics.fill(x + 1, y - 3, x + 2, y + 2, colour);
            graphics.fill(x + 2, y - 2, x + 3, y + 1, colour);
            graphics.fill(x + 3, y - 1, x + 4, y, colour);
        }
    }

    public void note(@Nullable String note) {
        this.note = note;
    }

    private void drawLegend(GuiGraphics graphics, Font font) {
        int y = this.y + HEIGHT - FOOTER + 5;
        int x = this.x + 8;
        if (this.note != null) {
            SccGui.clipped(graphics, font, this.note, x, y, 304, SccGui.WARN);
        } else {
            x = legend(graphics, font, x, y, colourOf(CraftTree.Kind.STORAGE), "scc.gui.tree.legend.storage");
            x = legend(graphics, font, x, y, colourOf(CraftTree.Kind.CRAFT), "scc.gui.tree.legend.craft");
            legend(graphics, font, x, y, colourOf(CraftTree.Kind.MISSING), "scc.gui.tree.legend.missing");
            String close = Component.translatable("scc.gui.tree.close").getString();
            SccGui.rightAligned(graphics, font, close, this.x + WIDTH - 8, y, SccGui.MUTED);
        }
    }

    private static int legend(GuiGraphics graphics, Font font, int x, int y, int colour, String key) {
        graphics.fill(x, y, x + 3, y + 7, colour);
        String text = Component.translatable(key).getString();
        graphics.drawString(font, text, x + 6, y, SccGui.MUTED, false);
        return x + 6 + font.width(text) + 8;
    }

    private static int colourOf(CraftTree.Kind kind) {
        return switch (kind) {
            case TARGET -> SccGui.ACCENT;
            case CRAFT -> SccGui.TREE_CRAFT;
            case STORAGE -> SccGui.GOOD;
            case MISSING -> SccGui.BAD;
        };
    }

    private void tooltip(GuiGraphics graphics, Font font, Row row, int mouseX, int mouseY) {
        CraftTree.Node node = row.node();
        ArrayList<Component> lines = new ArrayList<>(5);
        lines.add(node.item().display().getHoverName());
        lines.add(Component.translatable("scc.gui.tree.need", SccGui.num(node.amount()))
                .withStyle(ChatFormatting.GRAY));
        if (node.step() != null) {
            lines.add(Component.translatable("scc.gui.tree.runs",
                            SccGui.num(node.runs()), SccGui.num(Math.max(1, node.step().outputCount())))
                    .withStyle(ChatFormatting.AQUA));
            if (node.step().chancy()) {
                lines.add(Component.translatable("scc.gui.tree.chance",
                                SccRecipe.percent(node.step().chance()))
                        .withStyle(ChatFormatting.GOLD));
            }
            if (!node.machine().isEmpty()) {
                lines.add(Component.literal(node.machine()).withStyle(ChatFormatting.DARK_AQUA));
            }
            lines.add(Component.literal(node.step().recipeId()).withStyle(ChatFormatting.DARK_GRAY));
        } else {
            lines.add(Component.translatable("scc.gui.tree." + switch (node.kind()) {
                        case MISSING -> "kind.missing";
                        default -> "kind.storage";
                    })
                    .withStyle(node.kind() == CraftTree.Kind.MISSING ? ChatFormatting.RED : ChatFormatting.GREEN));
        }
        if (node.part() > 0) {
            lines.add(Component.translatable("scc.gui.tree.part.tip", node.part(), node.parts())
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        } else if (node.parts() > 1) {
            lines.add(Component.translatable("scc.gui.tree.split.tip", node.parts())
                    .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        if (node.repeat()) {
            lines.add(Component.translatable("scc.gui.tree.repeat").withStyle(ChatFormatting.YELLOW));
        }
        if (node.tool()) {
            lines.add(Component.translatable("scc.gui.tree.tool.tip").withStyle(ChatFormatting.GRAY));
        }
        if (fixedRecipe(node.item()) != null) {
            lines.add(Component.translatable("scc.gui.tree.fixed").withStyle(ChatFormatting.GOLD));
        }
        if (CraftSim.netRules().forItem(node.item()) != null) {
            lines.add(Component.translatable("scc.gui.reciperules.applies").withStyle(ChatFormatting.LIGHT_PURPLE));
        }
        int recipeCount = recipesOf(node.item()).size();
        if (recipeCount > 1) {
            lines.add(Component.translatable("scc.gui.tree.pick.tip", recipeCount)
                    .withStyle(ChatFormatting.DARK_GRAY));
        } else if (recipeCount == 1) {
            lines.add(Component.translatable("scc.gui.tree.pick.tip.one").withStyle(ChatFormatting.DARK_GRAY));
        }
        String key = ingredientKey(row);
        if (key != null) {
            ItemGraph graph = AnalysisManager.get().graph();
            if (CalcSettings.get().ingredientOverride(key) != null) {
                lines.add(Component.translatable("scc.gui.tree.option.fixed").withStyle(ChatFormatting.GOLD));
            }
            lines.add(Component.translatable("scc.gui.tree.option.tip", graph.optionsOf(key).size())
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
    }

    private static boolean fixedIngredient(Row row) {
        try {
            String key = ingredientKey(row);
            return key != null && CalcSettings.get().ingredientOverride(key) != null;
        } catch (Throwable failure) {
            return false;
        }
    }

    @Nullable
    private static String ingredientKey(Row row) {
        CraftTree.Node parent = row.parent();
        if (parent != null && parent.step() != null) {
            AnalysisManager manager = AnalysisManager.get();
            RecipeBook book = manager.book();
            ItemGraph graph = manager.graph();
            if (book != null && graph != null) {
                SccRecipe recipe = book.byId(parent.step().recipeId());
                if (recipe == null) {
                    return null;
                }
                StackKey item = row.node().item();
                for (ItemGraph.Child child : graph.childrenOf(recipe)) {
                    List<StackKey> options = graph.optionsOf(child.key());
                    if (options.size() >= 2 && (child.item().equals(item) || options.contains(item))) {
                        return child.key();
                    }
                }
                return null;
            }
            return null;
        }
        return null;
    }

    private void openOptions(Row row, double mouseX, double mouseY) {
        String key = ingredientKey(row);
        if (key == null) {
            return;
        }
        ItemGraph graph = AnalysisManager.get().graph();
        Map<StackKey, Long> stock = this.stock == null ? Map.of() : this.stock.get();
        ArrayList<StackKey> choices = new ArrayList<>(graph.optionsOf(key));
        choices.sort(
                Comparator.<StackKey>comparingLong(option -> -stock.getOrDefault(option, 0L))
                        .thenComparing(option -> !"minecraft".equals(
                                BuiltInRegistries.ITEM.getKey(option.item()).getNamespace()))
                        .thenComparing(RecipeUtil::nameOf));
        int visible = Math.min(MENU_VISIBLE, choices.size() + 1);
        int height = visible * OPTION_ROW + 4;
        int left = (int) Math.min(mouseX, this.x + WIDTH - OPTION_W - 4);
        int top = (int) Math.min(mouseY, this.y + HEIGHT - height - 4);
        this.options = new OptionMenu(key, choices, CalcSettings.get().ingredientOverride(key),
                row.node().item(), Math.max(this.x + 4, left), Math.max(this.y + 2, top), new int[1]);
        this.netPreferred = CraftSim.netRules().preferredMaterials(choices);
    }

    private void drawOptions(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (this.options == null) {
            return;
        }
        int entries = this.options.choices().size() + 1;
        int visible = Math.min(MENU_VISIBLE, entries);
        int height = visible * OPTION_ROW + 4;
        int left = this.options.left();
        int top = this.options.top();
        SccGui.panel(graphics, left, top, OPTION_W, height, SccGui.PANEL);
        Map<StackKey, Long> stock = this.stock == null ? Map.of() : this.stock.get();
        int scroll = this.options.scroll()[0];
        for (int row = 0; row < visible; row++) {
            int index = scroll + row;
            if (index >= entries) {
                break;
            }
            int rowY = top + 2 + row * OPTION_ROW;
            boolean over = mouseX >= left && mouseX < left + OPTION_W
                    && mouseY >= rowY && mouseY < rowY + OPTION_ROW;
            if (over) {
                graphics.fill(left + 1, rowY, left + OPTION_W - 1, rowY + OPTION_ROW, SccGui.ROW_HOVER);
            }
            if (index == 0) {
                boolean automatic = this.options.fixed() == null;
                if (automatic) {
                    SccGui.glyph(graphics, "pin", left + 3, rowY + 5, 8, 8, SccGui.WARN);
                }
                SccGui.clipped(graphics, font,
                        Component.translatable("scc.gui.tree.pick.auto").getString(),
                        left + 14, rowY + 5, 202, automatic ? SccGui.WARN : SccGui.MUTED);
            } else {
                StackKey choice = this.options.choices().get(index - 1);
                boolean fixed = choice.equals(this.options.fixed());
                boolean planned = choice.equals(this.options.planned());
                if (fixed) {
                    SccGui.glyph(graphics, "pin", left + 3, rowY + 5, 8, 8, SccGui.WARN);
                } else if (planned) {
                    graphics.fill(left + 6, rowY + 8, left + 9, rowY + 11, SccGui.ACCENT);
                }
                if (this.netPreferred.contains(choice)) {
                    StarFx.star(graphics, left + 6, rowY + 13, 2, -11143);
                }
                graphics.renderItem(choice.display(), left + 13, rowY + 1);
                long have = stock.getOrDefault(choice, 0L);
                String amount = have > 0L ? SccGui.num(have) : "";
                int amountWidth = font.width(amount);
                if (!amount.isEmpty()) {
                    graphics.drawString(font, amount, left + OPTION_W - amountWidth - 8, rowY + 5,
                            SccGui.GOOD, false);
                }
                SccGui.clipped(graphics, font, RecipeUtil.nameOf(choice), left + 32, rowY + 5,
                        176 - amountWidth, fixed ? SccGui.WARN : (planned ? SccGui.TEXT : SccGui.MUTED));
            }
        }
        if (entries > visible) {
            SccGui.verticalScrollbar(graphics, left + OPTION_W - 5, top + 2,
                    visible * OPTION_ROW, entries, 1, visible, scroll);
        }
        if (RecipeRulesClient.atTerminal()) {
            SccGui.panel(graphics, left, top + height, OPTION_W, 13, SccGui.PANEL);
            StarFx.star(graphics, left + 6, top + height + 6, 2, -11143);
            SccGui.fitted(graphics, font,
                    Component.translatable("scc.gui.tree.pick.prefer").getString(),
                    left + 12, top + height + 3, 204, SccGui.MUTED);
        }
    }

    private boolean clickOptions(double mouseX, double mouseY) {
        if (this.options == null) {
            return false;
        }
        int entries = this.options.choices().size() + 1;
        int visible = Math.min(MENU_VISIBLE, entries);
        int height = visible * OPTION_ROW + 4;
        boolean inside = mouseX >= this.options.left() && mouseX < this.options.left() + OPTION_W
                && mouseY >= this.options.top() && mouseY < this.options.top() + height;
        if (!inside) {
            this.options = null;
            return true;
        }
        int index = (int) ((mouseY - this.options.top() - 2.0) / OPTION_ROW) + this.options.scroll()[0];
        if (index >= 0 && index < entries) {
            StackKey choice = index == 0 ? null : this.options.choices().get(index - 1);
            if (choice != null && Screen.hasShiftDown() && RecipeRulesClient.atTerminal()) {
                RecipeRulesClient.preferMaterial(choice);
                this.options = null;
                if (this.onChanged != null) {
                    this.onChanged.run();
                }
                return true;
            }
            CalcSettings.get().setIngredient(this.options.key(), choice);
            this.options = null;
            if (this.onChanged != null) {
                this.onChanged.run();
            }
            return true;
        }
        return true;
    }

    @Nullable
    private static String fixedRecipe(StackKey item) {
        String preferred = CraftSim.netRules().preferredRecipe(item);
        return preferred != null ? preferred : CalcSettings.get().recipeOverride(item);
    }

    private static List<SccRecipe> recipesOf(StackKey item) {
        RecipeBook book = AnalysisManager.get().book();
        List<SccRecipe> recipes = book == null ? List.of() : book.recipesFor(item);
        List<SccRecipe> custom = CustomRecipeBook.forOutput(item);
        List<SccRecipe> trades = TradeBook.recipesFor(item);
        if (custom.isEmpty() && trades.isEmpty()) {
            return recipes;
        }
        ArrayList<SccRecipe> all = new ArrayList<>(custom.size() + recipes.size() + trades.size());
        all.addAll(trades);
        all.addAll(custom);
        all.addAll(recipes);
        return all;
    }

    private void openMenu(Row row, double mouseX, double mouseY) {
        StackKey item = row.node().item();
        List<SccRecipe> recipes = recipesOf(item);
        if (recipes.isEmpty()) {
            return;
        }
        String planned = row.node().step() == null ? null : row.node().step().recipeId();
        int margin = 5;
        this.menu = new RecipePicker(item, row.node().amount(), recipes, planned, this.stock,
                this.x + margin, this.y + margin, WIDTH - 2 * margin, HEIGHT - 2 * margin,
                recipeId -> {
                    CalcSettings.get().setRecipe(item, recipeId);
                    RecipeRulesClient.pickRecipe(item, recipeId);
                    this.menu = null;
                    if (this.onChanged != null) {
                        this.onChanged.run();
                    }
                },
                () -> this.menu = null);
    }

    private boolean clickMenu(double mouseX, double mouseY, int button) {
        return this.menu != null && this.menu.click(mouseX, mouseY, button, Minecraft.getInstance().font);
    }

    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.root == null) {
            return false;
        }
        if (this.clickMenu(mouseX, mouseY, button)) {
            return true;
        }
        if (this.clickOptions(mouseX, mouseY)) {
            return true;
        }
        if (mouseX < this.x || mouseX >= this.x + WIDTH || mouseY < this.y || mouseY >= this.y + HEIGHT) {
            this.close();
            return true;
        }
        int rowsTop = this.y + TOP;
        int listHeight = 176;
        int rowIndex = (int) ((mouseY - rowsTop) / ROW_H) + this.scroll;
        if (mouseY >= rowsTop && mouseY < rowsTop + listHeight
                && rowIndex >= 0 && rowIndex < this.rows.size()) {
            Row row = this.rows.get(rowIndex);
            if (button == 2 || button == 1 && Screen.hasShiftDown()) {
                this.openOptions(row, mouseX, mouseY);
                return true;
            }
            if (button == 1) {
                this.openMenu(row, mouseX, mouseY);
                return true;
            }
            if (button == 0 && this.onVariant(row, rowsTop + (rowIndex - this.scroll) * ROW_H, mouseX, mouseY)) {
                this.openOptions(row, mouseX, mouseY);
                return true;
            }
            if (button == 0 && this.onSwap(row, rowsTop + (rowIndex - this.scroll) * ROW_H, mouseX, mouseY)) {
                this.openMenu(row, mouseX, mouseY);
                return true;
            }
            if (row.node().expandable()) {
                if (!this.collapsed.remove(row.path())) {
                    this.collapsed.add(row.path());
                }
                this.rebuild();
            }
        }
        return true;
    }

    public boolean mouseScrolled(double delta) {
        if (this.root == null) {
            return false;
        }
        if (this.options != null) {
            int entries = this.options.choices().size() + 1;
            int max = Math.max(0, entries - MENU_VISIBLE);
            this.options.scroll()[0] = Math.max(0,
                    Math.min(max, this.options.scroll()[0] - (int) Math.signum(delta)));
            return true;
        }
        if (this.menu != null) {
            this.menu.scroll(delta);
            return true;
        }
        this.scroll -= (int) Math.signum(delta) * 3;
        if (this.scroll < 0) {
            this.scroll = 0;
        }
        return true;
    }

    public void dev(String command) {
        String[] parts = command.split(",");
        Logger log = SuperCoolCalculator.LOGGER;
        Font font = Minecraft.getInstance().font;
        int rowsTop = this.y + TOP;
        switch (parts[0]) {
            case "log" -> {
                for (int index = 0; index < this.rows.size(); index++) {
                    CraftTree.Node node = this.rows.get(index).node();
                    log.info("[ui] tree row {}: {} {} recipes={} swap={}",
                            index, RecipeUtil.itemId(node.item().item()), node.kind(),
                            recipesOf(node.item()).size(), hasSwap(node));
                }
                if (this.menu != null) {
                    log.info("[ui] tree picker: {}", this.menu.devReport());
                }
            }
            case "pick", "swaphover" -> {
                for (int index = 0; index < this.rows.size(); index++) {
                    Row row = this.rows.get(index);
                    if (RecipeUtil.itemId(row.node().item().item()).equals(parts[1])) {
                        int visible = 9;
                        if (index < this.scroll || index >= this.scroll + visible) {
                            this.scroll = Math.max(0, index - 1);
                        }
                        int rowY = rowsTop + (index - this.scroll) * ROW_H;
                        if ("pick".equals(parts[0])) {
                            this.openMenu(row, this.swapX(), rowY);
                            log.info("[ui] tree pick {}: {}", parts[1],
                                    this.menu == null ? "no recipes" : this.menu.devReport());
                        } else {
                            UiHooks.hoverX = this.swapX() + 6;
                            UiHooks.hoverY = rowY + 9;
                        }
                        return;
                    }
                }
                log.info("[ui] tree: {} not in the tree", parts[1]);
            }
            case "hover" -> {
                int[] spot = this.menu == null ? null
                        : this.menu.devSpot(parts[1], parts.length > 2 ? parts[2] : "", font);
                if (spot != null) {
                    UiHooks.hoverX = spot[0];
                    UiHooks.hoverY = spot[1];
                }
                log.info("[ui] tree hover {} -> {}", command,
                        spot == null ? "not found" : spot[0] + "," + spot[1]);
            }
            case "machine" -> {
                int[] spot = this.menu == null ? null : this.menu.devSpot(parts[1], "machine", font);
                if (spot != null) {
                    this.mouseClicked(spot[0], spot[1], 0);
                }
                log.info("[ui] tree {} -> {}", command, spot == null ? "not found" : "clicked");
            }
            case "rclick" -> {
                int[] spot = this.menu == null ? null : this.menu.devSpot(parts[1], "card", font);
                if (spot != null) {
                    this.menu.click(spot[0], spot[1], 1, font);
                }
                log.info("[ui] tree {} -> {}", command, spot == null ? "not found" : "right-clicked");
            }
            case "choose", "viewer" -> {
                int[] spot = this.menu == null ? null
                        : this.menu.devSpot("choose".equals(parts[0]) ? parts[1] : "jei", "card", font);
                if (spot != null) {
                    this.mouseClicked(spot[0], spot[1], 0);
                }
                log.info("[ui] tree {} -> {}", command, spot == null ? "not found" : "clicked");
            }
            case "variant" -> {
                for (int index = 0; index < this.rows.size(); index++) {
                    Row row = this.rows.get(index);
                    if (RecipeUtil.itemId(row.node().item().item()).equals(parts[1])) {
                        int visible = 9;
                        if (index < this.scroll || index >= this.scroll + visible) {
                            this.scroll = Math.max(0, index - 1);
                        }
                        int rowY = rowsTop + (index - this.scroll) * ROW_H;
                        boolean has = this.hasVariants(row);
                        if (has && parts.length > 2 && "hover".equals(parts[2])) {
                            UiHooks.hoverX = this.variantX(row) + 6;
                            UiHooks.hoverY = rowY + 9;
                            return;
                        }
                        if (has) {
                            this.mouseClicked(this.variantX(row) + 6.0, rowY + 9.0, 0);
                        }
                        log.info("[ui] tree variant {}: button={} -> {}", parts[1], has,
                                this.options == null ? "NO option menu"
                                        : "menu with " + this.options.choices().size()
                                                + " choices, fixed " + this.options.fixed());
                        return;
                    }
                }
                log.info("[ui] tree: {} not in the tree", parts[1]);
            }
            case "opt" -> {
                for (int index = 0; index < this.rows.size(); index++) {
                    Row row = this.rows.get(index);
                    if (RecipeUtil.itemId(row.node().item().item()).equals(parts[1])) {
                        int visible = 9;
                        if (index < this.scroll || index >= this.scroll + visible) {
                            this.scroll = Math.max(0, index - 1);
                        }
                        int rowY = rowsTop + (index - this.scroll) * ROW_H;
                        this.mouseClicked(this.x + 40, rowY + 9.0, 2);
                        log.info("[ui] tree opt {}: {}", parts[1],
                                this.options == null ? "NO option menu"
                                        : "menu with " + this.options.choices() + ", fixed " + this.options.fixed());
                        return;
                    }
                }
                log.info("[ui] tree: {} not in the tree", parts[1]);
            }
            case "optpick" -> {
                if (this.options == null) {
                    log.info("[ui] tree optpick: no option menu open");
                    return;
                }
                int target = 0;
                for (int index = 0; index < this.options.choices().size(); index++) {
                    if (RecipeUtil.itemId(this.options.choices().get(index).item()).equals(parts[1])) {
                        target = index + 1;
                    }
                }
                if (target >= MENU_VISIBLE) {
                    this.options.scroll()[0] = target - MENU_VISIBLE + 1;
                }
                double rowY = this.options.top() + 2
                        + (target - this.options.scroll()[0]) * OPTION_ROW + 9.0;
                String key = this.options.key();
                this.mouseClicked(this.options.left() + 20, rowY, 0);
                log.info("[ui] tree optpick {} -> override now {}", parts[1],
                        CalcSettings.get().ingredientOverride(key));
            }
            case "scroll" -> {
                for (int step = 0; step < Integer.parseInt(parts[1]); step++) {
                    this.mouseScrolled(-1.0);
                }
            }
            default -> log.info("[ui] tree: unknown {}", command);
        }
    }

    public boolean keyPressed(int keyCode) {
        if (this.root == null) {
            return false;
        }
        if (keyCode == 256) {
            if (this.options != null) {
                this.options = null;
                return true;
            }
            if (this.menu != null) {
                this.menu = null;
                return true;
            }
            this.close();
            return true;
        }
        return true;
    }

    private record OptionMenu(String key, List<StackKey> choices, @Nullable StackKey fixed,
                              StackKey planned, int left, int top, int[] scroll) {
    }

    private record Row(CraftTree.Node node, int depth, String path, boolean last,
                       boolean[] rails, @Nullable CraftTree.Node parent) {
    }
}
