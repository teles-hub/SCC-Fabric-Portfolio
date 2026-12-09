package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccTerminalLayouts;
import de.scc.calculator.network.payload.TerminalLayoutPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * Fabric reconstruction of the 1.6.5 crafting terminal screen.
 *
 * <p>The original screen derived from {@code NetworkTerminalScreen}: the storage
 * search, grid and filter controls stay visible above the crafting workspace.
 * This screen inherits that shell from {@link SccNetworkTerminalScreen} and
 * adds the original 3x3 grid, result slot, inventory anchors and the
 * recipe-choice popup using {@link SccCraftingTerminalMenu} geometry.</p>
 */
public final class SccCraftingTerminalScreen
        extends SccNetworkTerminalScreen<SccCraftingTerminalMenu> {
    private static final int CHOICE_COLS = 6;

    private final SccButton chooseButton = new SccButton("", this::toggleChoices)
            .glyph("refresh")
            .tooltip(Component.translatable("scc.gui.crafting_terminal.choose.tip").getString());
    private final SccButton clearButton = new SccButton("", this::clearGrid)
            .glyph("cross")
            .tooltip(Component.translatable("scc.gui.crafting_terminal.clear.tip").getString());
    private boolean choosing;

    public SccCraftingTerminalScreen(SccCraftingTerminalMenu menu,
                                     Inventory inventory, Component title) {
        super(menu, inventory, title);
        applyLayoutGeometry();
    }

    @Override
    protected int layoutKind() {
        return TerminalLayoutPayload.CRAFTING;
    }

    @Override
    protected int minRows() {
        return SccTerminalLayouts.CRAFTING_MIN_ROWS;
    }

    @Override
    protected int maxRows() {
        return SccTerminalLayouts.CRAFTING_MAX_ROWS;
    }

    @Override
    protected int minCols() {
        return SccTerminalLayouts.MIN_COLS;
    }

    @Override
    protected int maxCols() {
        return SccTerminalLayouts.MAX_COLS;
    }

    @Override
    protected void applyLayoutGeometry() {
        imageWidth = SccCraftingTerminalMenu.widthOf(menu.cols());
        imageHeight = SccCraftingTerminalMenu.invY(menu.cols()) + 58 + 24 + menu.shift();
        inventoryLabelX = SccCraftingTerminalMenu.invX(menu.cols());
        inventoryLabelY = SccCraftingTerminalMenu.invY(menu.cols()) - 11 + menu.shift();
        titleLabelX = 8;
        titleLabelY = 4;
        leftPos = Math.max(0, (width - imageWidth) / 2);
        topPos = Math.max(0, (height - imageHeight) / 2);
        if (search != null) {
            search.setX(leftPos + GRID_X + 3);
            search.setY(topPos + SEARCH_Y + 3);
            search.setWidth(searchFieldW() - 6);
        }
        layoutCols = menu.cols();
        layoutRows = menu.rows();
        applyButtonBounds();
    }

    @Override
    protected void renderResizePreview(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!resizing) return;
        int previewWidth = SccCraftingTerminalMenu.widthOf(resizeWantCols);
        int previewHeight = SccCraftingTerminalMenu.invY(resizeWantCols) + 58 + 24
                + Math.max(0, resizeWantRows - 3) * 18;
        SccGui.outline(graphics, leftPos, topPos, previewWidth, previewHeight, SccGui.ACCENT);
        String label = resizeWantCols + " x " + resizeWantRows;
        graphics.drawString(font, label, mouseX + 8, mouseY - 10, SccGui.ACCENT, false);
    }

    private int gridLeft() {
        return leftPos + SccCraftingTerminalMenu.gridX(menu.cols());
    }

    private int gridTop() {
        return topPos + SccCraftingTerminalMenu.gridY(menu.cols()) + menu.shift();
    }

    private int resultX() {
        return leftPos + SccCraftingTerminalMenu.resultX(menu.cols());
    }

    private int resultY() {
        return topPos + SccCraftingTerminalMenu.resultY(menu.cols()) + menu.shift();
    }

    private int clearX() {
        return gridLeft() + 57;
    }

    private int clearY() {
        return gridTop() - 1;
    }

    private int[] choiceBox() {
        int count = menu.choices().size();
        int perRow = Math.min(CHOICE_COLS, Math.max(1, count));
        int rows = (count + perRow - 1) / perRow;
        int width = perRow * 18 + 4;
        int height = rows * 18 + 4;
        int x = Math.max(leftPos + 2, Math.min(resultX() - 2, leftPos + imageWidth - width - 2));
        int y = Math.max(topPos + 2, resultY() - 4 - height);
        return new int[]{x, y, width, height, perRow};
    }

    private int choiceAt(double mouseX, double mouseY) {
        if (!choosing || menu.choices().size() < 2) return -1;
        int[] box = choiceBox();
        for (int index = 0; index < menu.choices().size(); index++) {
            int x = box[0] + 2 + index % box[4] * 18;
            int y = box[1] + 2 + index / box[4] * 18;
            if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) return index;
        }
        return -1;
    }

    private void toggleChoices() {
        choosing = !choosing;
    }

    private void clearGrid() {
        send(SccCraftingTerminalMenu.ACTION_CLEAR);
    }

    private void send(int action) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        renderStorageBackground(graphics);

        int gridX = gridLeft();
        int gridY = gridTop();
        SccGui.slotsAround(graphics, gridX, gridY, 3, 3);
        SccGui.slotAround(graphics, resultX(), resultY());
        SccGui.arrow(graphics, gridX + 58, gridY + 27, 14, SccGui.ACCENT);

        int inventoryX = leftPos + SccCraftingTerminalMenu.invX(menu.cols());
        int inventoryY = topPos + SccCraftingTerminalMenu.invY(menu.cols()) + menu.shift();
        SccGui.well(graphics, inventoryX - 1, inventoryY - 1, 9, 3);
        SccGui.slotsAround(graphics, inventoryX, inventoryY, 9, 3);
        SccGui.well(graphics, inventoryX - 1, inventoryY + 57, 9, 1);
        SccGui.slotsAround(graphics, inventoryX, inventoryY + 58, 9, 1);

        renderStorageGrid(graphics, mouseX, mouseY);
        renderStorageControls(graphics, mouseX, mouseY);
        renderResizeGrip(graphics, mouseX, mouseY);
        renderResizePreview(graphics, mouseX, mouseY);
    }

    private void renderChoices(GuiGraphics graphics, int mouseX, int mouseY) {
        boolean available = menu.choices().size() >= 2;
        if (!available) choosing = false;

        clearButton.bounds(clearX(), clearY(), 12, 12);
        clearButton.render(graphics, font, mouseX, mouseY);
        if (!available) return;

        chooseButton.bounds(resultX() + 20, resultY() + 2, 12, 12);
        chooseButton.toggled(choosing);
        chooseButton.render(graphics, font, mouseX, mouseY);

        if (!choosing) return;
        int[] box = choiceBox();
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        SccGui.panel(graphics, box[0], box[1], box[2], box[3], SccGui.BG);
        int hovered = choiceAt(mouseX, mouseY);
        List<ItemStack> results = menu.choices();
        for (int index = 0; index < results.size(); index++) {
            int x = box[0] + 2 + index % box[4] * 18;
            int y = box[1] + 2 + index / box[4] * 18;
            if (index == menu.choice()) {
                graphics.fill(x, y, x + 18, y + 18, SccGui.TAB_SEL_FLAT);
            }
            if (index == hovered) {
                graphics.fill(x, y, x + 18, y + 18, SccGui.ROW_HOVER);
            }
            ItemStack stack = results.get(index);
            graphics.renderItem(stack, x + 1, y + 1);
            graphics.renderItemDecorations(font, stack, x + 1, y + 1);
        }
        graphics.pose().popPose();
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        SccGui.clipped(graphics, font, title.getString(), titleLabelX, titleLabelY,
                titleWidth(headerNoticeText()), SccGui.ACCENT);
        renderStorageStatus(graphics);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        // Buttons and the recipe-choice popup belong above the real slots.
        renderChoices(graphics, mouseX, mouseY);
        if (!renderChoiceTooltip(graphics, mouseX, mouseY)) {
            renderTooltip(graphics, mouseX, mouseY);
            SccButton.renderTooltips(List.of(filterButton, sortButton), graphics, font, mouseX, mouseY);
        }
    }

    /** Mirrors the original screen: a hovered choice or button tooltip wins over storage/slot tooltips. */
    private boolean renderChoiceTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (choosing) {
            int index = choiceAt(mouseX, mouseY);
            if (index >= 0) {
                SccGui.tooltip(graphics, font,
                        List.of(menu.choices().get(index).getHoverName()), mouseX, mouseY);
                return true;
            }
        }
        if (menu.choices().size() >= 2 && chooseButton.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, font, List.of(
                    Component.translatable("scc.gui.crafting_terminal.choose"),
                    Component.translatable("scc.gui.crafting_terminal.choose.tip")
                            .withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
            return true;
        }
        if (clearButton.isOver(mouseX, mouseY)) {
            SccGui.tooltip(graphics, font,
                    Component.translatable("scc.gui.crafting_terminal.clear.tip"), mouseX, mouseY);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && choosing) {
            choosing = false;
            return true;
        }
        if (button == 0) {
            int choice = choiceAt(mouseX, mouseY);
            if (choice >= 0) {
                send(SccCraftingTerminalMenu.ACTION_PICK_RECIPE + choice);
                choosing = false;
                return true;
            }
            if (menu.choices().size() >= 2 && chooseButton.click(mouseX, mouseY)) return true;
            if (choosing) {
                choosing = false;
                return true;
            }
            clearButton.bounds(clearX(), clearY(), 12, 12);
            if (clearButton.click(mouseX, mouseY)) return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && choosing) {
            choosing = false;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        clearButton.bounds(clearX(), clearY(), 12, 12);
        if (menu.choices().size() < 2) choosing = false;
    }
}
