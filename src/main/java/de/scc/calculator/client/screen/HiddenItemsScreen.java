package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.SuperCoolCalculator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Hidden-items manager, ported from SCC 1.6.5.
 *
 * <p>Lists every entry of {@link SccConfig#hiddenCraftables} with a search box,
 * per-row "show again" buttons and a "show all" confirmation. The only Fabric
 * adaptation is the terminal refresh: {@link TerminalList#invalidate()} resets
 * the ported list model directly.</p>
 */
public class HiddenItemsScreen extends SccPanelScreen {
    private static final int ROW = 22;
    private static final int HEAD = 44;
    private static final int FOOT = 24;
    private static final int SHOW_W = 74;
    @Nullable
    private final Screen parent;
    private final List<String> filtered = new ArrayList<>();
    private final List<SccButton> buttons = new ArrayList<>();
    private final List<SccButton> confirmButtons = new ArrayList<>();
    private EditBox search;
    private String query = "";
    private int scroll;
    private boolean confirming;
    private int listX;
    private int listY;
    private int listW;
    private int listH;
    private SccButton showAll;

    public HiddenItemsScreen(@Nullable Screen parent) {
        super(Component.translatable("scc.hidden.title"));
        this.parent = parent;
    }

    @Override
    protected void sccInit() {
        this.panelW = Math.min(this.width - 16, 320);
        this.panelH = Math.min(this.height - 16, 260);
        this.left = (this.width - this.panelW) / 2;
        this.top = (this.height - this.panelH) / 2;
        this.listX = this.left + 6;
        this.listY = this.top + HEAD;
        this.listW = this.panelW - 12;
        this.listH = this.panelH - HEAD - FOOT - 2;
        this.search = new EditBox(this.font, this.left + 8, this.top + 24, this.panelW - 16, 14,
                Component.translatable("scc.hidden.search"));
        this.search.setMaxLength(64);
        this.search.setValue(this.query);
        this.search.setHint(Component.translatable("scc.hidden.search"));
        this.search.setResponder(value -> {
            this.query = value;
            this.scroll = 0;
            this.applyFilter();
        });
        this.addWidget(this.search);
        this.setInitialFocus(this.search);
        this.buttons.clear();
        this.showAll = new SccButton(Component.translatable("scc.hidden.showAll").getString(),
                () -> this.confirming = true)
                .bounds(this.left + 8, this.top + this.panelH - 20, 80, 16);
        this.buttons.add(this.showAll);
        this.buttons.add(new SccButton(Component.translatable("gui.done").getString(), this::onClose)
                .bounds(this.left + this.panelW - 88, this.top + this.panelH - 20, 80, 16));
        this.confirmButtons.clear();
        int centerX = this.width / 2;
        int centerY = this.height / 2;
        this.confirmButtons.add(new SccButton(Component.translatable("scc.hidden.showAll").getString(),
                this::showAllNow).bounds(centerX - 84, centerY + 8, 80, 16));
        this.confirmButtons.add(new SccButton(Component.translatable("gui.cancel").getString(),
                () -> this.confirming = false).bounds(centerX + 4, centerY + 8, 80, 16));
        this.applyFilter();
    }

    private static List<String> hidden() {
        List<String> hidden = SccConfig.get().hiddenCraftables;
        return hidden == null ? List.of() : hidden;
    }

    @Nullable
    private static Item itemOf(String itemId) {
        ResourceLocation location = ResourceLocation.tryParse(itemId);
        if (location == null) {
            return null;
        }

        Item item = BuiltInRegistries.ITEM.getOptional(location).orElse(null);
        return item == Items.AIR ? null : item;
    }

    private static String nameOf(String itemId) {
        Item item = itemOf(itemId);
        return item == null ? itemId : new ItemStack(item).getHoverName().getString();
    }

    private void applyFilter() {
        this.filtered.clear();
        String needle = this.query.trim().toLowerCase(Locale.ROOT);

        for (String itemId : hidden()) {
            if (needle.isEmpty()) {
                this.filtered.add(itemId);
            } else if (needle.startsWith("@")) {
                if (itemId.toLowerCase(Locale.ROOT).startsWith(needle.substring(1))) {
                    this.filtered.add(itemId);
                }
            } else {
                boolean matches = true;
                String haystack = (nameOf(itemId) + " " + itemId).toLowerCase(Locale.ROOT);
                for (String word : needle.split("\\s+")) {
                    if (!haystack.contains(word)) {
                        matches = false;
                        break;
                    }
                }

                if (matches) {
                    this.filtered.add(itemId);
                }
            }
        }

        this.clampScroll();
    }

    private void clampScroll() {
        int max = Math.max(0, this.filtered.size() * ROW - this.listH);
        this.scroll = Math.max(0, Math.min(max, this.scroll));
    }

    private void show(String itemId) {
        SccConfig.get().unhideCraftable(itemId);
        refreshTerminals();
        this.applyFilter();
        SuperCoolCalculator.LOGGER.debug("[scc] shown again in the terminal: {}", itemId);
    }

    private void showAllNow() {
        this.confirming = false;
        SccConfig.get().clearHiddenCraftables();
        refreshTerminals();
        this.applyFilter();
    }

    private static void refreshTerminals() {
        TerminalList.invalidate();
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);
        int mx = this.confirming ? -1 : mouseX;
        int my = this.confirming ? -1 : mouseY;
        SccGui.panel(graphics, this.left, this.top, this.panelW, this.panelH, SccGui.BG);
        SccGui.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 20);
        graphics.drawString(this.font, Component.translatable("scc.hidden.title").getString(),
                this.left + 8, this.top + 7, SccGui.ACCENT, false);
        String count = Component.translatable("scc.hidden.count", new Object[]{hidden().size()}).getString();
        graphics.drawString(this.font, count, this.left + this.panelW - 8 - this.font.width(count),
                this.top + 7, SccGui.MUTED, false);
        this.search.render(graphics, mx, my, partialTick);
        SccGui.inset(graphics, this.listX, this.listY - 2, this.listW, this.listH + 4);
        String tooltip = null;
        if (this.filtered.isEmpty()) {
            String emptyKey = hidden().isEmpty() ? "scc.hidden.empty" : "scc.hidden.noMatch";
            int lineY = this.listY + 8;

            for (FormattedCharSequence line : this.font.split(Component.translatable(emptyKey), this.listW - 16)) {
                graphics.drawString(this.font, line, this.listX + 8, lineY, SccGui.MUTED, false);
                lineY += 10;
            }
        } else {
            graphics.enableScissor(this.listX, this.listY, this.listX + this.listW, this.listY + this.listH);
            int first = this.scroll / ROW;

            for (int index = first; index < this.filtered.size(); index++) {
                int rowY = this.listY + index * ROW - this.scroll;
                if (rowY > this.listY + this.listH) {
                    break;
                }

                String itemId = this.filtered.get(index);
                Item item = itemOf(itemId);
                int rowRight = this.listX + this.listW - 8;
                boolean overRow = mx >= this.listX && mx < rowRight && my >= rowY && my < rowY + ROW
                        && my >= this.listY && my < this.listY + this.listH;
                if (overRow) {
                    graphics.fill(this.listX + 1, rowY, rowRight, rowY + ROW, SccGui.ROW_HOVER);
                }

                if (item != null) {
                    graphics.renderItem(new ItemStack(item), this.listX + 4, rowY + 3);
                } else {
                    graphics.fill(this.listX + 4, rowY + 3, this.listX + 20, rowY + 19, SccGui.BORDER);
                    graphics.drawString(this.font, "?", this.listX + 10, rowY + 7, SccGui.MUTED, false);
                }

                int textX = this.listX + 24;
                int textW = rowRight - SHOW_W - 6 - textX;
                if (item != null) {
                    SccGui.clipped(graphics, this.font, nameOf(itemId), textX, rowY + 2, textW, SccGui.TEXT);
                    SccGui.clipped(graphics, this.font, itemId, textX, rowY + 12, textW, SccGui.MUTED);
                } else {
                    SccGui.clipped(graphics, this.font, itemId, textX, rowY + 2, textW, SccGui.TEXT);
                    SccGui.clipped(graphics, this.font, Component.translatable("scc.hidden.missing").getString(),
                            textX, rowY + 12, textW, SccGui.MUTED);
                }

                this.rowButton(index).render(graphics, this.font, mx, my);
                if (overRow) {
                    tooltip = Component.translatable("scc.hidden.showTip").getString();
                }
            }

            graphics.disableScissor();
            SccGui.verticalScrollbar(graphics, this.listX + this.listW - 6, this.listY, this.listH,
                    this.filtered.size(), 1, Math.max(1, this.listH / ROW), this.scroll / ROW);
        }

        this.showAll.active = !hidden().isEmpty();
        this.showAll.hidden = !this.showAll.active;
        SccButton.renderAll(this.buttons, graphics, this.font, mx, my);
        if (this.confirming) {
            this.renderConfirm(graphics, mouseX, mouseY);
        } else if (tooltip != null) {
            SccGui.tooltip(graphics, this.font, tooltip, mouseX, mouseY);
        }
    }

    private SccButton rowButton(int index) {
        String itemId = this.filtered.get(index);
        int rowY = this.listY + index * ROW - this.scroll;
        return new SccButton(Component.translatable("scc.hidden.show").getString(), () -> this.show(itemId))
                .bounds(this.listX + this.listW - 8 - SHOW_W, rowY + 3, SHOW_W, 16);
    }

    private void renderConfirm(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        graphics.fill(0, 0, this.width, this.height, -2013265920);
        int confirmW = Math.min(this.width - 16, 220);
        int confirmH = 64;
        int confirmX = (this.width - confirmW) / 2;
        int confirmY = this.height / 2 - 34;
        SccGui.panel(graphics, confirmX, confirmY, confirmW, confirmH, SccGui.BG);
        int lineY = confirmY + 8;

        for (FormattedCharSequence line : this.font.split(
                Component.translatable("scc.hidden.confirm", new Object[]{hidden().size()}), confirmW - 16)) {
            graphics.drawString(this.font, line, confirmX + 8, lineY, SccGui.TEXT, false);
            lineY += 10;
        }

        SccButton.renderAll(this.confirmButtons, graphics, this.font, mouseX, mouseY);
        graphics.pose().popPose();
    }

    @Override
    protected boolean modalOpen() {
        return this.confirming;
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (this.confirming) {
            for (SccButton confirm : this.confirmButtons) {
                if (confirm.click(mouseX, mouseY)) {
                    return true;
                }
            }

            this.confirming = false;
            return true;
        } else {
            for (SccButton entry : this.buttons) {
                if (entry.click(mouseX, mouseY)) {
                    return true;
                }
            }

            if (button == 0 && mouseX >= this.listX && mouseX < this.listX + this.listW - 8
                    && mouseY >= this.listY && mouseY < this.listY + this.listH) {
                int index = (int) ((mouseY - this.listY + this.scroll) / (double) ROW);
                if (index >= 0 && index < this.filtered.size()) {
                    SccButton.clickSound();
                    this.show(this.filtered.get(index));
                    return true;
                }
            }

            return super.sccMouseClicked(mouseX, mouseY, button);
        }
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.confirming) {
            return true;
        }

        this.scroll -= (int) (scrollY * ROW * 2.0);
        this.clampScroll();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (!this.confirming) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        if (keyCode == 256) {
            this.confirming = false;
        } else if (keyCode == 257 || keyCode == 335) {
            this.showAllNow();
        }

        return true;
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    public static void dev(String command) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.screen instanceof HiddenItemsScreen screen) {
            String[] parts = command.split(",", 2);
            switch (parts[0]) {
                case "search" -> screen.search.setValue(parts.length > 1 ? parts[1] : "");
                case "row" -> {
                    SccButton button = screen.rowButton(Integer.parseInt(parts[1]));
                    screen.mouseClicked(button.x + button.w / 2.0, button.y + button.h / 2.0, 0);
                }
                case "rowtext" -> screen.mouseClicked(screen.listX + 40,
                        screen.listY + Integer.parseInt(parts[1]) * ROW - screen.scroll + 8, 0);
                case "showall" -> screen.mouseClicked(screen.showAll.x + 4, screen.showAll.y + 4, 0);
                case "yes" -> {
                    SccButton button = screen.confirmButtons.get(0);
                    screen.mouseClicked(button.x + 4, button.y + 4, 0);
                }
                case "no" -> {
                    SccButton button = screen.confirmButtons.get(1);
                    screen.mouseClicked(button.x + 4, button.y + 4, 0);
                }
            }

            SuperCoolCalculator.LOGGER.info("[ui] hdev {}: confirming={} shown={} hidden={}",
                    new Object[]{command, screen.confirming, screen.filtered, hidden()});
        } else {
            SuperCoolCalculator.LOGGER.info("[ui] hdev {}: no hidden-items window open", command);
        }
    }
}
