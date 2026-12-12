package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccGreatCrafterMenu;
import de.scc.calculator.network.SccTier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

/**
 * Great Crafter status screen. The formation block, capacity bar and busy
 * counter are live from the menu; the original per-slot job list needs the
 * server ledger on the client and stays out of this adaptation.
 */
public final class SccGreatCrafterScreen extends SccContainerScreen<SccGreatCrafterMenu> {
    private static final int STAGE_Y = 18;
    private static final int STAGE_H = 24;
    private static final int LIST_Y = 46;
    private static final int LIST_H = 92;

    public SccGreatCrafterScreen(SccGreatCrafterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 170;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
        this.inventoryLabelY = 10000;
    }

    @Override protected int frameRgb() {
        return tierRgb(menu.tier());
    }

    @Override protected String frameBadge() {
        return tierName(menu.tier());
    }

    @Override protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, leftPos, topPos, imageWidth, imageHeight, SccGui.BG);
        SccGui.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);

        SccTier tier = menu.tier();
        int rgb = tierRgb(tier);
        StarFx.stage(graphics, leftPos + 7, topPos + STAGE_Y, imageWidth - 14, STAGE_H, rgb, menu.pos().asLong());

        boolean formed = menu.complete();
        boolean busy = formed && menu.busySlots() > 0;
        StarFx.statusDot(graphics, leftPos + 14, topPos + STAGE_Y + 9, formed ? 5635993 : 16756810, busy);

        String line1;
        String line2;
        if (formed) {
            line1 = Component.translatable("scc.gui.greatcrafter.formed", menu.units()).getString();
            line2 = Component.translatable("scc.gui.greatcrafter.rate",
                    menu.unitCapacity(), menu.speed()).getString();
        } else if (menu.blocked()) {
            line1 = Component.translatable("scc.gui.greatcrafter.blocked").getString();
            line2 = Component.translatable("scc.gui.greatcrafter.blocked.sub").getString();
        } else {
            line1 = Component.translatable("scc.gui.greatcrafter.incomplete").getString();
            line2 = Component.translatable("scc.gui.greatcrafter.missing",
                    menu.missingDecks(), menu.missingPillars()).getString();
        }
        SccGui.fitted(graphics, font, line1, leftPos + 24, topPos + STAGE_Y + 3, imageWidth - 36, -1);
        SccGui.fitted(graphics, font, line2, leftPos + 24, topPos + STAGE_Y + 13, imageWidth - 36, SccGui.MUTED);

        StarFx.stage(graphics, leftPos + 7, topPos + LIST_Y, imageWidth - 14, LIST_H, rgb, menu.pos().asLong() + 7L);
        String label = Component.translatable("scc.gui.greatcrafter.slots",
                menu.busySlots(), menu.fullCapacity()).getString();
        SccGui.fitted(graphics, font, label, leftPos + 16, topPos + LIST_Y + LIST_H / 2 - 4,
                imageWidth - 32, SccGui.MUTED);

        int barY = topPos + LIST_Y + LIST_H + 6;
        float progress = menu.fullCapacity() <= 0 ? 0.0F
                : Math.min(1.0F, (float) menu.busySlots() / menu.fullCapacity());
        StarFx.glassBar(graphics, leftPos + 8, barY, imageWidth - 16, 7, progress, rgb);
    }

    @Override protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        int x = leftPos + 7;
        int y = topPos + STAGE_Y;
        if (mouseX < x || mouseX >= x + imageWidth - 14 || mouseY < y || mouseY >= y + STAGE_H) return;

        java.util.ArrayList<Component> lines = new java.util.ArrayList<>();
        lines.add(Component.translatable("scc.gui.greatcrafter.tip1", menu.units()));
        lines.add(Component.translatable("scc.gui.greatcrafter.tip2").withStyle(ChatFormatting.GRAY));
        if (!menu.complete() && menu.hasFirstMissing()) {
            BlockPos first = menu.firstMissing();
            if (first != null) {
                lines.add(Component.translatable("scc.gui.greatcrafter.first", first.toShortString())
                        .withStyle(ChatFormatting.GOLD));
            }
        }
        SccGui.tooltip(graphics, font, lines, mouseX, mouseY);
    }
}
