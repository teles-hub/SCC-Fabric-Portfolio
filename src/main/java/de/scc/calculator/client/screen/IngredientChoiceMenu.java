package de.scc.calculator.client.screen;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Popup listing the alternative ingredients of a {@link IngredientChoices.Choice}.
 * Ported from SCC 1.6.5; pure client UI, no platform-specific calls.
 */
final class IngredientChoiceMenu {
    static final int W = 230;
    private static final int ROW = 18;
    private static final int HEAD = 14;
    private static final int VISIBLE = 8;
    @Nullable
    private IngredientChoices.Choice choice;
    private final List<Entry> entries = new ArrayList<>();
    private int left;
    private int top;
    private int scroll;
    @Nullable
    private Listener listener;
    private boolean canSend;

    boolean isOpen() {
        return this.choice != null;
    }

    void close() {
        this.choice = null;
        this.listener = null;
        this.entries.clear();
    }

    void open(IngredientChoices.Choice choice, double mouseX, double mouseY,
              int screenWidth, int screenHeight, Listener listener) {
        this.choice = choice;
        this.listener = listener;
        this.scroll = 0;
        this.canSend = choice.terminal() != null;
        this.entries.clear();
        if (this.canSend && choice.stockedKinds() >= 2) {
            this.entries.add(new Entry(Kind.ANY, null));
        }
        if (choice.fixed() != null) {
            this.entries.add(new Entry(Kind.AUTO, null));
        }
        for (IngredientChoices.Option option : choice.options()) {
            this.entries.add(new Entry(Kind.OPTION, option));
        }
        int height = this.height();
        this.left = (int) Math.max(4.0, Math.min(mouseX, screenWidth - W - 4));
        this.top = (int) Math.max(4.0, Math.min(mouseY, screenHeight - height - 4));
    }

    private int shown() {
        return Math.min(VISIBLE, this.entries.size());
    }

    private int height() {
        return HEAD + this.shown() * ROW + 4;
    }

    void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        if (this.choice != null) {
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 500.0F);
            try {
                this.draw(graphics, font, mouseX, mouseY);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    private void draw(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
        IngredientChoices.Choice choice = this.choice;
        int height = this.height();
        SccGui.panel(graphics, this.left, this.top, W, height, SccGui.PANEL);
        SccGui.clipped(graphics, font,
                Component.translatable("scc.gui.choice.title", RecipeUtil.nameOf(choice.missing())).getString(),
                this.left + 5, this.top + 4, 220, SccGui.ACCENT);
        SccGui.hLine(graphics, this.left + 3, this.top + HEAD - 1, 224, SccGui.BORDER);
        Entry hovered = null;
        int shown = this.shown();
        for (int row = 0; row < shown; row++) {
            int index = this.scroll + row;
            if (index >= this.entries.size()) {
                break;
            }
            Entry entry = this.entries.get(index);
            int rowY = this.top + HEAD + 1 + row * ROW;
            boolean over = mouseX >= this.left && mouseX < this.left + W
                    && mouseY >= rowY && mouseY < rowY + ROW;
            if (over) {
                graphics.fill(this.left + 1, rowY, this.left + W - 1, rowY + ROW, SccGui.ROW_HOVER);
                hovered = entry;
            }
            switch (entry.kind()) {
                case ANY -> {
                    SccGui.glyph(graphics, "category", this.left + 4, rowY + 5, 8, 8, SccGui.ACCENT);
                    String stocked = Component.translatable("scc.gui.choice.instock",
                            SccGui.num(choice.stocked())).getString();
                    int width = font.width(stocked);
                    graphics.drawString(font, stocked, this.left + W - width - 8, rowY + 5, SccGui.GOOD, false);
                    SccGui.clipped(graphics, font, Component.translatable("scc.gui.choice.any").getString(),
                            this.left + 16, rowY + 5, 200 - width, SccGui.TEXT);
                }
                case AUTO -> SccGui.clipped(graphics, font,
                        Component.translatable("scc.gui.tree.pick.auto").getString(),
                        this.left + 16, rowY + 5, 210, SccGui.MUTED);
                case OPTION -> {
                    IngredientChoices.Option option = entry.option();
                    boolean fixed = option.item().equals(choice.fixed());
                    if (fixed) {
                        SccGui.glyph(graphics, "pin", this.left + 4, rowY + 5, 8, 8, SccGui.WARN);
                    }
                    graphics.renderItem(option.item().display(), this.left + 14, rowY + 1);
                    String right;
                    int rightColor;
                    if (option.have() > 0L) {
                        right = SccGui.num(option.have());
                        rightColor = SccGui.GOOD;
                    } else {
                        right = Component.translatable("scc.gui.choice.craftable").getString();
                        rightColor = SccGui.MUTED;
                    }
                    int width = font.width(right);
                    graphics.drawString(font, right, this.left + W - width - 8, rowY + 5, rightColor, false);
                    SccGui.clipped(graphics, font, RecipeUtil.nameOf(option.item()),
                            this.left + 33, rowY + 5, 185 - width, fixed ? SccGui.WARN : SccGui.TEXT);
                }
            }
        }

        if (this.entries.size() > shown) {
            SccGui.verticalScrollbar(graphics, this.left + W - 5, this.top + HEAD + 1,
                    shown * ROW, this.entries.size(), 1, shown, this.scroll);
        }

        if (hovered != null) {
            ArrayList<Component> tip = new ArrayList<>();
            switch (hovered.kind()) {
                case ANY -> {
                    tip.add(Component.translatable("scc.gui.choice.any"));
                    tip.add(Component.translatable("scc.gui.choice.any.tip").withStyle(ChatFormatting.GRAY));
                }
                case AUTO -> tip.add(Component.translatable("scc.gui.choice.auto.tip").withStyle(ChatFormatting.GRAY));
                case OPTION -> {
                    tip.add(hovered.option().item().display().getHoverName().copy());
                    tip.add(Component.translatable("scc.gui.choice.pick.tip").withStyle(ChatFormatting.GRAY));
                }
            }
            SccGui.tooltip(graphics, font, tip, mouseX, mouseY);
        }
    }

    boolean mouseClicked(double mouseX, double mouseY) {
        if (this.choice == null) {
            return false;
        }
        int height = this.height();
        if (mouseX < this.left || mouseX >= this.left + W || mouseY < this.top || mouseY >= this.top + height) {
            this.close();
            return true;
        }
        int row = (int) Math.floor((mouseY - this.top - HEAD - 1.0) / ROW);
        if (row < 0 || row >= this.shown()) {
            return true;
        }
        int index = this.scroll + row;
        if (index >= this.entries.size()) {
            return true;
        }
        Entry entry = this.entries.get(index);
        IngredientChoices.Choice choice = this.choice;
        Listener listener = this.listener;
        this.close();
        SccButton.clickSound();
        if (listener == null) {
            return true;
        }
        switch (entry.kind()) {
            case ANY -> listener.mixed(choice);
            case AUTO -> listener.picked(choice, null);
            case OPTION -> listener.picked(choice, entry.option().item());
        }
        return true;
    }

    boolean mouseScrolled(double delta) {
        if (this.choice == null) {
            return false;
        }
        int max = Math.max(0, this.entries.size() - this.shown());
        this.scroll = Math.max(0, Math.min(max, this.scroll - (int) Math.signum(delta)));
        return true;
    }

    private record Entry(Kind kind, @Nullable IngredientChoices.Option option) {
    }

    private enum Kind {
        ANY,
        AUTO,
        OPTION
    }

    interface Listener {
        void picked(IngredientChoices.Choice choice, @Nullable StackKey item);

        void mixed(IngredientChoices.Choice choice);
    }
}
