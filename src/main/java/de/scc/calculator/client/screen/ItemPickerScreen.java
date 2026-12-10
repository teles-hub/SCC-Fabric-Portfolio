package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.network.SubstanceItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * Searchable item grid used by the calculators and the logic editor.
 *
 * <p>Ported from the original {@code ItemPickerScreen}. The optional substance
 * list keeps every fluid key; Mekanism chemical ids are omitted because this
 * port has no Mekanism compat (ItemPickerScreen.java:125-130).</p>
 */
public class ItemPickerScreen extends SccPanelScreen {
    private static List<StackKey> ALL;
    private static int allBookSize = -1;
    private static String lastQuery = "";
    private static boolean onlyCraftable = false;
    @Nullable private final Screen parent;
    @Nullable private final Consumer<StackKey> onPick;
    private final List<StackKey> filtered = new ArrayList<>();
    private final List<SccButton> buttons = new ArrayList<>();
    private EditBox search;
    private int gridX;
    private int gridY;
    private int gridW;
    private int gridH;
    private int cols;
    private int scroll;
    private static final int CELL = 18;
    private static final int HEADER_H = 44;
    private static final int FOOTER_H = 16;
    private static List<StackKey> WITH_SUBSTANCES;
    private static List<StackKey> substancesBase;
    private boolean substances;
    private int textGen;
    private long textAt;
    private boolean textSlow;

    public ItemPickerScreen(@Nullable Screen parent) {
        this(parent, null);
    }

    public ItemPickerScreen(@Nullable Screen parent, @Nullable Consumer<StackKey> onPick) {
        super(Component.translatable("scc.gui.pick.title"));
        this.parent = parent;
        this.onPick = onPick;
    }

    private static List<StackKey> allItems() {
        RecipeBook book = AnalysisManager.get().book();
        int size = book == null ? 0 : book.allItems().size();
        if (size != allBookSize) {
            ALL = null;
        }
        if (ALL == null) {
            allBookSize = size;
            LinkedHashSet<StackKey> keys = new LinkedHashSet<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (item != Items.AIR) {
                    keys.add(StackKey.of(item));
                }
            }
            if (book != null) {
                keys.addAll(book.allItems());
            }
            ArrayList<StackKey> sorted = new ArrayList<>(keys);
            sorted.sort(RecipeUtil::compareKeys);
            ALL = sorted;
        }
        return ALL;
    }

    public static void invalidate() {
        ALL = null;
        WITH_SUBSTANCES = null;
    }

    public ItemPickerScreen withSubstances() {
        this.substances = true;
        return this;
    }

    private static List<StackKey> allWithSubstances() {
        List<StackKey> items = allItems();
        if (WITH_SUBSTANCES != null && substancesBase == items) {
            return WITH_SUBSTANCES;
        }
        LinkedHashSet<StackKey> known = new LinkedHashSet<>(items);
        ArrayList<StackKey> extra = new ArrayList<>();
        for (Fluid fluid : BuiltInRegistries.FLUID) {
            if (fluid != Fluids.EMPTY && fluid.isSource(fluid.defaultFluidState())) {
                StackKey key = SubstanceItem.fluidKey(BuiltInRegistries.FLUID.getKey(fluid).toString());
                if (key != null && !known.contains(key)) {
                    extra.add(key);
                }
            }
        }
        // Mekanism chemical ids were appended here in the original; this port has no
        // Mekanism compat, so the substance list is exactly the fluids above.
        extra.sort(RecipeUtil::compareKeys);
        ArrayList<StackKey> combined = new ArrayList<>(items.size() + extra.size());
        combined.addAll(items);
        combined.addAll(extra);
        substancesBase = items;
        WITH_SUBSTANCES = combined;
        return combined;
    }

    @Override
    protected void sccInit() {
        panelW = Math.min(width - 16, 400);
        panelH = Math.min(height - 16, 300);
        left = (width - panelW) / 2;
        top = (height - panelH) / 2;
        gridX = left + 6;
        gridY = top + HEADER_H;
        gridW = panelW - 12;
        gridH = panelH - HEADER_H - FOOTER_H - 6;
        cols = Math.max(1, (gridW - 4) / CELL);
        search = new EditBox(font, left + 8, top + 24, panelW - 116, 14,
                Component.translatable("scc.gui.pick.search"));
        search.setMaxLength(64);
        search.setValue(lastQuery);
        search.setResponder(value -> {
            lastQuery = value;
            scroll = 0;
            applyFilter();
        });
        addWidget(search);
        setInitialFocus(search);
        buttons.clear();
        SccButton craftable = new SccButton(Component.translatable("scc.gui.pick.craftable").getString(), () -> {
            onlyCraftable = !onlyCraftable;
            scroll = 0;
            rebuildWidgets();
        }).bounds(left + panelW - 104, top + 24, 96, 14).icon("craft");
        craftable.toggled(onlyCraftable);
        craftable.tooltip = Component.translatable("scc.tip.craftable").getString();
        buttons.add(craftable);
        applyFilter();
    }

    private void applyFilter() {
        textGen = SearchQuery.generation();
        textAt = Util.getMillis();
        SearchQuery.allowInline(3000000L);
        try {
            applyFilterNow();
        } finally {
            SearchQuery.endInline();
        }
    }

    private void applyFilterNow() {
        filtered.clear();
        SearchQuery query = SearchQuery.parse(lastQuery);
        textSlow = query.isSlow();
        RecipeBook book = AnalysisManager.get().book();
        for (StackKey key : substances ? allWithSubstances() : allItems()) {
            if ((!onlyCraftable || book != null && book.isCraftable(key)) && query.matches(key)) {
                filtered.add(key);
            }
        }
        if (query.isPlainText()) {
            String words = String.join(" ", query.plainWords());
            HashMap<StackKey, Integer> ranks = new HashMap<>(filtered.size() * 2);
            for (StackKey key : filtered) {
                ranks.put(key, rank(key, words));
            }
            filtered.sort(Comparator.<StackKey>comparingInt(ranks::get).thenComparing(RecipeUtil::compareKeys));
        }
        clampScroll();
    }

    private static int rank(StackKey key, String query) {
        String name = TerminalList.nameOf(key).toLowerCase(Locale.ROOT);
        if (name.equals(query)) {
            return 0;
        } else if (name.startsWith(query)) {
            return 1;
        }
        return name.contains(query) ? 2 : 3;
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (SearchQuery.refilterDue(textSlow, textGen, textAt)) {
            applyFilter();
        }
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        SccGui.panel(graphics, left, top, panelW, panelH, SccGui.BG);
        graphics.fill(left + 1, top + 1, left + panelW - 1, top + HEADER_H - 2, SccGui.HEADER);
        SccGui.hLine(graphics, left + 1, top + HEADER_H - 2, panelW - 2, SccGui.BORDER);
        graphics.drawString(font, Component.translatable("scc.gui.pick.title").getString(),
                left + 8, top + 9, SccGui.ACCENT, false);
        search.render(graphics, mouseX, mouseY, partialTick);
        SccButton.renderAll(buttons, graphics, font, mouseX, mouseY);
        graphics.fill(gridX, gridY, gridX + gridW, gridY + gridH, SccGui.PANEL);
        graphics.enableScissor(gridX, gridY, gridX + gridW, gridY + gridH);
        StackKey hovered = null;
        int firstRow = Math.max(0, (scroll - 2) / CELL - 1);
        int lastRow = (scroll + gridH) / CELL + 1;
        int from = Math.min(filtered.size(), firstRow * cols);
        int to = Math.min(filtered.size(), (lastRow + 1) * cols);
        for (int index = from; index < to; index++) {
            int column = index % cols;
            int row = index / cols;
            int x = gridX + 2 + column * CELL;
            int y = gridY + 2 + row * CELL - scroll;
            if (y + CELL >= gridY && y <= gridY + gridH) {
                boolean over = mouseX >= x && mouseX < x + CELL && mouseY >= y && mouseY < y + CELL
                        && mouseY >= gridY && mouseY <= gridY + gridH;
                if (over) {
                    graphics.fill(x, y, x + CELL, y + CELL, SccGui.ROW_HOVER);
                    hovered = filtered.get(index);
                }
                ItemStack stack = filtered.get(index).display();
                graphics.renderItem(stack, x + 1, y + 1);
            }
        }
        graphics.disableScissor();
        SccGui.panel(graphics, gridX, gridY, gridW, gridH, 0);
        int content = rowsCount() * CELL + 4;
        if (content > gridH) {
            int barX = gridX + gridW - 3;
            int thumb = Math.max(16, gridH * gridH / content);
            int thumbY = gridY + (int) ((long) (gridH - thumb) * scroll / Math.max(1, content - gridH));
            graphics.fill(barX, gridY, barX + 2, gridY + gridH, SccGui.SCROLL_THUMB);
            graphics.fill(barX, thumbY, barX + 2, thumbY + thumb, SccGui.ACCENT);
        }
        graphics.drawString(font,
                Component.translatable("scc.gui.pick.count", filtered.size()).getString(),
                left + 8, top + panelH - 13, SccGui.MUTED, false);
        for (SccButton button : buttons) {
            if (button.tooltip != null && button.isOver(mouseX, mouseY)) {
                SccGui.tooltip(graphics, font, button.tooltip, mouseX, mouseY);
                return;
            }
        }
        if (hovered != null) {
            SccGui.renderItemTooltip(graphics, font, hovered.display(), mouseX, mouseY);
        } else if (search.isMouseOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, font, SearchQuery.help(false), mouseX, mouseY);
        }
    }

    private int rowsCount() {
        return (filtered.size() + cols - 1) / cols;
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : buttons) {
            if (widget.click(mouseX, mouseY)) {
                return true;
            }
        }
        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            int column = (int) ((mouseX - gridX - 2.0) / CELL);
            int row = (int) ((mouseY - gridY - 2.0 + scroll) / CELL);
            if (column >= 0 && column < cols && row >= 0) {
                int index = row * cols + column;
                if (index >= 0 && index < filtered.size()) {
                    StackKey key = filtered.get(index);
                    if (onPick != null) {
                        onPick.accept(key);
                        minecraft.setScreen(parent);
                        return true;
                    }
                    if (parent instanceof CalculatorScreen calculator) {
                        calculator.setTarget(key);
                        minecraft.setScreen(calculator);
                    } else {
                        CalculatorScreen.open(key, parent);
                    }
                    return true;
                }
            }
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX >= gridX && mouseX < gridX + gridW && mouseY >= gridY && mouseY < gridY + gridH) {
            scroll -= (int) (scrollY * CELL * 2.0);
            clampScroll();
            return true;
        }
        return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void clampScroll() {
        int max = Math.max(0, rowsCount() * CELL + 4 - gridH);
        if (scroll > max) {
            scroll = max;
        }
        if (scroll < 0) {
            scroll = 0;
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == 257 || keyCode == 335) && !filtered.isEmpty()) {
            StackKey key = filtered.get(0);
            if (onPick != null) {
                onPick.accept(key);
                minecraft.setScreen(parent);
                return true;
            }
            if (parent instanceof CalculatorScreen calculator) {
                calculator.setTarget(key);
                minecraft.setScreen(calculator);
            } else {
                CalculatorScreen.open(key, parent);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
