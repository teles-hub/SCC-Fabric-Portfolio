package de.scc.calculator.client.screen;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Reconstructed SCC button with the original two-tone chassis and glyph support. */
public final class SccButton {
    public int x;
    public int y;
    public int w;
    public int h;
    public String label;
    public String tooltip;
    public boolean active = true;
    public boolean selected = false;
    public boolean tabStyle = false;
    public boolean alert = false;
    public boolean hidden = false;
    private final Action action;
    public String glyph;
    public String icon;
    public boolean dim = false;
    public List<Component> tipLines;

    private static float pulse() {
        double time = System.currentTimeMillis() % 1400L / 1400.0;
        return (float) (0.5 - 0.5 * Math.cos(time * Math.PI * 2.0));
    }

    private static int alertColor(int color) {
        float amount = 0.35F + 0.45F * pulse();
        int red = color >> 16 & 0xFF;
        int green = color >> 8 & 0xFF;
        int blue = color & 0xFF;
        int targetRed = SccGui.BAD >> 16 & 0xFF;
        int targetGreen = SccGui.BAD >> 8 & 0xFF;
        int targetBlue = SccGui.BAD & 0xFF;
        return 0xFF000000
                | Math.round(red + (targetRed - red) * amount) << 16
                | Math.round(green + (targetGreen - green) * amount) << 8
                | Math.round(blue + (targetBlue - blue) * amount);
    }

    public SccButton(String label, Action action) {
        this.label = label;
        this.action = action;
    }

    public SccButton bounds(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.w = width;
        this.h = height;
        return this;
    }

    public SccButton tooltip(String tooltip) {
        this.tooltip = tooltip;
        return this;
    }

    public SccButton glyph(String glyph) {
        this.glyph = glyph;
        return this;
    }

    public SccButton icon(String icon) {
        this.icon = icon;
        return this;
    }

    public SccButton toggled(boolean selected) {
        this.selected = selected;
        this.dim = !selected;
        return this;
    }

    public SccButton describe(Component title, @Nullable Component value, @Nullable Component help) {
        List<Component> lines = new ArrayList<>(3);
        lines.add(title.copy().withStyle(ChatFormatting.WHITE));
        if (value != null) {
            lines.add(value.copy().withStyle(selected ? ChatFormatting.GOLD : ChatFormatting.AQUA));
        }
        if (help != null && !help.getString().isEmpty()) {
            lines.add(help.copy().withStyle(ChatFormatting.GRAY));
        }
        tipLines = lines;
        return this;
    }

    public static boolean renderTooltips(Iterable<SccButton> buttons, GuiGraphics graphics, Font font,
                                         int mouseX, int mouseY) {
        for (SccButton button : buttons) {
            if (button == null || !button.isOver(mouseX, mouseY)) continue;
            if (button.tipLines != null && (button.active || button.glyph != null)) {
                SccGui.tooltip(graphics, font, button.tipLines, mouseX, mouseY);
                return true;
            }
            if (button.tooltip != null && button.active) {
                SccGui.tooltip(graphics, font, button.tooltip, mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    public boolean isOver(double mouseX, double mouseY) {
        return !hidden && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    public boolean click(double mouseX, double mouseY) {
        if (!active || !isOver(mouseX, mouseY)) return false;
        clickSound();
        action.run();
        return true;
    }

    public static void clickSound() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getSoundManager() != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                    SoundEvents.UI_BUTTON_CLICK.value(), 0.7F, 1.0F));
        }
    }

    public void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        paint(graphics, font, mouseX, mouseY, true);
        paint(graphics, font, mouseX, mouseY, false);
    }

    public static void renderAll(Iterable<SccButton> buttons, GuiGraphics graphics, Font font,
                                 int mouseX, int mouseY) {
        for (SccButton button : buttons) {
            if (button != null) button.render(graphics, font, mouseX, mouseY);
        }
    }

    private void paint(GuiGraphics graphics, Font font, int mouseX, int mouseY, boolean chrome) {
        if (hidden) return;
        if (tabStyle) {
            if (chrome) {
                SccGui.tab(graphics, x, y, w, h, selected, isOver(mouseX, mouseY));
            }
            if (chrome && alert && w > 4 && h > 4) {
                SccGui.rect(graphics, x + 3, y + 3, x + w - 2, y + h - 2,
                        alertColor(SccGui.BTN_ALERT_BASE) & -1711276033);
            }
            int glyphColor = !active ? SccGui.GLYPH_OFF
                    : (alert ? alertColor(SccGui.GLYPH)
                    : (selected ? SccGui.GLYPH_ON : SccGui.GLYPH));
            if (SccGui.hasGlyph(glyph)) {
                if (chrome) SccGui.glyph(graphics, glyph, x, y, w, h, glyphColor);
            } else if (!chrome) {
                int textColor = !active ? SccGui.MUTED
                        : (alert ? alertColor(SccGui.TEXT)
                        : (selected ? SccGui.BTN_SEL_TEXT : SccGui.TEXT));
                fitted(graphics, font, label, w - 6, x + w / 2, y + (h - 8) / 2 + 1, textColor, 0);
            }
            return;
        }

        int top = selected ? SccGui.BTN_SEL_TOP : SccGui.BTN_TOP;
        int bottom = selected ? SccGui.BTN_SEL_BOT : SccGui.BTN_BOT;
        if (!active) {
            top = SccGui.BTN_OFF_TOP;
            bottom = SccGui.BTN_OFF_BOT;
        } else if (isOver(mouseX, mouseY)) {
            top = selected ? SccGui.BTN_SEL_HOVER_TOP : SccGui.BTN_HOVER_TOP;
            bottom = selected ? SccGui.BTN_SEL_HOVER_BOT : SccGui.BTN_HOVER_BOT;
        }
        if (alert && active) {
            top = alertColor(top);
            bottom = alertColor(bottom);
        }
        if (chrome) {
            SccGui.raised(graphics, x, y, w, h, top, bottom,
                    selected ? SccGui.ACCENT : SccGui.BORDER);
        }
        int textColor = !active ? SccGui.MUTED
                : (selected ? SccGui.BTN_SEL_TEXT : SccGui.TEXT);
        if (alert && active) textColor = SccGui.BTN_SEL_TEXT;

        boolean hasGlyph = SccGui.hasGlyph(glyph);
        boolean showLabel = !hasGlyph || (label != null && !label.isEmpty() && w >= 40);
        int textOffset = 0;
        if (hasGlyph && chrome) {
            int glyphWidth = SccGui.glyphWidth(glyph);
            if (showLabel) {
                SccGui.glyph(graphics, glyph, x + 5, y, glyphWidth, h, textColor);
                textOffset = glyphWidth + 5;
            } else {
                SccGui.glyph(graphics, glyph, x, y, w, h, textColor);
            }
        }
        if (showLabel && !chrome) {
            fitted(graphics, font, label, w - 6 - textOffset,
                    x + textOffset + (w - textOffset) / 2, y + (h - 8) / 2, textColor,
                    SccGui.BTN_SHADOW);
        }
    }

    private static void fitted(GuiGraphics graphics, Font font, String text, int width, int centerX,
                               int y, int color, int shadow) {
        if (text == null || width <= 0) return;
        int textWidth = font.width(text);
        float scale = textWidth <= width ? 1.0F : Math.max(0.7F, (float) width / textWidth);
        int available = (int) (width / scale);
        String shown = textWidth > available ? font.plainSubstrByWidth(text, available) : text;
        float renderedWidth = font.width(shown) * scale;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(centerX - renderedWidth / 2.0F, y + 8.0F * (1.0F - scale) / 2.0F, 0.0F);
        pose.scale(scale, scale, 1.0F);
        if (shadow != 0) graphics.drawString(font, shown, 0, 1, shadow, false);
        graphics.drawString(font, shown, 0, 0, color, false);
        pose.popPose();
    }

    public interface Action {
        void run();
    }
}
