package de.scc.calculator.client.screen;

import de.scc.calculator.network.ControllerRegistry;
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

    /** Original SccPowerGrid.groupById colour, reproduced exactly. */
    static int groupColour(String id) {
        return switch (id == null ? "" : id) {
            case "cables" -> -11115910;
            case "storage" -> -12269408;
            case "terminals" -> -9460993;
            case "wireless" -> -10499592;
            case "logistics" -> -3616548;
            case "harvesters" -> -3118081;
            case "distributor" -> -30080;
            case "charging" -> -14802;
            case "export" -> -2056128;
            case "forge" -> -38339;
            case "accelerators" -> -6625537;
            case "machines" -> -2047904;
            case "crafters" -> -4944641;
            case "defense" -> -2074006;
            default -> -7563610;
        };
    }

    /** Original SccPowerGrid.sourceById colour, including the transfer gradient. */
    static int sourceColour(String id) {
        String source = id == null ? "" : id;
        switch (source) {
            case "controller": return -10695830;
            case "transfer": return -6561654;
            case "other": return -8412278;
            case "stellar_cradle": return -20904;
            case "photons": return -8054;
            default:
                break;
        }
        if (source.startsWith("transfer@") || source.startsWith("transfer#")) {
            int offset = Math.floorMod(source.hashCode(), 7) * 14 - 42;
            int red = Math.max(0, Math.min(255, 155 + offset));
            int green = Math.max(0, Math.min(255, 224 + offset / 2));
            int blue = Math.max(0, Math.min(255, 138 + offset));
            return 0xFF000000 | red << 16 | green << 8 | blue;
        }
        return 0xFF000000 | -10444704 | source.hashCode() & 2039583;
    }

    /** Colour of the controller's own power group, reused by the power panel. */
    static int controllerGroupColour() {
        return groupColour("machines");
    }

    static String controllerName() {
        return ControllerRegistry.CONTROLLER_BLOCK.get().getName().getString();
    }
}
