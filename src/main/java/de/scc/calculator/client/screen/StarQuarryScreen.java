package de.scc.calculator.client.screen;

import de.scc.calculator.network.QuarryTierProfile;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.StarQuarryMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Control panel for the Star Quarry, styled like the original SCC screens. */
public final class StarQuarryScreen extends AbstractContainerScreen<StarQuarryMenu> {
    private final List<SccStyledButton> fieldButtons = new ArrayList<>();

    public StarQuarryScreen(StarQuarryMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 292;
        imageHeight = 282;
        titleLabelX = 8;
        titleLabelY = 4;
        inventoryLabelY = 186;
    }

    @Override
    protected void init() {
        super.init();
        fieldButtons.clear();
        addRenderableWidget(action("scc.gui.quarry.action.run", StarQuarryMenu.ACTION_RUN, 8, 8, 76, 20));
        addRenderableWidget(action("scc.gui.quarry.action.restart", StarQuarryMenu.ACTION_RESTART, 88, 8, 76, 20));
        addRenderableWidget(action("scc.gui.quarry.action.refill", StarQuarryMenu.ACTION_REFILL, 168, 8, 54, 20));
        addRenderableWidget(action("scc.gui.quarry.action.fluids", StarQuarryMenu.ACTION_REPLACE_FLUIDS, 226, 8, 58, 20));
        addRenderableWidget(action("scc.gui.quarry.action.scan", StarQuarryMenu.ACTION_SCAN, 228, 32, 56, 18));

        for (int field = 0; field < 6; field++) {
            final int index = field;
            int y = 118 + field * 10;
            SccStyledButton decrease = new SccStyledButton(leftPos + 92, topPos + y, 10, 10,
                    Component.literal("-"), button -> click(StarQuarryMenu.ACTION_FIELD + index * 8));
            SccStyledButton increase = new SccStyledButton(leftPos + 104, topPos + y, 10, 10,
                    Component.literal("+"), button -> click(StarQuarryMenu.ACTION_FIELD + index * 8 + 1));
            fieldButtons.add(decrease);
            fieldButtons.add(increase);
            addRenderableWidget(decrease);
            addRenderableWidget(increase);
        }
        updateFieldButtons();
    }

    /** Orbital mode has no area fields, so its adjusters would only cover the haul info text. */
    private void updateFieldButtons() {
        boolean orbital = menu.orbital();
        for (SccStyledButton button : fieldButtons) button.visible = !orbital;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateFieldButtons();
    }

    private SccStyledButton action(String key, int id, int x, int y, int w, int h) {
        return new SccStyledButton(leftPos + x, topPos + y, w, h,
                Component.translatable(key), button -> click(id));
    }

    private void click(int action) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, action);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        // Area map: a compact top-down hologram of the configured excavation.
        SccUiTheme.panel(graphics, leftPos + 6, topPos + 54, imageWidth - 12, 38);
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 12; column++) {
                int shade = (row + column) % 2 == 0 ? SccUiTheme.SLOT_FACE : 0xFF18202B;
                graphics.fill(leftPos + 12 + column * 22, topPos + 58 + row * 8,
                        leftPos + 32 + column * 22, topPos + 64 + row * 8, shade);
            }
        }
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 96, 6, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 124, topPos + 96, 9, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 65, topPos + 198, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 65, topPos + 256, 9, 1);
        SccUiTheme.slotGrid(graphics, leftPos + 27, topPos + 248, 1, 1);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, SccUiTheme.TEXT, false);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.quarry.status", statusText(menu.status())).getString(),
                8, 30, imageWidth - 16, statusColor(menu.status()));
        if (menu.orbital()) {
            renderOrbital(graphics);
        } else {
            for (int field = 0; field < 6; field++) {
                graphics.drawString(font, Component.translatable("scc.gui.quarry.f." + field),
                        12, 120 + field * 10, SccUiTheme.MUTED, false);
                graphics.drawString(font, Integer.toString(menu.field(field)),
                        78, 120 + field * 10, SccUiTheme.TEXT, false);
            }
        }
        graphics.drawString(font, Component.translatable("scc.gui.quarry.mined", menu.mined()),
                12, 182, SccUiTheme.MUTED, false);
        graphics.drawString(font, Component.translatable("container.inventory"),
                65, inventoryLabelY, SccUiTheme.MUTED, false);
    }

    /** Orbital mode replaces the six area rows with the haul summary of the current tier. */
    private void renderOrbital(GuiGraphics graphics) {
        long hauls = menu.mined();
        int kinds = menu.orbitalKinds();
        String seconds = String.format(Locale.ROOT, "%.1f",
                QuarryTierProfile.defaults(menu.tier()).orbitalTicks() / 20.0);
        Component summary = kinds > 0
                ? Component.translatable("scc.gui.quarry.info.orbital.ores", hauls, kinds, seconds)
                : Component.translatable("scc.gui.quarry.info.orbital.loot", hauls, seconds);
        SccUiTheme.clipped(graphics, font, summary.getString(), 12, 120, imageWidth - 24, SccUiTheme.TEXT);
        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.quarry.info.orbital", hauls,
                        StarQuarryBlockEntity.orbitalFe(), seconds).getString(),
                12, 134, imageWidth - 24, SccUiTheme.MUTED);
    }

    private static String statusText(String raw) {
        String key = switch (raw == null ? "unknown" : raw) {
            case "mining" -> "scc.gui.quarry.st.working";
            case "no_energy", "no_energy_network", "providers_unavailable" -> "scc.gui.quarry.st.nopower";
            case "waiting_for_chunk" -> "scc.gui.quarry.st.unloaded";
            case "protected" -> "scc.gui.quarry.st.protected";
            case "idle" -> "scc.gui.quarry.st.idle";
            case "paused_after_load", "paused_on_shutdown", "engine_not_bound", "error" -> "scc.gui.quarry.st.paused";
            case "orbital" -> "scc.gui.quarry.st.orbital";
            case "area_complete" -> "scc.gui.quarry.st.done";
            case "filling" -> "scc.gui.quarry.st.filling";
            default -> null;
        };
        if (key != null) return Component.translatable(key).getString();
        if (raw != null && raw.startsWith("estimate_")) {
            return Component.translatable("scc.gui.quarry.estimate").getString() + ": " + raw.substring(9);
        }
        return raw == null ? "unknown" : raw;
    }

    private static int statusColor(String raw) {
        if (raw == null) return SccUiTheme.MUTED;
        return switch (raw) {
            case "mining", "area_complete", "filling", "orbital" -> SccUiTheme.GOOD;
            case "no_energy", "no_energy_network", "protected", "waiting_for_chunk", "error" -> SccUiTheme.BAD;
            default -> SccUiTheme.WARN;
        };
    }
}
