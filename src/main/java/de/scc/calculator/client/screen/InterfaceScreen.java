package de.scc.calculator.client.screen;

import de.scc.calculator.network.InterfaceBlockEntity;
import de.scc.calculator.network.InterfaceMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Interface editor. Nine ghost template slots sit above the nine real buffer
 * slots; the coloured link between them shows whether a slot is full, low or
 * empty. Amounts are changed with the mouse wheel and travel to the server as
 * integer menu buttons.
 */
public final class InterfaceScreen extends AbstractContainerScreen<InterfaceMenu> {
    private static final int TEMPLATE_Y = 31;
    private static final int BUFFER_Y = 74;
    private static final int SOUL_BUTTON_X = 118;
    private static final int SOUL_BUTTON_Y = 4;
    private static final int SOUL_BUTTON_W = 50;
    private static final int SOUL_BUTTON_H = 10;

    public InterfaceScreen(InterfaceMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 190;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelX = -10_000;
        inventoryLabelY = -10_000;
    }

    private void send(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccGui.inset(graphics, leftPos + 7, topPos + 18, imageWidth - 14, 33);
        SccGui.inset(graphics, leftPos + 7, topPos + 62, imageWidth - 14, 38);
        SccGui.slotGrid(graphics, leftPos + 8, topPos + TEMPLATE_Y, 9, 1);
        SccGui.slotsAround(graphics, leftPos + 8, topPos + BUFFER_Y, 9, 1);
        SccGui.slotsAround(graphics, leftPos + 8, topPos + InterfaceMenu.invY(), 9, 3);
        SccGui.slotsAround(graphics, leftPos + 8, topPos + InterfaceMenu.invY() + 58, 9, 1);
        drawLinks(graphics);
    }

    private void drawLinks(GuiGraphics graphics) {
        int from = topPos + TEMPLATE_Y + 20;
        int to = topPos + 62;
        for (int slot = 0; slot < 9; slot++) {
            int x = leftPos + 8 + slot * 18 + 8;
            int state = stateOf(slot);
            if (state == 0 || state == 4) {
                graphics.fill(x, from + 1, x + 1, to - 1, (SccGui.MUTED & 0xFFFFFF) | 0x40000000);
                continue;
            }
            int color = stateColour(state) & 0xFFFFFF;
            graphics.fill(x, from + 1, x + 1, to, color | 0x73000000);
            if (state != 3) {
                float phase = (System.nanoTime() / 50_000_000L % 20L) / 20.0F;
                int y = from + 1 + Math.round(phase * (to - from - 2));
                graphics.fill(x - 1, y, x + 2, y + 2, 0xFFFFFFFF);
            }
        }
    }

    private int stateOf(int slot) {
        if (!menu.present()) return 0;
        ItemStack template = menu.template(slot);
        if (template.isEmpty()) return 0;
        int held = menu.held(slot);
        if (held <= 0) return 1;
        return held >= target(slot) ? 3 : 2;
    }

    private int target(int slot) {
        int amount = menu.amount(slot);
        if (amount > 0) return amount;
        ItemStack template = menu.template(slot);
        return template.isEmpty() ? 64 : Math.max(1, template.getMaxStackSize());
    }

    private static int stateColour(int state) {
        return switch (state) {
            case 1 -> SccGui.BAD;
            case 2 -> SccGui.WARN;
            case 3 -> SccGui.GOOD;
            default -> SccGui.MUTED;
        };
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccGui.TEXT, false);
        int soulMode = menu.soulMode();
        String soul = switch (soulMode) {
            case 1 -> "scc.gui.interface.souls.accept";
            case 2 -> "scc.gui.interface.souls.off";
            default -> "scc.gui.interface.souls.supply";
        };
        boolean overSoul = mouseX >= leftPos + SOUL_BUTTON_X && mouseX < leftPos + SOUL_BUTTON_X + SOUL_BUTTON_W
                && mouseY >= topPos + SOUL_BUTTON_Y && mouseY < topPos + SOUL_BUTTON_Y + SOUL_BUTTON_H;
        SccGui.raised(graphics, SOUL_BUTTON_X, SOUL_BUTTON_Y, SOUL_BUTTON_W, SOUL_BUTTON_H,
                overSoul ? SccGui.BTN_HOVER_TOP : SccGui.BTN_TOP,
                overSoul ? SccGui.BTN_HOVER_BOT : SccGui.BTN_BOT,
                overSoul ? SccGui.ACCENT : SccGui.BORDER);
        SccGui.clipped(graphics, font, Component.translatable(soul).getString(),
                SOUL_BUTTON_X + 3, SOUL_BUTTON_Y + 1, SOUL_BUTTON_W - 6,
                soulMode == 2 ? SccGui.MUTED : SccGui.TEXT);

        graphics.drawString(font, Component.translatable("scc.gui.interface.templates").getString(),
                20, 21, SccGui.MUTED, false);
        graphics.drawString(font, Component.translatable("scc.gui.interface.slots").getString(),
                20, 65, SccGui.MUTED, false);

        if (!menu.present()) {
            return;
        }
        for (int slot = 0; slot < 9; slot++) {
            int held = menu.held(slot);
            if (held <= 0) continue;
            SccGui.count(graphics, font, 8 + slot * 18, BUFFER_Y,
                    SccGui.shortNumber(held));
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= leftPos + SOUL_BUTTON_X && mouseX < leftPos + SOUL_BUTTON_X + SOUL_BUTTON_W
                && mouseY >= topPos + SOUL_BUTTON_Y && mouseY < topPos + SOUL_BUTTON_Y + SOUL_BUTTON_H) {
            send(InterfaceMenu.SOUL_MODE_BUTTON);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int slot = templateAt(mouseX, mouseY);
        if (slot >= 0 && !menu.template(slot).isEmpty() && !menu.templateFluid(slot)) {
            int step = hasControlDown() && hasShiftDown() ? 1024 : (hasControlDown() ? 64 : (hasShiftDown() ? 16 : 1));
            int next = Math.max(0, Math.min(InterfaceBlockEntity.MAX_AMOUNT,
                    menu.amount(slot) + (scrollY > 0 ? step : -step)));
            send(InterfaceMenu.amountAction(slot, next));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private int templateAt(double mouseX, double mouseY) {
        int x = leftPos + 8;
        int y = topPos + TEMPLATE_Y;
        if (mouseY < y || mouseY >= y + 18 || mouseX < x || mouseX >= x + 9 * 18) return -1;
        return (int) ((mouseX - x) / 18);
    }

    private boolean templateTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int slot = templateAt(mouseX, mouseY);
        if (slot < 0 || !menu.present()) return false;
        ItemStack template = menu.template(slot);
        java.util.List<Component> lines = new java.util.ArrayList<>();
        if (template.isEmpty()) {
            lines.add(Component.translatable("scc.gui.interface.template.empty"));
        } else if (menu.templateFluid(slot)) {
            lines.add(Component.translatable("scc.gui.interface.template.fluid", template.getHoverName()));
        } else {
            lines.add(Component.translatable("scc.gui.interface.template.set"));
            int amount = menu.amount(slot);
            lines.add(Component.translatable(amount > 0 ? "scc.gui.interface.amount"
                    : "scc.gui.interface.amount.stack", amount));
            lines.add(Component.translatable("scc.gui.interface.amount.have", menu.held(slot)));
        }
        lines.add(Component.translatable("scc.gui.interface.template.tip"));
        lines.add(Component.translatable("scc.gui.interface.amount.tip"));
        SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
        return true;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        if (!templateTooltip(graphics, mouseX, mouseY)) {
            renderTooltip(graphics, mouseX, mouseY);
        }
    }
}
