package de.scc.calculator.client.screen;

import de.scc.calculator.network.ControllerRegistry;
import de.scc.calculator.network.SccPowerGrid;
import de.scc.calculator.network.payload.ControllerConfigPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Small shared helpers of the four controller panels.
 *
 * <p>Replaces the client helpers the original panels used but this slice does
 * not have yet: {@code SccSettings} (button decoration), {@code StarFx}
 * (stars/alpha), {@code ItemPickerScreen} (the item in hand is used instead)
 * and {@code SccBig}/{@code RecipeRulePayload} (sends {@code ControllerConfigPayload}
 * through the existing network guard).</p>
 */
final class ControllerPanelSupport {
    private ControllerPanelSupport() { }

    static boolean locked(ControllerScreenState state) {
        return state.menu().remote();
    }

    static Component lockedLine() {
        return Component.translatable("scc.gui.controller.remote.locked")
                .withStyle(net.minecraft.ChatFormatting.RED);
    }

    /** Sends a controller operation; a no-op until the payload is registered. */
    static void send(BlockPos pos, String operation) {
        if (pos == null || operation == null) return;
        if (!ClientPlayNetworking.canSend(ControllerConfigPayload.TYPE)) return;
        ClientPlayNetworking.send(new ControllerConfigPayload(pos, operation));
    }

    static SccButton action(SccButton button, @Nullable String glyph,
                            Component title, @Nullable Component tip) {
        if (glyph != null) button.glyph(glyph);
        button.describe(title, null, tip);
        return button;
    }

    static SccButton toggle(SccButton button, boolean on, Component title, @Nullable Component tip) {
        button.toggled(on);
        button.describe(title, Component.translatable(on ? "scc.settings.on" : "scc.settings.off"), tip);
        return button;
    }

    static SccButton lock(SccButton button, boolean locked, Component lockedLine) {
        if (!locked) return button;
        button.active = false;
        java.util.List<Component> lines = new java.util.ArrayList<>();
        if (button.tipLines != null) lines.addAll(button.tipLines);
        else if (button.tooltip != null) lines.add(Component.literal(button.tooltip));
        lines.add(lockedLine);
        button.tipLines = lines;
        return button;
    }

    static ItemStack heldItem() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
    }

    static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    static int argb(int rgb, float alpha) {
        int a = Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F);
        return a << 24 | rgb & 0xFFFFFF;
    }

    static void star(GuiGraphics graphics, int x, int y, int radius, int color) {
        graphics.fill(x - radius, y, x + radius + 1, y + 1, color);
        graphics.fill(x, y - radius, x + 1, y + radius + 1, color);
        graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
    }

    /** Original SccPowerGrid.groupById colour, including the unknown-group fallback. */
    static int groupColour(String id) {
        SccPowerGrid.Group group = SccPowerGrid.groupById(id == null ? "" : id);
        return group == null ? -7563610 : group.colour();
    }

    /** Original SccPowerGrid.sourceById colour, including the transfer gradient. */
    static int sourceColour(String id) {
        return SccPowerGrid.sourceById(id == null ? "" : id).colour();
    }

    /** Colour of the controller's own power group, reused by the power panel. */
    static int controllerGroupColour() {
        return groupColour("machines");
    }

    static String controllerName() {
        return ControllerRegistry.CONTROLLER_BLOCK.get().getName().getString();
    }
}
