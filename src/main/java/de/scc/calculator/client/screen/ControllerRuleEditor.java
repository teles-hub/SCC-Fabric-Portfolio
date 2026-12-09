package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.StandingOrders;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Rule editor of {@link ControllerRulesPanel}, split from it to keep both
 * files under 500 lines. Ported from the editor half of SCC 1.6.5
 * {@code ControllerRulesPanel}.
 */
final class ControllerRuleEditor {
    private final Font font;
    private final ControllerScreenState state;
    private final SearchBox input;
    private final List<SccButton> buttons = new ArrayList<>();
    @Nullable private Draft draft;
    private int inSlotX;
    private int inSlotY;
    private int outSlotX;
    private int outSlotY;
    private int inputX;
    private int inputY;
    private int inputWidth = 100;
    private int inputHeight = 12;

    ControllerRuleEditor(Font font, ControllerScreenState state) {
        this.font = font;
        this.state = state;
        this.input = new SearchBox(font, 0, 0, 100, 12,
                Component.translatable("scc.gui.connector.filter.pattern"));
        this.input.setMaxLength(200);
        this.input.visible = false;
    }

    boolean editing() { return draft != null; }

    List<SccButton> buttons() { return buttons; }

    void startNew() {
        draft = new Draft();
        input.setValue("");
        input.visible = true;
        input.setFocused(true);
    }

    void startEdit(StandingOrders.Rule rule) {
        Draft next = new Draft();
        next.id = rule.id();
        next.output = rule.output();
        next.mode = rule.mode();
        next.threshold = rule.threshold();
        next.maxJobs = rule.maxJobs();
        draft = next;
        input.setValue(toText(rule.input()));
        input.visible = true;
        input.setFocused(false);
    }

    void close() {
        draft = null;
        input.visible = false;
        input.setFocused(false);
    }

    static String toText(@Nullable String encoded) {
        if (encoded == null) return "";
        if (encoded.startsWith("i:")) return encoded.substring(2);
        if (encoded.startsWith("t:")) {
            String tag = ItemFilter.tagOf(encoded);
            return tag == null ? "" : "#" + tag;
        }
        return encoded;
    }

    @Nullable
    static String toEntry(@Nullable String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return null;
        if (value.startsWith("#")) value = value.substring(1);
        net.minecraft.world.item.Item item = value.indexOf('*') < 0 && !(raw != null && raw.trim().startsWith("#"))
                ? ItemFilter.itemOf(value) : null;
        return item != null ? ItemFilter.itemEntry(item) : ItemFilter.tagEntry(value, null);
    }

    @Nullable
    List<Component> render(GuiGraphics graphics, @Nullable CalculatorControllerBlockEntity controller,
                           int x, int y, int width, int height, int mouseX, int mouseY) {
        Draft draft = this.draft;
        if (draft == null) return null;
        List<Component> tip = null;
        buttons.clear();
        graphics.drawString(this.font, Component.translatable(draft.id == null
                        ? "scc.gui.rules.new" : "scc.gui.rules.editing").getString(),
                x, y, SccGui.ACCENT, false);
        int line = y + 12;
        graphics.drawString(this.font, Component.translatable("scc.gui.rules.input").getString(),
                x, line + 5, SccGui.TEXT, false);
        int labelWidth = 44;
        inSlotX = x + labelWidth;
        inSlotY = line;
        SccGui.slot(graphics, inSlotX, inSlotY);
        String entry = toEntry(input.getValue());
        ItemStack icon = ControllerRulesPanel.iconFor(entry);
        if (icon != null && !icon.isEmpty()) graphics.renderItem(icon, inSlotX + 1, inSlotY + 1);
        if (ItemFilter.tagOf(entry) != null) ControllerRulesPanel.tagMark(graphics, inSlotX + 1, inSlotY + 1);

        int inputX = inSlotX + 22;
        input.setX(inputX);
        input.setY(line + 3);
        input.setWidth(x + width - inputX);
        input.setHeight(12);
        this.inputX = inputX;
        this.inputY = line + 3;
        this.inputWidth = x + width - inputX;
        this.inputHeight = 12;
        input.renderInto(graphics, this.font, inputX, line + 3, x + width - inputX, 12,
                Component.translatable("scc.gui.connector.filter.pattern").getString());
        if (ControllerPanelSupport.over(mouseX, mouseY, inSlotX, inSlotY, 18, 18)
                || input.getValue().isEmpty()
                && ControllerPanelSupport.over(mouseX, mouseY, inputX, line + 3, x + width - inputX, 12)) {
            tip = List.of(Component.translatable("scc.gui.rules.input"),
                    Component.translatable("scc.gui.rules.input.tip").withStyle(ChatFormatting.GRAY));
        }

        line += 22;
        graphics.drawString(this.font, Component.translatable("scc.gui.rules.when").getString(),
                x, line + 3, SccGui.TEXT, false);
        int half = (width - labelWidth - 2) / 2;
        SccButton inflow = new SccButton(Component.translatable("scc.gui.rules.mode.inflow").getString(),
                () -> draft.mode = 0).bounds(x + labelWidth, line, half, 13);
        inflow.tabStyle = true;
        inflow.selected = draft.mode == 0;
        inflow.tooltip = Component.translatable("scc.gui.rules.mode.inflow.tip").getString();
        SccButton overflow = new SccButton(Component.translatable("scc.gui.rules.mode.overflow").getString(),
                () -> draft.mode = 1).bounds(x + labelWidth + half + 2, line, half, 13);
        overflow.tabStyle = true;
        overflow.selected = draft.mode == 1;
        overflow.tooltip = Component.translatable("scc.gui.rules.mode.overflow.tip").getString();
        buttons.add(inflow);
        buttons.add(overflow);
        line += 16;
        if (draft.mode == 1) {
            graphics.drawString(this.font, Component.translatable("scc.gui.rules.threshold",
                    SccGui.num(draft.threshold)).getString(), x + labelWidth, line + 3, SccGui.TEXT, false);
            addStepper(x + width - 30, line,
                    delta -> draft.threshold = Math.max(0L, Math.min(1_000_000_000L, draft.threshold + delta)),
                    "scc.gui.rules.threshold.less", "scc.gui.rules.threshold.more",
                    "scc.gui.rules.threshold.tip", true);
            line += 16;
        }

        graphics.drawString(this.font, Component.translatable("scc.gui.rules.output").getString(),
                x, line + 5, SccGui.TEXT, false);
        outSlotX = x + labelWidth;
        outSlotY = line;
        SccGui.slot(graphics, outSlotX, outSlotY);
        boolean smelt = "@smelt".equals(draft.output);
        ItemStack output = ControllerRulesPanel.outputIcon(draft.output, icon == null ? ItemStack.EMPTY : icon);
        if (!output.isEmpty()) graphics.renderItem(output, outSlotX + 1, outSlotY + 1);
        if (ControllerPanelSupport.over(mouseX, mouseY, outSlotX, outSlotY, 18, 18)) {
            tip = List.of(Component.translatable("scc.gui.rules.output"),
                    Component.translatable("scc.gui.rules.output.tip").withStyle(ChatFormatting.GRAY));
        }
        SccButton smeltButton = new SccButton(Component.translatable("scc.gui.rules.smelt").getString(),
                () -> draft.output = "@smelt".equals(draft.output) ? "" : "@smelt")
                .bounds(outSlotX + 22, line + 1, width - labelWidth - 22, 16);
        ControllerPanelSupport.toggle(smeltButton, smelt, Component.translatable("scc.gui.rules.smelt"),
                Component.translatable("scc.gui.rules.smelt.tip"));
        buttons.add(smeltButton);
        line += 22;
        graphics.drawString(this.font, Component.translatable("scc.gui.rules.maxjobs",
                draft.maxJobs).getString(), x, line + 3, SccGui.TEXT, false);
        addStepper(x + width - 30, line,
                delta -> draft.maxJobs = Math.max(1, Math.min(8, draft.maxJobs + (int) Math.signum(delta))),
                "scc.gui.rules.maxjobs.less", "scc.gui.rules.maxjobs.more",
                "scc.gui.rules.maxjobs.tip", false);
        line += 18;
        SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.rules.priority"),
                x, line, width, 3, SccGui.MUTED);
        int buttonY = y + height - 16;
        if (draft.error != null) {
            SccGui.clipped(graphics, this.font, Component.translatable("scc.msg.rules." + draft.error).getString(),
                    x, buttonY - 11, width, SccGui.BAD);
        }
        SccButton save = ControllerPanelSupport.action(
                new SccButton(Component.translatable("scc.gui.rules.save").getString(), this::save)
                        .bounds(x, buttonY, width / 2 - 1, 16),
                "check", Component.translatable("scc.gui.rules.save"), null);
        SccButton cancel = ControllerPanelSupport.action(
                new SccButton(Component.translatable("scc.gui.rules.cancel").getString(), this::close)
                        .bounds(x + width / 2 + 1, buttonY, width / 2 - 1, 16),
                "close", Component.translatable("scc.gui.rules.cancel"), null);
        buttons.add(save);
        buttons.add(cancel);
        SccButton.renderAll(buttons, graphics, this.font, mouseX, mouseY);
        for (SccButton button : buttons) {
            if (!button.isOver(mouseX, mouseY)) continue;
            if (button.tipLines != null) tip = button.tipLines;
            else if (button.tooltip != null) tip = List.of(Component.literal(button.tooltip));
        }
        return tip;
    }

    private void addStepper(int x, int y, LongConsumer changed, String lessKey, String moreKey,
                            String tipKey, boolean hundreds) {
        MutableComponent help = Component.translatable(tipKey);
        buttons.add(ControllerPanelSupport.action(
                new SccButton("-", () -> changed.accept(-step(hundreds))), "minus",
                Component.translatable(lessKey), help).bounds(x, y, 14, 14));
        buttons.add(ControllerPanelSupport.action(
                new SccButton("+", () -> changed.accept(step(hundreds))), "plus",
                Component.translatable(moreKey), help).bounds(x + 16, y, 14, 14));
    }

    private static long step(boolean hundreds) {
        long base = Screen.hasControlDown() ? 64L : Screen.hasShiftDown() ? 8L : 1L;
        return hundreds ? base * 100L : base;
    }

    boolean click(double mouseX, double mouseY, int button) {
        if (draft == null) return false;
        for (SccButton widget : new ArrayList<>(buttons)) {
            if (widget.click(mouseX, mouseY)) return true;
        }
        if (ControllerPanelSupport.over(mouseX, mouseY, inputX, inputY, inputWidth, inputHeight)) {
            input.setFocused(true);
            input.mouseClicked(mouseX, mouseY, button);
            return true;
        }
        if (ControllerPanelSupport.over(mouseX, mouseY, inSlotX, inSlotY, 18, 18)) {
            if (button == 1) {
                input.setValue("");
            } else {
                ItemStack held = ControllerPanelSupport.heldItem();
                if (!held.isEmpty()) {
                    input.setValue(BuiltInRegistries.ITEM.getKey(held.getItem()).toString());
                }
            }
            return true;
        }
        if (ControllerPanelSupport.over(mouseX, mouseY, outSlotX, outSlotY, 18, 18)) {
            if (button == 1) {
                draft.output = "";
            } else {
                ItemStack held = ControllerPanelSupport.heldItem();
                if (!held.isEmpty()) draft.output = ItemFilter.itemEntry(held.getItem());
            }
            return true;
        }
        return false;
    }

    boolean key(int keyCode, int scanCode, int modifiers) {
        if (draft == null || !input.isFocused()) return false;
        if (keyCode == 257 || keyCode == 335 || keyCode == 256) {
            input.setFocused(false);
            return true;
        }
        return input.keyPressed(keyCode, scanCode, modifiers) || input.canConsumeInput();
    }

    private void save() {
        Draft draft = this.draft;
        if (draft == null) return;
        String entry = toEntry(input.getValue());
        if (entry == null) {
            draft.error = "input";
            return;
        }
        if (draft.output.isEmpty()) {
            draft.error = "output";
            return;
        }
        String body = entry + "\t" + draft.output + "\t" + draft.mode + "\t" + draft.threshold + "\t" + draft.maxJobs;
        ControllerPanelSupport.send(state.menu().pos(),
                "rule:" + (draft.id == null ? "+" : "=" + draft.id + "\t") + body);
        close();
    }

    static final class Draft {
        @Nullable String id;
        String output = "";
        int mode;
        long threshold = 1000L;
        int maxJobs = 2;
        @Nullable String error;
    }
}
