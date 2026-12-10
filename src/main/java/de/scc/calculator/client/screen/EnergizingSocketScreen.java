package de.scc.calculator.client.screen;

import de.scc.calculator.network.EnergizingSocketBlockEntity;
import de.scc.calculator.network.EnergizingSocketMenu;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import org.jetbrains.annotations.Nullable;

/**
 * Energizing Socket screen, ported faithfully from SCC 1.6.5
 * ({@code client.powah.EnergizingSocketScreen}, 158 decompiled lines):
 * 176x190 layout, orb stage with spark ring, rod bolts, rate line, buffer bar,
 * state lines, tooltips and title are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>The screen lives in {@code client.screen} (the port has no
 *       {@code client.powah} package) and resolves the socket through
 *       {@link EnergizingSocketBlockEntity#at} and
 *       {@link EnergizingSocketMenu}, both in {@code network}.</li>
 *   <li>{@code StellarGear.fe} is not part of the port; the rate line uses
 *       {@link SccGui#shortNumber(long)} ({@code 4K} instead of {@code 4k}).
 *       The screen's own comma formatter still renders the buffer and rate
 *       tooltips exactly like the original.</li>
 * </ul>
 *
 * <p>No original component is omitted.</p>
 */
public final class EnergizingSocketScreen extends SccContainerScreen<EnergizingSocketMenu> {
    private static final int ORB_RGB = 16763210;

    public EnergizingSocketScreen(EnergizingSocketMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 190;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Nullable
    private EnergizingSocketBlockEntity block() {
        return this.minecraft != null && this.minecraft.level != null
                ? EnergizingSocketBlockEntity.at(this.minecraft.level, this.menu.pos())
                : null;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.block(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 44);
        SccGui.slotsAround(graphics, this.leftPos + 14, this.topPos + 22, 2, 2);
        SccGui.slotsAround(graphics, this.leftPos + 128, this.topPos + 22, 2, 2);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 108, 9, 3);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 108 + 58, 9, 1);
    }

    @Override
    protected int frameRgb() {
        return ORB_RGB;
    }

    private void stage(GuiGraphics graphics, @Nullable EnergizingSocketBlockEntity socket,
                       int x, int y, int width, int height) {
        int color = ORB_RGB;
        StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong());
        int state = socket == null ? 0 : socket.state();
        boolean charging = state == 5;
        boolean warmup = state == 4;
        float time = StarFx.time();
        int centerX = x + width / 2;
        int centerY = y + height / 2;
        float intensity = charging ? 1.0F : (warmup ? 0.55F : 0.2F);
        StarFx.glow(graphics, centerX, centerY, 18, color, intensity);
        float spin = time * (charging ? 0.06F : 0.012F);
        int spark = StarFx.argb(16770984, 0.35F + 0.4F * intensity);
        for (int step = 0; step < 60; step++) {
            double angle = spin + step * Math.PI * 2.0 / 60.0;
            if (Math.sin(angle) < 0.0) {
                StarFx.px(graphics, centerX + (int) Math.round(Math.cos(angle) * 14.0),
                        centerY + (int) Math.round(Math.sin(angle) * 4.0), spark);
            }
        }
        int outer = StarFx.blend(-14017016, 0xFF000000 | color, 0.25F * intensity);
        int inner = StarFx.blend(-9810408, -3392, intensity);
        for (int disc = 9; disc >= 1; disc--) {
            StarFx.disc(graphics, centerX - (9 - disc) / 3, centerY - (9 - disc) / 3, disc,
                    StarFx.blend(outer, inner, 1.0F - disc / 9.0F));
        }
        StarFx.disc(graphics, centerX - 3, centerY - 3, 1, StarFx.argb(16777215, 0.5F + 0.4F * intensity));
        for (int step = 0; step < 60; step++) {
            double angle = spin + step * Math.PI * 2.0 / 60.0;
            if (Math.sin(angle) >= 0.0) {
                StarFx.px(graphics, centerX + (int) Math.round(Math.cos(angle) * 14.0),
                        centerY + (int) Math.round(Math.sin(angle) * 4.0), spark);
            }
        }
        if (socket != null && (charging || warmup)) {
            long tick = (long) (time / 3.0F);
            for (int rod = 0; rod < EnergizingSocketBlockEntity.SLOTS; rod++) {
                if (!socket.rods().getStackInSlot(rod).isEmpty()
                        && (!warmup || (tick + rod * 5) % 4L == 0L)) {
                    int rodX = this.leftPos + EnergizingSocketMenu.rodX(rod);
                    int rodY = this.topPos + EnergizingSocketMenu.rodY(rod) + 8;
                    boolean left = rod < 4;
                    int fromX = left ? rodX + 17 : rodX - 1;
                    int toX = centerX + (left ? -9 : 9);
                    StarFx.bolt(graphics, fromX, rodY, toX, centerY + (rodY < centerY ? -2 : 2),
                            color, charging ? 0.95F : 0.6F, tick * 17L + rod, 3);
                }
            }
        }
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        EnergizingSocketBlockEntity socket = this.block();
        int x = this.leftPos + 8;
        int y = this.topPos + 18 + 44 + 4;
        if (socket != null) {
            String rods = Component.translatable("scc.gui.socket.rods", socket.rodCount(),
                    EnergizingSocketBlockEntity.SLOTS).getString();
            graphics.drawString(this.font, rods, x, y, SccGui.TEXT, false);
            String rate = Component.translatable("scc.gui.socket.rate",
                    SccGui.shortNumber(socket.rate())).getString();
            int afterRods = x + this.font.width(rods) + 6;
            int room = this.leftPos + this.imageWidth - 8 - afterRods;
            if (this.font.width(rate) <= room) {
                graphics.drawString(this.font, rate,
                        this.leftPos + this.imageWidth - 8 - this.font.width(rate), y, SccGui.ACCENT, false);
            } else {
                SccGui.fitted(graphics, this.font, rate, afterRods, y, room, SccGui.ACCENT);
            }
            int barWidth = this.imageWidth - 16;
            int barY = y + 11;
            long capacity = socket.capacity();
            StarFx.glassBar(graphics, x, barY, barWidth, 5,
                    capacity > 0L ? (float) ((double) socket.energy() / capacity) : 0.0F,
                    SccGui.ACCENT & 16777215);
            int state = socket.state();
            int stateColor = switch (state) {
                case 2, 4 -> SccGui.MUTED;
                default -> SccGui.WARN;
                case 5 -> SccGui.GOOD;
            };
            String stateText = Component.translatable("scc.gui.socket.state." + state).getString();
            List<FormattedCharSequence> lines = this.font.split(Component.literal(stateText), this.imageWidth - 16);
            for (int line = 0; line < Math.min(2, lines.size()); line++) {
                graphics.drawString(this.font, lines.get(line), x, barY + 8 + line * 10, stateColor, false);
            }
        }
        this.renderTooltip(graphics, mouseX, mouseY);
        if (socket != null && mouseX >= x && mouseX < x + this.imageWidth - 16
                && mouseY >= y + 10 && mouseY < y + 17) {
            SccGui.tooltip(graphics, this.font,
                    Component.translatable("scc.gui.socket.buffer", fe(socket.energy()), fe(socket.capacity())),
                    mouseX, mouseY);
        }
        if (socket != null && socket.rate() >= 1000L && mouseX >= x && mouseX < x + this.imageWidth - 16
                && mouseY >= y && mouseY < y + 9) {
            SccGui.tooltip(graphics, this.font,
                    Component.translatable("scc.gui.socket.rate", fe(socket.rate())), mouseX, mouseY);
        }
    }

    private static String fe(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }
}
