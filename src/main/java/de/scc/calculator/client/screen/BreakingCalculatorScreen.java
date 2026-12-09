package de.scc.calculator.client.screen;

import de.scc.calculator.network.BreakingCalculatorBlockEntity;
import de.scc.calculator.network.BreakingCalculatorMenu;
import de.scc.calculator.network.BreakingGrade;
import de.scc.calculator.network.BreakingOverdrive;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.payload.BreakingFilterPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Fabric Breaking Calculator screen. Layout, filter grid coordinates and
 * interactions follow SCC 1.6.5; the original SccContainerScreen chrome was
 * replaced by the port's SccUiTheme primitives.
 */
public final class BreakingCalculatorScreen extends AbstractContainerScreen<BreakingCalculatorMenu> {
    private static final int SLOTS = 27;
    private static final int FILTER_X = 8;
    private static final int FILTER_Y = 68;
    private static final int COLS = 9;
    private static final int ROWS = 3;
    private static final int CELL = 18;
    private static final int BUTTON = 16;

    private SccButton redstoneButton;
    private SccButton keepButton;
    private SccButton overdriveButton;

    public BreakingCalculatorScreen(BreakingCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 222;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Nullable
    private BreakingCalculatorBlockEntity calculator() {
        if (minecraft == null || minecraft.level == null) return null;
        return BreakingCalculatorBlockEntity.findAt(minecraft.level, menu.pos());
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private void setEntry(int slot, @Nullable String entry) {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator != null && (entry == null || breakable(entry))) calculator.setFilterEntry(slot, entry);
        ClientPlayNetworking.send(new BreakingFilterPayload(menu.pos(), slot, entry == null ? "" : entry));
    }

    private static boolean breakable(String entry) {
        if (ItemFilter.tagOf(entry) != null) return true;
        Item icon = ItemFilter.iconOf(entry);
        return icon != null && Block.byItem(icon) != Blocks.AIR;
    }

    /** Scrolls a filter entry through the tags of its icon, as the original screen does. */
    private void cycleTag(int slot, int direction) {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator == null) return;
        String entry = calculator.filterEntry(slot);
        Item icon = ItemFilter.iconOf(entry);
        if (entry == null || icon == null) return;
        List<String> tags = ItemFilter.tagsOf(icon);
        if (tags.isEmpty()) return;
        String current = ItemFilter.tagOf(entry);
        int index = current == null ? -1 : tags.indexOf(current);
        int next = index + direction;
        if (next < -1) next = tags.size() - 1;
        if (next >= tags.size()) next = -1;
        setEntry(slot, next < 0 ? ItemFilter.itemEntry(icon) : ItemFilter.tagEntry(tags.get(next), icon));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int slot = filterAt(mouseX, mouseY);
        if (slot >= 0) {
            cycleTag(slot, scrollY < 0 ? 1 : -1);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected void init() {
        super.init();
        int y = topPos + BreakingCalculatorMenu.CONTROL_Y;
        int right = leftPos + imageWidth - 8 - BUTTON;
        BreakingCalculatorBlockEntity current = calculator();
        BreakingGrade grade = current == null ? BreakingGrade.BASIC : current.grade();
        overdriveButton = new SccButton("", this::toggleOverdrive)
                .bounds(right, y, BUTTON, BUTTON)
                .glyph("clock")
                .tooltip(Component.translatable("scc.gui.breaking.overdrive.tip",
                        BreakingOverdrive.rampTicks() / 20,
                        BreakingOverdrive.shown(BreakingOverdrive.rate(grade, BreakingOverdrive.STEPS)),
                        BreakingOverdrive.cost(1)).getString());
        keepButton = new SccButton("", this::toggleKeep)
                .bounds(right - BUTTON - 2, y, BUTTON, BUTTON)
                .glyph("lock")
                .tooltip(Component.translatable("scc.gui.breaking.keep.tip").getString());
        redstoneButton = new SccButton("", this::cycleRedstone)
                .bounds(right - 2 * (BUTTON + 2), y, BUTTON, BUTTON)
                .glyph("bolt")
                .tooltip("Redstone: always / needs signal / inverted");
    }

    private void toggleOverdrive() {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator != null) calculator.setOverdriveOnLocal(!calculator.overdriveOn());
        send(BreakingCalculatorMenu.ACTION_OVERDRIVE);
    }

    private void toggleKeep() {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator != null) calculator.setKeepToolLocal(!calculator.keepTool());
        send(BreakingCalculatorMenu.ACTION_KEEP_TOOL);
    }

    private void cycleRedstone() {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator != null) calculator.setRedstoneLocal(calculator.redstone() + 1);
        send(BreakingCalculatorMenu.ACTION_REDSTONE);
    }

    private List<SccButton> buttons() {
        List<SccButton> buttons = new ArrayList<>(3);
        BreakingCalculatorBlockEntity calculator = calculator();
        buttons.add(redstoneButton);
        if (calculator == null || calculator.toolWears()) buttons.add(keepButton);
        if (calculator != null && BreakingOverdrive.available(calculator.grade())) buttons.add(overdriveButton);
        return buttons;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 18, imageWidth - 8, 44);
        SccUiTheme.slotGrid(graphics, leftPos + FILTER_X, topPos + FILTER_Y, COLS, ROWS);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + BreakingCalculatorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + BreakingCalculatorMenu.INV_Y + 58, 9, 1);
        drawSlot(graphics, leftPos + BreakingCalculatorMenu.TOOL_X, topPos + BreakingCalculatorMenu.TOOL_Y);
        for (SccButton button : buttons()) {
            button.render(graphics, font, mouseX, mouseY);
        }
        drawFilterIcons(graphics);
    }

    private void drawSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, SccUiTheme.SLOT_FACE);
        graphics.fill(x - 1, y - 1, x + 17, y, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x - 1, y - 1, x, y + 17, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x + 16, y, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
        graphics.fill(x, y + 16, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
    }

    private void drawFilterIcons(GuiGraphics graphics) {
        BreakingCalculatorBlockEntity calculator = calculator();
        if (calculator == null) return;
        for (int slot = 0; slot < SLOTS; slot++) {
            String entry = calculator.filterEntry(slot);
            if (entry == null) continue;
            int x = leftPos + FILTER_X + (slot % COLS) * CELL;
            int y = topPos + FILTER_Y + (slot / COLS) * CELL;
            Item icon = ItemFilter.iconOf(entry);
            if (icon != null) graphics.renderItem(new ItemStack(icon), x + 1, y + 1);
            if (ItemFilter.denied(entry)) {
                graphics.drawString(font, "!", x + 12, y + 9, 0xFF5555, false);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        BreakingCalculatorBlockEntity calculator = calculator();
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        String rate = Component.translatable("scc.gui.breaking.rate",
                BreakingOverdrive.shown(calculator == null ? 0 : calculator.currentRate())).getString();
        graphics.drawString(font, rate, 34, 22, SccUiTheme.ACCENT, false);
        String status = calculator == null || calculator.status().isEmpty() ? ""
                : Component.translatable("scc.gui.breaking.state." + calculator.status()).getString();
        int statusColor = "working".equals(calculator == null ? "" : calculator.status())
                ? SccUiTheme.GOOD : SccUiTheme.MUTED;
        SccUiTheme.clipped(graphics, font, status, 34, 34, imageWidth - 44, statusColor);
        if (calculator != null) {
            String broken = Component.translatable("scc.gui.destructor.broken").getString()
                    + " " + calculator.brokenSinceLoad();
            SccUiTheme.clipped(graphics, font, broken, 34, 46, imageWidth - 44, SccUiTheme.MUTED);
            int redstone = calculator.redstone();
            String mode = redstone == 0 ? "always" : redstone == 1 ? "needs signal" : "inverted";
            SccUiTheme.clipped(graphics, font, "Redstone: " + mode, 8,
                    BreakingCalculatorMenu.CONTROL_Y + 4, imageWidth - 70, SccUiTheme.MUTED);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        List<SccButton> buttons = buttons();
        if (SccButton.renderTooltips(buttons, graphics, font, mouseX, mouseY)) return;
        int filter = filterAt(mouseX, mouseY);
        if (filter >= 0) {
            graphics.renderComponentTooltip(font, tooltipFor(filter), mouseX, mouseY);
            return;
        }
        if (calculator() != null && overStage(mouseX, mouseY)) {
            BreakingCalculatorBlockEntity calculator = calculator();
            List<Component> lines = new ArrayList<>(2);
            lines.add(Component.translatable(calculator.toolWears()
                    ? "scc.gui.breaking.tool.wears" : "scc.gui.breaking.tool"));
            lines.add(calculator.bonusFortune() > 0
                    ? Component.translatable("scc.gui.breaking.bonus", calculator.bonusFortune())
                    : Component.translatable("scc.gui.breaking.nobonus"));
            graphics.renderComponentTooltip(font, lines, mouseX, mouseY);
        }
    }

    private boolean overStage(int mouseX, int mouseY) {
        int y = topPos + 18;
        return mouseX >= leftPos + 7 && mouseX < leftPos + imageWidth - 7 && mouseY >= y && mouseY < y + 44;
    }

    private List<Component> tooltipFor(int slot) {
        BreakingCalculatorBlockEntity calculator = calculator();
        String entry = calculator == null ? null : calculator.filterEntry(slot);
        List<Component> lines = new ArrayList<>(4);
        if (entry == null) {
            lines.add(Component.translatable("scc.gui.connector.filter.empty"));
            lines.add(Component.translatable("scc.gui.connector.filter.empty.tip").withStyle(ChatFormatting.DARK_GRAY));
            return lines;
        }
        String tag = ItemFilter.tagOf(entry);
        Item icon = ItemFilter.iconOf(entry);
        ItemStack example = icon == null ? ItemStack.EMPTY : new ItemStack(icon);
        if (tag != null) {
            lines.add(Component.literal("#" + tag).withStyle(ChatFormatting.AQUA));
            if (!example.isEmpty()) {
                lines.add(Component.translatable("scc.gui.connector.filter.example",
                        example.getHoverName()).withStyle(ChatFormatting.GRAY));
            }
        } else if (!example.isEmpty()) {
            lines.add(example.getHoverName());
        } else {
            lines.add(Component.literal(entry).withStyle(ChatFormatting.GRAY));
        }
        if (ItemFilter.denied(entry)) {
            lines.add(Component.translatable("scc.gui.connector.filter.deny").withStyle(ChatFormatting.RED));
        }
        lines.add(Component.translatable("scc.gui.connector.filter.deny.tip").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    private int filterAt(double mouseX, double mouseY) {
        int x = leftPos + FILTER_X;
        int y = topPos + FILTER_Y;
        int column = (int) ((mouseX - x) / CELL);
        int row = (int) ((mouseY - y) / CELL);
        if (mouseX < x || mouseY < y || column < 0 || column >= COLS || row < 0 || row >= ROWS) return -1;
        return row * COLS + column;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : buttons()) {
            if (widget.click(mouseX, mouseY)) return true;
        }
        int slot = filterAt(mouseX, mouseY);
        if (slot >= 0) {
            BreakingCalculatorBlockEntity calculator = calculator();
            String entry = calculator == null ? null : calculator.filterEntry(slot);
            if (button == 1) {
                setEntry(slot, null);
            } else if (button == 0 && hasShiftDown() && entry != null) {
                setEntry(slot, ItemFilter.flip(entry));
            } else if (button == 0) {
                ItemStack carried = menu.getCarried();
                if (!carried.isEmpty()) setEntry(slot, ItemFilter.itemEntry(carried.getItem()));
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
