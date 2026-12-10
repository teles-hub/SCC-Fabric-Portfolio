package de.scc.calculator.client.screen;

import com.mojang.datafixers.util.Either;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.OrderBookClient;
import de.scc.calculator.client.StockHistoryClient;
import net.fabricmc.fabric.api.client.rendering.v1.TooltipComponentCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Sparkline charts for watch/history tooltips, ported from SCC 1.6.5
 * {@code StockChart}.
 *
 * <p>NeoForge's {@code RegisterClientTooltipComponentFactoriesEvent} becomes
 * Fabric's {@link TooltipComponentCallback}; {@link #init} registers both
 * tooltip element records. Drawing, scaling, legend and text are unchanged.</p>
 */
public final class StockChart {
    private static final int TIP_W = 120;
    private static final int TIP_H = 26;
    private static final int HIST_W = 120;
    private static final int HIST_H = 22;
    private static boolean initialized;

    private StockChart() {
    }

    /** Registers the tooltip element factories. Call once from client init. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        TooltipComponentCallback.EVENT.register(component -> {
            if (component instanceof Chart chart) return new ClientChart(chart);
            if (component instanceof HistoryChart chart) return new ClientHistoryChart(chart);
            return null;
        });
    }

    public static int colorOf(OrderBookClient.Watch watch) {
        if (watch.low()) return SccGui.BAD;
        return watch.stalled() ? SccGui.WARN : SccGui.ACCENT;
    }

    public static void draw(GuiGraphics graphics, int x, int y, int width, int height,
                            long[] values, long threshold, int color) {
        graphics.fill(x, y, x + width, y + height, SccGui.INSET_BG);
        SccGui.outline(graphics, x, y, width, height, SccGui.BORDER);
        if (values == null || values.length == 0) return;
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        for (long value : values) {
            if (value == Long.MIN_VALUE) continue;
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        if (min == Long.MAX_VALUE) return;
        if (threshold > 0L) {
            min = Math.min(min, threshold);
            max = Math.max(max, threshold);
        }
        long span = Math.max(1L, max - min);
        long base = Math.max(0L, min - span / 4L);
        span = Math.max(1L, max - base);
        int left = x + 1;
        int innerWidth = width - 2;
        int top = y + 1;
        int innerHeight = height - 2;
        int points = values.length;
        int fillColor = color & 0xFFFFFF | 0x80000000;

        for (int index = 0; index < points; index++) {
            long value = values[index];
            if (value == Long.MIN_VALUE) continue;
            int columnX = left + index * innerWidth / points;
            int columnRight = Math.max(columnX + 1, left + (index + 1) * innerWidth / points);
            int columnHeight = (int) Math.round((double) (value - base) * (innerHeight - 1) / span) + 1;
            columnHeight = Math.max(1, Math.min(innerHeight, columnHeight));
            int columnTop = top + innerHeight - columnHeight;
            graphics.fill(columnX, columnTop, columnRight, top + innerHeight, fillColor);
            graphics.fill(columnX, columnTop, columnRight, columnTop + 1, color);
        }

        if (threshold > 0L) {
            int thresholdY = top + innerHeight
                    - (int) Math.round((double) (threshold - base) * (innerHeight - 1) / span) - 1;
            thresholdY = Math.max(top, Math.min(top + innerHeight - 1, thresholdY));
            for (int lineX = left; lineX < left + innerWidth; lineX += 4) {
                graphics.fill(lineX, thresholdY, Math.min(lineX + 2, left + innerWidth),
                        thresholdY + 1, SccGui.BAD);
            }
        }
    }

    public static String rateText(long rate) {
        return rate < 0L ? "-" : "+" + SccGui.shortNumber(rate) + "/h";
    }

    public static Component stateText(OrderBookClient.Watch watch) {
        int ticksPerMinute = Math.max(1, OrderBookClient.ticksPerMinute());
        if (watch.low()) {
            return Component.translatable("scc.gui.watch.state.low", SccGui.shortNumber(watch.threshold()));
        }
        if (watch.stalled()) {
            long minutes = watch.sinceIn() < 0L ? 0L : watch.sinceIn() / ticksPerMinute;
            return Component.translatable("scc.gui.watch.state.stopped", minutes);
        }
        return watch.flowing()
                ? Component.translatable("scc.gui.watch.state.running")
                : Component.translatable("scc.gui.watch.state.idle");
    }

    public static void tooltip(GuiGraphics graphics, Font font, List<Component> lines, StackKey key,
                               int mouseX, int mouseY) {
        OrderBookClient.Watch watch = OrderBookClient.watch(key);
        if (watch == null && !lines.isEmpty()) {
            StockHistoryClient.History history = StockHistoryClient.get(key);
            if (history != null) {
                historyTooltip(graphics, font, lines, history, mouseX, mouseY);
                return;
            }
        }
        if (watch != null && !lines.isEmpty()) {
            int width = Math.max(120, Math.min(200, graphics.guiWidth() / 2 - 16));
            List<Either<FormattedText, TooltipComponent>> elements = new ArrayList<>();
            for (int index = 0; index < lines.size(); index++) {
                List<FormattedText> split =
                        font.getSplitter().splitLines(lines.get(index), width, Style.EMPTY);
                if (split.isEmpty()) {
                    elements.add(Either.left(FormattedText.EMPTY));
                } else {
                    for (FormattedText text : split) elements.add(Either.left(text));
                }
                if (index == 0) {
                    MutableComponent rateLine = Component
                            .translatable("scc.gui.watch.tip", rateText(watch.ratePerHour()), stateText(watch))
                            .withStyle(!watch.stalled() && !watch.low()
                                    ? ChatFormatting.AQUA : ChatFormatting.GOLD);
                    elements.add(Either.left(rateLine));
                    elements.add(Either.right(new Chart(watch.fine(), watch.threshold(), colorOf(watch))));
                }
            }
            renderElements(graphics, font, elements, mouseX, mouseY);
        } else {
            SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
        }
    }

    public static String signedRate(long rate) {
        return rate == 0L ? "±0/h" : (rate > 0L ? "+" : "-") + compact(Math.abs(rate)) + "/h";
    }

    static String compact(long value) {
        if (value < 1000L) return String.valueOf(value);
        String[] suffixes = new String[]{"K", "M", "B"};
        double scaled = value;
        int suffix;
        for (suffix = -1; scaled >= 1000.0 && suffix < 2; suffix++) {
            scaled /= 1000.0;
        }
        if (scaled < 10.0) {
            long tenths = (long) Math.floor(scaled * 10.0);
            return tenths % 10L == 0L
                    ? tenths / 10L + suffixes[suffix]
                    : tenths / 10L + "." + tenths % 10L + suffixes[suffix];
        }
        return (long) Math.floor(scaled) + suffixes[suffix];
    }

    static int trendColor(long rate) {
        if (rate != Long.MIN_VALUE && rate != 0L) return rate > 0L ? SccGui.GOOD : SccGui.BAD;
        return SccGui.ACCENT;
    }

    private static int known(long[] values) {
        int count = 0;
        for (long value : values) {
            if (value != Long.MIN_VALUE) count++;
        }
        return count;
    }

    static void historyTooltip(GuiGraphics graphics, Font font, List<Component> lines,
                               StockHistoryClient.History history, int mouseX, int mouseY) {
        boolean hasCoarse = known(history.coarse()) > 4;
        boolean useCoarse = hasCoarse != Screen.hasShiftDown();
        long[] values = useCoarse ? history.coarse() : history.fine();
        long[] withCurrent = Arrays.copyOf(values, values.length + 1);
        withCurrent[values.length] = history.count();
        long span = (long) history.sampleTicks() * values.length * (useCoarse ? 6 : 1);
        String left = "-" + hoursText(span);
        int color = trendColor(history.rate());
        MutableComponent rateLine = history.rate() == Long.MIN_VALUE
                ? Component.translatable("scc.gui.history.measuring").withStyle(ChatFormatting.GRAY)
                : Component.translatable("scc.gui.history.rate", signedRate(history.rate()))
                        .withStyle(history.rate() > 0L ? ChatFormatting.GREEN
                                : (history.rate() < 0L ? ChatFormatting.RED : ChatFormatting.AQUA));
        int width = Math.max(120, Math.min(200, graphics.guiWidth() / 2 - 16));
        List<Either<FormattedText, TooltipComponent>> elements = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            List<FormattedText> split = font.getSplitter().splitLines(lines.get(index), width, Style.EMPTY);
            if (split.isEmpty()) {
                elements.add(Either.left(FormattedText.EMPTY));
            } else {
                for (FormattedText text : split) elements.add(Either.left(text));
            }
            if (index == 0) {
                elements.add(Either.left(rateLine));
                elements.add(Either.right(new HistoryChart(withCurrent, left,
                        compact(Math.max(0L, history.count())), color)));
                elements.add(Either.left(Component
                        .translatable(useCoarse ? "scc.gui.history.shift2h" : "scc.gui.history.shift24h")
                        .withStyle(ChatFormatting.DARK_GRAY)));
            }
        }
        renderElements(graphics, font, elements, mouseX, mouseY);
    }

    /**
     * Vanilla 1.21.1 has no mixed text/tooltip-component overload (the original
     * used NeoForge's {@code renderComponentTooltipFromElements}). Text lines are
     * rebuilt as styled components and the single custom component is passed
     * through the vanilla tooltip pipeline.
     */
    private static void renderElements(GuiGraphics graphics, Font font,
                                       List<Either<FormattedText, TooltipComponent>> elements,
                                       int mouseX, int mouseY) {
        List<Component> lines = new ArrayList<>(elements.size());
        TooltipComponent component = null;
        for (Either<FormattedText, TooltipComponent> element : elements) {
            if (element.left().isPresent()) {
                lines.add(toComponent(element.left().get()));
            } else if (element.right().isPresent()) {
                component = element.right().get();
            }
        }
        graphics.renderTooltip(font, lines, Optional.ofNullable(component), mouseX, mouseY);
    }

    private static Component toComponent(FormattedText text) {
        MutableComponent result = Component.empty();
        text.visit((style, value) -> {
            if (!value.isEmpty()) {
                result.append(Component.literal(value).withStyle(style));
            }
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    static String hoursText(long ticks) {
        long minutes = Math.round(ticks / 1200.0);
        if (minutes >= 60L && minutes % 60L == 0L) return minutes / 60L + " h";
        return minutes >= 90L ? Math.round(minutes / 60.0) + " h" : Math.max(1L, minutes) + " min";
    }

    public record Chart(long[] values, long threshold, int color) implements TooltipComponent {
    }

    private record ClientChart(Chart chart) implements ClientTooltipComponent {
        @Override
        public int getHeight() { return 29; }

        @Override
        public int getWidth(Font font) { return TIP_W; }

        @Override
        public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
            StockChart.draw(graphics, x, y + 1, TIP_W, TIP_H, chart.values(), chart.threshold(), chart.color());
        }
    }

    private record ClientHistoryChart(HistoryChart chart) implements ClientTooltipComponent {
        @Override
        public int getHeight() { return 34; }

        @Override
        public int getWidth(Font font) { return HIST_W; }

        @Override
        public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
            StockChart.draw(graphics, x, y + 1, HIST_W, HIST_H, chart.values(), 0L, chart.color());
            int lineY = y + 1 + HIST_H;
            graphics.fill(x, lineY, x + HIST_W, lineY + 1, SccGui.MUTED);
            for (int step = 0; step <= 4; step++) {
                int tickX = x + Math.min(HIST_W - 1, step * HIST_W / 4);
                graphics.fill(tickX, lineY, tickX + 1, lineY + 2, SccGui.MUTED);
            }
            graphics.drawString(font, chart.left(), x, lineY + 3, SccGui.MUTED, false);
            graphics.drawString(font, chart.right(), x + HIST_W - font.width(chart.right()),
                    lineY + 3, chart.color(), false);
        }
    }

    public record HistoryChart(long[] values, String left, String right, int color) implements TooltipComponent {
    }
}
