package de.scc.calculator.client;

import de.scc.calculator.client.screen.SccButton;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.client.screen.SccPanelScreen;
import de.scc.calculator.client.screen.SccUiTheme;
import de.scc.calculator.network.DesignBrushItem;
import de.scc.calculator.network.payload.DesignBrushPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Design Brush picker, ported from the original {@code DesignBrushScreen}.
 *
 * <p>Extends {@link SccPanelScreen} like the original: same fixed panel with the
 * design list and swatches, selection sent to the server and the description
 * column with the 3D block preview. Clicking a row sends
 * {@link DesignBrushPayload} with the design id and the hand that holds the
 * brush.</p>
 */
public final class DesignBrushScreen extends SccPanelScreen {

    private static final int ROW = 13;
    private static final int LIST_W = 120;
    private static final int TOP_PAD = 20;
    private static final int BOTTOM_PAD = 24;

    private final List<String> entries = new ArrayList<>();
    private final InteractionHand hand;
    private final List<SccButton> buttons = new ArrayList<>();
    private String picked;
    private int scroll;

    private DesignBrushScreen(InteractionHand hand, @Nullable String design) {
        super(Component.translatable("item.scc.design_brush"));
        this.hand = hand;
        this.entries.add("");
        this.entries.addAll(SccDesigns.ids());
        this.picked = design == null ? "" : design;
    }

    public static void open(InteractionHand hand) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            ItemStack stack = minecraft.player.getItemInHand(hand);
            minecraft.setScreen(new DesignBrushScreen(hand, DesignBrushItem.design(stack)));
        }
    }

    @Override
    protected void sccInit() {
        this.panelW = Math.min(this.width - 20, 300);
        this.panelH = Math.min(this.height - 20, 210);
        this.left = (this.width - this.panelW) / 2;
        this.top = (this.height - this.panelH) / 2;
        this.buttons.clear();
        this.buttons.add(
                new SccButton(Component.translatable("scc.gui.report.close").getString(), this::onClose)
                        .bounds(this.left + this.panelW - 66, this.top + this.panelH - 20, 60, 15));
        int index = this.entries.indexOf(this.picked);
        this.scroll = Math.max(0, Math.min(this.maxScroll(), index - 3));
    }

    private int visible() {
        return Math.max(1, (this.panelH - TOP_PAD - BOTTOM_PAD) / ROW);
    }

    private int maxScroll() {
        return Math.max(0, this.entries.size() - this.visible());
    }

    static int[] swatch(@Nullable String design) {
        if (design == null || design.isEmpty()) {
            return new int[]{12107464, 3818064};
        } else if ("dark".equals(design)) {
            return new int[]{2239032, 790293};
        } else if ("light".equals(design)) {
            return new int[]{12898011, 5200491};
        } else {
            SccDesigns.Design candidate = SccDesigns.byId(design);
            return candidate == null ? new int[]{8421504, 2105376}
                    : new int[]{candidate.base(), candidate.edge()};
        }
    }

    private static String label(String design) {
        return design.isEmpty()
                ? Component.translatable("scc.brush.standard").getString()
                : Component.translatable("scc.design." + design).getString();
    }

    @Nullable
    private String hovered(int mouseX, int mouseY) {
        int x = this.left + 6;
        int y = this.top + TOP_PAD;
        if (mouseX >= x && mouseX < x + LIST_W && mouseY >= y && mouseY < y + this.visible() * ROW) {
            int index = this.scroll + (mouseY - y) / ROW;
            return index >= 0 && index < this.entries.size() ? this.entries.get(index) : null;
        }
        return null;
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        SccUiTheme.panel(graphics, this.left, this.top, this.panelW, this.panelH);
        SccUiTheme.header(graphics, this.left + 1, this.top + 1, this.panelW - 2, 14);
        SccUiTheme.clipped(graphics, this.font, this.title.getString(),
                this.left + 6, this.top + 4, this.panelW - 12, SccUiTheme.ACCENT);

        int listX = this.left + 6;
        int listY = this.top + TOP_PAD;
        int rows = this.visible();
        graphics.enableScissor(listX, listY, listX + LIST_W, listY + rows * ROW);
        for (int index = this.scroll; index < this.entries.size() && index < this.scroll + rows; index++) {
            String entry = this.entries.get(index);
            int rowY = listY + (index - this.scroll) * ROW;
            if (entry.equals(this.picked)) {
                graphics.fill(listX, rowY, listX + LIST_W - 6, rowY + ROW, SccGui.HEADER);
            }
            if (mouseX >= listX && mouseX < listX + LIST_W - 6 && mouseY >= rowY && mouseY < rowY + ROW) {
                graphics.fill(listX, rowY, listX + LIST_W - 6, rowY + ROW, SccGui.ROW_HOVER);
            }
            int[] colors = swatch(entry);
            graphics.fill(listX + 2, rowY + 1, listX + 12, rowY + 11, 0xFF000000 | colors[1]);
            graphics.fill(listX + 4, rowY + 3, listX + 10, rowY + 9, 0xFF000000 | colors[0]);
            SccUiTheme.clipped(graphics, this.font, label(entry),
                    listX + 16, rowY + 2, 96, SccUiTheme.TEXT);
        }
        graphics.disableScissor();
        if (this.maxScroll() > 0) {
            SccGui.verticalScrollbar(graphics, listX + LIST_W - 5, listY, rows * ROW,
                    this.entries.size(), 1, rows, this.scroll);
        }

        String hovered = this.hovered(mouseX, mouseY);
        String shown = hovered != null ? hovered : this.picked;
        int previewX = listX + LIST_W + 6;
        int previewW = this.left + this.panelW - 6 - previewX;
        SccUiTheme.clipped(graphics, this.font, label(shown),
                previewX, listY, previewW, SccUiTheme.ACCENT);
        String designId = shown.isEmpty() ? SccDesigns.current() : shown;
        DesignPreview.scene(graphics, previewX, listY + 12, previewW, 80.0F, designId);
        int textY = listY + 98;
        MutableComponent description = Component.translatable(
                shown.isEmpty() ? "scc.brush.gui.standard" : "scc.brush.gui.design");
        textY += SccGui.wrapped(graphics, this.font, description,
                previewX, textY, previewW, 3, SccUiTheme.MUTED);
        if (!shown.isEmpty() && !BlockDesignClient.ready(shown)) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.brush.notLoaded"),
                    previewX, textY + 4, previewW, 4, SccUiTheme.WARN);
        } else {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.brush.gui.hint"),
                    previewX, textY + 4, previewW, 4, SccUiTheme.MUTED);
        }

        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : this.buttons) {
            if (widget.click(mouseX, mouseY)) {
                return true;
            }
        }
        String hovered = this.hovered((int) mouseX, (int) mouseY);
        if (hovered != null) {
            this.pick(hovered);
            return true;
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    static void devPick(String design) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(minecraft.screen instanceof DesignBrushScreen)) {
            open(InteractionHand.MAIN_HAND);
        }
        if (minecraft.screen instanceof DesignBrushScreen screen) {
            screen.pick("-".equals(design) ? "" : design);
        }
    }

    private void pick(String design) {
        this.picked = design;
        ClientPlayNetworking.send(new DesignBrushPayload(design, this.hand == InteractionHand.OFF_HAND));
        if (!design.isEmpty()) {
            BlockDesignClient.need(design);
            BlockDesignClient.tellIfMissing(design);
        }
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        this.scroll = Math.max(0, Math.min(this.maxScroll(),
                this.scroll - (int) Math.signum(scrollY) * 2));
        return true;
    }

    @Override
    public void removed() {
        super.removed();
        DesignPreview.release();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
