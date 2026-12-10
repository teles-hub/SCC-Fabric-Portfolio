package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.CustomRecipeBook;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.RequesterPlanner;
import de.scc.calculator.network.FuelOrders;
import de.scc.calculator.network.ModuleSlots;
import de.scc.calculator.client.SccBigClient;
import de.scc.calculator.network.payload.ModuleSlotClickPayload;
import de.scc.calculator.network.payload.ModuleSlotOrderPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item.TooltipContext;
import net.minecraft.world.item.TooltipFlag.Default;
import org.jetbrains.annotations.Nullable;

/**
 * Client half of the virtual module slots: hover hints, a multi-candidate
 * picker and the order dialog.
 *
 * <p>The picker, hint and input handling follow the original SCC 1.6.5
 * {@code ModuleSlotClient} line by line. The original order window is
 * {@code OrderDialog}, which needs the client crafting simulator; this port
 * keeps a compact local dialog instead and sends the explicit amount through
 * {@link ModuleSlotOrderPayload}. {@code receive} keeps the original data flow
 * (plan context to {@link RequesterPlanner} and {@link CustomRecipeBook}) but
 * is entered with plain values because {@code ModuleSlotOpenPayload} is not
 * part of this port slice.</p>
 */
public final class ModuleSlotClient {
    public static final int NONE = Integer.MIN_VALUE;
    private static final int PICK_COLS = 9;
    private static final int ORDER_W = 180;
    private static final int ORDER_H = 48;
    private static final int MAX_ORDER = 4096;

    @Nullable private static Screen owner;
    private static int pickSlot = NONE;
    private static List<StackKey> pickItems = List.of();
    private static int pickX;
    private static int pickY;
    private static boolean pickOrder;
    private static boolean pickMax;

    private static int orderSlot = NONE;
    @Nullable private static StackKey orderItem;
    private static String orderText = "1";
    private static int orderX;
    private static int orderY;
    private static Map<StackKey, Long> orderStock = Map.of();
    private static boolean moving;
    private static double grabX;
    private static double grabY;

    private ModuleSlotClient() {
    }

    private static void claim(Screen screen) {
        if (owner != screen) {
            owner = screen;
            pickSlot = NONE;
            orderSlot = NONE;
            orderItem = null;
            orderText = "1";
            orderStock = Map.of();
            moving = false;
        }
    }

    public static boolean busy(Screen screen) {
        return owner == screen && (pickSlot != NONE || orderOpen());
    }

    public static List<StackKey> candidates(AbstractContainerMenu menu, int index) {
        Minecraft minecraft = Minecraft.getInstance();
        if (index == NONE || minecraft.level == null || minecraft.player == null) {
            return List.of();
        } else if (!(menu instanceof ModuleSlots.Menu)) {
            return List.of();
        } else {
            return !menu.getCarried().isEmpty() ? List.of() : ModuleSlots.candidateKeys(minecraft.level, menu, index);
        }
    }

    static int slotUnder(AbstractContainerMenu menu, @Nullable Slot slot, int fallback) {
        if (slot != null) {
            int index = menu.slots.indexOf(slot);
            return index >= 0 ? index : NONE;
        } else {
            return fallback;
        }
    }

    public static boolean mouseClicked(Screen screen, AbstractContainerMenu menu, int index,
                                       double mouseX, double mouseY, int button) {
        claim(screen);
        if (orderOpen()) {
            return orderClicked(mouseX, mouseY, button);
        }

        if (pickSlot == NONE) {
            if (button == 0 && menu instanceof ModuleSlots.Menu) {
                List<StackKey> items = candidates(menu, index);
                if (items.isEmpty()) {
                    return false;
                }
                SccButton.clickSound();
                if (items.size() == 1) {
                    if (Screen.hasControlDown()) {
                        openOrder(index, items.get(0), (int) mouseX, (int) mouseY);
                    } else {
                        send(menu, index, items.get(0), false, Screen.hasShiftDown());
                    }
                    return true;
                }
                pickSlot = index;
                pickItems = items;
                pickOrder = Screen.hasControlDown();
                pickMax = Screen.hasShiftDown();
                int width = pickWidth();
                pickX = Math.max(2, Math.min(screen.width - width - 2, (int) mouseX - width / 2));
                pickY = Math.max(2, (int) mouseY - 12 - pickHeight());
                return true;
            }
            return false;
        }

        int picked = pickIndexAt(mouseX, mouseY);
        if (picked >= 0 && button == 0) {
            SccButton.clickSound();
            StackKey key = pickItems.get(picked);
            boolean order = pickOrder || Screen.hasControlDown();
            boolean max = pickMax || Screen.hasShiftDown();
            if (order) {
                openOrder(pickSlot, key, (int) mouseX, (int) mouseY);
            } else {
                send(menu, pickSlot, key, false, max);
            }
        }
        pickSlot = NONE;
        return true;
    }

    public static boolean mouseScrolled(Screen screen, double mouseX, double mouseY, double delta) {
        if (owner != screen || !orderOpen()) {
            return false;
        }
        stepOrder((int) Math.signum(delta) * (Screen.hasShiftDown() ? 16 : 1));
        return true;
    }

    public static boolean mouseDragged(Screen screen, double mouseX, double mouseY, int button,
                                       double dragX, double dragY) {
        if (owner != screen || !orderOpen() || !moving || button != 0) {
            return false;
        }
        orderX = Math.max(2, (int) Math.round(mouseX - grabX));
        orderY = Math.max(2, (int) Math.round(mouseY - grabY));
        return true;
    }

    public static boolean mouseReleased(Screen screen, double mouseX, double mouseY, int button) {
        if (owner != screen || !orderOpen()) {
            return false;
        }
        moving = false;
        return true;
    }

    public static boolean keyPressed(Screen screen, int keyCode, int scanCode, int modifiers) {
        if (owner != screen) {
            return false;
        }
        if (orderOpen()) {
            return orderKeyPressed(keyCode);
        }
        if (pickSlot != NONE && keyCode == 256) {
            pickSlot = NONE;
            return true;
        }
        return false;
    }

    public static boolean charTyped(Screen screen, char character, int modifiers) {
        if (owner != screen || !orderOpen()) {
            return false;
        }
        if (character >= '0' && character <= '9' && orderText.length() < 7) {
            orderText = orderText.equals("0") ? String.valueOf(character) : orderText + character;
            return true;
        }
        return false;
    }

    private static void send(AbstractContainerMenu menu, int index, StackKey key, boolean order, boolean max) {
        PlatformNetworkClient.sendToServer(new ModuleSlotClickPayload(
                menu.containerId, index, key.encode(), order ? 1 : 0, max ? 0 : 1));
    }

    private static int pickCols() {
        return Math.max(1, Math.min(PICK_COLS, pickItems.size()));
    }

    private static int pickWidth() {
        return pickCols() * 18 + 4;
    }

    private static int pickHeight() {
        int rows = (pickItems.size() + PICK_COLS - 1) / PICK_COLS;
        return Math.max(1, rows) * 18 + 4;
    }

    private static int pickIndexAt(double mouseX, double mouseY) {
        if (pickSlot == NONE) {
            return -1;
        }
        if (mouseX < pickX + 2 || mouseY < pickY + 2) {
            return -1;
        }
        int column = (int) Math.floor((mouseX - pickX - 2.0) / 18.0);
        int row = (int) Math.floor((mouseY - pickY - 2.0) / 18.0);
        if (column >= 0 && column < pickCols() && row >= 0) {
            int index = row * PICK_COLS + column;
            return index < pickItems.size() ? index : -1;
        }
        return -1;
    }

    public static void render(Screen screen, AbstractContainerMenu menu, GuiGraphics graphics,
                              int mouseX, int mouseY, int index, boolean ownTip) {
        claim(screen);
        Font font = Minecraft.getInstance().font;
        if (orderOpen()) {
            renderOrder(graphics, font, mouseX, mouseY);
            return;
        }
        if (pickSlot == NONE) {
            if (!ownTip && index != NONE) {
                List<Component> lines = hint(menu, index, true);
                if (!lines.isEmpty()) {
                    SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
                }
            }
            return;
        }

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        SccGui.panel(graphics, pickX, pickY, pickWidth(), pickHeight(), SccGui.BG);
        for (int entry = 0; entry < pickItems.size(); entry++) {
            int x = pickX + 2 + entry % PICK_COLS * 18;
            int y = pickY + 2 + entry / PICK_COLS * 18;
            SccGui.slot(graphics, x, y);
            graphics.renderItem(pickItems.get(entry).display(), x + 1, y + 1);
        }
        graphics.pose().popPose();

        int hovered = pickIndexAt(mouseX, mouseY);
        List<Component> lines = new ArrayList<>();
        if (hovered >= 0) {
            lines.add(pickItems.get(hovered).display().getHoverName().copy().withStyle(ChatFormatting.WHITE));
            describe(pickItems.get(hovered).display(), lines);
        } else {
            lines.add(Component.translatable("scc.gui.moduleslot.pick").withStyle(ChatFormatting.GOLD));
        }
        lines.add(Component.translatable("scc.gui.module.click.add").withStyle(ChatFormatting.DARK_GRAY));
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 500.0F);
        SccGui.tooltip(graphics, font, lines, mouseX, pickY + pickHeight() + 16);
        graphics.pose().popPose();
    }

    private static void describe(ItemStack stack, List<Component> lines) {
        try {
            Minecraft minecraft = Minecraft.getInstance();
            List<Component> tooltip = stack.getTooltipLines(
                    TooltipContext.of(minecraft.level), minecraft.player, Default.NORMAL);
            for (int line = 1; line < tooltip.size(); line++) {
                lines.add(tooltip.get(line));
            }
        } catch (Throwable ignored) {
        }
    }

    public static List<Component> hint(AbstractContainerMenu menu, int index, boolean withName) {
        List<StackKey> candidates = candidates(menu, index);
        if (candidates.isEmpty()) {
            return List.of();
        }

        List<Component> lines = new ArrayList<>(4);
        if (withName) {
            if (candidates.size() == 1) {
                lines.add(candidates.get(0).display().getHoverName().copy().withStyle(ChatFormatting.GOLD));
                describe(candidates.get(0).display(), lines);
            } else {
                lines.add(Component.translatable("scc.gui.moduleslot.empty").withStyle(ChatFormatting.GOLD));
            }
        }
        lines.add(Component.translatable("scc.gui.module.click.add").withStyle(ChatFormatting.DARK_GRAY));
        Minecraft minecraft = Minecraft.getInstance();
        int room = 0;
        for (StackKey key : candidates) {
            room = Math.max(room, ModuleSlots.room(minecraft.level, menu, index, key));
        }
        if (room > 1) {
            lines.add(Component.translatable("scc.gui.moduleslot.stack", room).withStyle(ChatFormatting.DARK_GRAY));
        }
        lines.add(Component.translatable("scc.gui.moduleslot.network").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    /**
     * Original entry point of {@code ModuleSlotOpenPayload}: stores the planner
     * context and opens the order dialog for a virtual slot.
     */
    public static void receive(int containerId, int slot, StackKey item, FuelOrders.PlanContext context, int amount) {
        if (item == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof SccContainerScreen<?> screen)
                || screen.getMenu().containerId != containerId) {
            return;
        }
        claim(screen);
        if (context != null) {
            CustomRecipeBook.set(context.custom());
            orderStock = RequesterPlanner.apply(context);
        } else {
            orderStock = Map.of();
        }
        openOrder(slot, item, screen.width / 2, screen.height / 2);
        if (amount > 1) {
            presetAmount(amount);
        }
    }

    private static void confirm(SccContainerScreen<?> screen, StackKey item, int amount) {
        if (screen == null || item == null || orderItem == null || !orderItem.equals(item)) {
            return;
        }
        SccBigClient.toServer(new ModuleSlotOrderPayload(
                screen.getMenu().containerId, orderSlot, orderItem.encode(), amount));
    }

    public static String dev(String command) {
        if (orderOpen() && orderItem != null) {
            if (command.startsWith("confirm") && owner instanceof SccContainerScreen<?> screen) {
                int amount = command.length() > 7 ? Integer.parseInt(command.substring(7)) : 1;
                StackKey item = orderItem;
                int slot = orderSlot;
                confirm(screen, item, amount);
                closeOrder();
                return "confirmed slot " + slot + " " + amount + "x " + item.encode();
            }
            return "open for slot " + orderSlot + " " + orderItem.encode() + ", stock entries " + orderStock.size();
        }
        return pickSlot != NONE
                ? "picker open for slot " + pickSlot + ": " + pickItems.size() + " items"
                : "no module slot order window open";
    }

    // ---- local order dialog (stands in for the original OrderDialog) ----

    private static boolean orderOpen() {
        return orderSlot != NONE;
    }

    private static void openOrder(int index, StackKey key, int centerX, int centerY) {
        orderSlot = index;
        orderItem = key;
        orderText = "1";
        moving = false;
        orderX = Math.max(2, centerX - ORDER_W / 2);
        orderY = Math.max(2, centerY - ORDER_H / 2);
    }

    private static void closeOrder() {
        orderSlot = NONE;
        orderItem = null;
        orderText = "1";
        moving = false;
    }

    private static void presetAmount(int amount) {
        orderText = Integer.toString(Math.max(1, Math.min(MAX_ORDER, amount)));
    }

    private static int orderAmount() {
        if (orderText.isEmpty()) {
            return 1;
        }
        try {
            return Math.max(1, Math.min(MAX_ORDER, Integer.parseInt(orderText)));
        } catch (NumberFormatException invalid) {
            return 1;
        }
    }

    private static void stepOrder(int delta) {
        orderText = Integer.toString(Math.max(1, Math.min(MAX_ORDER, orderAmount() + delta)));
    }

    private static boolean orderClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (over(mouseX, mouseY, orderX + 6, orderY + 32, 14, 12)) {
                stepOrder(Screen.hasShiftDown() ? -16 : -1);
                return true;
            }
            if (over(mouseX, mouseY, orderX + 74, orderY + 32, 14, 12)) {
                stepOrder(Screen.hasShiftDown() ? 16 : 1);
                return true;
            }
            if (over(mouseX, mouseY, orderX + 90, orderY + 32, 70, 12)) {
                if (owner instanceof SccContainerScreen<?> screen) {
                    confirm(screen, orderItem, orderAmount());
                }
                closeOrder();
                return true;
            }
            if (over(mouseX, mouseY, orderX + 162, orderY + 32, 12, 12)) {
                closeOrder();
                return true;
            }
            if (over(mouseX, mouseY, orderX, orderY, ORDER_W, 13)) {
                moving = true;
                grabX = mouseX - orderX;
                grabY = mouseY - orderY;
                return true;
            }
        } else if (button == 1) {
            closeOrder();
            return true;
        }
        return true;
    }

    private static boolean orderKeyPressed(int keyCode) {
        if (keyCode == 256) {
            closeOrder();
            return true;
        }
        if (keyCode == 257 || keyCode == 335) {
            if (owner instanceof SccContainerScreen<?> screen) {
                confirm(screen, orderItem, orderAmount());
            }
            closeOrder();
            return true;
        }
        if (keyCode == 259) {
            if (!orderText.isEmpty()) {
                orderText = orderText.substring(0, orderText.length() - 1);
            }
            return true;
        }
        return true;
    }

    private static void renderOrder(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        SccGui.panel(graphics, orderX, orderY, ORDER_W, ORDER_H, SccGui.BG);
        SccGui.header(graphics, orderX + 1, orderY + 1, ORDER_W - 2, 12);
        if (orderItem == null) {
            return;
        }
        ItemStack stack = orderItem.display();
        graphics.renderItem(stack, orderX + 6, orderY + 15);
        SccGui.clipped(graphics, font, stack.getHoverName().getString(),
                orderX + 26, orderY + 4, ORDER_W - 32, SccGui.TEXT);
        long stock = orderStock.getOrDefault(orderItem, 0L);
        SccGui.clipped(graphics, font, Component.translatable("scc.gui.order.amount").getString()
                        + (stock > 0 ? "  ·  " + SccGui.num(stock) : ""),
                orderX + 26, orderY + 16, ORDER_W - 32, SccGui.MUTED);
        button(graphics, font, orderX + 6, orderY + 32, 14, "-",
                over(mouseX, mouseY, orderX + 6, orderY + 32, 14, 12));
        graphics.fill(orderX + 22, orderY + 32, orderX + 72, orderY + 44, SccGui.INSET_BG);
        SccGui.clipped(graphics, font, orderText, orderX + 25, orderY + 34, 46, SccGui.ACCENT);
        button(graphics, font, orderX + 74, orderY + 32, 14, "+",
                over(mouseX, mouseY, orderX + 74, orderY + 32, 14, 12));
        button(graphics, font, orderX + 90, orderY + 32, 70,
                Component.translatable("scc.gui.order.confirm").getString(),
                over(mouseX, mouseY, orderX + 90, orderY + 32, 70, 12));
        button(graphics, font, orderX + 162, orderY + 32, 12, "x",
                over(mouseX, mouseY, orderX + 162, orderY + 32, 12, 12));
    }

    private static void button(GuiGraphics graphics, Font font, int x, int y, int width,
                               String label, boolean hovered) {
        SccUiTheme.button(graphics, x, y, width, 12, hovered);
        SccGui.clipped(graphics, font, label, x + 2, y + 2, width - 3, SccUiTheme.TEXT);
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
