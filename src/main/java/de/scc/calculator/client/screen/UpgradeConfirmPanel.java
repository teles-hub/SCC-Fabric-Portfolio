package de.scc.calculator.client.screen;

import de.scc.calculator.network.NetworkUpgrade;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.TierUpgrades;
import de.scc.calculator.network.UpgradeResult;
import de.scc.calculator.network.payload.ControllerUpgradePayload;
import de.scc.calculator.network.payload.UpgradePreviewPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Confirmation panel for a network tier upgrade, adapted from the original
 * {@code UpgradeConfirmPanel}. It shows the stone rows with a per-tier budget,
 * the live job progress, the last result, and opens the priority panel for
 * group ordering.
 */
final class UpgradeConfirmPanel {
    interface Host {
        void requestUpgradePreview(SccTier tier);
        void startUpgrade(SccTier tier, String budget, String priority);
        void stopUpgrade();
        void closeUpgrade();
    }

    private static final int WIDTH = 250;
    private static final long MAX_BUDGET = 1_000_000L;

    private final Host host;
    private final Map<NetworkUpgrade.Group, int[]> counts = new EnumMap<>(NetworkUpgrade.Group.class);
    private final List<NetworkUpgrade.Group> order = new ArrayList<>(NetworkUpgrade.Group.defaults());
    private final Set<NetworkUpgrade.Group> off = new LinkedHashSet<>();
    private final List<Row> rows = new ArrayList<>();

    private net.minecraft.core.BlockPos pos;
    private SccTier target = SccTier.RED_DWARF;
    private int blocks;
    private boolean terminal;
    private String priority = "";
    private long[] budget = new long[SccTier.values().length];
    private boolean active;
    private int done;
    private int total;
    private int reached;
    private String result = "";

    private int x;
    private int y;
    private int height;
    private boolean priorityMode;
    private UpgradePriorityPanel priorityPanel;

    UpgradeConfirmPanel(Host host) {
        this.host = host;
    }

    void accept(UpgradePreviewPayload payload) {
        pos = payload.pos();
        SccTier newTarget = SccTier.byId(payload.tier());
        if (newTarget != null) target = newTarget;
        blocks = payload.blocks();
        terminal = payload.terminal();
        priority = payload.priority();
        active = payload.active();
        done = payload.done();
        total = payload.total();
        reached = payload.reached();
        result = payload.result();
        rows.clear();
        for (String line : payload.rows().split("\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length < 3) continue;
            ResourceLocation id = ResourceLocation.tryParse(parts[0]);
            Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) continue;
            SccTier stone = tierOf(item);
            if (stone == null) continue;
            rows.add(new Row(new ItemStack(item), stone, number(parts[1]), number(parts[2]),
                    parts.length > 3 ? number(parts[3]) : 0L));
        }
        readBudget(payload.budget());
        counts.clear();
        for (String line : payload.groups().split("\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\t", -1);
            NetworkUpgrade.Group group = NetworkUpgrade.Group.byId(parts[0]);
            if (group == null) continue;
            int[] row = new int[SccTier.values().length];
            if (parts.length > 2) {
                for (String entry : parts[2].split(";")) {
                    int separator = entry.indexOf('=');
                    if (separator <= 0) continue;
                    SccTier tier = SccTier.byId(entry.substring(0, separator));
                    if (tier == null) continue;
                    row[tier.ordinal()] = (int) number(entry.substring(separator + 1));
                }
            }
            counts.put(group, row);
        }
        Set<NetworkUpgrade.Group> ignored = new LinkedHashSet<>();
        List<NetworkUpgrade.Group> parsed = NetworkUpgrade.parseOrder(priority, ignored);
        if (!priority.isEmpty() && !active) {
            order.clear();
            order.addAll(parsed);
            off.clear();
            off.addAll(ignored);
        }
        if (priorityPanel != null) priorityPanel.layout(WIDTH, height, x, y, WIDTH, height);
    }

    /** Shows the running job's budget, or seeds every stone tier with what the plan needs. */
    private void readBudget(String encoded) {
        budget = new long[SccTier.values().length];
        if (active && !encoded.isEmpty()) {
            long[] parsed = ControllerUpgradePayload.parseBudget(encoded);
            System.arraycopy(parsed, 0, budget, 0, Math.min(parsed.length, budget.length));
            return;
        }
        for (Row row : rows) budget[row.tier().ordinal()] = Math.min(MAX_BUDGET, row.needed());
    }

    private static SccTier tierOf(Item item) {
        for (SccTier tier : SccTier.values()) if (TierUpgrades.stepStone(tier) == item) return tier;
        return null;
    }

    /** Blocks that the current order, selection and budget can actually upgrade. */
    private int effectiveBlocks() {
        if (counts.isEmpty()) return 0;
        List<NetworkUpgrade.Group> activeOrder = new ArrayList<>(order);
        activeOrder.removeIf(off::contains);
        return NetworkUpgrade.total(NetworkUpgrade.allot(counts, activeOrder, target, budget.clone()));
    }

    private static long number(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    void layout(int screenWidth, int screenHeight) {
        height = 104 + rows.size() * 14 + (active ? 14 : 0) + (result.isEmpty() ? 0 : 10)
                + (!active && !rows.isEmpty() ? 10 : 0);
        x = Math.max(4, (screenWidth - WIDTH) / 2);
        y = Math.max(4, (screenHeight - height) / 2);
        if (priorityPanel != null) priorityPanel.layout(WIDTH, height, x, y, WIDTH, height);
    }

    boolean contains(double mouseX, double mouseY) {
        return mouseX >= x && mouseX < x + WIDTH && mouseY >= y && mouseY < y + height;
    }

    boolean isPriorityMode() {
        return priorityMode;
    }

    UpgradePriorityPanel priorityPanel() {
        if (priorityPanel == null) {
            priorityPanel = new UpgradePriorityPanel(new UpgradePriorityPanel.Host() {
                @Override public List<NetworkUpgrade.Group> order() { return order; }
                @Override public Set<NetworkUpgrade.Group> off() { return off; }
                @Override public Map<NetworkUpgrade.Group, int[]> counts() { return counts; }
                @Override public SccTier target() { return target; }
                @Override public int blocks() { return blocks; }
                @Override public long[] budget() { return UpgradeConfirmPanel.this.budget.clone(); }
                @Override public void changed() { }
                @Override public void closePriority() { priorityMode = false; }
            });
        }
        return priorityPanel;
    }

    void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (priorityMode) {
            priorityPanel().layout(WIDTH, height, x, y, WIDTH, height);
            priorityPanel().render(graphics, font, mouseX, mouseY);
            return;
        }
        SccGui.panel(graphics, x, y, WIDTH, height, SccGui.BG);
        SccGui.header(graphics, x + 1, y + 1, WIDTH - 2, 14);
        SccGui.clipped(graphics, font, Component.translatable("scc.gui.upgrade.confirm.title",
                        Component.translatable("scc.tier." + target.id())).getString(),
                x + 6, y + 4, WIDTH - 12, SccGui.ACCENT);

        int arrowY = y + 20;
        arrow(graphics, x + 8, arrowY, true, over(mouseX, mouseY, x + 7, arrowY - 2, 10, 12));
        SccGui.clipped(graphics, font,
                Component.translatable("scc.tier." + target.id()).getString(),
                x + 22, arrowY, 100, SccGui.TEXT);
        arrow(graphics, x + 120, arrowY, false, over(mouseX, mouseY, x + 119, arrowY - 2, 10, 12));
        long stones = 0L;
        for (Row row : rows) stones += row.needed();
        int effective = effectiveBlocks();
        SccGui.clipped(graphics, font,
                effective < blocks
                        ? Component.translatable("scc.gui.upgrade.confirm.max", effective, blocks).getString()
                        : Component.translatable("scc.gui.upgrade.confirm.summary", blocks, stones).getString(),
                x + 140, arrowY, WIDTH - 148, effective < blocks ? SccGui.WARN : SccGui.MUTED);
        if (!terminal) {
            SccGui.clipped(graphics, font,
                    Component.translatable("scc.msg.module.noterminal", "?").getString(),
                    x + 8, y + 32, WIDTH - 16, SccGui.BAD);
        }

        int rowY = y + 36;
        for (Row row : rows) {
            int tier = row.tier().ordinal();
            SccGui.slot(graphics, x + 8, rowY - 2);
            graphics.renderItem(row.stack(), x + 9, rowY - 1);
            SccGui.clipped(graphics, font, row.stack().getHoverName().getString(),
                    x + 28, rowY, 76, SccGui.TEXT);
            int color = row.stored() >= row.needed() ? SccGui.GOOD : SccGui.WARN;
            SccGui.clipped(graphics, font, row.stored() + " / " + row.needed(),
                    x + 104, rowY, 62, color);
            if (active) {
                SccGui.rightAligned(graphics, font, SccGui.shortNumber(budget[tier]),
                        x + 228, rowY, SccGui.MUTED);
            } else {
                step(graphics, font, x + 170, rowY - 1, "-",
                        over(mouseX, mouseY, x + 170, rowY - 1, 10, 10), budget[tier] > 0);
                SccGui.rightAligned(graphics, font, SccGui.shortNumber(budget[tier]), x + 216, rowY,
                        budget[tier] >= row.needed() ? SccGui.GOOD
                                : budget[tier] > 0 ? SccGui.WARN : SccGui.BAD);
                step(graphics, font, x + 218, rowY - 1, "+",
                        over(mouseX, mouseY, x + 218, rowY - 1, 10, 10), budget[tier] < MAX_BUDGET);
            }
            rowY += 14;
        }

        if (active) {
            int progress = total <= 0 ? 0 : Math.min(100, done * 100 / total);
            graphics.fill(x + 8, rowY, x + WIDTH - 8, rowY + 5, SccGui.BAR_BG);
            graphics.fill(x + 8, rowY, x + 8 + (WIDTH - 16) * progress / 100, rowY + 5, SccGui.BAR_FILL);
            SccGui.clipped(graphics, font, progress + "%  " + done + "/" + total,
                    x + 8, rowY + 7, WIDTH - 16, SccGui.MUTED);
            rowY += 14;
        }
        if (!result.isEmpty()) {
            SccGui.clipped(graphics, font, UpgradeResult.brief(result).getString(),
                    x + 8, rowY + 1, WIDTH - 16,
                    UpgradeResult.DONE.equals(UpgradeResult.kind(result)) ? SccGui.GOOD : SccGui.WARN);
            rowY += 10;
        }
        if (!active && !rows.isEmpty()) {
            SccGui.clipped(graphics, font,
                    Component.translatable("scc.gui.upgrade.confirm.budget").getString(),
                    x + 8, rowY + 1, WIDTH - 16, SccGui.MUTED);
        }

        int buttonY = y + height - 20;
        button(graphics, font, x + 8, buttonY, 64,
                Component.translatable("scc.gui.upgrade.priority.button").getString(),
                over(mouseX, mouseY, x + 8, buttonY, 64, 15), !counts.isEmpty());
        button(graphics, font, x + WIDTH - 140, buttonY, 60,
                Component.translatable("gui.cancel").getString(),
                over(mouseX, mouseY, x + WIDTH - 140, buttonY, 60, 15), true);
        if (active) {
            button(graphics, font, x + WIDTH - 72, buttonY, 64,
                    Component.translatable("scc.gui.controller.upgrade.stop").getString(),
                    over(mouseX, mouseY, x + WIDTH - 72, buttonY, 64, 15), true);
        } else {
            button(graphics, font, x + WIDTH - 72, buttonY, 64,
                    Component.translatable("scc.gui.upgrade.confirm.start").getString(),
                    over(mouseX, mouseY, x + WIDTH - 72, buttonY, 64, 15),
                    blocks > 0 && effective > 0);
        }
    }

    private static void step(GuiGraphics graphics, Font font, int x, int y, String label,
                             boolean hovered, boolean enabled) {
        SccUiTheme.button(graphics, x, y, 10, 10, hovered && enabled);
        int color = enabled ? SccUiTheme.TEXT : SccUiTheme.MUTED;
        graphics.drawString(font, label, x + (10 - font.width(label)) / 2, y + 1, color, false);
    }

    private static void button(GuiGraphics graphics, Font font, int x, int y, int width,
                               String label, boolean hovered, boolean enabled) {
        SccUiTheme.button(graphics, x, y, width, 15, hovered && enabled);
        int color = enabled ? SccUiTheme.TEXT : SccUiTheme.MUTED;
        SccUiTheme.clipped(graphics, font, label, x + 4, y + 3, width - 8, color);
    }

    private static void arrow(GuiGraphics graphics, int x, int y, boolean left, boolean hovered) {
        int color = hovered ? SccGui.ACCENT : SccGui.GLYPH;
        for (int row = 0; row < 4; row++) {
            int offset = left ? row : 3 - row;
            graphics.fill(x + offset, y + row, x + offset + 1, y + row + 1, color);
        }
    }

    boolean mouseClicked(double mouseX, double mouseY) {
        if (!contains(mouseX, mouseY)) return false;
        if (priorityMode) {
            priorityPanel().mouseClicked(mouseX, mouseY);
            return true;
        }
        if (over(mouseX, mouseY, x + 7, y + 18, 10, 12)) {
            SccTier previous = previousTarget();
            host.requestUpgradePreview(previous);
            return true;
        }
        if (over(mouseX, mouseY, x + 119, y + 18, 10, 12)) {
            SccTier next = nextTarget();
            host.requestUpgradePreview(next);
            return true;
        }
        int rowY = y + 36;
        for (Row row : rows) {
            int tier = row.tier().ordinal();
            if (!active && over(mouseX, mouseY, x + 170, rowY - 1, 10, 10)) {
                budget[tier] = Math.max(0L, budget[tier] - 1L);
                return true;
            }
            if (!active && over(mouseX, mouseY, x + 218, rowY - 1, 10, 10)) {
                budget[tier] = Math.min(MAX_BUDGET, budget[tier] + 1L);
                return true;
            }
            rowY += 14;
        }
        int buttonY = y + height - 20;
        if (over(mouseX, mouseY, x + 8, buttonY, 64, 15) && !counts.isEmpty()) {
            priorityMode = true;
            return true;
        }
        if (over(mouseX, mouseY, x + WIDTH - 140, buttonY, 60, 15)) {
            host.closeUpgrade();
            return true;
        }
        if (over(mouseX, mouseY, x + WIDTH - 72, buttonY, 64, 15)) {
            if (active) host.stopUpgrade();
            else if (blocks > 0 && effectiveBlocks() > 0)
                host.startUpgrade(target, ControllerUpgradePayload.writeBudget(budget),
                        NetworkUpgrade.writeOrder(order, off));
            return true;
        }
        return true;
    }

    boolean mouseScrolled(double delta) {
        if (priorityMode) {
            priorityPanel().mouseScrolled(delta);
            return true;
        }
        return false;
    }

    private SccTier nextTarget() {
        SccTier[] tiers = SccTier.values();
        int index = target.ordinal();
        do {
            index = (index + 1) % tiers.length;
        } while (tiers[index] == SccTier.BASIC);
        return tiers[index];
    }

    private SccTier previousTarget() {
        SccTier[] tiers = SccTier.values();
        int index = target.ordinal();
        do {
            index = (index + tiers.length - 1) % tiers.length;
        } while (tiers[index] == SccTier.BASIC);
        return tiers[index];
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private record Row(ItemStack stack, SccTier tier, long needed, long stored, long free) { }
}
