package de.scc.calculator.client.screen;

import de.scc.calculator.network.SccStorageConnectorMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;

import java.util.Locale;

/**
 * Storage connector configuration screen, restored to the original 176x270 geometry.
 *
 * <p>The filter grid sits at the original {@code y=126} and the player inventory
 * at {@code y=188/246}. The 1.6.5 screen used a collapsing side rail; the port
 * keeps the same controls in a compact two-row block inside the panel so no
 * widget or text can overlap the filter grid.</p>
 */
public final class SccStorageConnectorScreen extends AbstractContainerScreen<SccStorageConnectorMenu> {
    private static final int FILTER_Y = 126;
    private static final int INV_Y = 188;

    private SccStyledButton flow;
    private SccStyledButton voidMode;
    private SccStyledButton listMode;
    private SccStyledButton reads;
    private SccStyledButton lock;
    private SccStyledButton bucket;
    private SccStyledButton free;
    private SccStyledButton drain;

    public SccStorageConnectorScreen(SccStorageConnectorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        imageHeight = 270;
        titleLabelX = 8;
        titleLabelY = 4;
    }

    @Override
    protected void init() {
        super.init();
        flow = addRenderableWidget(new SccStyledButton(leftPos + 8, topPos + 20, 76, 18,
                Component.translatable("scc.gui.connector.flow"), b -> action(3)));
        voidMode = addRenderableWidget(new SccStyledButton(leftPos + 88, topPos + 20, 76, 18,
                Component.translatable("scc.gui.connector.void"), b -> action(4)));
        listMode = addRenderableWidget(new SccStyledButton(leftPos + 8, topPos + 40, 76, 18,
                Component.translatable("scc.gui.connector.filter"), b -> action(8)));
        reads = addRenderableWidget(new SccStyledButton(leftPos + 88, topPos + 40, 76, 18,
                Component.translatable("scc.gui.connector.hide"), b -> action(7)));

        addRenderableWidget(new SccStyledButton(leftPos + 122, topPos + 66, 14, 14,
                Component.literal("-1"), b -> action(599)));
        addRenderableWidget(new SccStyledButton(leftPos + 138, topPos + 66, 14, 14,
                Component.literal("+1"), b -> action(601)));
        addRenderableWidget(new SccStyledButton(leftPos + 154, topPos + 66, 14, 14,
                Component.literal("0"), b -> action(9)));
        addRenderableWidget(new SccStyledButton(leftPos + 122, topPos + 82, 14, 14,
                Component.literal("-1"), b -> action(2499)));
        addRenderableWidget(new SccStyledButton(leftPos + 138, topPos + 82, 14, 14,
                Component.literal("+1"), b -> action(2501)));
        addRenderableWidget(new SccStyledButton(leftPos + 154, topPos + 82, 14, 14,
                Component.literal("="), b -> action(5)));

        lock = addRenderableWidget(new SccStyledButton(leftPos + 8, topPos + 112, 40, 12,
                Component.translatable("scc.gui.connector.lock"), b -> action(0)));
        bucket = addRenderableWidget(new SccStyledButton(leftPos + 50, topPos + 112, 44, 12,
                Component.translatable("scc.gui.connector.bucket"), b -> action(2)));
        free = addRenderableWidget(new SccStyledButton(leftPos + 96, topPos + 112, 30, 12,
                Component.translatable("scc.gui.connector.clear"), b -> action(1)));
        drain = addRenderableWidget(new SccStyledButton(leftPos + 8, topPos + 112, 70, 12,
                Component.translatable("scc.gui.connector.drain"), b -> action(6)));
        updateLabels();
    }

    private void action(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private void updateLabels() {
        if (!menu.hasConnector()) {
            flow.setMessage(Component.translatable("scc.gui.connector.flow"));
            voidMode.setMessage(Component.translatable("scc.gui.connector.void"));
            listMode.setMessage(Component.translatable("scc.gui.connector.filter"));
            reads.setMessage(Component.translatable("scc.gui.connector.hide"));
            // No connector yet: keep the mutually exclusive button rows from overlapping.
            lock.visible = false;
            bucket.visible = false;
            free.visible = false;
            drain.visible = false;
            return;
        }
        flow.setMessage(Component.translatable("scc.gui.connector.flow." + menu.flow().name().toLowerCase(Locale.ROOT)));
        voidMode.setMessage(Component.literal(menu.voidPerKind() ? "Void: kind"
                : menu.voidOverflow() ? "Void: on" : "Void: off"));
        listMode.setMessage(Component.translatable(menu.blacklist()
                ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist"));
        reads.setMessage(Component.literal(menu.filterReads() ? "Read: ON" : "Read: OFF"));
        boolean localStorage = menu.localStorage();
        lock.visible = !localStorage;
        bucket.visible = !localStorage;
        free.visible = !localStorage;
        drain.visible = localStorage;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateLabels();
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccUiTheme.panel(graphics, leftPos, topPos, imageWidth, imageHeight);
        SccUiTheme.header(graphics, leftPos + 1, topPos + 1, imageWidth - 2, 14);
        SccUiTheme.panel(graphics, leftPos + 7, topPos + 18, imageWidth - 14, 44);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + FILTER_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + INV_Y, 9, 3);
        SccUiTheme.slotGrid(graphics, leftPos + 8, topPos + 246, 9, 1);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        SccUiTheme.clipped(graphics, font, title.getString(), titleLabelX, titleLabelY,
                imageWidth - 16, SccUiTheme.ACCENT);
        if (!menu.hasConnector()) {
            SccUiTheme.clipped(graphics, font,
                    Component.translatable("scc.gui.connector.foreign").getString(),
                    8, 99, imageWidth - 16, SccUiTheme.MUTED);
            return;
        }

        SccUiTheme.clipped(graphics, font,
                Component.translatable("scc.gui.connector.priority", menu.priority()).getString(),
                8, 69, 110, SccUiTheme.TEXT);
        String take = menu.hasOwnExtractPriority()
                ? Component.translatable("scc.gui.connector.priority.out", menu.extractPriority()).getString()
                : Component.translatable("scc.gui.connector.priority.out.same").getString();
        SccUiTheme.clipped(graphics, font, take, 8, 85, 110,
                menu.hasOwnExtractPriority() ? SccUiTheme.ACCENT : SccUiTheme.MUTED);

        String locked = menu.lockedFluid() == null
                ? Component.translatable("scc.gui.connector.locked",
                        Component.translatable("scc.gui.connector.any").getString()).getString()
                : Component.translatable("scc.gui.connector.locked",
                        BuiltInRegistries.FLUID.getKey(menu.lockedFluid()).toString()).getString();
        SccUiTheme.clipped(graphics, font, locked, 8, 99, 96,
                menu.lockedFluid() == null ? SccUiTheme.MUTED : SccUiTheme.GOOD);
        SccUiTheme.clipped(graphics, font,
                Component.literal(menu.voidedItems() + "i / " + menu.voidedFluid() + "f").getString(),
                108, 99, 60, SccUiTheme.MUTED);
    }
}
