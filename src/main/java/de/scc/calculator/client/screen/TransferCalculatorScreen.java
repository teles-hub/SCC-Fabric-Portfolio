package de.scc.calculator.client.screen;

import de.scc.calculator.network.TransferCalculatorBlockEntity;
import de.scc.calculator.network.TransferCalculatorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Filter and routing screen for the Transfer Calculator.
 *
 * <p>Ghost filter slots mirror the original interaction: left click uses the
 * carried item, right click toggles the deny flag, the mouse wheel edits the
 * keep count and shift-clicking an inventory stack adds it to the visible page.
 * Every change is sent as an integer menu button.</p>
 */
public final class TransferCalculatorScreen extends AbstractContainerScreen<TransferCalculatorMenu> {
    private static final int FILTER_X = 8;
    private static final int FILTER_Y = 40;
    private static final int SIDE_Y = 104;
    private static final int ROW = 12;

    public TransferCalculatorScreen(TransferCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 246;
        imageHeight = 232;
        titleLabelX = 8;
        titleLabelY = 6;
        inventoryLabelX = 8;
        inventoryLabelY = TransferCalculatorMenu.INV_Y - 12;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 4, topPos + 18, imageWidth - 8, 84);
        SccUiTheme.slotGrid(graphics, leftPos + FILTER_X, topPos + FILTER_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + TransferCalculatorMenu.INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + TransferCalculatorMenu.INV_Y + 58, 9, 1);
        for (int index = 0; index < 6; index++) {
            button(graphics, 8 + index * 38, 18, 34, mouseX, mouseY);
        }
        for (int resource = 0; resource < 3; resource++) {
            for (int side = 0; side < 6; side++) {
                button(graphics, 8 + side * 18, SIDE_Y + resource * ROW, 16, mouseX, mouseY);
            }
        }
        for (int resource = 0; resource < 3; resource++) {
            button(graphics, 124, SIDE_Y + resource * ROW, 34, mouseX, mouseY);
        }
    }

    private void button(GuiGraphics graphics, int relX, int relY, int width, int mouseX, int mouseY) {
        SccUiTheme.button(graphics, leftPos + relX, topPos + relY, width, 10,
                hover(mouseX, mouseY, relX, relY, width, 10));
    }

    private boolean hover(double mouseX, double mouseY, int relX, int relY, int w, int h) {
        return mouseX >= leftPos + relX && mouseX < leftPos + relX + w
                && mouseY >= topPos + relY && mouseY < topPos + relY + h;
    }

    @Override protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        SccUiTheme.clipped(graphics, font, label("scc.gui.transfer.mode." + menu.mode()), 10, 20, 34, SccUiTheme.ACCENT);
        SccUiTheme.clipped(graphics, font, label("scc.gui.transfer.redstone." + menu.redstone()), 48, 20, 34, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                label(menu.blacklist() ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist"),
                86, 20, 34, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font, energyLabel(menu.energyMode()), 124, 20, 34, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                label(menu.quiet() ? "scc.gui.transfer.quiet.on.state" : "scc.gui.transfer.quiet.off.state"),
                162, 20, 34, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                label(menu.page() == 0 ? "scc.gui.transfer.tab.import" : "scc.gui.transfer.tab.export"),
                200, 20, 34, SccUiTheme.WARN);
        String rawStatus = menu.hasTransfer() ? menu.status() : "-";
        SccUiTheme.clipped(graphics, font, statusLabel(rawStatus), 8, 34, imageWidth - 16, SccUiTheme.MUTED);
        SccUiTheme.clipped(graphics, font,
                label(menu.page() == 0 ? "scc.gui.transfer.list.import" : "scc.gui.transfer.list.export"),
                8, FILTER_Y - 10, imageWidth - 16, SccUiTheme.ACCENT);

        for (int slot = 0; slot < TransferCalculatorBlockEntity.FILTER_SLOTS; slot++) {
            ItemStack stack = menu.filter(menu.page(), slot);
            if (stack.isEmpty()) continue;
            int x = FILTER_X + (slot % 9) * 18;
            int y = FILTER_Y + (slot / 9) * 18;
            graphics.renderItem(stack, x, y);
            if (menu.filterDenied(menu.page(), slot)) {
                graphics.fill(x, y, x + 16, y + 16, 0x66FF0000);
            }
            int keep = menu.keep(menu.page(), slot);
            if (keep > 0) graphics.drawString(font, Integer.toString(keep), x + 1, y + 9, SccUiTheme.WARN, true);
        }
        String[] names = {"item", "fluid", energyLabel(true)};
        for (int resource = 0; resource < 3; resource++) {
            graphics.drawString(font, names[resource], 10, SIDE_Y + resource * ROW - 9, SccUiTheme.MUTED, false);
            boolean manual = menu.sidesManual(resource);
            graphics.drawString(font, manual ? "manual" : "auto", 126, SIDE_Y + resource * ROW + 1,
                    manual ? SccUiTheme.WARN : SccUiTheme.MUTED, false);
        }
        graphics.drawString(font, Component.translatable("container.inventory"), 8, inventoryLabelY, SccUiTheme.MUTED, false);
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }

    private static String energyLabel(boolean on) {
        return on ? label("scc.gui.transfer.energy") : "--";
    }

    private static String statusLabel(String status) {
        if (status == null || status.isEmpty()) return "";
        String key = "scc.gui.transfer.state." + status;
        String translated = Component.translatable(key).getString();
        return translated.equals(key) ? status : translated;
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 || button == 1 || button == 2) {
            for (int index = 0; index < 6; index++) {
                if (hover(mouseX, mouseY, 8 + index * 38, 18, 34, 10)) {
                    int action = switch (index) {
                        case 0 -> TransferCalculatorMenu.ACTION_MODE;
                        case 1 -> TransferCalculatorMenu.ACTION_REDSTONE;
                        case 2 -> TransferCalculatorMenu.ACTION_BLACKLIST;
                        case 3 -> TransferCalculatorMenu.ACTION_ENERGY;
                        case 4 -> TransferCalculatorMenu.ACTION_QUIET;
                        default -> menu.page() == 0
                                ? TransferCalculatorMenu.ACTION_PAGE_EXPORT
                                : TransferCalculatorMenu.ACTION_PAGE_IMPORT;
                    };
                    send(action);
                    return true;
                }
            }
            for (int resource = 0; resource < 3; resource++) {
                for (int side = 0; side < 6; side++) {
                    if (hover(mouseX, mouseY, 8 + side * 18, SIDE_Y + resource * ROW, 16, 10)) {
                        send(TransferCalculatorMenu.sideAction(resource, Direction.values()[side], button == 1));
                        return true;
                    }
                }
                if (hover(mouseX, mouseY, 124, SIDE_Y + resource * ROW, 34, 10)) {
                    send(TransferCalculatorMenu.ACTION_SIDES_ALL + resource);
                    return true;
                }
            }
            int slot = filterIndex(mouseX, mouseY);
            if (slot >= 0) {
                if (button == 0) {
                    ItemStack carried = menu.getCarried();
                    int itemId = carried.isEmpty() ? 0 : net.minecraft.core.registries.BuiltInRegistries.ITEM.getId(carried.getItem());
                    send(TransferCalculatorMenu.filterButton(menu.page(), slot, net.minecraft.core.registries.BuiltInRegistries.ITEM.byId(itemId)));
                } else if (!menu.filter(menu.page(), slot).isEmpty()) {
                    send(button == 1
                            ? TransferCalculatorMenu.denyAction(menu.page(), slot)
                            : TransferCalculatorMenu.exactAction(menu.page(), slot));
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int slot = filterIndex(mouseX, mouseY);
        if (slot >= 0) {
            if (menu.hasTransfer()) {
                int step = (int) Math.max(1, Math.abs(scrollY));
                int next = menu.keep(menu.page(), slot) + (scrollY > 0 ? step : -step);
                send(TransferCalculatorMenu.keepButton(menu.page(), slot, next));
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Ghost-slot index under the cursor, or -1 outside the 9x3 filter grid. */
    private int filterIndex(double mouseX, double mouseY) {
        double relativeX = mouseX - leftPos - FILTER_X;
        double relativeY = mouseY - topPos - FILTER_Y;
        if (relativeX < 0 || relativeY < 0) return -1;
        int column = (int) (relativeX / 18);
        int row = (int) (relativeY / 18);
        return column < 9 && row < 3 ? row * 9 + column : -1;
    }
}
