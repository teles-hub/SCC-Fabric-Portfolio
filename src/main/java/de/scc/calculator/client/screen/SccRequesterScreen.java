package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.SccRequesterBlockEntity;
import de.scc.calculator.network.SccRequesterMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Six-row keep-stock editor for the Requester.
 *
 * <p>The original GUI helpers (SccGui/ViewerAreas/AmountMath) do not exist in
 * this port, so the layout is rebuilt with {@link SccUiTheme} and manual
 * hit-testing. Every edit is an integer menu button handled on the server.</p>
 */
public final class SccRequesterScreen extends AbstractContainerScreen<SccRequesterMenu> {
    private static final int ROW_Y = 22;
    private static final int ROW_H = 19;
    private static final int ICON_X = 14;
    private static final int AMOUNT_DOWN_X = 33;
    private static final int AMOUNT_TEXT_X = 44;
    private static final int AMOUNT_UP_X = 86;
    private static final int INTERVAL_PREV_X = 98;
    private static final int INTERVAL_TEXT_X = 109;
    private static final int INTERVAL_NEXT_X = 133;
    private static final int BATCH_PREV_X = 145;
    private static final int BATCH_TEXT_X = 156;
    private static final int BATCH_NEXT_X = 172;
    private static final int TOGGLE_X = 184;
    private static final int CLEAR_X = 210;
    private static final int SMALL_W = 9;
    private static final int SMALL_H = 14;

    public SccRequesterScreen(SccRequesterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 240;
        imageHeight = 219;
        titleLabelX = 8;
        titleLabelY = 7;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    @Nullable
    private SccRequesterBlockEntity requester() {
        if (minecraft == null || minecraft.level == null) return null;
        return minecraft.level.getBlockEntity(menu.pos()) instanceof SccRequesterBlockEntity requester
                ? requester : null;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 18, imageWidth - 8, 118);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + SccRequesterMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 195, 9, 1);
        drawRuleChrome(graphics, mouseX, mouseY);
    }

    private void drawRuleChrome(GuiGraphics graphics, int mouseX, int mouseY) {
        for (int i = 0; i < SccRequesterBlockEntity.ROWS; i++) {
            int y = topPos + ROW_Y + i * ROW_H;
            SccRequesterBlockEntity requester = requester();
            String state = requester == null ? null : requester.row(i).state;
            graphics.fill(leftPos + 2, y, leftPos + 4, y + 16,
                    requester == null ? SccUiTheme.MUTED : stateColor(state));
            drawSlot(graphics, leftPos + ICON_X, y);
            smallButton(graphics, AMOUNT_DOWN_X, y, mouseX, mouseY, "-");
            smallButton(graphics, AMOUNT_UP_X, y, mouseX, mouseY, "+");
            smallButton(graphics, INTERVAL_PREV_X, y, mouseX, mouseY, "<");
            smallButton(graphics, INTERVAL_NEXT_X, y, mouseX, mouseY, ">");
            smallButton(graphics, BATCH_PREV_X, y, mouseX, mouseY, "<");
            smallButton(graphics, BATCH_NEXT_X, y, mouseX, mouseY, ">");
            boolean on = requester != null && requester.row(i).enabled;
            SccUiTheme.button(graphics, leftPos + TOGGLE_X, y + 2,
                    24, SMALL_H - 2, hover(mouseX, mouseY, TOGGLE_X, y + 2, 24, SMALL_H - 2));
            graphics.drawString(font, on ? "ON" : "OFF", leftPos + TOGGLE_X + 4, y + 5,
                    on ? SccUiTheme.GOOD : SccUiTheme.MUTED, false);
            SccUiTheme.button(graphics, leftPos + CLEAR_X, y + 2,
                    12, SMALL_H - 2, hover(mouseX, mouseY, CLEAR_X, y + 2, 12, SMALL_H - 2));
            graphics.drawString(font, "x", leftPos + CLEAR_X + 3, y + 3, SccUiTheme.BAD, false);
        }
    }
    private void drawSlot(GuiGraphics graphics, int x, int y) {
        graphics.fill(x, y, x + 16, y + 16, SccUiTheme.SLOT_FACE);
        graphics.fill(x, y, x + 16, y + 1, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x, y, x + 1, y + 16, SccUiTheme.SLOT_EDGE_LO);
        graphics.fill(x + 15, y + 1, x + 16, y + 16, SccUiTheme.SLOT_EDGE_HI);
        graphics.fill(x + 1, y + 15, x + 16, y + 16, SccUiTheme.SLOT_EDGE_HI);
    }

    private boolean hover(int mouseX, int mouseY, int relX, int relY, int w, int h) {
        return mouseX >= leftPos + relX && mouseX < leftPos + relX + w
                && mouseY >= topPos + relY && mouseY < topPos + relY + h;
    }

    private void smallButton(GuiGraphics graphics, int relX, int y, int mouseX, int mouseY, String glyph) {
        SccUiTheme.button(graphics, leftPos + relX, y + 2, SMALL_W, SMALL_H - 2,
                hover(mouseX, mouseY, relX, y + 2, SMALL_W, SMALL_H - 2));
        graphics.drawString(font, glyph, leftPos + relX + 2, y + 4, SccUiTheme.TEXT, false);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        SccRequesterBlockEntity requester = requester();
        graphics.drawString(font, title, 8, 5, SccUiTheme.TEXT, false);
        boolean quiet = requester != null && requester.quiet();
        SccUiTheme.button(graphics, imageWidth - 62, 2, 56, 12,
                hover(mouseX, mouseY, imageWidth - 62, 2, 56, 12));
        graphics.drawString(font, Component.translatable(
                        quiet ? "scc.gui.requester.quiet.on" : "scc.gui.requester.quiet.off").getString(),
                imageWidth - 57, 5, quiet ? SccUiTheme.WARN : SccUiTheme.MUTED, false);
        if (requester == null) {
            graphics.drawString(font, Component.translatable("scc.gui.requester.empty").getString(),
                    8, 24, SccUiTheme.MUTED, false);
            return;
        }
        for (int i = 0; i < SccRequesterBlockEntity.ROWS; i++) {
            SccRequesterBlockEntity.Row row = requester.row(i);
            int y = ROW_Y + i * ROW_H;
            graphics.drawString(font, String.valueOf(i + 1), 5, y + 4, SccUiTheme.MUTED, false);
            if (row.item == null) {
                graphics.drawString(font, Component.translatable("scc.gui.requester.pick").getString(),
                        AMOUNT_TEXT_X - 10, y + 4, SccUiTheme.MUTED, false);
                continue;
            }
            String amount = String.valueOf(row.amount);
            SccUiTheme.clipped(graphics, font, amount, AMOUNT_TEXT_X, y + 4, 40, SccUiTheme.TEXT);
            String every = row.intervalSeconds() + "s";
            SccUiTheme.clipped(graphics, font, every, INTERVAL_TEXT_X, y + 4, 22, SccUiTheme.TEXT);
            String batch = row.batchSize() <= 0 ? "-" : String.valueOf(row.batchSize());
            SccUiTheme.clipped(graphics, font, batch, BATCH_TEXT_X, y + 4, 16, SccUiTheme.TEXT);
        }
    }

    private static int stateColor(String state) {
        return switch (state) {
            case "ok" -> SccUiTheme.GOOD;
            case "order" -> SccUiTheme.ACCENT;
            case "wait" -> SccUiTheme.WARN;
            case "off" -> SccUiTheme.MUTED;
            default -> SccUiTheme.BAD;
        };
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        drawItems(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        drawButtonTooltip(graphics, mouseX, mouseY);
    }

    private void drawItems(GuiGraphics graphics) {
        SccRequesterBlockEntity requester = requester();
        if (requester == null) return;
        for (int i = 0; i < SccRequesterBlockEntity.ROWS; i++) {
            StackKey key = requester.row(i).item;
            if (key == null) continue;
            ItemStack stack;
            try {
                stack = key.stack(1);
            } catch (RuntimeException ignored) {
                continue;
            }
            if (stack == null || stack.isEmpty()) continue;
            graphics.renderItem(stack, leftPos + ICON_X, topPos + ROW_Y + i * ROW_H);
        }
    }

    private void drawButtonTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        for (int i = 0; i < SccRequesterBlockEntity.ROWS; i++) {
            int y = topPos + ROW_Y + i * ROW_H;
            if (hover(mouseX, mouseY, ICON_X, y - topPos, 16, 16)) {
                tooltip(graphics, "scc.gui.requester.pick", mouseX, mouseY);
                return;
            }
            if (hover(mouseX, mouseY, AMOUNT_DOWN_X, y - topPos, SMALL_W * 4 + 33, SMALL_H)) {
                tooltip(graphics, "scc.gui.requester.amount.tip", mouseX, mouseY);
                return;
            }
            if (hover(mouseX, mouseY, INTERVAL_PREV_X, y - topPos, 44, SMALL_H)) {
                tooltip(graphics, "scc.gui.requester.interval.tip", mouseX, mouseY);
                return;
            }
            if (hover(mouseX, mouseY, BATCH_PREV_X, y - topPos, 36, SMALL_H)) {
                tooltip(graphics, "scc.gui.requester.batch.tip", mouseX, mouseY);
                return;
            }
            if (hover(mouseX, mouseY, TOGGLE_X, y + 2 - topPos, 24, SMALL_H - 2)) {
                tooltip(graphics, "scc.gui.requester.row.toggle.tip", mouseX, mouseY);
                return;
            }
            if (hover(mouseX, mouseY, 2, y - topPos, 4, 16)) {
                SccRequesterBlockEntity requester = requester();
                String state = requester == null ? "unknown" : requester.row(i).state;
                tooltip(graphics, "scc.gui.requester.state." + state, mouseX, mouseY);
                return;
            }
        }
    }

    private void tooltip(GuiGraphics graphics, String key, int mouseX, int mouseY) {
        graphics.renderTooltip(font, Component.translatable(key), mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            SccRequesterBlockEntity requester = requester();
            for (int i = 0; i < SccRequesterBlockEntity.ROWS; i++) {
                int y = topPos + ROW_Y + i * ROW_H;
                if (clicked(mouseX, mouseY, leftPos + ICON_X, y, 16, 16)) {
                    send(SccRequesterMenu.pickButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + AMOUNT_DOWN_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.amountDownButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + AMOUNT_UP_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.amountUpButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + INTERVAL_PREV_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.intervalPrevButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + INTERVAL_NEXT_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.intervalNextButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + BATCH_PREV_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.batchPrevButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + BATCH_NEXT_X, y + 2, SMALL_W, SMALL_H - 2)) {
                    send(SccRequesterMenu.batchNextButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + TOGGLE_X, y + 2, 24, SMALL_H - 2)) {
                    send(SccRequesterMenu.toggleButton(i));
                    return true;
                }
                if (clicked(mouseX, mouseY, leftPos + CLEAR_X, y + 2, 12, SMALL_H - 2)) {
                    send(SccRequesterMenu.clearButton(i));
                    return true;
                }
            }
            if (clicked(mouseX, mouseY, leftPos + imageWidth - 62, topPos + 2, 56, 12)) {
                send(SccRequesterMenu.ACTION_QUIET);
                return true;
            }
            if (requester != null && mouseY >= topPos + ROW_Y && mouseY < topPos + ROW_Y + ROW_H * SccRequesterBlockEntity.ROWS
                    && mouseX >= leftPos + 4 && mouseX < leftPos + imageWidth - 4) {
                int row = (int) ((mouseY - topPos - ROW_Y) / ROW_H);
                if (row >= 0 && row < SccRequesterBlockEntity.ROWS) {
                    send(SccRequesterMenu.pickButton(row));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean clicked(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseY >= topPos + ROW_Y && mouseY < topPos + ROW_Y + ROW_H * SccRequesterBlockEntity.ROWS
                && mouseX >= leftPos + 4 && mouseX < leftPos + imageWidth - 4) {
            int row = (int) ((mouseY - topPos - ROW_Y) / ROW_H);
            if (row >= 0 && row < SccRequesterBlockEntity.ROWS) {
                send(scrollY > 0 ? SccRequesterMenu.amountUpButton(row)
                        : SccRequesterMenu.amountDownButton(row));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_Q) {
            send(SccRequesterMenu.ACTION_QUIET);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
