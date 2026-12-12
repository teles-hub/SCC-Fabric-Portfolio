package de.scc.calculator.client.screen;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.RecipeRules;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Material-rule list of the Calculator Controller, matching SCC 1.7.1
 * {@code ControllerMaterialPanel}.
 *
 * <p>Layout, cards, tag chooser, rank slots, tooltips and the rank/move clicks
 * are preserved. {@code SccSettings}/{@code StarFx} are replaced by
 * {@link ControllerPanelSupport}.</p>
 *
 * <p>Platform differences kept on purpose:</p>
 * <ul>
 *   <li>The panel is not a {@code Screen} in this port, so the owner passed to
 *       {@link ItemPickerScreen} is {@code Minecraft.getInstance().screen} (the
 *       controller screen at pick time) instead of a constructor field.</li>
 *   <li>{@code Item.builtInRegistryHolder()} is gone in 1.21.1, so the tag
 *       chooser reads tags through
 *       {@code BuiltInRegistries.ITEM.wrapAsHolder(item)}.</li>
 *   <li>{@link #tooltip()} returns an empty list instead of {@code null}
 *       because {@link ControllerScreenState.ControllerPanel} declares a
 *       non-null list; the screen skips empty tips, so the UI is unchanged.</li>
 *   <li>Rule operations go through {@link ControllerPanelSupport#send} as
 *       {@code recipe:} controller config ops (see that class); the original
 *       {@code CraftSim.previewRule} local preview is kept.</li>
 * </ul>
 */
final class ControllerMaterialPanel implements ControllerScreenState.ControllerPanel,
        ControllerScreenState.RuleEditor {
    private static final int CELL = 18;

    private final Font font;
    private final ControllerScreenState state;
    private final Component lockedLine = ControllerPanelSupport.lockedLine();
    private final List<SccButton> buttons = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<TagHit> tagHits = new ArrayList<>();
    private int scroll;
    @Nullable private List<Component> tip;
    @Nullable private StackKey choosingFor;

    ControllerMaterialPanel(Font font, ControllerScreenState state) {
        this.font = font;
        this.state = state;
    }

    @Override
    public void startNew() {
        pickInto("~*");
    }

    @Override
    public void render(GuiGraphics graphics, Font font, ControllerScreenState state,
                       int x, int y, int width, int height, int mouseX, int mouseY) {
        this.tip = null;
        buttons.clear();
        hits.clear();
        tagHits.clear();
        RecipeRules rules = state.controller() == null ? RecipeRules.EMPTY : state.controller().recipeRules();
        if (choosingFor != null) {
            renderTagChooser(graphics, x, y, width, height, mouseX, mouseY);
            return;
        }
        int line = y + 1;
        line += SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.material.intro"),
                x, line, width - 4, 4, SccGui.MUTED) + 3;
        ArrayList<RecipeRules.Rule> cards = new ArrayList<>();
        cards.add(rules.get("~*"));
        for (RecipeRules.Rule rule : rules.materialRules()) {
            if (!rule.materialTag().isEmpty()) cards.add(rule);
        }
        int columns = Math.max(4, (width - 16) / CELL);
        int bottom = y + height - 18;
        int skip = scroll;
        for (RecipeRules.Rule rule : cards) {
            if (skip-- > 0) continue;
            String key = rule == null ? "~*" : rule.key();
            List<String> order = rule == null ? List.of() : rule.order();
            int rows = Math.max(1, (order.size() + columns) / columns);
            int cardHeight = 16 + rows * CELL + 4;
            if (line + cardHeight > bottom && line > y + 30) break;
            renderCard(graphics, key, rule, order, x, line, width - 4, columns, mouseX, mouseY);
            line += cardHeight + 3;
        }
        SccButton add = ControllerPanelSupport.action(
                new SccButton(Component.translatable("scc.gui.material.addtag").getString(), this::startTagRule)
                        .bounds(x, y + height - 16, Math.min(width - 4, 150), 15),
                "add", Component.translatable("scc.gui.material.addtag"),
                Component.translatable("scc.gui.material.addtag.tip"));
        buttons.add(lock(add));
        SccButton.renderAll(buttons, graphics, this.font, mouseX, mouseY);
        for (SccButton button : buttons) {
            if (!button.isOver(mouseX, mouseY)) continue;
            if (button.tipLines != null) tip = button.tipLines;
            else if (button.tooltip != null) tip = List.of(Component.literal(button.tooltip));
        }
    }

    private void pickInto(String key) {
        if (ControllerPanelSupport.locked(state)) return;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ItemPickerScreen(minecraft.screen, picked -> {
            if (picked == null) return;
            StackKey stack = StackKey.of(picked.item());
            if (stack != null) send("move\t" + key + "\t" + stack.encode() + "\t1");
        }));
    }

    private void startTagRule() {
        if (ControllerPanelSupport.locked(state)) return;
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new ItemPickerScreen(minecraft.screen, picked -> {
            if (picked == null) return;
            choosingFor = StackKey.of(picked.item());
            scroll = 0;
        }));
    }

    private void renderCard(GuiGraphics graphics, String key, @Nullable RecipeRules.Rule rule,
                            List<String> entries, int x, int y, int width, int columns,
                            int mouseX, int mouseY) {
        int rows = Math.max(1, (entries.size() + columns) / columns);
        int height = 16 + rows * CELL + 4;
        boolean all = !key.startsWith("~#");
        int colour = all ? 16766073 : 6277624;
        SccGui.inset(graphics, x, y, width, height);
        graphics.fill(x + 1, y + 1, x + width - 1, y + 2, ControllerPanelSupport.argb(colour, 0.7F));
        String title = all
                ? Component.translatable("scc.gui.material.all").getString()
                : Component.translatable("scc.gui.material.tag", key.substring("~".length() + 1)).getString();
        ControllerPanelSupport.star(graphics, x + 6, y + 7, 2, 0xFF000000 | colour);
        SccGui.clipped(graphics, this.font, title, x + 12, y + 4, width - 12 - 40, 0xFF000000 | colour);
        if (ControllerPanelSupport.over(mouseX, mouseY, x, y, width - 36, 14)) {
            ArrayList<Component> lines = new ArrayList<>();
            lines.add(Component.literal(title).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable(all ? "scc.gui.material.all.tip" : "scc.gui.material.tag.tip")
                    .withStyle(ChatFormatting.GRAY));
            if (rule != null && !rule.by().isEmpty()) {
                lines.add(Component.literal(rule.by()).withStyle(ChatFormatting.DARK_GRAY));
            }
            tip = lines;
        }

        SccButton add = ControllerPanelSupport.action(
                new SccButton("+", () -> pickInto(key)).bounds(x + width - 34, y + 2, 14, 12),
                "plus", Component.translatable("scc.gui.material.add"),
                Component.translatable("scc.gui.material.add.tip"));
        buttons.add(lock(add));
        if (rule != null) {
            SccButton delete = ControllerPanelSupport.action(
                    new SccButton(Component.translatable("scc.gui.reciperules.delete").getString(),
                            () -> send("del\t" + key)).bounds(x + width - 18, y + 2, 14, 12),
                    "trash", Component.translatable("scc.gui.reciperules.delete"),
                    Component.translatable("scc.gui.material.delete.tip"));
            buttons.add(lock(delete));
        }

        int slotX = x + 6;
        int slotY = y + 16;
        if (entries.isEmpty()) {
            SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.material.empty").getString(),
                    slotX, slotY + 5, width - 12, SccGui.MUTED);
            return;
        }
        for (int index = 0; index < entries.size(); index++) {
            int px = slotX + index % columns * CELL;
            int py = slotY + index / columns * CELL;
            StackKey stack = StackKey.decode(entries.get(index));
            SccGui.slot(graphics, px, py);
            boolean hovered = ControllerPanelSupport.over(mouseX, mouseY, px, py, CELL, CELL);
            if (hovered) graphics.fill(px + 1, py + 1, px + 17, py + 17, SccGui.ROW_HOVER);
            if (stack != null) graphics.renderItem(stack.display(), px + 1, py + 1);
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 200.0F);
            String rank = String.valueOf(index + 1);
            graphics.fill(px + 1, py + 1, px + 2 + this.font.width(rank), py + 9, 0x80000000);
            graphics.drawString(this.font, rank, px + 2, py + 1, 0xFF000000 | colour, false);
            graphics.pose().popPose();
            if (index == 0) SccGui.outline(graphics, px - 1, py - 1, 20, 20, 0xFF000000 | colour);
            hits.add(new Hit(px, py, key, entries.get(index), index));
            if (!hovered) continue;
            ArrayList<Component> lines = new ArrayList<>();
            lines.add(stack == null ? Component.literal(entries.get(index)) : stack.display().getHoverName().copy());
            lines.add(Component.translatable("scc.gui.material.rank", index + 1).withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("scc.gui.material.controls").withStyle(ChatFormatting.DARK_GRAY));
            if (ControllerPanelSupport.locked(state)) lines.add(lockedLine);
            tip = lines;
        }
    }

    private void renderTagChooser(GuiGraphics graphics, int x, int y, int width, int height,
                                  int mouseX, int mouseY) {
        StackKey choosing = choosingFor;
        if (choosing == null) return;
        SccButton back = ControllerPanelSupport.action(
                new SccButton(Component.translatable("scc.gui.reciperules.back").getString(),
                        () -> choosingFor = null).bounds(x, y, 16, 16),
                "arrow_left", Component.translatable("scc.gui.reciperules.back"), null);
        buttons.add(back);
        graphics.renderItem(choosing.display(), x + 20, y);
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.material.choosetag", choosing.display().getHoverName()).getString(),
                x + 40, y + 4, width - 44, SccGui.ACCENT);
        ArrayList<String> tags = new ArrayList<>();
        BuiltInRegistries.ITEM.wrapAsHolder(choosing.item()).tags()
                .forEach(tag -> tags.add(tag.location().toString()));
        tags.sort(String::compareTo);
        int line = y + 20;
        if (tags.isEmpty()) {
            SccGui.wrapped(graphics, this.font, Component.translatable("scc.gui.material.notags"),
                    x, line, width - 4, 3, SccGui.MUTED);
        }
        int visible = Math.max(1, (y + height - line) / 13);
        scroll = Math.max(0, Math.min(scroll, Math.max(0, tags.size() - visible)));
        for (int index = 0; index < visible && index + scroll < tags.size(); index++) {
            String tag = tags.get(index + scroll);
            int rowY = line + index * 13;
            boolean hovered = ControllerPanelSupport.over(mouseX, mouseY, x, rowY, width - 4, 12);
            graphics.fill(x, rowY, x + width - 4, rowY + 12, hovered ? SccGui.ROW_HOVER : SccGui.ROW_ALT);
            int size = sizeOf(tag);
            graphics.drawString(this.font, "#" + tag, x + 4, rowY + 2, SccGui.TEXT, false);
            String count = Component.translatable("scc.gui.material.tagsize", size).getString();
            graphics.drawString(this.font, count, x + width - 8 - this.font.width(count), rowY + 2,
                    SccGui.MUTED, false);
            tagHits.add(new TagHit(rowY, tag));
            if (hovered) {
                tip = List.of(
                        Component.literal("#" + tag).withStyle(ChatFormatting.AQUA),
                        Component.translatable("scc.gui.material.choosetag.tip",
                                choosing.display().getHoverName()).withStyle(ChatFormatting.GRAY));
            }
        }
        if (tags.size() > visible) {
            SccGui.verticalScrollbar(graphics, x + width - 3, line, visible * 13, tags.size(), 1, visible, scroll);
        }
        SccButton.renderAll(buttons, graphics, this.font, mouseX, mouseY);
    }

    private static int sizeOf(String tagId) {
        ResourceLocation id = ResourceLocation.tryParse(tagId);
        if (id == null) return 0;
        TagKey<net.minecraft.world.item.Item> tag = TagKey.create(Registries.ITEM, id);
        return BuiltInRegistries.ITEM.getTag(tag).map(holders -> holders.size()).orElse(0);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : new ArrayList<>(buttons)) {
            if (widget.click(mouseX, mouseY)) return true;
        }
        if (choosingFor != null) {
            for (TagHit hit : tagHits) {
                if (mouseY < hit.y() || mouseY >= hit.y() + 12) continue;
                SccButton.clickSound();
                send("move\t~#" + hit.tag() + "\t" + choosingFor.encode() + "\t1");
                choosingFor = null;
                scroll = 0;
                return true;
            }
            return false;
        }
        for (Hit hit : hits) {
            if (mouseX < hit.x() || mouseX >= hit.x() + CELL || mouseY < hit.y() || mouseY >= hit.y() + CELL) continue;
            if (ControllerPanelSupport.locked(state)) return true;
            SccButton.clickSound();
            if (button == 1) send("unrank\t" + hit.key() + "\t" + hit.entry());
            else if (net.minecraft.client.gui.screens.Screen.hasShiftDown()) {
                send("move\t" + hit.key() + "\t" + hit.entry() + "\t1");
            } else {
                send("move\t" + hit.key() + "\t" + hit.entry() + "\t-1");
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double delta) {
        scroll = Math.max(0, scroll - (int) Math.signum(delta));
        return true;
    }

    @Override
    public List<Component> tooltip() {
        return tip == null ? List.of() : tip;
    }

    private SccButton lock(SccButton button) {
        return ControllerPanelSupport.lock(button, ControllerPanelSupport.locked(state), lockedLine);
    }

    private void send(String operation) {
        if (ControllerPanelSupport.locked(state)) return;
        ControllerPanelSupport.send(state.menu().pos(), "recipe:" + operation);
        CraftSim.previewRule(operation);
        SccLog.info("material", "controller material rule: " + operation.replace('\t', ' '));
    }

    private record Hit(int x, int y, String key, String entry, int rank) { }

    private record TagHit(int y, String tag) { }
}
