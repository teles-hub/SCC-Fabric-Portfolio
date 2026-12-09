package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.ModuleSlots;
import de.scc.calculator.network.payload.ModuleSlotClickPayload;
import de.scc.calculator.network.payload.ModuleSlotOrderPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Client half of the virtual module slots: hover hints, a multi-candidate
 * picker and a small order-amount dialog. It mirrors the original
 * {@code ModuleSlotClient} without the RequesterPlanner integration the port
 * does not have.
 */
public final class ModuleSlotClient {
    public static final int NONE = Integer.MIN_VALUE;
    private static final int PICK_COLS = 9;

    @Nullable private static Screen owner;
    private static int pickSlot = NONE;
    private static List<StackKey> pickItems = List.of();
    private static int pickX;
    private static int pickY;
    private static boolean pickOrder;
    private static boolean pickMax;

    private static int orderSlot = NONE;
    @Nullable private static StackKey orderItem;
    private static int orderAmount = 1;
    private static int orderX;
    private static int orderY;

    private ModuleSlotClient() {
    }

    private static void claim(Screen screen) {
        if (owner == screen) return;
        owner = screen;
        pickSlot = NONE;
        orderSlot = NONE;
        orderItem = null;
    }

    public static boolean busy(Screen screen) {
        return owner == screen && (pickSlot != NONE || orderSlot != NONE);
    }

    public static List<StackKey> candidates(AbstractContainerMenu menu, int index) {
        Minecraft minecraft = Minecraft.getInstance();
        if (index == NONE || minecraft.level == null || minecraft.player == null) return List.of();
        if (!(menu instanceof ModuleSlots.Menu)) return List.of();
        if (!menu.getCarried().isEmpty()) return List.of();
        return ModuleSlots.candidateKeys(minecraft.level, menu, index);
    }

    /** Handles one click on a virtual slot. Returns true when the click was consumed. */
    public static boolean mouseClicked(Screen screen, AbstractContainerMenu menu, int index,
                                       double mouseX, double mouseY, int button) {
        claim(screen);
        if (orderSlot != NONE) {
            if (button == 0) {
                if (over(mouseX, mouseY, orderX + 6, orderY + 28, 14, 12)) {
                    orderAmount = Math.max(1, orderAmount - (Screen.hasShiftDown() ? 16 : 1));
                    return true;
                }
                if (over(mouseX, mouseY, orderX + 74, orderY + 28, 14, 12)) {
                    orderAmount = Math.min(4096, orderAmount + (Screen.hasShiftDown() ? 16 : 1));
                    return true;
                }
                if (over(mouseX, mouseY, orderX + 92, orderY + 28, 24, 12)) {
                    sendOrder(menu);
                    closeOrder();
                    return true;
                }
                if (over(mouseX, mouseY, orderX + 30, orderY + 28, 40, 12)) {
                    sendClick(menu, orderSlot, orderItem, ModuleSlots.CLICK_ORDER, orderAmount);
                    closeOrder();
                    return true;
                }
            }
            if (button == 1) {
                closeOrder();
                return true;
            }
            return true;
        }
        if (pickSlot != NONE) {
            int picked = pickIndexAt(mouseX, mouseY);
            if (button == 0 && picked >= 0) {
                StackKey key = pickItems.get(picked);
                if (pickOrder || Screen.hasControlDown()) {
                    openOrder(pickSlot, key, pickX, pickY);
                } else {
                    sendClick(menu, pickSlot, key, ModuleSlots.CLICK,
                            pickMax || Screen.hasShiftDown() ? 0 : 1);
                }
            }
            pickSlot = NONE;
            return true;
        }
        if (index == NONE) return false;

        if (button == 1) {
            sendClick(menu, index, null, ModuleSlots.CLICK_REMOVE, 1);
            return true;
        }
        if (button != 0) return false;
        List<StackKey> candidates = candidates(menu, index);
        if (candidates.isEmpty()) {
            if (Screen.hasShiftDown()) {
                sendClick(menu, index, null, ModuleSlots.CLICK_REMOVE, 1);
                return true;
            }
            return false;
        }
        if (Screen.hasControlDown()) {
            openOrder(index, candidates.get(0), (int) mouseX, (int) mouseY);
            return true;
        }
        if (candidates.size() == 1) {
            sendClick(menu, index, candidates.get(0), ModuleSlots.CLICK,
                    Screen.hasShiftDown() ? 0 : 1);
            return true;
        }
        pickSlot = index;
        pickItems = candidates;
        pickOrder = Screen.hasControlDown();
        pickMax = Screen.hasShiftDown();
        int width = pickWidth();
        pickX = Math.max(2, Math.min(screen.width - width - 2, (int) mouseX - width / 2));
        pickY = Math.max(2, (int) mouseY - 12 - pickHeight());
        return true;
    }

    private static void openOrder(int index, StackKey key, int x, int y) {
        orderSlot = index;
        orderItem = key;
        orderAmount = 1;
        orderX = Math.max(4, x - 50);
        orderY = Math.max(4, y - 40);
    }

    private static void closeOrder() {
        orderSlot = NONE;
        orderItem = null;
    }

    private static void sendOrder(AbstractContainerMenu menu) {
        if (orderItem == null) return;
        PlatformNetworkClient.sendToServer(new ModuleSlotOrderPayload(
                menu.containerId, orderSlot, orderItem.encode(), orderAmount));
    }

    private static void sendClick(AbstractContainerMenu menu, int index, @Nullable StackKey key,
                                  int how, int count) {
        PlatformNetworkClient.sendToServer(new ModuleSlotClickPayload(
                menu.containerId, index, key == null ? "" : key.encode(), how, count));
    }

    public static void render(Screen screen, AbstractContainerMenu menu, GuiGraphics graphics,
                              int mouseX, int mouseY, int index, boolean ownTip) {
        claim(screen);
        Font font = Minecraft.getInstance().font;
        if (orderSlot != NONE) {
            renderOrder(graphics, font, mouseX, mouseY);
            return;
        }
        if (pickSlot != NONE) {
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
            } else {
                lines.add(Component.translatable("scc.gui.moduleslot.pick").withStyle(ChatFormatting.GOLD));
            }
            lines.add(Component.translatable("scc.gui.module.click.add").withStyle(ChatFormatting.DARK_GRAY));
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 500.0F);
            SccGui.tooltip(graphics, font, lines, mouseX, pickY + pickHeight() + 16);
            graphics.pose().popPose();
            return;
        }
        if (!ownTip && index != NONE) {
            List<Component> hint = hint(menu, index, true);
            if (!hint.isEmpty()) SccGui.tooltip(graphics, font, hint, mouseX, mouseY);
        }
    }

    private static void renderOrder(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        SccGui.panel(graphics, orderX, orderY, 120, 46, SccGui.BG);
        SccGui.header(graphics, orderX + 1, orderY + 1, 118, 12);
        if (orderItem == null) return;
        ItemStack stack = orderItem.display();
        graphics.renderItem(stack, orderX + 6, orderY + 16);
        SccGui.clipped(graphics, font, stack.getHoverName().getString(), orderX + 26, orderY + 8, 88, SccGui.TEXT);
        SccGui.clipped(graphics, font, Integer.toString(orderAmount), orderX + 46, orderY + 20, 24, SccGui.ACCENT);
        button(graphics, orderX + 6, orderY + 28, 14, "-", over(mouseX, mouseY, orderX + 6, orderY + 28, 14, 12));
        button(graphics, orderX + 74, orderY + 28, 14, "+", over(mouseX, mouseY, orderX + 74, orderY + 28, 14, 12));
        button(graphics, orderX + 30, orderY + 28, 40, "order", over(mouseX, mouseY, orderX + 30, orderY + 28, 40, 12));
        button(graphics, orderX + 92, orderY + 28, 24, "ok", over(mouseX, mouseY, orderX + 92, orderY + 28, 24, 12));
    }

    private static void button(GuiGraphics graphics, int x, int y, int width, String label, boolean hovered) {
        SccUiTheme.button(graphics, x, y, width, 12, hovered);
        graphics.drawString(Minecraft.getInstance().font, label, x + 2, y + 2, SccUiTheme.TEXT, false);
    }

    public static List<Component> hint(AbstractContainerMenu menu, int index, boolean withName) {
        List<StackKey> candidates = candidates(menu, index);
        if (candidates.isEmpty()) {
            Minecraft minecraft = Minecraft.getInstance();
            ModuleSlots.Host host = minecraft.level == null ? null : ModuleSlots.host(minecraft.level, menu);
            int slot = menu instanceof ModuleSlots.Menu moduleMenu ? moduleMenu.moduleSlotOf(index) : -1;
            ItemStack installed = host != null && slot >= 0 ? host.moduleCopy(slot) : ItemStack.EMPTY;
            if (installed.isEmpty()) return List.of();
            List<Component> lines = new ArrayList<>(2);
            lines.add(installed.getHoverName().copy().withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("scc.gui.module.click.remove").withStyle(ChatFormatting.DARK_GRAY));
            return lines;
        }
        List<Component> lines = new ArrayList<>(4);
        if (withName) {
            if (candidates.size() == 1) {
                lines.add(candidates.get(0).display().getHoverName().copy().withStyle(ChatFormatting.GOLD));
            } else {
                lines.add(Component.translatable("scc.gui.moduleslot.empty").withStyle(ChatFormatting.GOLD));
            }
        }
        lines.add(Component.translatable("scc.gui.module.click.add").withStyle(ChatFormatting.DARK_GRAY));
        Minecraft minecraft = Minecraft.getInstance();
        int room = 0;
        for (StackKey key : candidates) room = Math.max(room, ModuleSlots.room(minecraft.level, menu, index, key));
        if (room > 1) {
            lines.add(Component.translatable("scc.gui.moduleslot.stack", room).withStyle(ChatFormatting.DARK_GRAY));
        }
        lines.add(Component.translatable("scc.gui.moduleslot.network").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    public static boolean keyPressed(Screen screen, int keyCode, int scanCode, int modifiers) {
        if (owner != screen) return false;
        if (orderSlot != NONE) {
            if (keyCode == 256) {
                closeOrder();
                return true;
            }
            if (keyCode == 257 || keyCode == 335) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.player != null) {
                    sendOrder(minecraft.player.containerMenu);
                }
                closeOrder();
                return true;
            }
            return true;
        }
        if (pickSlot != NONE && keyCode == 256) {
            pickSlot = NONE;
            return true;
        }
        return false;
    }

    private static int pickWidth() {
        return Math.max(1, Math.min(PICK_COLS, pickItems.size())) * 18 + 4;
    }

    private static int pickHeight() {
        int rows = Math.max(1, (pickItems.size() + PICK_COLS - 1) / PICK_COLS);
        return rows * 18 + 4;
    }

    private static int pickIndexAt(double mouseX, double mouseY) {
        if (pickSlot == NONE) return -1;
        if (mouseX < pickX + 2 || mouseY < pickY + 2) return -1;
        int column = (int) Math.floor((mouseX - pickX - 2) / 18.0);
        int row = (int) Math.floor((mouseY - pickY - 2) / 18.0);
        if (column < 0 || column >= Math.min(PICK_COLS, pickItems.size()) || row < 0) return -1;
        int index = row * PICK_COLS + column;
        return index < pickItems.size() ? index : -1;
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
