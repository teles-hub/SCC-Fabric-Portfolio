package de.scc.calculator.client.screen;

import com.mojang.math.Axis;
import de.scc.calculator.network.ChiselCalculatorBlockEntity;
import de.scc.calculator.network.ChiselCalculatorMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Chisel Calculator screen, faithful to SCC 1.6.5.
 *
 * <p>The original base class {@code SccContainerScreen} is part of the port, so
 * the screen keeps its window chrome, pin, resize grip and drag handling. Its
 * chisel state model ({@code nomod/idle/working/nopower}) is exposed by
 * {@link ChiselCalculatorBlockEntity} on top of the Fabric
 * {@code compat.chisel} station, which is the port's equivalent of the original
 * Chisel integration. No feature of the original screen is omitted.</p>
 */
public class ChiselCalculatorScreen extends SccContainerScreen<ChiselCalculatorMenu> {
    private static final int W = 212;
    private static final int H = 186;
    private static final int STAGE_Y = 18;
    private static final int STAGE_H = 46;
    private static final int IN_X = 58;
    private static final int OUT_X = 154;
    private static final int ITEM_Y = 42;
    private static final int TEXT_Y = 69;
    private final List<SccButton> buttons = new ArrayList<>();
    private SccButton prioButton;

    public ChiselCalculatorScreen(ChiselCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = W;
        this.imageHeight = H;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Override
    protected void init() {
        super.init();
        this.buttons.clear();
        this.prioButton = new SccButton(prioLabel(this.menu.priority()), () -> this.send(100 + step()))
                .bounds(this.leftPos + W - 34, this.topPos + H - 20, 26, 14)
                .tooltip(Component.translatable("scc.gui.sides.priority.tip").getString());
        this.buttons.add(this.prioButton);
    }

    private static int step() {
        return hasShiftDown() ? 10 : 1;
    }

    private static String prioLabel(int priority) {
        return priority > 0 ? "+" + priority : String.valueOf(priority);
    }

    private void send(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    private static int colourOf(int state) {
        if (state == 0) {
            return SccGui.BAD;
        } else {
            return state == 2 ? SccGui.GOOD : (state == 1 ? SccGui.MUTED : SccGui.WARN);
        }
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.leftPos + 7, this.topPos + 18, 198, 46);
        graphics.fill(this.leftPos + 7, this.topPos + 186 - 25, this.leftPos + 212 - 7, this.topPos + 186 - 24,
                StarFx.argb(this.frameRgb(), 0.25F));
    }

    private void stage(GuiGraphics graphics, int x, int y, int width, int height) {
        int rgb = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, rgb, this.menu.pos().asLong());
        boolean working = this.menu.state() == 2;
        float time = StarFx.time();
        byte span = 16;
        long tick = (long) (time / span);
        float phase = working ? time % span / span : 0.0F;
        ItemStack input = this.menu.input();
        ItemStack output = this.menu.output();
        int inX = this.leftPos + 58;
        int outX = this.leftPos + 154;
        int itemY = this.topPos + 42;
        StarFx.glow(graphics, inX, itemY, 20, rgb, working ? 0.9F : 0.3F);
        StarFx.glow(graphics, outX, itemY, 20, rgb,
                working ? 0.6F + 0.4F * Math.max(0.0F, 1.0F - phase * 3.0F) : 0.3F);
        StarFx.plinth(graphics, inX, itemY + 17, 18, rgb, working ? 1.0F : 0.4F);
        StarFx.plinth(graphics, outX, itemY + 17, 18, rgb, working ? 1.0F : 0.4F);
        if (working) {
            StarFx.beam(graphics, inX + 22, itemY, outX - 22, itemY, rgb, 0.9F, 0.04F);
        } else {
            for (int lineX = inX + 22; lineX < outX - 22; lineX += 3) {
                StarFx.px(graphics, lineX, itemY, StarFx.argb(rgb, 0.3F));
            }
        }

        float bounce = working && phase < 0.12F ? (float) Math.sin(phase * 100.0F) * 1.2F : 0.0F;
        if (input.isEmpty()) {
            empty(graphics, inX, itemY);
        } else {
            StarFx.bigItem(graphics, input, inX + bounce, itemY, 2.0F);
        }

        if (output.isEmpty()) {
            empty(graphics, outX, itemY);
        } else {
            float scale = working && phase < 0.3F ? 2.0F + 0.3F * (1.0F - phase / 0.3F) : 2.0F;
            StarFx.bigItem(graphics, output, outX, itemY, scale);
        }

        if (working) {
            int sparkX = inX + 10;
            int sparkY = itemY - 12;
            Random random = new Random(tick * 7L);
            float spread = phase / 0.55F;
            if (spread <= 1.0F) {
                for (int index = 0; index < 12; index++) {
                    double angle = -Math.PI * (0.05 + random.nextDouble() * 0.9);
                    float radius = 7.0F + random.nextFloat() * 12.0F;
                    int px = sparkX + (int) Math.round(Math.cos(angle) * radius * spread);
                    int py = sparkY + (int) Math.round(Math.sin(angle) * radius * spread + 12.0F * spread * spread);
                    boolean bright = index % 3 == 0;
                    int size = bright ? 2 : 1;
                    graphics.fill(px, py, px + size, py + size, StarFx.argb(bright ? 12103844 : 16770984, 1.0F - spread));
                }
            }
        }

        float chiselAlpha = !working ? 0.6F
                : (phase < 0.08F ? 0.0F : (phase < 0.8F ? (phase - 0.08F) / 0.72F : 1.0F - (phase - 0.8F) / 0.2F));
        double angle = Math.toRadians(-28.0);
        drawChisel(graphics, inX + 11 + (float) (Math.cos(angle) * chiselAlpha * 6.0),
                itemY - 10 + (float) (Math.sin(angle) * chiselAlpha * 6.0), (float) angle);
    }

    private static void empty(GuiGraphics graphics, int x, int y) {
        for (byte step = -12; step < 12; step += 3) {
            StarFx.px(graphics, x + step, y - 12, 1627389951);
            StarFx.px(graphics, x + step, y + 11, 1627389951);
            StarFx.px(graphics, x - 12, y + step, 1627389951);
            StarFx.px(graphics, x + 11, y + step, 1627389951);
        }
    }

    private static void drawChisel(GuiGraphics graphics, float x, float y, float rotation) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().mulPose(Axis.ZP.rotation(rotation));
        graphics.fill(0, -1, 8, 2, -3550242);
        graphics.fill(0, -1, 8, 0, -854273);
        graphics.fill(8, -2, 10, 3, -2513855);
        graphics.fill(10, -2, 17, 3, -7710165);
        graphics.fill(10, -2, 17, -1, -5211580);
        graphics.pose().popPose();
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        int state = this.menu.state();
        int x = this.leftPos + 8;
        short width = 196;
        String key = "scc.gui.chisel.state."
                + ChiselCalculatorBlockEntity.STATE_KEYS[
                        Math.max(0, Math.min(ChiselCalculatorBlockEntity.STATE_KEYS.length - 1, state))];
        int color = colourOf(state);
        int y = this.topPos + 69;
        StarFx.statusDot(graphics, x, y + 1, color & 16777215, state == 2);
        int lines = 0;

        for (FormattedCharSequence line : this.font.split(Component.translatable(key), width - 10)) {
            if (lines++ >= 3) {
                break;
            }

            graphics.drawString(this.font, line, x + 10, y, color, false);
            y += 10;
        }

        y = Math.max(y, this.topPos + 69 + 10) + 4;
        ItemStack input = this.menu.input();
        ItemStack output = this.menu.output();
        String name = output.isEmpty()
                ? Component.translatable("scc.gui.chisel.nothing").getString()
                : (input.isEmpty()
                        ? Component.translatable("scc.gui.chisel.last", output.getHoverName()).getString()
                        : output.getHoverName().getString());
        this.line(graphics, name, x, y, width, input.isEmpty() ? SccGui.MUTED : SccGui.TEXT);
        if (!input.isEmpty()) {
            this.line(graphics, Component.translatable("scc.gui.chisel.from", input.getHoverName()).getString(),
                    x, y + 10, width, SccGui.MUTED);
        }

        y += 24;
        int speedY = y;

        for (FormattedCharSequence line : this.font.split(Component.translatable("scc.gui.chisel.speed", 16), width)) {
            if (speedY > y + 10) {
                break;
            }

            graphics.drawString(this.font, line, x, speedY, SccGui.MUTED, false);
            speedY += 10;
        }

        this.line(
                graphics,
                Component.translatable(
                        "scc.gui.chisel.made",
                        String.format(Locale.ROOT, "%,d", this.menu.made()), this.menu.waiting())
                        .getString(),
                x,
                y + 22,
                width,
                SccGui.MUTED
        );
        graphics.drawString(this.font, Component.translatable("scc.gui.sides.priority").getString(), x,
                this.topPos + 186 - 17, SccGui.MUTED, false);
        this.prioButton.label = prioLabel(this.menu.priority());
        this.prioButton.selected = this.menu.priority() != 0;

        for (SccButton widget : this.buttons) {
            widget.render(graphics, this.font, mouseX, mouseY);
        }

        if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (!input.isEmpty() && over(mouseX, mouseY, this.leftPos + 58, this.topPos + 42)) {
                SccGui.renderItemTooltip(graphics, this.font, input, mouseX, mouseY);
            } else if (!output.isEmpty() && over(mouseX, mouseY, this.leftPos + 154, this.topPos + 42)) {
                SccGui.renderItemTooltip(graphics, this.font, output, mouseX, mouseY);
            }

            this.renderTooltip(graphics, mouseX, mouseY);
        }
    }

    private static boolean over(int mouseX, int mouseY, int x, int y) {
        return mouseX >= x - 16 && mouseX < x + 16 && mouseY >= y - 16 && mouseY < y + 16;
    }

    private void line(GuiGraphics graphics, String text, int x, int y, int width, int color) {
        graphics.drawString(this.font, this.font.plainSubstrByWidth(text, width), x, y, color, false);
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (button == 1 && this.prioButton != null && this.prioButton.isOver(mouseX, mouseY)) {
            SccButton.clickSound();
            this.send(0 + step());
            return true;
        }

        for (SccButton widget : this.buttons) {
            if (widget.click(mouseX, mouseY)) {
                return true;
            }
        }

        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }
}
