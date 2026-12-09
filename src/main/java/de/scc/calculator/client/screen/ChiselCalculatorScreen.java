package de.scc.calculator.client.screen;

import de.scc.calculator.network.ChiselCalculatorBlockEntity;
import de.scc.calculator.network.ChiselCalculatorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Locale;

/**
 * Chisel Calculator screen.
 *
 * <p>Layout and information follow SCC 1.6.5: a stage with the input and
 * output items, the station state, the last/target block, the conversion speed,
 * the total chiseled and the waiting count, plus a priority button
 * (left-click raises, right-click lowers, Shift steps by 10). The original
 * animated star-field chrome is replaced by the port's {@link SccUiTheme}
 * primitives.</p>
 */
public final class ChiselCalculatorScreen extends AbstractContainerScreen<ChiselCalculatorMenu> {
    private static final int W = 212;
    private static final int H = 186;
    private static final int IN_X = 58;
    private static final int OUT_X = 154;
    private static final int ITEM_Y = 42;
    private SccButton priorityButton;

    public ChiselCalculatorScreen(ChiselCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = W;
        this.imageHeight = H;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Override
    protected void init() {
        super.init();
        this.priorityButton = new SccButton(prioLabel(menu.priority()), () -> send(ChiselCalculatorMenu.ACTION_PRIO_PLUS + step()))
                .bounds(leftPos + W - 34, topPos + H - 20, 26, 14)
                .tooltip(Component.translatable("scc.gui.sides.priority.tip").getString());
    }

    private static int step() {
        return hasShiftDown() ? 10 : 1;
    }

    private static String prioLabel(int priority) {
        return priority > 0 ? "+" + priority : String.valueOf(priority);
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private static int colourOf(int state) {
        return switch (state) {
            case ChiselCalculatorBlockEntity.STATE_NOMOD -> SccUiTheme.BAD;
            case ChiselCalculatorBlockEntity.STATE_WORKING -> SccUiTheme.GOOD;
            case ChiselCalculatorBlockEntity.STATE_IDLE -> SccUiTheme.MUTED;
            default -> SccUiTheme.WARN;
        };
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, W, H);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, W - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 7, topPos + 18, 198, 46);
        drawSlot(graphics, leftPos + IN_X, topPos + ITEM_Y);
        drawSlot(graphics, leftPos + OUT_X, topPos + ITEM_Y);
        if (menu.state() == ChiselCalculatorBlockEntity.STATE_WORKING) {
            int beam = (SccUiTheme.ACCENT & 0xFFFFFF) | 0x99000000;
            for (int x = leftPos + IN_X + 18; x < leftPos + OUT_X; x += 3) {
                graphics.fill(x, topPos + ITEM_Y + 8, x + 2, topPos + ITEM_Y + 9, beam);
            }
        }
        ItemStack input = menu.input();
        ItemStack output = menu.output();
        if (!input.isEmpty()) graphics.renderItem(input, leftPos + IN_X, topPos + ITEM_Y);
        if (!output.isEmpty()) graphics.renderItem(output, leftPos + OUT_X, topPos + ITEM_Y);
        int line = topPos + H - 25;
        graphics.fill(leftPos + 7, line, leftPos + W - 7, line + 1, SccUiTheme.BORDER);
        if (priorityButton != null) {
            priorityButton.label = prioLabel(menu.priority());
            priorityButton.selected = menu.priority() != 0;
            priorityButton.render(graphics, font, mouseX, mouseY);
        }
    }

    private static void drawSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, SccUiTheme.SLOT_FACE);
        graphics.fill(x - 1, y - 1, x + 17, y, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x - 1, y - 1, x, y + 17, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x + 16, y, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
        graphics.fill(x, y + 16, x + 17, y + 17, SccUiTheme.SLOT_EDGE_HI);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);

        int state = Math.max(0, Math.min(ChiselCalculatorBlockEntity.STATE_KEYS.length - 1, menu.state()));
        int colour = colourOf(state);
        int y = 69;
        graphics.fill(8, y + 1, 14, y + 6, colour);
        for (FormattedCharSequence line : font.split(
                Component.translatable("scc.gui.chisel.state." + ChiselCalculatorBlockEntity.STATE_KEYS[state]), 186)) {
            if (y > 79) break;
            graphics.drawString(font, line, 18, y, colour, false);
            y += 10;
        }

        ItemStack input = menu.input();
        ItemStack output = menu.output();
        String name = output.isEmpty()
                ? Component.translatable("scc.gui.chisel.nothing").getString()
                : input.isEmpty()
                        ? Component.translatable("scc.gui.chisel.last", output.getHoverName()).getString()
                        : output.getHoverName().getString();
        SccUiTheme.clipped(graphics, font, name, 8, 92, 196, input.isEmpty() ? SccUiTheme.MUTED : SccUiTheme.TEXT);
        if (!input.isEmpty()) {
            SccUiTheme.clipped(graphics, font,
                    Component.translatable("scc.gui.chisel.from", input.getHoverName()).getString(),
                    8, 102, 196, SccUiTheme.MUTED);
        }
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.chisel.speed", ChiselCalculatorBlockEntity.PER_SECOND).getString(),
                8, 116, 196, SccUiTheme.MUTED);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.chisel.made",
                        String.format(Locale.ROOT, "%,d", menu.made()), menu.waiting()).getString(),
                8, 128, 196, SccUiTheme.MUTED);
        graphics.drawString(font, Component.translatable("scc.gui.sides.priority").getString(),
                8, H - 17, SccUiTheme.MUTED, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        List<SccButton> buttons = priorityButton == null ? List.of() : List.of(priorityButton);
        if (SccButton.renderTooltips(buttons, graphics, font, mouseX, mouseY)) return;
        if (over(mouseX, mouseY, leftPos + IN_X, topPos + ITEM_Y) && !menu.input().isEmpty()) {
            graphics.renderTooltip(font, menu.input().getHoverName(), mouseX, mouseY);
        } else if (over(mouseX, mouseY, leftPos + OUT_X, topPos + ITEM_Y) && !menu.output().isEmpty()) {
            graphics.renderTooltip(font, menu.output().getHoverName(), mouseX, mouseY);
        } else {
            this.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    private static boolean over(double mouseX, double mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (priorityButton != null && priorityButton.isOver(mouseX, mouseY)) {
            if (button == 0) return priorityButton.click(mouseX, mouseY);
            if (button == 1) {
                SccButton.clickSound();
                send(ChiselCalculatorMenu.ACTION_PRIO_MINUS + step());
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
