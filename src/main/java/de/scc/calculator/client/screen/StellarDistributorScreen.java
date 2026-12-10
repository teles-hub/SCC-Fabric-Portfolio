package de.scc.calculator.client.screen;

import de.scc.calculator.client.CollectorOverlay;
import de.scc.calculator.client.DistributorOverlay;
import de.scc.calculator.network.StellarDistributorBlockEntity;
import de.scc.calculator.network.StellarDistributorMenu;
import de.scc.calculator.registry.SccItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/**
 * Stellar Distributor screen, ported faithfully from SCC 1.6.5
 * ({@code StellarDistributorScreen}, 617 decompiled lines): 176x222 layout,
 * side rail, animated distribution stage with target beams, status and count
 * lines, the scrollable target list with link/unlink and include/exclude
 * marks, tooltips, keyboard-free interactions and every state are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code SccRegistry.RANGE_UPGRADE/FE_MODULE/SOURCE_MODULE/CHARGING_MODULE}
 *       became {@link SccItems}.</li>
 *   <li>The block entity is resolved through the vanilla level lookup on
 *       {@link StellarDistributorMenu#pos()}, exactly like the original.</li>
 *   <li>{@link CollectorOverlay} and {@link DistributorOverlay} live in the
 *       Fabric client package; the distributor overlay keeps only the state
 *       the screen toggles (see its javadoc for the omitted world render).</li>
 * </ul>
 */
public final class StellarDistributorScreen extends SccContainerScreen<StellarDistributorMenu> {
    private static final int LIST_Y = 92;
    private static final int STAGE_X = 88;
    private static final int STAGE_Y = 18;
    private static final int STAGE_W = 81;
    private static final int STAGE_H = 44;
    private static final int STATUS_Y = 66;
    private static final int COUNTS_Y = 80;
    private static final int ROW_H = 11;
    private static final int ROWS = 4;
    private final List<SccButton> buttons = new ArrayList<>();
    private SccButton mode;
    private SccButton batteries;
    private SccButton refill;
    private SccButton reserve;
    private SccButton showRange;
    private SccButton showLinks;
    private SccButton clearLinks;
    private int scroll;
    private static final int UNLINK_W = 9;

    public StellarDistributorScreen(StellarDistributorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 222;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Nullable
    private StellarDistributorBlockEntity be() {
        if (this.minecraft != null && this.minecraft.level != null) {
            return this.minecraft.level.getBlockEntity(this.menu.pos()) instanceof StellarDistributorBlockEntity distributor
                    ? distributor : null;
        }
        return null;
    }

    @Override
    protected boolean hasRail() {
        return true;
    }

    @Override
    protected void init() {
        super.init();
        this.buttons.clear();
        this.mode = this.rail(new SccButton("", () -> this.send(StellarDistributorMenu.ACTION_MODE)));
        this.batteries = this.rail(new SccButton("", () -> this.send(StellarDistributorMenu.ACTION_BATTERIES)));
        this.reserve = this.rail(new SccButton("", () -> this.send(StellarDistributorMenu.ACTION_RESERVE)));
        this.refill = this.rail(new SccButton("", () -> this.send(StellarDistributorMenu.ACTION_REFILL)));
        this.railGap();
        this.showRange = this.rail(new SccButton("", () -> CollectorOverlay.toggle()));
        this.showLinks = this.rail(new SccButton("", DistributorOverlay::toggle));
        this.clearLinks = this.rail(new SccButton("", () -> this.send(StellarDistributorMenu.ACTION_CLEAR_LINKS)));
        this.buttons.add(this.mode);
        this.buttons.add(this.batteries);
        this.buttons.add(this.reserve);
        this.buttons.add(this.refill);
        this.buttons.add(this.showRange);
        this.buttons.add(this.showLinks);
        this.buttons.add(this.clearLinks);
        CollectorOverlay.open(this.menu.pos());
        DistributorOverlay.open(this.menu.pos());
        this.refresh();
    }

    @Override
    public void onClose() {
        CollectorOverlay.closed();
        DistributorOverlay.closed();
        super.onClose();
    }

    private void send(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    private void refresh() {
        StellarDistributorBlockEntity distributor = this.be();
        boolean linked = distributor != null && distributor.linked();
        this.mode.icon(linked ? "link" : "area");
        this.mode.selected = false;
        this.mode.label = Component.translatable(linked
                ? "scc.gui.distributor.mode.linked" : "scc.gui.distributor.mode.area").getString();
        this.mode.describe(
                Component.translatable("scc.gui.distributor.mode.title"),
                Component.literal(this.mode.label),
                Component.translatable(linked
                        ? "scc.gui.distributor.mode.linked.tip" : "scc.gui.distributor.mode.area.tip"));
        SccSettings.toggle(
                this.batteries,
                "battery",
                distributor != null && distributor.batteries(),
                "scc.gui.distributor.batteries",
                "scc.gui.distributor.batteries.tip",
                Component.translatable("scc.gui.distributor.batteries").getString());
        SccSettings.toggle(
                this.refill,
                "drop",
                distributor == null || distributor.refillTanks(),
                "scc.gui.distributor.refill",
                "scc.gui.distributor.refill.tip",
                Component.translatable("scc.gui.distributor.refill").getString());
        int reserve = distributor == null ? 0 : distributor.reserve();
        this.reserve.icon("energy");
        this.reserve.toggled(reserve > 0);
        this.reserve.label = reserve > 0
                ? Component.translatable("scc.gui.distributor.reserve.on", reserve).getString()
                : Component.translatable("scc.gui.state.off").getString();
        this.reserve.describe(
                Component.translatable("scc.gui.distributor.reserve"),
                Component.literal(this.reserve.label),
                Component.translatable("scc.gui.distributor.reserve.tip"));
        int range = distributor == null ? 0 : distributor.range();
        SccSettings.toggle(
                this.showRange,
                "eye",
                CollectorOverlay.pinned(),
                "scc.gui.collector.show",
                "scc.gui.distributor.show.tip",
                Component.translatable("scc.gui.collector.show").getString());
        this.showRange.active = range > 0;
        SccSettings.toggle(
                this.showLinks,
                "beams",
                DistributorOverlay.pinned(),
                "scc.gui.distributor.links",
                "scc.gui.distributor.links.tip",
                Component.translatable("scc.gui.distributor.links").getString());
        String clearKey = linked ? "scc.gui.distributor.clear" : "scc.gui.distributor.clear.excluded";
        int marked = distributor == null ? 0 : (linked ? distributor.links().size() : distributor.excluded().size());
        SccSettings.action(this.clearLinks, "trash", Component.translatable(clearKey),
                Component.translatable(clearKey + ".tip", marked));
        this.clearLinks.label = Component.translatable(clearKey).getString();
        this.clearLinks.active = marked > 0;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.be(), this.leftPos + 88, this.topPos + 18, 81, 44);
        SccGui.inset(graphics, this.leftPos + 7, this.topPos + STATUS_Y - 3, this.imageWidth - 14, 14);

        for (int slotX : StellarDistributorMenu.SLOT_X) {
            SccGui.slotAround(graphics, this.leftPos + slotX, this.topPos + StellarDistributorMenu.SLOT_Y);
        }

        SccGui.inset(graphics, this.leftPos + 7, this.topPos + LIST_Y - 1, this.imageWidth - 14, 46);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + StellarDistributorMenu.INV_Y, 9, 3);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + StellarDistributorMenu.INV_Y + 58, 9, 1);
    }

    @Override
    protected int frameRgb() {
        StellarDistributorBlockEntity distributor = this.be();
        return distributor == null ? super.frameRgb() : tierRgb(distributor.tier());
    }

    @Override
    protected String frameBadge() {
        StellarDistributorBlockEntity distributor = this.be();
        return distributor == null ? null : tierName(distributor.tier());
    }

    private void stage(GuiGraphics graphics, @Nullable StellarDistributorBlockEntity distributor,
                       int x, int y, int width, int height) {
        int color = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong());
        boolean working = this.menu.value(StellarDistributorMenu.D_STATE) == StellarDistributorBlockEntity.STATE_WORKING;
        float time = StarFx.time();
        int centerX = x + 14;
        int centerY = y + height / 2;
        List<StellarDistributorBlockEntity.Entry> entries = distributor == null
                ? List.of() : distributor.shown();
        int count = Math.min(5, entries.size());
        int[] targetX = new int[count];
        int[] targetY = new int[count];

        for (int index = 0; index < count; index++) {
            float along = count == 1 ? 0.5F : (float) index / (count - 1);
            targetY[index] = y + 7 + Math.round((height - 14) * along);
            targetX[index] = x + width - 12 - Math.round((float) Math.sin(along * Math.PI) * 6.0F);
        }

        for (int index = 0; index < count; index++) {
            int status = entries.get(index).status();
            boolean supplied = status == StellarDistributorBlockEntity.ST_SUPPLIED;
            int beam = supplied ? color : statusColour(status) & 16777215;
            StarFx.pulseBeam(graphics, centerX + 6, centerY, targetX[index] - 7, targetY[index], beam,
                    supplied ? 0.9F : 0.45F, 0.05F + index * 0.004F, working && supplied);
        }

        StarFx.glow(graphics, centerX, centerY, 13, color, working ? 1.0F : 0.35F);
        float spin = time * (working ? 0.04F : 0.008F);

        for (int arm = 0; arm < 8; arm++) {
            double angle = spin + arm * Math.PI / 4.0;
            int reach = arm % 2 == 0 ? 9 : 6;
            StarFx.wire(
                    graphics,
                    centerX,
                    centerY,
                    centerX + (int) Math.round(Math.cos(angle) * reach),
                    centerY + (int) Math.round(Math.sin(angle) * reach),
                    StarFx.argb(color, working ? 0.55F : 0.25F));
        }

        StarFx.disc(graphics, centerX, centerY, 3, StarFx.blend(0xFF000000 | color, -1, 0.5F));
        StarFx.disc(graphics, centerX, centerY, 1, -1);

        for (int index = 0; index < count; index++) {
            StarFx.disc(graphics, targetX[index], targetY[index], 6, -1072687582);
            StarFx.ring(
                    graphics, targetX[index], targetY[index], 6,
                    StarFx.argb(statusColour(entries.get(index).status()) & 16777215, 0.8F));
            StarFx.itemAt(graphics, iconOf(entries.get(index)), targetX[index], targetY[index], 0.56F);
        }

        if (entries.size() > count) {
            String more = "+" + (entries.size() - count);
            graphics.drawString(this.font, more, x + width - 3 - this.font.width(more), y + height - 9, -5984574, false);
        }
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.refresh();
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        StellarDistributorBlockEntity distributor = this.be();
        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (distributor == null) {
            this.renderTooltip(graphics, mouseX, mouseY);
            return;
        }

        Item[] modules = new Item[]{
                SccItems.RANGE_UPGRADE.get(),
                SccItems.FE_MODULE.get(),
                SccItems.SOURCE_MODULE.get(),
                SccItems.CHARGING_MODULE.get()
        };

        for (int slot = 0; slot < modules.length; slot++) {
            if (distributor.upgrades().getStackInSlot(slot).isEmpty()) {
                this.ghost(graphics, modules[slot], this.leftPos + StellarDistributorMenu.SLOT_X[slot],
                        this.topPos + StellarDistributorMenu.SLOT_Y);
            }
        }

        int range = distributor.range();
        String rangeText = range == -2
                ? Component.translatable("scc.gui.distributor.range.everywhere").getString()
                : (range == -1
                        ? Component.translatable("scc.gui.distributor.range.dimension").getString()
                        : Component.translatable("scc.gui.distributor.range.blocks", range).getString());
        int textWidth = 76;
        SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.distributor.slot.0").getString(),
                this.leftPos + 8, this.topPos + 40, textWidth, SccGui.MUTED);
        SccGui.clipped(graphics, this.font, rangeText, this.leftPos + 8, this.topPos + 50, textWidth, SccGui.TEXT);
        int rate = this.menu.value(StellarDistributorMenu.D_RATE);
        String rateText = rate <= 0
                ? Component.translatable("scc.gui.distributor.rate.unlimited").getString()
                : SccGui.shortNumber(rate) + " FE/t";
        MutableComponent tierLine = Component.translatable("scc.tip.distributor.tier",
                rateText, this.menu.value(StellarDistributorMenu.D_MAX));
        int state = this.menu.value(StellarDistributorMenu.D_STATE);
        String statusText;
        int statusColor;
        switch (state) {
            case StellarDistributorBlockEntity.STATE_WORKING:
                statusText = Component.translatable(
                        "scc.gui.distributor.state.working",
                        SccGui.shortNumber(this.menu.value(StellarDistributorMenu.D_DELIVERED)),
                        SccGui.shortNumber(this.menu.value(StellarDistributorMenu.D_DRAWN))).getString();
                statusColor = SccGui.GOOD;
                break;
            case StellarDistributorBlockEntity.STATE_OFFLINE:
                statusText = Component.translatable("scc.gui.distributor.state.offline").getString();
                statusColor = SccGui.BAD;
                break;
            case StellarDistributorBlockEntity.STATE_RESERVE:
                statusText = Component.translatable("scc.gui.distributor.state.reserve", distributor.reserve()).getString();
                statusColor = SccGui.WARN;
                break;
            case StellarDistributorBlockEntity.STATE_NO_POWER:
                statusText = Component.translatable("scc.gui.distributor.state.nopower").getString();
                statusColor = SccGui.BAD;
                break;
            case StellarDistributorBlockEntity.STATE_NO_MODULE:
                statusText = Component.translatable("scc.gui.distributor.state.nomodule").getString();
                statusColor = SccGui.MUTED;
                break;
            case StellarDistributorBlockEntity.STATE_NO_TARGETS:
                statusText = Component.translatable("scc.gui.distributor.state.notargets").getString();
                statusColor = SccGui.MUTED;
                break;
            default:
                statusText = Component.translatable("scc.gui.distributor.state.idle").getString();
                statusColor = SccGui.MUTED;
        }

        StarFx.statusDot(graphics, this.leftPos + 10, this.topPos + STATUS_Y + 1, statusColor & 16777215,
                state == StellarDistributorBlockEntity.STATE_WORKING);
        SccGui.clipped(graphics, this.font, statusText, this.leftPos + 19, this.topPos + STATUS_Y,
                this.imageWidth - 27, statusColor);
        String countsText = Component.translatable(
                "scc.gui.distributor.counts",
                this.menu.value(StellarDistributorMenu.D_TARGETS),
                this.menu.value(StellarDistributorMenu.D_SOURCES),
                this.menu.value(StellarDistributorMenu.D_PLAYERS)).getString();
        int countsColor = SccGui.MUTED;

        for (StellarDistributorBlockEntity.Entry entry : distributor.shown()) {
            if (entry.status() == StellarDistributorBlockEntity.ST_LIMIT) {
                countsText = Component.translatable(
                        "scc.gui.distributor.counts.limit",
                        this.menu.value(StellarDistributorMenu.D_TARGETS),
                        this.menu.value(StellarDistributorMenu.D_MAX)).getString();
                countsColor = SccGui.WARN;
                break;
            }
        }

        SccGui.clipped(graphics, this.font, countsText, this.leftPos + 8, this.topPos + COUNTS_Y,
                this.imageWidth - 16, countsColor);
        List<StellarDistributorBlockEntity.Entry> entries = distributor.shown();
        int maxScroll = Math.max(0, entries.size() - ROWS);
        this.scroll = Math.max(0, Math.min(maxScroll, this.scroll));
        int hovered = -1;
        boolean overUnlink = false;
        boolean overExclude = false;
        if (entries.isEmpty()) {
            SccGui.wrapped(
                    graphics,
                    this.font,
                    Component.translatable(distributor.linked()
                            ? "scc.gui.distributor.list.emptylinked" : "scc.gui.distributor.list.empty"),
                    this.leftPos + 10,
                    this.topPos + LIST_Y + 2,
                    this.imageWidth - 20,
                    4,
                    SccGui.MUTED);
        }

        for (int row = 0; row < ROWS && row + this.scroll < entries.size(); row++) {
            StellarDistributorBlockEntity.Entry entry = entries.get(row + this.scroll);
            int rowY = this.topPos + LIST_Y + row * ROW_H;
            boolean overRow = mouseX >= this.leftPos + 8 && mouseX < this.leftPos + this.imageWidth - 12
                    && mouseY >= rowY && mouseY < rowY + ROW_H;
            if (overRow) {
                graphics.fill(this.leftPos + 8, rowY, this.leftPos + this.imageWidth - 12, rowY + ROW_H,
                        SccGui.ROW_HOVER);
                hovered = row + this.scroll;
            } else if (row % 2 == 1) {
                graphics.fill(this.leftPos + 8, rowY, this.leftPos + this.imageWidth - 12, rowY + ROW_H,
                        SccGui.ROW_ALT);
            }

            ItemStack icon = iconOf(entry);
            graphics.pose().pushPose();
            graphics.pose().translate(this.leftPos + 9, rowY + 1, 0.0F);
            graphics.pose().scale(0.5625F, 0.5625F, 1.0F);
            graphics.renderItem(icon, 0, 0);
            graphics.pose().popPose();
            String status = Component.translatable("scc.gui.distributor.st." + entry.status()).getString();
            int statusWidth = this.font.width(status);
            int right = this.leftPos + this.imageWidth - 14;
            if (linkIndex(distributor, entry) >= 0) {
                boolean over = overRow && mouseX >= right - UNLINK_W;
                if (over) {
                    overUnlink = true;
                }

                SccGui.cross(graphics, right - UNLINK_W, rowY + 1, UNLINK_W, over ? SccGui.BAD : SccGui.MUTED);
                right -= 11;
            } else if (excludable(distributor, entry)) {
                boolean over = overRow && mouseX >= right - UNLINK_W;
                if (over) {
                    overExclude = true;
                }

                if (entry.status() == StellarDistributorBlockEntity.ST_EXCLUDED) {
                    int color = over ? SccGui.GOOD : SccGui.MUTED;
                    graphics.fill(right - UNLINK_W, rowY + 5, right - UNLINK_W + UNLINK_W, rowY + 6, color);
                    graphics.fill(right - UNLINK_W + 4, rowY + 1, right - UNLINK_W + 5, rowY + 10, color);
                } else {
                    SccGui.cross(graphics, right - UNLINK_W, rowY + 1, UNLINK_W, over ? SccGui.BAD : SccGui.MUTED);
                }

                right -= 11;
            }

            SccGui.clipped(
                    graphics,
                    this.font,
                    icon.getHoverName().getString(),
                    this.leftPos + 20,
                    rowY + 2,
                    right - statusWidth - 4 - (this.leftPos + 20),
                    SccGui.TEXT);
            graphics.drawString(this.font, status, right - statusWidth, rowY + 2,
                    statusColour(entry.status()), false);
        }

        SccGui.verticalScrollbar(graphics, this.leftPos + this.imageWidth - 11, this.topPos + LIST_Y, 44,
                entries.size(), 1, ROWS, this.scroll);
        if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            if (hovered >= 0 && overExclude) {
                boolean shown = entries.get(hovered).status() == StellarDistributorBlockEntity.ST_EXCLUDED;
                ArrayList<Component> lines = new ArrayList<>();
                lines.add(Component.translatable(shown
                        ? "scc.gui.distributor.include" : "scc.gui.distributor.exclude"));
                lines.add(Component.translatable(shown
                        ? "scc.gui.distributor.include.tip" : "scc.gui.distributor.exclude.tip")
                        .withStyle(ChatFormatting.DARK_GRAY));
                SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            } else if (hovered >= 0 && overUnlink) {
                ArrayList<Component> lines = new ArrayList<>();
                lines.add(Component.translatable("scc.gui.distributor.unlink"));
                lines.add(Component.translatable("scc.gui.distributor.unlink.tip")
                        .withStyle(ChatFormatting.DARK_GRAY));
                SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            } else if (hovered < 0) {
                if (this.hoveredSlot == null
                        && mouseX >= this.leftPos + STAGE_X
                        && mouseX < this.leftPos + STAGE_X + STAGE_W
                        && mouseY >= this.topPos + STAGE_Y
                        && mouseY < this.topPos + STAGE_Y + STAGE_H) {
                    ArrayList<Component> lines = new ArrayList<>();
                    lines.add(Component.literal(rangeText).withStyle(ChatFormatting.GOLD));
                    lines.add(tierLine.copy().withStyle(ChatFormatting.GRAY));
                    SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
                } else {
                    int slot = this.slotAt(mouseX, mouseY);
                    if (slot >= 0 && distributor.upgrades().getStackInSlot(slot).isEmpty()) {
                        ArrayList<Component> lines = new ArrayList<>();
                        lines.add(Component.translatable("scc.gui.distributor.slot." + slot)
                                .withStyle(ChatFormatting.GOLD));
                        lines.add(Component.translatable("scc.gui.distributor.slot." + slot + ".tip")
                                .withStyle(ChatFormatting.DARK_GRAY));
                        lines.addAll(ModuleSlotClient.hint(this.menu, slot, false));
                        SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
                    } else {
                        this.renderTooltip(graphics, mouseX, mouseY);
                    }
                }
            } else {
                StellarDistributorBlockEntity.Entry entry = entries.get(hovered);
                ArrayList<Component> lines = new ArrayList<>();
                lines.add(iconOf(entry).getHoverName());
                lines.add(Component.literal(
                        entry.pos().getX() + " / " + entry.pos().getY() + " / " + entry.pos().getZ()
                                + (this.minecraft != null && this.minecraft.level != null
                                && !this.minecraft.level.dimension().location().equals(entry.dim())
                                ? "  (" + entry.dim() + ")" : ""))
                        .withStyle(ChatFormatting.GRAY));
                lines.add(Component.translatable("scc.gui.distributor.st." + entry.status() + ".tip")
                        .withStyle(ChatFormatting.DARK_GRAY));
                if (entry.loss() > 0) {
                    lines.add(Component.translatable("scc.gui.distributor.loss", entry.loss())
                            .withStyle(ChatFormatting.GOLD));
                }

                SccGui.tooltip(graphics, this.font, lines, mouseX, mouseY);
            }
        }
    }

    private static int statusColour(int status) {
        return switch (status) {
            case StellarDistributorBlockEntity.ST_SUPPLIED -> SccGui.GOOD;
            case StellarDistributorBlockEntity.ST_FULL -> SccGui.ACCENT;
            case StellarDistributorBlockEntity.ST_BATTERY, StellarDistributorBlockEntity.ST_LIMIT -> SccGui.WARN;
            default -> SccGui.BAD;
            case StellarDistributorBlockEntity.ST_SOURCE -> SccGui.BADGE_SOURCE;
        };
    }

    private static ItemStack iconOf(StellarDistributorBlockEntity.Entry entry) {
        Block block = BuiltInRegistries.BLOCK.get(entry.block());
        Item item = block.asItem();
        return item == Items.AIR ? new ItemStack(Items.BARRIER) : new ItemStack(item);
    }

    private void ghost(GuiGraphics graphics, Item item, int x, int y) {
        graphics.setColor(0.42F, 0.45F, 0.52F, 0.55F);
        graphics.renderFakeItem(new ItemStack(item), x, y);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 232.0F);
        graphics.fill(x, y, x + 16, y + 16, SccGui.SLOT_FACE & 16777215 | -1644167168);
        graphics.pose().popPose();
    }

    private int slotAt(double mouseX, double mouseY) {
        int y = this.topPos + StellarDistributorMenu.SLOT_Y;
        if (mouseY < y || mouseY >= y + 16) {
            return -1;
        }

        for (int slot = 0; slot < StellarDistributorMenu.SLOT_X.length; slot++) {
            int x = this.leftPos + StellarDistributorMenu.SLOT_X[slot];
            if (mouseX >= x && mouseX < x + 16) {
                return slot;
            }
        }

        return -1;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }

    private static int linkIndex(StellarDistributorBlockEntity distributor,
                                 StellarDistributorBlockEntity.Entry entry) {
        if (distributor.linked() && entry.status() != StellarDistributorBlockEntity.ST_SOURCE) {
            int index = 0;

            for (GlobalPos link : distributor.links()) {
                if (link.pos().equals(entry.pos())
                        && link.dimension().location().equals(entry.dim())) {
                    return index;
                }

                index++;
            }

            return -1;
        }

        return -1;
    }

    private static boolean excludable(StellarDistributorBlockEntity distributor,
                                      StellarDistributorBlockEntity.Entry entry) {
        return !distributor.linked() && entry.status() != StellarDistributorBlockEntity.ST_SOURCE;
    }

    private static int entryCheck(StellarDistributorBlockEntity.Entry entry) {
        return StellarDistributorBlockEntity.linkCheck(
                GlobalPos.of(ResourceKey.create(Registries.DIMENSION, entry.dim()), entry.pos()));
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton each : this.buttons) {
            if (each.active && each.click(mouseX, mouseY)) {
                return true;
            }
        }

        StellarDistributorBlockEntity distributor = this.be();
        int markX = this.leftPos + this.imageWidth - 14;
        if (distributor != null
                && button == 0
                && mouseX >= markX - UNLINK_W
                && mouseX < this.leftPos + this.imageWidth - 12
                && mouseY >= this.topPos + LIST_Y
                && mouseY < this.topPos + LIST_Y + ROWS * ROW_H) {
            int index = this.scroll + (int) ((mouseY - this.topPos - LIST_Y) / (double) ROW_H);
            List<StellarDistributorBlockEntity.Entry> entries = distributor.shown();
            if (index >= 0 && index < entries.size()) {
                int link = linkIndex(distributor, entries.get(index));
                if (link >= 0) {
                    GlobalPos target = new ArrayList<>(distributor.links()).get(link);
                    this.send(StellarDistributorMenu.unlinkAction(link,
                            StellarDistributorBlockEntity.linkCheck(target)));
                    SccButton.clickSound();
                    return true;
                }

                if (excludable(distributor, entries.get(index))) {
                    this.send(StellarDistributorMenu.excludeAction(index, entryCheck(entries.get(index))));
                    SccButton.clickSound();
                    return true;
                }
            }
        }

        return super.sccMouseClicked(mouseX, mouseY, button);
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseY >= this.topPos + LIST_Y && mouseY < this.topPos + LIST_Y + ROWS * ROW_H
                && mouseX >= this.leftPos && mouseX < this.leftPos + this.imageWidth) {
            this.scroll += scrollY > 0.0 ? -1 : 1;
            return true;
        }

        return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    protected boolean ownModuleTip(int slot) {
        return slot >= 0 && slot < StellarDistributorBlockEntity.SLOTS;
    }
}
