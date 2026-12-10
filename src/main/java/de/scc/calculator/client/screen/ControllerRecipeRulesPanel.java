package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.AnalysisManager;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.RecipeRules;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TreeSet;

/**
 * Recipes tab of the Calculator Controller, ported from SCC 1.6.5
 * {@code ControllerRecipeRulesPanel}.
 *
 * <p>Recipe/material tabs, rule list, rank editor with up/down/never buttons,
 * tooltips and scrolling are preserved. {@code RecipeRulesClient},
 * {@code RecipePicker} and {@code CustomRecipeBook} are ported but not wired
 * into this panel: summaries and category labels are derived locally from the
 * rule and the ported {@link RecipeBook}; picks use the held item because the
 * panel has no {@code Screen} owner to open {@code ItemPickerScreen} on.</p>
 */
final class ControllerRecipeRulesPanel implements ControllerScreenState.ControllerPanel,
        ControllerScreenState.RuleEditor {
    private static final int ROW = 24;
    private static final int ENTRY = 18;

    private final Font font;
    private final ControllerScreenState state;
    private final Component lockedLine = ControllerPanelSupport.lockedLine();
    private final ControllerMaterialPanel material;
    private final List<SccButton> buttons = new ArrayList<>();
    private final List<RowHit> rowHits = new ArrayList<>();
    private int scroll;
    @Nullable private List<Component> tip;
    @Nullable private String editing;
    private boolean materials;

    ControllerRecipeRulesPanel(Font font, ControllerScreenState state) {
        this.font = font;
        this.state = state;
        this.material = new ControllerMaterialPanel(font, state);
    }

    boolean editing() { return editing != null; }

    void close() { editing = null; }

    @Override
    public void startNew() {
        if (materials) {
            material.startNew();
            return;
        }
        ItemStack held = ControllerPanelSupport.heldItem();
        if (held.isEmpty()) return;
        StackKey key = StackKey.of(held.getItem());
        if (key == null) return;
        editing = key.encode();
        scroll = 0;
    }

    void open(@Nullable String key) {
        editing = key;
        scroll = 0;
    }

    @Override
    public void render(GuiGraphics graphics, Font font, ControllerScreenState state,
                       int x, int y, int width, int height, int mouseX, int mouseY) {
        tip = null;
        buttons.clear();
        rowHits.clear();
        RecipeRules rules = state.controller() == null ? RecipeRules.EMPTY : state.controller().recipeRules();
        if (editing != null) {
            renderEditor(graphics, rules, x, y, width, height, mouseX, mouseY);
            return;
        }
        int half = (width - 6) / 2;
        SccButton recipesTab = new SccButton(Component.translatable("scc.gui.reciperules.tab.recipes").getString(), () -> {
            materials = false;
            scroll = 0;
        }).bounds(x, y, half, 13).toggled(!materials);
        recipesTab.describe(Component.translatable("scc.gui.reciperules.tab.recipes"), null,
                Component.translatable("scc.gui.reciperules.tab.recipes.tip"));
        SccButton materialsTab = new SccButton(Component.translatable("scc.gui.reciperules.tab.materials").getString(), () -> {
            materials = true;
            scroll = 0;
        }).bounds(x + half + 2, y, half, 13).toggled(materials);
        materialsTab.describe(Component.translatable("scc.gui.reciperules.tab.materials"), null,
                Component.translatable("scc.gui.reciperules.tab.materials.tip"));
        buttons.add(recipesTab);
        buttons.add(materialsTab);
        recipesTab.render(graphics, this.font, mouseX, mouseY);
        materialsTab.render(graphics, this.font, mouseX, mouseY);
        if (recipesTab.isOver(mouseX, mouseY)) tip = recipesTab.tipLines;
        if (materialsTab.isOver(mouseX, mouseY)) tip = materialsTab.tipLines;

        y += 16;
        height -= 16;
        if (materials) {
            material.render(graphics, this.font, state, x, y, width, height, mouseX, mouseY);
            if (tip == null) tip = material.tooltip();
            return;
        }

        ArrayList<RecipeRules.Rule> listed = new ArrayList<>(rules.all());
        listed.removeIf(RecipeRules.Rule::materialRule);
        if (listed.isEmpty()) {
            int line = y + 2;
            line += SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.reciperules.empty"),
                    x, line, width, 3, SccGui.TEXT) + 4;
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.reciperules.empty.tip"),
                    x, line, width, 8, SccGui.MUTED);
            return;
        }
        int visible = Math.max(1, height / ROW);
        scroll = Math.max(0, Math.min(scroll, listed.size() - visible));
        for (int index = 0; index < visible && index + scroll < listed.size(); index++) {
            RecipeRules.Rule rule = listed.get(index + scroll);
            int rowY = y + index * ROW;
            boolean hovered = ControllerPanelSupport.over(mouseX, mouseY, x, rowY, width - 24, 22);
            graphics.fill(x, rowY, x + width - 4, rowY + ROW - 2, hovered ? SccGui.ROW_HOVER : SccGui.ROW_ALT);
            ItemStack icon = iconOf(rule);
            if (!icon.isEmpty()) graphics.renderItem(icon, x + 2, rowY + 3);
            if (rule.machineRule()) SccGui.glyph(graphics, "gear", x + 12, rowY + 13, 8, 8, SccGui.ACCENT);

            int textX = x + 22;
            int textWidth = width - 22 - 24;
            String title = titleOf(rule);
            String who = whoLine(rule);
            int whoWidth = Math.min(textWidth / 2, this.font.width(who));
            SccGui.clipped(graphics, this.font, title, textX, rowY + 2, textWidth - whoWidth - 4, SccGui.TEXT);
            SccGui.clipped(graphics, this.font, who, textX + textWidth - whoWidth, rowY + 2, whoWidth, SccGui.MUTED);
            Component detail = lineOf(rule);
            SccGui.clipped(graphics, this.font, detail.getString(), textX, rowY + 12, textWidth,
                    !rule.never().isEmpty() && rule.order().isEmpty() && rule.pick().isEmpty()
                            ? SccGui.BAD : SccGui.WARN);
            SccButton delete = ControllerPanelSupport.action(
                    new SccButton(Component.translatable("scc.gui.reciperules.delete").getString(),
                            () -> send("del\t" + rule.key())).bounds(x + width - 22, rowY + 3, 16, 16),
                    "trash", Component.translatable("scc.gui.reciperules.delete"),
                    Component.translatable("scc.gui.reciperules.delete.tip"));
            lock(delete);
            buttons.add(delete);
            delete.render(graphics, this.font, mouseX, mouseY);
            if (delete.isOver(mouseX, mouseY)) tip = delete.tipLines;
            rowHits.add(new RowHit(rowY, rule.key()));
            if (!hovered) continue;
            ArrayList<Component> lines = new ArrayList<>();
            lines.add(Component.literal(title));
            if (!rule.pick().isEmpty()) {
                lines.add(Component.translatable(rule.machineRule()
                                ? "scc.gui.reciperules.machine" : "scc.gui.reciperules.prefers",
                        rule.machineRule() ? machineName(rule.pick()) : rule.pick()).withStyle(ChatFormatting.GOLD));
            }
            String summary = summary(rule);
            if (!summary.isEmpty()) lines.add(Component.literal(summary).withStyle(ChatFormatting.GRAY));
            if (!who.isEmpty()) lines.add(Component.literal(who).withStyle(ChatFormatting.DARK_GRAY));
            lines.add(Component.translatable("scc.gui.reciperules.edit.tip").withStyle(ChatFormatting.DARK_GRAY));
            tip = lines;
        }
        SccGui.verticalScrollbar(graphics, x + width - 3, y, visible * ROW, listed.size(), 1, visible, scroll);
    }

    private void renderEditor(GuiGraphics graphics, RecipeRules rules, int x, int y,
                              int width, int height, int mouseX, int mouseY) {
        String key = editing;
        if (key == null) return;
        RecipeRules.Rule rule = rules.get(key);
        boolean machineRule = key.startsWith("@");
        String category = machineRule ? key.substring(1) : "";
        StackKey itemKey = machineRule ? null : StackKey.decode(key);
        SccButton back = ControllerPanelSupport.action(
                new SccButton(Component.translatable("scc.gui.reciperules.back").getString(),
                        () -> editing = null).bounds(x, y, 16, 16),
                "arrow_left", Component.translatable("scc.gui.reciperules.back"), null);
        buttons.add(back);
        ItemStack header = machineRule
                ? machineStack(rule != null && !rule.pick().isEmpty() ? rule.pick() : firstMachine(category))
                : (itemKey == null ? ItemStack.EMPTY : itemKey.display());
        if (!header.isEmpty()) graphics.renderItem(header, x + 20, y);
        String headerName = machineRule
                ? Component.translatable("scc.gui.reciperules.machines", categoryName(category)).getString()
                : (itemKey == null ? "?" : itemKey.display().getHoverName().getString());
        SccGui.clipped(graphics, this.font, headerName, x + 40, y + 4, width - 60, SccGui.ACCENT);
        if (rule != null) {
            SccButton delete = ControllerPanelSupport.action(
                    new SccButton(Component.translatable("scc.gui.reciperules.delete").getString(), () -> {
                        send("del\t" + key);
                        editing = null;
                    }).bounds(x + width - 18, y, 16, 16),
                    "trash", Component.translatable("scc.gui.reciperules.delete"),
                    Component.translatable("scc.gui.reciperules.delete.tip"));
            buttons.add(lock(delete));
        }

        int line = y + 20;
        String pick = rule == null ? "" : rule.pick();
        String pickLabel = pick.isEmpty()
                ? Component.translatable("scc.gui.reciperules.nopick").getString()
                : (machineRule ? machineName(pick) : pick);
        String pickTitle = Component.translatable(machineRule
                ? "scc.gui.reciperules.pick.machine" : "scc.gui.reciperules.pick.recipe").getString();
        graphics.drawString(this.font, pickTitle, x, line + 3, SccGui.TEXT, false);
        int labelWidth = this.font.width(pickTitle) + 4;
        SccGui.clipped(graphics, this.font, pickLabel, x + labelWidth, line + 3, width - labelWidth - 20,
                pick.isEmpty() ? SccGui.MUTED : SccGui.WARN);
        if (ControllerPanelSupport.over(mouseX, mouseY, x, line, width - 20, 14)) {
            tip = List.of(Component.literal(pickTitle + " " + pickLabel),
                    Component.translatable(machineRule
                                    ? "scc.gui.reciperules.pick.machine.tip" : "scc.gui.reciperules.pick.recipe.tip")
                            .withStyle(ChatFormatting.GRAY));
        }
        if (!pick.isEmpty()) {
            SccButton clear = ControllerPanelSupport.action(
                    new SccButton(Component.translatable("scc.gui.reciperules.clearpick").getString(),
                            () -> send("pick\t" + key + "\t")).bounds(x + width - 16, line, 14, 14),
                    "close", Component.translatable("scc.gui.reciperules.clearpick"), null);
            buttons.add(lock(clear));
        }

        line += 16;
        SccGui.hLine(graphics, x, line, width, SccGui.BORDER);
        line += 3;
        List<String> entries = entriesOf(rule, machineRule, category, itemKey);
        if (entries.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.reciperules.noentries"),
                    x, line, width, 4, SccGui.MUTED);
        }
        int listHeight = y + height - line;
        int visible = Math.max(1, listHeight / ENTRY);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, entries.size() - visible)));
        for (int index = 0; index < visible && index + scroll < entries.size(); index++) {
            String entry = entries.get(index + scroll);
            int rowY = line + index * ENTRY;
            int rank = rule == null ? Integer.MAX_VALUE : rule.rank(entry);
            boolean never = rule != null && rule.never().contains(entry);
            graphics.fill(x, rowY, x + width - 4, rowY + ENTRY - 2, never ? 1090465840 : SccGui.ROW_ALT);
            String rankText = never ? Component.translatable("scc.gui.reciperules.state.never").getString()
                    : (rank == Integer.MAX_VALUE ? "-" : "#" + (rank + 1));
            graphics.drawString(this.font, rankText, x + 3, rowY + 4,
                    never ? SccGui.BAD : rank == Integer.MAX_VALUE ? SccGui.MUTED : SccGui.WARN, false);
            int labelX = x + 30;
            if (machineRule) {
                ItemStack icon = machineStack(entry);
                if (!icon.isEmpty()) {
                    graphics.pose().pushPose();
                    graphics.pose().translate(labelX, rowY, 0.0F);
                    graphics.pose().scale(0.875F, 0.875F, 1.0F);
                    graphics.renderItem(icon, 0, 0);
                    graphics.pose().popPose();
                    labelX += 17;
                }
            }
            String label = machineRule ? machineName(entry)
                    : (RecipeRules.isRecipeEntry(entry) ? RecipeRules.recipeEntryName(entry) : categoryName(entry));
            int buttonsX = x + width - 4 - 45;
            SccGui.clipped(graphics, this.font, label, labelX, rowY + 4, buttonsX - labelX - 3,
                    never ? SccGui.MUTED : SccGui.TEXT);
            if (ControllerPanelSupport.over(mouseX, mouseY, x, rowY, buttonsX - x, 16)) {
                ArrayList<Component> lines = new ArrayList<>();
                lines.add(Component.literal(label));
                lines.add(Component.literal(entry).withStyle(ChatFormatting.DARK_GRAY));
                lines.add(Component.translatable(never ? "scc.gui.reciperules.state.never.tip"
                                : rank == Integer.MAX_VALUE ? "scc.gui.reciperules.state.auto.tip"
                                : "scc.gui.reciperules.state.rank.tip", rank == Integer.MAX_VALUE ? 0 : rank + 1)
                        .withStyle(ChatFormatting.GRAY));
                tip = lines;
            }
            SccButton up = new SccButton("▲", () -> send("move\t" + key + "\t" + entry + "\t-1"))
                    .bounds(buttonsX, rowY + 1, 14, 14);
            up.describe(Component.translatable("scc.gui.reciperules.up"), null,
                    Component.translatable("scc.gui.reciperules.up.tip"));
            SccButton down = new SccButton("▼", () -> {
                if (rank != Integer.MAX_VALUE && rule != null && rank == rule.order().size() - 1) {
                    send("unrank\t" + key + "\t" + entry);
                } else {
                    send("move\t" + key + "\t" + entry + "\t1");
                }
            }).bounds(buttonsX + 15, rowY + 1, 14, 14);
            down.describe(Component.translatable("scc.gui.reciperules.down"), null,
                    Component.translatable("scc.gui.reciperules.down.tip"));
            down.active = rank != Integer.MAX_VALUE;
            up.active = !RecipeRules.isRecipeEntry(entry);
            SccButton neverButton = new SccButton(
                    Component.translatable("scc.gui.reciperules.never.toggle").getString(),
                    () -> send("never\t" + key + "\t" + entry + "\t" + (never ? "0" : "1")))
                    .bounds(buttonsX + 30, rowY + 1, 14, 14);
            neverButton.toggled(never);
            neverButton.glyph("cross");
            neverButton.describe(Component.translatable("scc.gui.reciperules.never.toggle"),
                    Component.translatable(never ? "scc.settings.on" : "scc.settings.off"),
                    Component.translatable(machineRule
                            ? "scc.gui.reciperules.never.machine.tip" : "scc.gui.reciperules.never.toggle.tip"));
            buttons.add(lock(up));
            buttons.add(lock(down));
            buttons.add(lock(neverButton));
        }
        if (entries.size() > visible) {
            SccGui.verticalScrollbar(graphics, x + width - 3, line, visible * ENTRY, entries.size(), 1, visible, scroll);
        }
        SccButton.renderAll(buttons, graphics, this.font, mouseX, mouseY);
        for (SccButton button : buttons) {
            if (!button.isOver(mouseX, mouseY)) continue;
            if (button.tipLines != null) tip = button.tipLines;
            else if (button.tooltip != null) tip = List.of(Component.literal(button.tooltip));
        }
    }

    private static List<String> entriesOf(@Nullable RecipeRules.Rule rule, boolean machineRule,
                                          String category, @Nullable StackKey item) {
        LinkedHashSet<String> entries = new LinkedHashSet<>();
        if (rule != null) entries.addAll(rule.order());
        RecipeBook book = AnalysisManager.get().book();
        if (book != null) {
            if (machineRule) {
                entries.addAll(new TreeSet<>(book.catalystsOf(category)));
            } else if (item != null) {
                for (SccRecipe recipe : book.recipesFor(item)) entries.add(recipe.typeId().toString());
                // CustomRecipeBook is not consulted here; only datapack/vanilla recipes are listed.
            }
        }
        if (rule != null) {
            for (String never : rule.never()) entries.remove(never);
            entries.addAll(rule.never());
        }
        return new ArrayList<>(entries);
    }

    private static ItemStack iconOf(RecipeRules.Rule rule) {
        if (rule.machineRule()) {
            return machineStack(rule.pick().isEmpty() ? firstMachine(rule.category()) : rule.pick());
        }
        StackKey item = rule.item();
        return item == null ? ItemStack.EMPTY : item.display();
    }

    private static String titleOf(RecipeRules.Rule rule) {
        if (rule.machineRule()) {
            return Component.translatable("scc.gui.reciperules.machines", categoryName(rule.category())).getString();
        }
        StackKey item = rule.item();
        return item == null ? rule.key() : item.display().getHoverName().getString();
    }

    /** Local replacement for RecipeRulesClient.summary. */
    private static String summary(RecipeRules.Rule rule) {
        StringBuilder result = new StringBuilder();
        if (!rule.pick().isEmpty()) result.append(Component.translatable("scc.gui.reciperules.pick").getString())
                .append(' ').append(rule.pick());
        if (!rule.order().isEmpty()) {
            if (result.length() > 0) result.append("  ·  ");
            result.append(Component.translatable("scc.gui.reciperules.order", rule.order().size()).getString());
        }
        if (!rule.never().isEmpty()) {
            if (result.length() > 0) result.append("  ·  ");
            result.append(Component.translatable("scc.gui.reciperules.never", rule.never().size()).getString());
        }
        return result.toString();
    }

    private static Component lineOf(RecipeRules.Rule rule) {
        Component summary = Component.literal(summary(rule));
        if (rule.pick().isEmpty()) return summary;
        MutableComponent pick = Component.translatable(rule.machineRule()
                        ? "scc.gui.reciperules.machine" : "scc.gui.reciperules.prefers",
                rule.machineRule() ? machineName(rule.pick()) : shortRecipe(rule.pick()));
        return !summary.getString().isEmpty() && (!rule.order().isEmpty() || !rule.never().isEmpty())
                ? pick.copy().append("  ·  ").append(summary) : pick;
    }

    private static String shortRecipe(String id) {
        int separator = id.indexOf(':');
        return separator >= 0 && separator + 1 < id.length() ? id.substring(separator + 1) : id;
    }

    private String whoLine(RecipeRules.Rule rule) {
        if (rule.by().isEmpty()) return "";
        if (rule.at() <= 0L) return rule.by();
        long ticks = Math.max(0L, System.currentTimeMillis() - rule.at()) / 50L;
        return rule.by() + " · " + ControllerPowerPanel.duration(ticks);
    }

    private static String firstMachine(String category) {
        RecipeBook book = AnalysisManager.get().book();
        if (book == null) return "";
        Iterator<String> iterator = new TreeSet<>(book.catalystsOf(category)).iterator();
        return iterator.hasNext() ? iterator.next() : "";
    }

    static ItemStack machineStack(String itemId) {
        ResourceLocation id = itemId != null && !itemId.isEmpty() ? ResourceLocation.tryParse(itemId) : null;
        return id != null && BuiltInRegistries.ITEM.containsKey(id)
                ? new ItemStack(BuiltInRegistries.ITEM.get(id)) : ItemStack.EMPTY;
    }

    static String machineName(String itemId) {
        ItemStack stack = machineStack(itemId);
        return stack.isEmpty() ? itemId : stack.getHoverName().getString();
    }

    static String categoryName(String category) {
        if (category == null || category.isEmpty()) return "?";
        String machine = firstMachine(category);
        if (!machine.isEmpty()) {
            String name = machineName(machine);
            if (!name.isEmpty()) return name;
        }
        return category;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : new ArrayList<>(buttons)) {
            if (widget.click(mouseX, mouseY)) return true;
        }
        if (editing == null && materials) return material.mouseClicked(mouseX, mouseY, button);
        if (editing != null) return false;
        for (RowHit hit : rowHits) {
            if (mouseY < hit.y() || mouseY >= hit.y() + ROW - 2) continue;
            SccButton.clickSound();
            editing = hit.key();
            scroll = 0;
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double delta) {
        if (editing == null && materials) return material.mouseScrolled(delta);
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }

    @Override
    public List<Component> tooltip() {
        return tip == null ? List.of() : tip;
    }

    private SccButton lock(SccButton button) {
        return ControllerPanelSupport.lock(button, ControllerPanelSupport.locked(state), lockedLine);
    }

    private void send(String operation) {
        if (ControllerPanelSupport.locked(state)) return;
        ControllerPanelSupport.send(state.menu().pos(), "recipe:" + operation);
        SccLog.info("recipe-rules", "controller recipe rule: " + operation.replace('\t', ' '));
    }

    private record RowHit(int y, String key) { }
}
