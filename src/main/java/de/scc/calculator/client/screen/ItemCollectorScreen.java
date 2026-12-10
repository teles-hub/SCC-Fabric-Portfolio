package de.scc.calculator.client.screen;

import de.scc.calculator.client.CollectorOverlay;
import de.scc.calculator.network.ConstructorFilter;
import de.scc.calculator.network.ItemCollectorBlockEntity;
import de.scc.calculator.network.ItemCollectorMenu;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Item Collector screen, ported faithfully from SCC 1.6.5
 * ({@code ItemCollectorScreen}, 581 decompiled lines): 176x220 layout, side
 * rail, animated sweep stage with orbiting loot, range/interval controls,
 * nine ghost filter slots with item/tag/deny marks and tooltips, pattern box,
 * collected counter, keyboard handling and every state are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code level.getBlockEntity(menu.pos())} became
 *       {@link ItemCollectorMenu#collector()} so a collector hosted on a Cable
 *       Bus still resolves.</li>
 *   <li>{@code ConnectorFilterPayload} does not exist in this port. Filter
 *       writes use {@link ItemCollectorMenu} button ids: item set/clear
 *       ({@link ItemCollectorMenu#filterItemButton}), deny flip
 *       ({@code ACTION_FILTER_FLIP}) and tag cycling
 *       ({@link ItemCollectorMenu#tagButton}); the blacklist toggle keeps
 *       {@code ACTION_BLACKLIST}. Raw tag/glob patterns from the pattern box
 *       travel through the same channel one UTF-16 unit per button
 *       ({@link ItemCollectorMenu#ACTION_PATTERN}), because a button id is the
 *       only client-to-server text channel the menu has.</li>
 *   <li>The block entity filter is {@link ConstructorFilter}, the port's
 *       nine-slot filter, instead of {@code ItemFilter}; the entry format
 *       ({@code i:}, {@code t:}, leading {@code !}) and the static helpers are
 *       the same.</li>
 *   <li>Local optimistic mutation was dropped: the Fabric setters call
 *       {@code sync()} on the block entity, so the screen only sends the menu
 *       action and redraws from the server-synced filter (one tick later).</li>
 * </ul>
 *
 * <p>Documented omission:</p>
 * <ul>
 *   <li>Fluid rules: {@code ConstructorFilter} has no fluid field or
 *       {@code f:} parser ({@code ConstructorFilter.java:142-160}), so an item
 *       entry cannot carry the contained-fluid rule of the original
 *       {@code ItemFilter} and {@code f:} entries are inert. The collector only
 *       sweeps item entities, so item acceptance is unchanged.</li>
 * </ul>
 */
public final class ItemCollectorScreen extends SccContainerScreen<ItemCollectorMenu> implements ViewerAreas.Ghost {
    private static final int SLOT_X = 8;
    private static final int SLOTS = 9;
    private static final int RANGE_Y = 64;
    private static final int EVERY_Y = 80;
    private static final int FILTER_Y = 96;
    private static final int SLOTS_Y = 114;
    private static final Map<String, ItemStack> PATTERN_ICONS = new HashMap<>();
    private static final Item[] LOOT = new Item[]{
            Items.COBBLESTONE, Items.IRON_INGOT, Items.WHEAT, Items.REDSTONE,
            Items.OAK_LOG, Items.EMERALD, Items.BONE, Items.GOLD_NUGGET
    };

    private final List<SccButton> buttons = new ArrayList<>();
    private SearchBox pattern;
    @Nullable
    private SccButton listButton;
    @Nullable
    private SccButton showButton;

    public ItemCollectorScreen(ItemCollectorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 220;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Nullable
    private ItemCollectorBlockEntity collector() {
        return this.menu.collector();
    }

    @Override
    protected boolean hasRail() {
        return true;
    }

    @Override
    protected void init() {
        super.init();
        this.buttons.clear();
        ItemCollectorBlockEntity collector = this.collector();
        SccButton show = new SccButton(Component.translatable("scc.gui.collector.show").getString(), () -> {
            CollectorOverlay.toggle();
            this.rebuildShow();
        });
        this.showButton = show;
        this.buttons.add(this.rail(show));
        boolean blacklist = collector != null && collector.filter().blacklist();
        SccButton list = new SccButton(listLabel(blacklist), () -> {
            this.send(ItemCollectorMenu.ACTION_BLACKLIST);
            this.rebuildList();
        });
        this.listButton = list;
        this.buttons.add(this.rail(list));
        this.rebuildShow();
        this.rebuildList();
        int controlsX = this.leftPos + this.imageWidth - 8 - 30;
        MutableComponent rangeTip = Component.translatable("scc.gui.collector.range.tip");
        this.buttons.add(SccSettings.action(new SccButton("-", () -> this.range(-1)), "minus",
                        Component.translatable("scc.gui.collector.range.less"), rangeTip)
                .bounds(controlsX, this.topPos + RANGE_Y, 14, 14));
        this.buttons.add(SccSettings.action(new SccButton("+", () -> this.range(1)), "plus",
                        Component.translatable("scc.gui.collector.range.more"), rangeTip)
                .bounds(controlsX + 16, this.topPos + RANGE_Y, 14, 14));
        MutableComponent everyTip = Component.translatable("scc.gui.collector.every.tip");
        this.buttons.add(SccSettings.action(new SccButton("-", () -> this.every(-step())), "minus",
                        Component.translatable("scc.gui.collector.every.less"), everyTip)
                .bounds(controlsX, this.topPos + EVERY_Y, 14, 14));
        this.buttons.add(SccSettings.action(new SccButton("+", () -> this.every(step())), "plus",
                        Component.translatable("scc.gui.collector.every.more"), everyTip)
                .bounds(controlsX + 16, this.topPos + EVERY_Y, 14, 14));
        this.pattern = new SearchBox(this.font, this.leftPos + 44, this.topPos + FILTER_Y + 2,
                this.imageWidth - 52, 12, Component.translatable("scc.gui.connector.filter.pattern"));
        this.pattern.setMaxLength(200);
        this.addRenderableWidget(this.pattern);
        CollectorOverlay.open(this.menu.pos());
    }

    @Override
    public void onClose() {
        CollectorOverlay.closed();
        super.onClose();
    }

    private static int step() {
        return hasControlDown() ? 64 : (hasShiftDown() ? 8 : 1);
    }

    private static String listLabel(boolean blacklist) {
        return Component.translatable(blacklist ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist").getString();
    }

    private void rebuildList() {
        ItemCollectorBlockEntity collector = this.collector();
        if (this.listButton != null && collector != null) {
            SccSettings.filterList(this.listButton, collector.filter().blacklist(), "scc.gui.collector.filter.tip");
        }
    }

    private void rebuildShow() {
        if (this.showButton != null) {
            SccSettings.toggle(this.showButton, "eye", CollectorOverlay.pinned(),
                    "scc.gui.collector.show", "scc.gui.collector.show.tip",
                    Component.translatable("scc.gui.collector.show").getString());
        }
    }

    private void send(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    private void range(int delta) {
        ItemCollectorBlockEntity collector = this.collector();
        if (collector == null) {
            return;
        }
        int value = Math.max(ItemCollectorBlockEntity.MIN_RANGE,
                Math.min(ItemCollectorBlockEntity.MAX_RANGE, collector.range() + delta));
        this.send(ItemCollectorMenu.rangeButton(value));
    }

    private void every(int delta) {
        ItemCollectorBlockEntity collector = this.collector();
        if (collector == null) {
            return;
        }
        int value = Math.max(ItemCollectorBlockEntity.MIN_EVERY,
                Math.min(ItemCollectorBlockEntity.MAX_EVERY, collector.every() + delta));
        this.send(ItemCollectorMenu.everyButton(value));
    }

    private void setItemEntry(int slot, @Nullable Item item) {
        this.send(ItemCollectorMenu.filterItemButton(slot, item));
    }

    private void flipEntry(int slot) {
        this.send(ItemCollectorMenu.ACTION_FILTER_FLIP + slot);
    }

    private void cycleTag(int slot, int direction) {
        this.send(ItemCollectorMenu.tagButton(slot, direction > 0));
    }

    private void addPattern() {
        if (this.pattern == null) {
            return;
        }
        String value = this.pattern.getValue().trim();
        if (value.isEmpty()) {
            return;
        }
        ItemCollectorBlockEntity collector = this.collector();
        int free = collector == null ? -1 : collector.filter().firstFree();
        if (free < 0) {
            return;
        }
        Item item = value.indexOf('*') < 0 ? ConstructorFilter.itemOf(value) : null;
        if (item != null) {
            this.setItemEntry(free, item);
        } else {
            this.sendPattern(free, value);
        }
        this.pattern.setValue("");
    }

    /** Sends a raw tag/glob entry through the menu, one UTF-16 unit per button id. */
    private void sendPattern(int slot, String value) {
        this.send(ItemCollectorMenu.ACTION_PATTERN + slot);
        for (int index = 0; index < value.length(); index++) {
            this.send(ItemCollectorMenu.ACTION_PATTERN_CHAR + value.charAt(index));
        }
        this.send(ItemCollectorMenu.ACTION_PATTERN_END);
    }

    /**
     * Resolves the display stack of a filter entry. Tag entries without an icon
     * get a representative item, cached per tag.
     */
    private static ItemStack iconFor(@Nullable String entry) {
        Item icon = ConstructorFilter.iconOf(entry);
        if (icon != null) {
            return new ItemStack(icon);
        }
        String tag = ConstructorFilter.tagOf(entry);
        return tag == null ? ItemStack.EMPTY : PATTERN_ICONS.computeIfAbsent(tag, key -> {
            ConstructorFilter filter = new ConstructorFilter();
            filter.set(0, "t:" + key);
            for (Item item : BuiltInRegistries.ITEM) {
                ItemStack stack = new ItemStack(item);
                if (!stack.isEmpty() && filter.accepts(stack)) {
                    return stack;
                }
            }
            return ItemStack.EMPTY;
        });
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.collector(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 42);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 138, 9, 3);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 138 + 58, 9, 1);
        SccGui.slotGrid(graphics, this.leftPos + 8, this.topPos + SLOTS_Y, 9, 1);
    }

    private void stage(GuiGraphics graphics, @Nullable ItemCollectorBlockEntity collector,
                       int x, int y, int width, int height) {
        int color = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong());
        boolean active = StarFx.active(collector);
        float time = StarFx.time();
        int range = collector == null ? 3 : collector.range();
        int centerX = x + 27;
        int centerY = y + height / 2 + 2;
        int radius = 9 + Math.min(8, range);
        int armX = 6;
        int armY = -5;
        int bright = StarFx.argb(color, active ? 0.75F : 0.45F);
        int dim = StarFx.argb(color, active ? 0.35F : 0.22F);
        int innerLeft = centerX - radius - armX / 2;
        int innerTop = centerY - radius - armY / 2;
        int innerRight = centerX + radius - armX / 2;
        int innerBottom = centerY + radius - armY / 2;
        int bodyLeft = innerLeft + armX;
        int bodyTop = innerTop + armY;
        int bodyRight = innerRight + armX;
        int bodyBottom = innerBottom + armY;
        StarFx.wire(graphics, bodyLeft, bodyTop, bodyRight, bodyTop, dim);
        StarFx.wire(graphics, bodyRight, bodyTop, bodyRight, bodyBottom, dim);
        StarFx.wire(graphics, bodyLeft, bodyBottom, bodyRight, bodyBottom, dim);
        StarFx.wire(graphics, bodyLeft, bodyTop, bodyLeft, bodyBottom, dim);
        StarFx.wire(graphics, innerLeft, innerTop, bodyLeft, bodyTop, dim);
        StarFx.wire(graphics, innerRight, innerTop, bodyRight, bodyTop, dim);
        StarFx.wire(graphics, innerRight, innerBottom, bodyRight, bodyBottom, dim);
        StarFx.wire(graphics, innerLeft, innerBottom, bodyLeft, bodyBottom, dim);
        StarFx.glow(graphics, centerX, centerY, radius, color, active ? 0.9F : 0.3F);
        float spin = time * (active ? 0.09F : 0.02F);
        for (int arm = 0; arm < 3; arm++) {
            for (int step = 0; step < 18; step++) {
                float progress = step / 18.0F;
                double angle = spin + arm * Math.PI * 2.0 / 3.0 + progress * 4.2;
                double orbit = (1.0F - progress) * (radius - 2) + 1.0F;
                int px = centerX + (int) Math.round(Math.cos(angle) * orbit);
                int py = centerY + (int) Math.round(Math.sin(angle) * orbit * 0.8);
                StarFx.px(graphics, px, py, StarFx.argb(progress > 0.8F ? 16777215 : color,
                        (active ? 0.85F : 0.35F) * (0.3F + 0.7F * progress)));
            }
        }
        StarFx.disc(graphics, centerX, centerY, 2, StarFx.argb(16777215, active ? 0.9F : 0.4F));
        if (active) {
            ArrayList<ItemStack> loot = new ArrayList<>();
            if (collector != null && !collector.filter().blacklist()) {
                for (int slot = 0; slot < SLOTS; slot++) {
                    String entry = collector.filter().entry(slot);
                    if (entry != null && !ConstructorFilter.denied(entry) && !iconFor(entry).isEmpty()) {
                        loot.add(iconFor(entry));
                    }
                }
            }
            if (loot.isEmpty()) {
                for (Item item : LOOT) {
                    loot.add(new ItemStack(item));
                }
            }
            float cycleTicks = 34.0F;
            for (int lane = 0; lane < 3; lane++) {
                float progress = (time + lane * cycleTicks / 3.0F) / cycleTicks;
                long cycle = (long) Math.floor(progress);
                float within = progress - (float) cycle;
                Random random = new Random((this.menu.pos().asLong() * 31L + cycle * 7L + lane) * -7046029254386353131L);
                random.nextLong();
                ItemStack stack = loot.get(random.nextInt(loot.size()));
                double angle = random.nextDouble() * Math.PI * 2.0;
                double sweep = angle + within * 3.0;
                double orbit = (1.0F - within * within) * (radius + 12);
                float px = centerX + (float) (Math.cos(sweep) * orbit);
                float py = centerY + (float) (Math.sin(sweep) * orbit * 0.7);
                StarFx.itemAt(graphics, stack, px, py, 0.75F * (1.0F - within) + 0.08F);
            }
        }
        StarFx.wire(graphics, innerLeft, innerTop, innerRight, innerTop, bright);
        StarFx.wire(graphics, innerRight, innerTop, innerRight, innerBottom, bright);
        StarFx.wire(graphics, innerLeft, innerBottom, innerRight, innerBottom, bright);
        StarFx.wire(graphics, innerLeft, innerTop, innerLeft, innerBottom, bright);
        int diameter = range * 2 + 1;
        String size = diameter + "\u00d7" + diameter + "\u00d7" + diameter;
        int textX = x + 58;
        graphics.pose().pushPose();
        graphics.pose().translate(textX, y + 7, 0.0F);
        graphics.pose().scale(1.5F, 1.5F, 1.0F);
        graphics.drawString(this.font, size, 0, 0, 0xFF000000 | color, false);
        graphics.pose().popPose();
        long collected = collector == null ? 0L : collector.collected();
        int available = x + width - 5 - textX;
        String text = Component.translatable("scc.gui.collector.collected", SccGui.num(collected)).getString();
        if (this.font.width(text) > available) {
            text = Component.translatable("scc.gui.collector.collected", SccGui.shortNumber(collected)).getString();
        }
        SccGui.clipped(graphics, this.font, text, textX, y + height - 13, available, StarFx.STAGE_MUTED);
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        ItemCollectorBlockEntity collector = this.collector();
        this.rebuildList();
        this.rebuildShow();
        int range = collector == null ? 3 : collector.range();
        int every = collector == null ? 10 : collector.every();
        int textWidth = this.imageWidth - 16 - 34;
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.collector.range", range).getString(),
                this.leftPos + 8, this.topPos + RANGE_Y + 3, textWidth, SccGui.TEXT);
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.collector.every", every).getString(),
                this.leftPos + 8, this.topPos + EVERY_Y + 3, textWidth, SccGui.TEXT);
        int filterY = this.topPos + FILTER_Y;
        graphics.drawString(this.font, Component.translatable("scc.gui.connector.filter").getString(),
                this.leftPos + 8, filterY + 4, SccGui.TEXT, false);
        if (this.pattern != null) {
            this.pattern.renderInto(graphics, this.font, this.leftPos + 44, filterY + 2,
                    this.imageWidth - 52, 12,
                    Component.translatable("scc.gui.connector.filter.pattern").getString());
        }
        int slotsY = this.topPos + SLOTS_Y;
        int hovered = this.slotAt(mouseX, mouseY);
        for (int slot = 0; slot < SLOTS; slot++) {
            String entry = collector == null ? null : collector.filter().entry(slot);
            if (entry == null) {
                continue;
            }
            int slotX = this.leftPos + SLOT_X + slot * 18;
            ItemStack icon = iconFor(entry);
            String tag = ConstructorFilter.tagOf(entry);
            if (!icon.isEmpty()) {
                if (tag != null) {
                    graphics.setColor(1.0F, 1.0F, 1.0F, 0.75F);
                }
                graphics.renderItem(icon, slotX + 1, slotsY + 1);
                graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
            if (ConstructorFilter.denied(entry)) {
                SccGui.denyMark(graphics, slotX, slotsY);
            }
            if (tag != null) {
                graphics.pose().pushPose();
                graphics.pose().translate(0.0F, 0.0F, 232.0F);
                graphics.fill(slotX + 9, slotsY + 9, slotX + 17, slotsY + 17, SccGui.ITEM_SHADE);
                graphics.drawString(this.font, "#", slotX + 11, slotsY + 10, SccGui.ACCENT, false);
                graphics.pose().popPose();
            }
        }
        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (hovered >= 0) {
                ArrayList<Component> lines = new ArrayList<>(4);
                String entry = collector == null ? null : collector.filter().entry(hovered);
                if (entry == null) {
                    lines.add(Component.translatable("scc.gui.connector.filter.empty"));
                    lines.add(Component.translatable("scc.gui.connector.filter.empty.tip").withStyle(ChatFormatting.DARK_GRAY));
                } else {
                    String tag = ConstructorFilter.tagOf(entry);
                    ItemStack icon = iconFor(entry);
                    if (tag != null) {
                        lines.add(Component.literal("#" + tag).withStyle(ChatFormatting.AQUA));
                        if (!icon.isEmpty()) {
                            lines.add(Component.translatable("scc.gui.connector.filter.example", icon.getHoverName())
                                    .withStyle(ChatFormatting.GRAY));
                        }
                    } else if (!icon.isEmpty()) {
                        lines.add(icon.getHoverName());
                    }
                    if (ConstructorFilter.iconOf(entry) != null) {
                        lines.add(Component.translatable("scc.gui.connector.filter.scroll").withStyle(ChatFormatting.DARK_GRAY));
                    }
                    if (ConstructorFilter.denied(entry)) {
                        lines.add(Component.translatable("scc.gui.connector.filter.deny").withStyle(ChatFormatting.RED));
                    }
                    lines.add(Component.translatable("scc.gui.connector.filter.deny.tip").withStyle(ChatFormatting.DARK_GRAY));
                    lines.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
                }
                SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            } else if (this.pattern != null && this.pattern.isMouseOver(mouseX, mouseY)
                    && this.pattern.getValue().isEmpty()) {
                SccGui.tooltip(graphics, this.font,
                        Component.translatable("scc.gui.connector.filter.pattern.tip"), mouseX, mouseY);
            } else {
                this.renderTooltip(graphics, mouseX, mouseY);
            }
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }

    private int slotAt(double mouseX, double mouseY) {
        int y = this.topPos + SLOTS_Y;
        if (mouseY < y || mouseY >= y + 18) {
            return -1;
        }
        int relative = (int) (mouseX - (this.leftPos + SLOT_X));
        return relative >= 0 && relative < SLOTS * 18 ? relative / 18 : -1;
    }

    @Override
    public List<ViewerAreas.GhostSlot> sccGhostSlots() {
        ArrayList<ViewerAreas.GhostSlot> ghosts = new ArrayList<>(SLOTS);
        int y = this.topPos + SLOTS_Y;
        for (int index = 0; index < SLOTS; index++) {
            int slot = index;
            ghosts.add(new ViewerAreas.GhostSlot(
                    new Rect2i(this.leftPos + SLOT_X + index * 18, y, 18, 18),
                    stack -> this.setItemEntry(slot, stack.getItem())));
        }
        return ghosts;
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton each : this.buttons) {
            if (each.click(mouseX, mouseY)) {
                return true;
            }
        }
        int slot = this.slotAt(mouseX, mouseY);
        if (slot >= 0) {
            if (button == 1) {
                this.setItemEntry(slot, null);
                return true;
            }
            ItemCollectorBlockEntity collector = this.collector();
            String entry = collector == null ? null : collector.filter().entry(slot);
            if (button == 0 && hasShiftDown() && entry != null) {
                this.flipEntry(slot);
                return true;
            }
            ItemStack carried = this.menu.getCarried();
            if (!carried.isEmpty()) {
                this.setItemEntry(slot, carried.getItem());
            }
            return true;
        }
        if (this.pattern != null && !this.pattern.isMouseOver(mouseX, mouseY) && this.pattern.isFocused()) {
            this.pattern.setFocused(false);
            this.setFocused(null);
        }
        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int slot = this.slotAt(mouseX, mouseY);
        if (slot >= 0) {
            this.cycleTag(slot, scrollY < 0.0 ? 1 : -1);
            return true;
        }
        return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.pattern != null && this.pattern.isFocused()) {
            if (keyCode == 257 || keyCode == 335) {
                this.addPattern();
                return true;
            }
            if (keyCode == 256) {
                this.pattern.setFocused(false);
                this.setFocused(null);
                return true;
            }
            if (this.pattern.keyPressed(keyCode, scanCode, modifiers) || this.pattern.canConsumeInput()) {
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    public BlockPos target() {
        return this.menu.pos();
    }
}
