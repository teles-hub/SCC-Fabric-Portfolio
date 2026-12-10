package de.scc.calculator.client;

import de.scc.calculator.network.WrenchModes;
import de.scc.calculator.registry.SccItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Draws the wrench's current lending mode above the hotbar area, ported from
 * SCC 1.6.5 {@code WrenchHud}. The original hooked the HOTBAR GUI layer; Fabric
 * renders this after the HUD, at the same top-left coordinates.
 */
public final class WrenchHud {

    private WrenchHud() {
    }

    public static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.options.hideGui) {
            return;
        }

        ItemStack wrench = wrenchInHand(player);
        if (wrench == null) {
            return;
        }

        Item selected = WrenchModes.selected(wrench);
        if (selected == null || selected == SccItems.WRENCH.get()) {
            return;
        }

        ItemStack icon = new ItemStack(selected);
        graphics.renderItem(icon, 8, 8);
        graphics.drawString(minecraft.font, Component.empty().append(icon.getHoverName()), 28, 13, -1511947, true);
    }

    @Nullable
    private static ItemStack wrenchInHand(Player player) {
        ItemStack main = player.getMainHandItem();
        if (main.getItem() == SccItems.WRENCH.get()) {
            return main;
        }

        ItemStack offhand = player.getOffhandItem();
        return offhand.getItem() == SccItems.WRENCH.get() ? offhand : null;
    }
}
