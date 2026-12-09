package de.scc.calculator.client.screen;

import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.PowerLedger;
import de.scc.calculator.network.SccPower;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Power tab of the Calculator Controller, ported from SCC 1.6.5
 * {@code ControllerPowerPanel}.
 *
 * <p>The generation/consumption bars, 96-sample chart with hover tooltip, group
 * list with reorder arrows and scroll are unchanged. {@code SccPowerGrid} is
 * not part of this slice, so group/source colours come from
 * {@link ControllerPanelSupport} with the exact original values, and
 * {@code SccServerConfig.power} is read through {@link ControllerRegistry}.</p>
 */
final class ControllerPowerPanel implements ControllerScreenState.ControllerPanel {
    private static final int ROW = 11;
    private static final int CHART_H = 38;

    private final Font font;
    private final ControllerScreenState state;
    private final List<Arrow> arrows = new ArrayList<>();
    private int scroll;
    @Nullable private List<Component> tip;

    ControllerPowerPanel(Font font, ControllerScreenState state) {
        this.font = font;
        this.state = state;
    }

    static Component groupName(String id) {
        String key = "scc.power.group." + id;
        return I18n.exists(key) ? Component.translatable(key) : Component.literal(pretty(id));
    }

    static Component sourceName(String id) {
        if (id.startsWith("transfer#")) {
            return Component.literal(id.substring("transfer#".length()));
        }
        if (id.startsWith("transfer@")) {
            ResourceLocation location = ResourceLocation.tryParse(id.substring("transfer@".length()));
            Block block = location == null ? null : BuiltInRegistries.BLOCK.getOptional(location).orElse(null);
            if (block != null) return block.getName();
            return Component.literal(location == null ? id : pretty(location.getPath()));
        }
        String key = "scc.power.source." + id;
        return I18n.exists(key) ? Component.translatable(key) : Component.literal(pretty(id));
    }

    private static String pretty(String value) {
        StringBuilder result = new StringBuilder(value.length());
        boolean upper = true;
        for (char character : value.toCharArray()) {
            if (character == '_' || character == '-' || character == ':') {
                result.append(' ');
                upper = true;
            } else {
                result.append(upper ? Character.toUpperCase(character) : character);
                upper = false;
            }
        }
        return result.toString();
    }

    @Override
    public void render(GuiGraphics graphics, Font font, ControllerScreenState state,
                       int x, int y, int width, int height, int mouseX, int mouseY) {
        tip = null;
        arrows.clear();
        CalculatorControllerBlockEntity controller = state.controller();
        PowerLedger.View power = controller == null ? PowerLedger.View.EMPTY : controller.powerView();
        boolean enabled = ControllerRegistry.powerEnabled();
        long generation = power.generation();
        long consumption = power.consumption();
        String generationText = Component.translatable("scc.gui.power.gen", SccPower.format(generation)).getString();
        String consumptionText = Component.translatable("scc.gui.power.use", SccPower.format(consumption)).getString();
        SccGui.clipped(graphics, this.font, generationText, x, y,
                width - this.font.width(consumptionText) - 6, SccGui.GOOD);
        SccGui.rightAligned(graphics, this.font, consumptionText, x + width, y, SccGui.WARN);
        int line = y + 11;
        long scale = Math.max(1L, Math.max(generation, consumption));

        ArrayList<Component> sourceTip = new ArrayList<>();
        sourceTip.add(Component.translatable("scc.gui.power.gen.title").withStyle(ChatFormatting.GREEN));
        int barX = x;
        SccGui.inset(graphics, x, line, width, 6);
        for (Map.Entry<String, Long> source : power.sources().entrySet()) {
            int part = (int) Math.round((double) (width - 2) * source.getValue() / scale);
            int colour = ControllerPanelSupport.sourceColour(source.getKey());
            if (part > 0) graphics.fill(barX + 1, line + 1, Math.min(x + width - 1, barX + 1 + part), line + 5, colour);
            barX += part;
            sourceTip.add(Component.literal("■ ").withColor(colour & 0xFFFFFF)
                    .append(sourceName(source.getKey()).copy().withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("  " + SccPower.format(source.getValue()))
                            .withStyle(ChatFormatting.GRAY)));
        }
        if (power.sources().isEmpty()) {
            sourceTip.add(Component.translatable("scc.gui.power.gen.none").withStyle(ChatFormatting.GRAY));
        }
        sourceTip.add(Component.translatable("scc.gui.power.gen.tip").withStyle(ChatFormatting.DARK_GRAY));
        sourceTip.add(Component.translatable("scc.gui.power.gen.transfer").withStyle(ChatFormatting.DARK_GRAY));
        if (ControllerPanelSupport.over(mouseX, mouseY, x, y, width, 17)) tip = sourceTip;

        line += 7;
        ArrayList<Component> useTip = new ArrayList<>();
        useTip.add(Component.translatable("scc.gui.power.use.title").withStyle(ChatFormatting.GOLD));
        SccGui.inset(graphics, x, line, width, 6);
        barX = x;
        for (Map.Entry<String, long[]> group : sortedGroups(power)) {
            boolean shed = power.shed().contains(group.getKey());
            long draw = (shed ? 0L : group.getValue()[0]) + group.getValue()[1];
            if (draw <= 0L) continue;
            int part = (int) Math.round((double) (width - 2) * draw / scale);
            int colour = ControllerPanelSupport.groupColour(group.getKey());
            if (part > 0) graphics.fill(barX + 1, line + 1, Math.min(x + width - 1, barX + 1 + part), line + 5, colour);
            barX += part;
            useTip.add(Component.literal("■ ").withColor(colour & 0xFFFFFF)
                    .append(groupName(group.getKey()).copy().withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("  " + SccPower.format(draw)).withStyle(ChatFormatting.GRAY)));
        }
        if (ControllerPanelSupport.over(mouseX, mouseY, x, line, width, 7)) tip = useTip;

        line += 9;
        String status;
        int colour;
        if (!enabled) {
            status = Component.translatable("scc.gui.power.nopowermode").getString();
            colour = SccGui.MUTED;
        } else if (generation >= consumption) {
            status = Component.translatable("scc.gui.power.surplus", SccPower.format(generation - consumption)).getString();
            colour = SccGui.GOOD;
        } else {
            long deficit = consumption - generation;
            long stored = controller == null ? 0L : controller.totalStored();
            long seconds = deficit <= 0L ? 0L
                    : (stored > 92_233_720_368_547_758L ? 461_168_601_842_738_790L : stored * 100L / deficit);
            status = Component.translatable("scc.gui.power.deficit", SccPower.format(deficit), duration(seconds)).getString();
            colour = SccGui.BAD;
        }
        SccGui.fitted(graphics, this.font, status, x, line, width, colour);
        line += 11;
        if (!power.shed().isEmpty()) {
            SccGui.fitted(graphics, this.font,
                    Component.translatable("scc.gui.power.shedding", power.shed().size()).getString(),
                    x, line, width, SccGui.WARN);
            line += 11;
        } else if (!power.enabled()) {
            SccGui.fitted(graphics, this.font, Component.translatable("scc.gui.power.sheddingoff").getString(),
                    x, line, width, SccGui.MUTED);
            line += 11;
        }
        renderChart(graphics, power, x, line, width, CHART_H, mouseX, mouseY);
        line += 48;
        renderGroups(graphics, power, x, line, width, y + height - line, mouseX, mouseY);
    }

    private void renderChart(GuiGraphics graphics, PowerLedger.View power, int x, int y,
                             int width, int height, int mouseX, int mouseY) {
        SccGui.inset(graphics, x, y, width, height);
        long[] historyGeneration = power.histGen();
        long[] historyUse = power.histUse();
        int[] historyFill = power.histFill();
        int samples = Math.min(historyGeneration.length, Math.min(historyUse.length, historyFill.length));
        int chartX = x + 2;
        int chartWidth = width - 4;
        int chartY = y + 2;
        int chartHeight = height - 4;
        graphics.fill(chartX, chartY + chartHeight / 2, chartX + chartWidth, chartY + chartHeight / 2 + 1, 810967674);
        graphics.drawString(this.font, "-24h", x, y + height + 1, SccGui.MUTED, false);
        String now = Component.translatable("scc.gui.power.now").getString();
        graphics.drawString(this.font, now, x + width - this.font.width(now), y + height + 1, SccGui.MUTED, false);
        String middle = "-12h";
        graphics.drawString(this.font, middle, x + (width - this.font.width(middle)) / 2, y + height + 1,
                SccGui.MUTED, false);
        if (samples == 0) {
            SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.power.nohistory").getString(),
                    chartX + 2, chartY + chartHeight / 2 - 4, chartWidth - 4, SccGui.MUTED);
            return;
        }
        long peak = 1L;
        for (int index = 0; index < samples; index++) {
            peak = Math.max(peak, Math.max(historyGeneration[index], historyUse[index]));
        }
        int offset = PowerLedger.HISTORY - samples;
        int previousGen = -1;
        int previousUse = -1;
        int hovered = -1;
        for (int index = 0; index < samples; index++) {
            int slot = offset + index;
            int from = chartX + slot * chartWidth / PowerLedger.HISTORY;
            int to = chartX + (slot + 1) * chartWidth / PowerLedger.HISTORY;
            int fillHeight = (int) Math.min(chartHeight, (long) chartHeight * historyFill[index] / 1000L);
            graphics.fill(from, chartY + chartHeight - fillHeight, to, chartY + chartHeight, 809814176);
            int genY = chartY + chartHeight - 1 - (int) ((chartHeight - 1) * historyGeneration[index] / peak);
            int useY = chartY + chartHeight - 1 - (int) ((chartHeight - 1) * historyUse[index] / peak);
            if (previousGen >= 0) graphics.fill(from, Math.min(previousGen, genY), from + 1, Math.max(previousGen, genY) + 1, SccGui.GOOD);
            if (previousUse >= 0) graphics.fill(from, Math.min(previousUse, useY), from + 1, Math.max(previousUse, useY) + 1, SccGui.WARN);
            graphics.fill(from, genY, to, genY + 1, SccGui.GOOD);
            graphics.fill(from, useY, to, useY + 1, SccGui.WARN);
            previousGen = genY;
            previousUse = useY;
            if (mouseX >= from && mouseX < Math.max(to, from + 1) && mouseY >= y && mouseY < y + height) hovered = index;
        }
        if (hovered < 0) return;
        int slot = offset + hovered;
        int markerX = chartX + slot * chartWidth / PowerLedger.HISTORY;
        graphics.fill(markerX, chartY, markerX + 1, chartY + chartHeight, -2130706433);
        long ago = (samples - 1 - hovered) * 250L;
        ArrayList<Component> lines = new ArrayList<>(4);
        lines.add(Component.translatable("scc.gui.power.chart.ago", String.format(Locale.ROOT, "%.1f", ago / 1000.0)));
        lines.add(Component.translatable("scc.gui.power.gen", SccPower.format(historyGeneration[hovered])).withStyle(ChatFormatting.GREEN));
        lines.add(Component.translatable("scc.gui.power.use", SccPower.format(historyUse[hovered])).withStyle(ChatFormatting.GOLD));
        lines.add(Component.translatable("scc.gui.power.chart.fill", historyFill[hovered] / 10).withStyle(ChatFormatting.AQUA));
        tip = lines;
    }

    private static List<Map.Entry<String, long[]>> sortedGroups(PowerLedger.View power) {
        ArrayList<Map.Entry<String, long[]>> active = new ArrayList<>();
        ArrayList<Map.Entry<String, long[]>> idle = new ArrayList<>();
        for (String group : power.order()) {
            long[] values = power.groups().get(group);
            boolean busy = values != null && (values[2] > 0L || values[1] > 0L) || power.shed().contains(group);
            (busy ? active : idle).add(Map.entry(group, values == null ? new long[3] : values));
        }
        active.addAll(idle);
        ArrayList<Map.Entry<String, long[]>> rest = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : power.groups().entrySet()) {
            if (!power.order().contains(entry.getKey())) rest.add(entry);
        }
        rest.sort((left, right) -> Long.compare(
                right.getValue()[0] + right.getValue()[1], left.getValue()[0] + left.getValue()[1]));
        active.addAll(rest);
        return active;
    }

    private void renderGroups(GuiGraphics graphics, PowerLedger.View power, int x, int y,
                              int width, int height, int mouseX, int mouseY) {
        graphics.drawString(this.font, Component.translatable("scc.gui.power.groups").getString(),
                x, y, SccGui.TEXT, false);
        SccGui.rightAligned(graphics, this.font, Component.translatable("scc.gui.power.order").getString(),
                x + width, y, SccGui.MUTED);
        if (ControllerPanelSupport.over(mouseX, mouseY, x + width - 90, y, 90, 9)) {
            tip = List.of(Component.translatable("scc.gui.power.order"),
                    Component.translatable("scc.gui.power.order.tip").withStyle(ChatFormatting.GRAY));
        }
        int listY = y + 11;
        int visible = Math.max(1, (height - 11) / ROW);
        List<Map.Entry<String, long[]>> groups = sortedGroups(power);
        groups.removeIf(entry -> !power.order().contains(entry.getKey())
                && entry.getValue()[0] <= 0L && entry.getValue()[1] <= 0L);
        scroll = Math.max(0, Math.min(scroll, groups.size() - visible));
        for (int index = 0; index < visible && index + scroll < groups.size(); index++) {
            Map.Entry<String, long[]> entry = groups.get(index + scroll);
            String group = entry.getKey();
            long[] values = entry.getValue();
            int rowY = listY + index * ROW;
            boolean ordered = power.order().contains(group);
            boolean shed = power.shed().contains(group);
            if (ControllerPanelSupport.over(mouseX, mouseY, x, rowY - 1, width - 8, ROW)) {
                graphics.fill(x, rowY - 1, x + width - 8, rowY + ROW - 1, SccGui.ROW_HOVER);
            }
            graphics.fill(x + 1, rowY + 1, x + 7, rowY + 7, ControllerPanelSupport.groupColour(group));
            String label = (ordered ? power.order().indexOf(group) + 1 + ". " : "")
                    + groupName(group).getString() + (values[2] > 0L ? "  ×" + values[2] : "");
            String amount = shed ? Component.translatable("scc.gui.power.off").getString()
                    : SccPower.format(values[0] + values[1]);
            boolean idle = values[2] <= 0L && values[1] <= 0L;
            SccGui.clipped(graphics, this.font, label, x + 10, rowY,
                    width - 44 - this.font.width(amount), !shed && !idle ? SccGui.TEXT : SccGui.MUTED);
            SccGui.rightAligned(graphics, this.font, amount, x + width - 30, rowY,
                    shed ? SccGui.BAD : SccGui.MUTED);
            if (ordered) {
                int arrowX = x + width - 27;
                triangle(graphics, arrowX, rowY + 1, true,
                        ControllerPanelSupport.over(mouseX, mouseY, arrowX - 1, rowY - 1, 9, 11)
                                ? SccGui.ACCENT : SccGui.GLYPH);
                triangle(graphics, arrowX + 9, rowY + 1, false,
                        ControllerPanelSupport.over(mouseX, mouseY, arrowX + 8, rowY - 1, 9, 11)
                                ? SccGui.ACCENT : SccGui.GLYPH);
                arrows.add(new Arrow(arrowX - 1, rowY - 1, group, -1));
                arrows.add(new Arrow(arrowX + 8, rowY - 1, group, 1));
                if (ControllerPanelSupport.over(mouseX, mouseY, arrowX - 1, rowY - 1, 18, 11)) {
                    tip = List.of(Component.translatable(
                            ControllerPanelSupport.over(mouseX, mouseY, arrowX - 1, rowY - 1, 9, 11)
                                    ? "scc.gui.power.arrow.up.tip" : "scc.gui.power.arrow.down.tip"));
                }
            } else {
                graphics.fill(x + width - 20, rowY + 2, x + width - 15, rowY + 7, SccGui.GOOD);
            }
            if (ControllerPanelSupport.over(mouseX, mouseY, x, rowY - 1, width - 30, ROW)) {
                ArrayList<Component> lines = new ArrayList<>(5);
                lines.add(groupName(group));
                lines.add(Component.translatable("scc.gui.power.row.base",
                        SccPower.format(values[0]), values[2]).withStyle(ChatFormatting.GRAY));
                if (values[1] > 0L) {
                    lines.add(Component.translatable("scc.gui.power.row.draw",
                            SccPower.format(values[1])).withStyle(ChatFormatting.GRAY));
                }
                lines.add(Component.translatable(!ordered ? "scc.gui.power.row.core"
                                : shed ? "scc.gui.power.row.shed" : "scc.gui.power.row.sheddable")
                        .withStyle(shed ? ChatFormatting.RED : ChatFormatting.DARK_GRAY));
                tip = lines;
            }
        }
        SccGui.verticalScrollbar(graphics, x + width - 1, listY, visible * ROW,
                groups.size(), 1, visible, scroll);
    }

    private static void triangle(GuiGraphics graphics, int x, int y, boolean left, int color) {
        for (int step = 0; step < 4; step++) {
            int rowY = left ? y + 1 + step : y + 4 - step;
            graphics.fill(x + 3 - step, rowY, x + 4 + step, rowY + 1, color);
        }
    }

    static String duration(long ticks) {
        long seconds = ticks / 20L;
        if (seconds < 120L) return seconds + " s";
        return seconds < 7200L ? seconds / 60L + " min" : String.format(Locale.ROOT, "%.1f h", seconds / 3600.0);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (Arrow arrow : arrows) {
            if (!ControllerPanelSupport.over(mouseX, mouseY, arrow.x(), arrow.y(), 9, 11)) continue;
            SccButton.clickSound();
            send("power:" + (arrow.delta() < 0 ? "up:" : "down:") + arrow.group());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double delta) {
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }

    @Override
    public List<Component> tooltip() {
        return tip == null ? List.of() : tip;
    }

    private void send(String operation) {
        ControllerPanelSupport.send(state.menu().pos(), operation);
    }

    private record Arrow(int x, int y, String group, int delta) { }
}
