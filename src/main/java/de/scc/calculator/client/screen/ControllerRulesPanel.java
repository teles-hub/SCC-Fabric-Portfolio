package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.StandingOrders;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rules tab of the Calculator Controller, ported from SCC 1.6.5
 * {@code ControllerRulesPanel}.
 *
 * <p>The rule list (icons, mode, status line, toggle/delete, tooltips) and the
 * editor entry points are preserved. The editor itself lives in
 * {@link ControllerRuleEditor} to keep both files under 500 lines;
 * {@code SccSettings} and {@code ItemPickerScreen} are replaced by
 * {@link ControllerPanelSupport} and the held item.</p>
 */
final class ControllerRulesPanel implements ControllerScreenState.ControllerPanel,
        ControllerScreenState.RuleEditor {
    private static final int ROW = 24;
    private static final Map<String, ItemStack> PATTERN_ICONS = new HashMap<>();

    private final Font font;
    private final ControllerScreenState state;
    private final ControllerRuleEditor editor;
    private final List<RowHit> rowHits = new ArrayList<>();
    private int scroll;
    @Nullable private List<Component> tip;

    ControllerRulesPanel(Font font, ControllerScreenState state) {
        this.font = font;
        this.state = state;
        this.editor = new ControllerRuleEditor(font, state);
    }

    boolean editing() { return editor.editing(); }

    @Override
    public void startNew() { editor.startNew(); }

    void startEdit(StandingOrders.Rule rule) { editor.startEdit(rule); }

    void close() { editor.close(); }

    @Override
    public void render(GuiGraphics graphics, Font font, ControllerScreenState state,
                       int x, int y, int width, int height, int mouseX, int mouseY) {
        tip = null;
        CalculatorControllerBlockEntity controller = state.controller();
        if (editor.editing()) {
            tip = editor.render(graphics, controller, x, y, width, height, mouseX, mouseY);
            return;
        }
        rowHits.clear();
        List<StandingOrders.Rule> rules = controller == null ? List.of() : controller.orders().rules();
        if (rules.isEmpty()) {
            int line = y + 2;
            line += SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.rules.empty"),
                    x, line, width, 3, SccGui.TEXT) + 4;
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.rules.empty.tip"),
                    x, line, width, 6, SccGui.MUTED);
            return;
        }
        int visible = Math.max(1, height / ROW);
        scroll = Math.max(0, Math.min(scroll, rules.size() - visible));
        long gameTime = Minecraft.getInstance().level == null ? 0L : Minecraft.getInstance().level.getGameTime();
        for (int index = 0; index < visible && index + scroll < rules.size(); index++) {
            StandingOrders.Rule rule = rules.get(index + scroll);
            int rowY = y + index * ROW;
            boolean hovered = ControllerPanelSupport.over(mouseX, mouseY, x, rowY, width - 40, 22);
            graphics.fill(x, rowY, x + width - 4, rowY + ROW - 2, hovered ? SccGui.ROW_HOVER : SccGui.ROW_ALT);
            ItemStack input = iconFor(rule.input());
            ItemStack output = outputIcon(rule.output(), input);
            if (!input.isEmpty()) graphics.renderItem(input, x + 2, rowY + 3);
            if (ItemFilter.tagOf(rule.input()) != null) tagMark(graphics, x + 2, rowY + 3);
            SccGui.arrow(graphics, x + 20, rowY + 11, 8, rule.enabled() ? SccGui.ACCENT : SccGui.MUTED);
            if (!output.isEmpty()) graphics.renderItem(output, x + 30, rowY + 3);
            if ("@smelt".equals(rule.output())) SccGui.glyph(graphics, "flame", x + 38, rowY + 11, 8, 8, SccGui.WARN);

            int textX = x + 50;
            int textWidth = width - 50 - 40;
            String title = inputName(rule.input()) + " → " + outputName(rule.output());
            String mode = rule.mode() == 1
                    ? Component.translatable("scc.gui.rules.mode.overflow.short",
                            SccGui.shortNumber(rule.threshold())).getString()
                    : Component.translatable("scc.gui.rules.mode.inflow.short").getString();
            SccGui.clipped(graphics, this.font, title, textX, rowY + 2, textWidth,
                    rule.enabled() ? SccGui.TEXT : SccGui.MUTED);
            int titleWidth = Math.min(textWidth, this.font.width(title));
            if (titleWidth + 8 < textWidth) {
                SccGui.clipped(graphics, this.font, "· " + mode, textX + titleWidth + 4, rowY + 2,
                        textWidth - titleWidth - 4, SccGui.MUTED);
            }
            String[] status = stateLine(rule, gameTime);
            int colour = switch (status[1]) {
                case "good" -> SccGui.GOOD;
                case "warn" -> SccGui.WARN;
                case "bad" -> SccGui.BAD;
                default -> SccGui.MUTED;
            };
            SccGui.clipped(graphics, this.font, status[0], textX, rowY + 12, textWidth, colour);

            int controlsX = x + width - 38;
            SccButton toggle = new SccButton(Component.translatable("scc.gui.rules.toggle").getString(), () -> { })
                    .bounds(controlsX, rowY + 2, 16, 16);
            toggle.glyph(rule.enabled() ? "check" : "bell_off");
            toggle.describe(Component.translatable("scc.gui.rules.toggle"), null,
                    Component.translatable("scc.gui.rules.toggle.tip"));
            toggle.toggled(rule.enabled());
            SccButton delete = new SccButton(Component.translatable("scc.gui.rules.delete").getString(), () -> { })
                    .bounds(controlsX + 18, rowY + 2, 16, 16);
            delete.glyph("cross");
            delete.describe(Component.translatable("scc.gui.rules.delete"), null,
                    Component.translatable("scc.gui.rules.delete.tip"));
            toggle.render(graphics, this.font, mouseX, mouseY);
            delete.render(graphics, this.font, mouseX, mouseY);
            if (toggle.isOver(mouseX, mouseY)) tip = toggle.tipLines;
            if (delete.isOver(mouseX, mouseY)) tip = delete.tipLines;
            rowHits.add(new RowHit(rowY, rule.id(), controlsX, controlsX + 18));
            if (!hovered) continue;
            ArrayList<Component> lines = new ArrayList<>(5);
            lines.add(Component.literal(title + "  (" + mode + ")"));
            lines.add(Component.literal(status[0]).withStyle(ChatFormatting.GRAY));
            if ("busy".equals(rule.status()) && rule.enabled()) {
                lines.add(Component.translatable("scc.gui.rules.status.busy").withStyle(ChatFormatting.YELLOW));
            }
            if (rule.total() > 0L) {
                lines.add(Component.translatable("scc.gui.rules.total", SccGui.num(rule.total()))
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            lines.add(Component.translatable("scc.gui.rules.jobs", rule.maxJobs())
                    .withStyle(ChatFormatting.DARK_GRAY));
            lines.add(Component.translatable("scc.gui.rules.edit.tip").withStyle(ChatFormatting.DARK_GRAY));
            tip = lines;
        }
        SccGui.verticalScrollbar(graphics, x + width - 3, y, visible * ROW, rules.size(), 1, visible, scroll);
    }

    private static String[] stateLine(StandingOrders.Rule rule, long gameTime) {
        String status = rule.status();
        if (!rule.enabled()) {
            return new String[]{Component.translatable("scc.gui.rules.status.off").getString(), "muted"};
        }
        if ("ok".equals(status) || (("idle".equals(status) || "busy".equals(status) || status.isEmpty())
                && rule.lastTime() >= 0L)) {
            StackKey item = StackKey.decode(rule.lastItem());
            String name = item == null ? "?" : item.display().getHoverName().getString();
            String ago = rule.lastTime() < 0L ? "-" : ControllerPowerPanel.duration(Math.max(0L, gameTime - rule.lastTime()));
            return new String[]{Component.translatable("scc.gui.rules.last",
                    SccGui.shortNumber(rule.lastCount()), name, ago).getString(), "good"};
        }
        String colour = switch (status) {
            case "waiting", "busy", "idle", "" -> "warn";
            case "noplanner", "nocraft", "noinput", "loop", "nooutput", "rejected",
                 "noterminal", "offline", "noanswer" -> "bad";
            default -> "muted";
        };
        String key = "scc.gui.rules.status." + (status.isEmpty() ? "idle" : status);
        return new String[]{Component.translatable(key).getString(), colour};
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (editor.editing()) return editor.click(mouseX, mouseY, button);
        for (RowHit hit : rowHits) {
            if (mouseY < hit.y() || mouseY >= hit.y() + ROW - 2) continue;
            if (ControllerPanelSupport.over(mouseX, mouseY, hit.toggleX(), hit.y() + 2, 16, 16)) {
                SccButton.clickSound();
                send("rule:!" + hit.id());
                return true;
            }
            if (ControllerPanelSupport.over(mouseX, mouseY, hit.deleteX(), hit.y() + 2, 16, 16)) {
                SccButton.clickSound();
                send("rule:-" + hit.id());
                return true;
            }
            CalculatorControllerBlockEntity controller = state.controller();
            List<StandingOrders.Rule> rules = controller == null ? List.of() : controller.orders().rules();
            for (StandingOrders.Rule rule : rules) {
                if (rule.id().equals(hit.id())) {
                    SccButton.clickSound();
                    startEdit(rule);
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double delta) {
        if (editor.editing()) return false;
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return editor.key(keyCode, scanCode, modifiers);
    }

    @Override
    public List<Component> tooltip() {
        return tip == null ? List.of() : tip;
    }

    private void send(String operation) {
        ControllerPanelSupport.send(state.menu().pos(), operation);
    }

    static void tagMark(GuiGraphics graphics, int x, int y) {
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 232.0F);
        graphics.fill(x + 8, y + 8, x + 16, y + 16, SccGui.ITEM_SHADE);
        graphics.drawString(Minecraft.getInstance().font, "#", x + 10, y + 9, SccGui.ACCENT, false);
        graphics.pose().popPose();
    }

    @Nullable
    static ItemStack iconFor(@Nullable String entry) {
        if (entry == null) return ItemStack.EMPTY;
        Item item = ItemFilter.iconOf(entry);
        if (item != null) return new ItemStack(item);
        String tag = ItemFilter.tagOf(entry);
        if (tag == null) return ItemStack.EMPTY;
        return PATTERN_ICONS.computeIfAbsent(tag, key -> {
            ItemFilter filter = new ItemFilter();
            filter.set(0, "t:" + key);
            for (Item candidate : BuiltInRegistries.ITEM) {
                ItemStack stack = new ItemStack(candidate);
                if (!stack.isEmpty() && filter.accepts(stack)) return stack;
            }
            return ItemStack.EMPTY;
        });
    }

    static ItemStack outputIcon(String output, ItemStack input) {
        if (output == null || output.isEmpty()) return ItemStack.EMPTY;
        if ("@smelt".equals(output)) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null && !input.isEmpty()) {
                Optional<net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.SmeltingRecipe>> recipe =
                        level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, new SingleRecipeInput(input), level);
                return recipe.map(holder -> holder.value().getResultItem(level.registryAccess()).copy())
                        .orElse(new ItemStack(Items.FURNACE));
            }
            return new ItemStack(Items.FURNACE);
        }
        Item item = output.startsWith("i:") ? ItemFilter.itemOf(output.substring(2)) : null;
        return item == null ? ItemStack.EMPTY : new ItemStack(item);
    }

    static String inputName(String encoded) {
        String tag = ItemFilter.tagOf(encoded);
        if (tag != null) return "#" + tag;
        Item item = ItemFilter.iconOf(encoded);
        return item == null ? "?" : new ItemStack(item).getHoverName().getString();
    }

    static String outputName(String encoded) {
        if ("@smelt".equals(encoded)) return Component.translatable("scc.gui.rules.smelt.short").getString();
        Item item = encoded != null && encoded.startsWith("i:") ? ItemFilter.itemOf(encoded.substring(2)) : null;
        return item == null ? "?" : new ItemStack(item).getHoverName().getString();
    }

    private record RowHit(int y, String id, int toggleX, int deleteX) { }
}
