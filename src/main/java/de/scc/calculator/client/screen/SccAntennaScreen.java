package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccAntennaMenu;
import de.scc.calculator.network.SccNetworkAntennaBlockEntity;
import de.scc.calculator.network.SccPower;
import de.scc.calculator.registry.SccItems;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Antenna link configuration screen, using the original SCC panel and star-stage styling.
 *
 * <p>The three upgrade icons are clickable virtual slots (the original module-slot
 * contract): a plain click moves one upgrade, Shift moves the whole slot. They are not
 * real inventory slots, so applying an upgrade never interferes with opening the screen.</p>
 */
public final class SccAntennaScreen extends AbstractContainerScreen<SccAntennaMenu> {
    private static final int UPGRADE_X = 116;
    private static final int UPGRADE_Y = 34;

    public SccAntennaScreen(SccAntennaMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 188;
        titleLabelX = 8;
        titleLabelY = 4;
    }

    private SccNetworkAntennaBlockEntity antenna() {
        return minecraft != null && minecraft.level != null
                && minecraft.level.getBlockEntity(menu.pos()) instanceof SccNetworkAntennaBlockEntity value
                ? value : null;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(new SccStyledButton(leftPos + 20, topPos + 62, 62, 16,
                Component.translatable("scc.gui.antenna.link"), button ->
                        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, SccAntennaMenu.ACTION_LINK)));
        addRenderableWidget(new SccStyledButton(leftPos + 94, topPos + 62, 62, 16,
                Component.translatable("scc.gui.antenna.unlink"), button ->
                        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, SccAntennaMenu.ACTION_UNLINK)));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int slot = upgradeAt(mouseX, mouseY);
            if (slot >= 0) {
                boolean extracting = menu.getCarried().isEmpty();
                int mode = extracting
                        ? (hasShiftDown() ? SccAntennaMenu.UPGRADE_EXTRACT_ALL : SccAntennaMenu.UPGRADE_EXTRACT)
                        : (hasShiftDown() ? SccAntennaMenu.UPGRADE_INSERT_ALL : SccAntennaMenu.UPGRADE_INSERT);
                if (minecraft != null && minecraft.gameMode != null) {
                    minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                            SccAntennaMenu.upgradeAction(slot, mode));
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccNetworkAntennaBlockEntity antenna = antenna();
        boolean linked = !menu.linkStack().isEmpty();
        SccUiTheme.stage(graphics, leftPos + 7, topPos + 18, imageWidth - 14, 40,
                menu.pos().asLong(), linked);
        SccUiTheme.slotGrid(graphics, leftPos + 80, topPos + 34, 1, 1);
        SccUiTheme.slotGrid(graphics, leftPos + UPGRADE_X, topPos + UPGRADE_Y, 3, 1);
        drawUpgrades(graphics, antenna, upgradeAt(mouseX, mouseY));
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 106, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 164, 9, 1);
    }

    private static Item upgradeItem(int index) {
        return switch (index) {
            case 0 -> SccItems.RANGE_UPGRADE.get();
            case 1 -> SccItems.INFINITE_RANGE_UPGRADE.get();
            default -> SccItems.DIMENSIONAL_UPGRADE.get();
        };
    }

    /** Virtual upgrade slot under the mouse, or -1. */
    private int upgradeAt(double mouseX, double mouseY) {
        if (mouseY < topPos + UPGRADE_Y || mouseY >= topPos + UPGRADE_Y + 16) return -1;
        for (int index = 0; index < SccNetworkAntennaBlockEntity.UPGRADE_SLOTS; index++) {
            int x = leftPos + UPGRADE_X + index * 18;
            if (mouseX >= x && mouseX < x + 16) return index;
        }
        return -1;
    }

    private static int upgradeCount(SccNetworkAntennaBlockEntity antenna, int index) {
        return antenna == null ? 0 : antenna.upgradeCount(index);
    }

    private void drawUpgrades(GuiGraphics graphics, SccNetworkAntennaBlockEntity antenna, int hovered) {
        for (int index = 0; index < SccNetworkAntennaBlockEntity.UPGRADE_SLOTS; index++) {
            int x = leftPos + UPGRADE_X + index * 18;
            int y = topPos + UPGRADE_Y;
            int count = upgradeCount(antenna, index);
            ItemStack stack = new ItemStack(upgradeItem(index), Math.max(1, count));
            if (count > 0) {
                graphics.renderItem(stack, x, y);
                graphics.renderItemDecorations(font, stack, x, y);
            } else {
                graphics.setColor(0.42F, 0.45F, 0.52F, 0.55F);
                graphics.renderFakeItem(stack, x, y);
                graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
            if (index == hovered) {
                graphics.fill(x - 1, y - 1, x + 17, y, SccUiTheme.ACCENT);
                graphics.fill(x - 1, y + 16, x + 17, y + 17, SccUiTheme.ACCENT);
                graphics.fill(x - 1, y, x, y + 16, SccUiTheme.ACCENT);
                graphics.fill(x + 16, y, x + 17, y + 16, SccUiTheme.ACCENT);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        SccNetworkAntennaBlockEntity antenna = antenna();
        String range = antenna == null
                ? Component.translatable("scc.gui.antenna.range", 0, "").getString()
                : antenna.dimensional()
                        ? Component.translatable("scc.gui.antenna.range.infinite").getString()
                        : antenna.infinite()
                                ? Component.translatable("scc.gui.antenna.range.dimension").getString()
                                : Component.translatable("scc.gui.antenna.range", antenna.range(), "").getString();
        int rangeWidth = Math.min(font.width(range), imageWidth - 48);
        SccUiTheme.clipped(graphics, font, range, imageWidth - 10 - rangeWidth, 22,
                rangeWidth, SccUiTheme.MUTED);

        ItemStack stack = menu.linkStack();
        Component hint = stack.isEmpty()
                ? Component.translatable("scc.gui.antenna.hint")
                : Component.translatable("scc.gui.antenna.ready", stack.getHoverName());
        SccUiTheme.clipped(graphics, font, hint.getString(), 8, 82, imageWidth - 16,
                stack.isEmpty() ? SccUiTheme.MUTED : SccUiTheme.GOOD);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.antenna.power",
                        SccPower.format(menu.powerHundredths())).getString(),
                8, 93, imageWidth - 16, SccUiTheme.WARN);
    }

    @Override
    public void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        SccNetworkAntennaBlockEntity antenna = antenna();
        int index = upgradeAt(mouseX, mouseY);
        if (antenna != null && index >= 0) {
            int count = upgradeCount(antenna, index);
            List<Component> lines = new ArrayList<>();
            lines.add(new ItemStack(upgradeItem(index)).getHoverName().copy()
                    .withStyle(index == 0 && count > 0 ? ChatFormatting.GOLD : ChatFormatting.AQUA));
            if (index == 0) {
                lines.add(Component.literal(count + " / " + SccNetworkAntennaBlockEntity.MAX_RANGE_UPGRADES)
                        .withStyle(count > 0 ? ChatFormatting.GOLD : ChatFormatting.AQUA));
            } else {
                lines.add(Component.translatable(count > 0
                                ? "scc.gui.module.state.on" : "scc.gui.module.state.off")
                        .withStyle(count > 0 ? ChatFormatting.GOLD : ChatFormatting.AQUA));
            }
            ItemStack carried = menu.getCarried();
            if (!carried.isEmpty() && carried.is(upgradeItem(index))) {
                lines.add(Component.translatable("scc.gui.module.click.add").withStyle(ChatFormatting.DARK_GRAY));
            } else if (carried.isEmpty() && count > 0) {
                lines.add(Component.translatable("scc.gui.module.click.remove").withStyle(ChatFormatting.DARK_GRAY));
                lines.add(Component.translatable("scc.gui.antenna.upgrade.remove").withStyle(ChatFormatting.DARK_GRAY));
            }
            graphics.renderTooltip(font, lines, java.util.Optional.empty(), mouseX, mouseY);
            return;
        }
        super.renderTooltip(graphics, mouseX, mouseY);
    }
}
