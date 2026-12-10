package de.scc.calculator.client.screen;

import de.scc.calculator.network.CreativeStorageBlockEntity;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.SccStorageBlockEntity;
import de.scc.calculator.network.SccStorageConnectorBlockEntity;
import de.scc.calculator.network.SccStorageConnectorMenu;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * Storage Connector configuration screen, ported faithfully from SCC 1.6.5
 * ({@code StorageConnectorScreen}, 1019 decompiled lines): 176x270 layout,
 * collapsing side rail, animated tank/stage, priority controls, filter grid,
 * fluid-lock stage, status lines and tooltips are preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>The connector is resolved through {@link SccStorageConnectorMenu#connector()}
 *       (which handles a part hosted on a Cable Bus) instead of
 *       {@code SccParts.at(level, pos, side)}.</li>
 *   <li>Connector state is read from the menu's server-published data slots
 *       (flow, void mode, blacklist, filter reads, priorities, locked fluid,
 *       void counters, fill used/total, filter-empty) because a hosted part's
 *       client BlockEntity is only a shell.</li>
 *   <li>{@code ConnectorFilterPayload} does not exist in this port. The
 *       blacklist toggle uses menu action 8; right-click clear, carried-item
 *       set and pattern insertion use the menu button ids
 *       {@code FILTER_CLEAR_BASE}, {@code FILTER_SET_FROM_CARRIED_BASE} and
 *       {@code PATTERN_ITEM_BASE}.</li>
 *   <li>The filter grid is a real 27-slot container in the Fabric menu, so its
 *       items render and move through vanilla slots. The original string model
 *       (item/tag/deny entries stored in an {@code ItemFilter}) does not exist
 *       in the port: tag entries, shift-click deny and scroll-to-cycle-tag are
 *       therefore not representable. The pattern box resolves exact item ids
 *       and {@code f:} fluid ids (through the fluid's bucket item); glob/tag
 *       patterns are ignored.</li>
 *   <li>NeoForge {@code FluidStack}/{@code FluidUtil} became the Fabric
 *       Transfer API ({@code FluidVariant}, {@code StorageView},
 *       {@code ContainerItemContext}); {@code firstFluid()} is resolved from
 *       the adjacent fluid storage.</li>
 *   <li>The Mekanism chemical tank name is omitted (the port does not depend
 *       on Mekanism); SCC chemical storage is still shown by the fill bar and
 *       its {@code fill.mb} unit.</li>
 *   <li>The foreign-energy-net warning is omitted: the Fabric port has no
 *       {@code DistributorScan.IGNORED} ownership model to detect it.</li>
 * </ul>
 *
 * <p>Documented omissions: tag/deny filter entries and their marks, tag
 * cycling, filter-grid ghost slots (real slots replace them), the Mekanism
 * chemical readout, the foreign energy warning, and the {@code side} component
 * of the stage animation seed (the menu does not expose the selected side; the
 * seed uses the block position only).</p>
 */
public final class SccStorageConnectorScreen extends SccContainerScreen<SccStorageConnectorMenu>
        implements ViewerAreas.Ghost {
    private static final int SLOTS = 27;
    private static final int STAGE_Y = 18;
    private static final int STAGE_H = 44;
    private static final int PRIO_Y = 66;
    private static final int NOTE_Y = 99;
    private static final int STAGE_TEXT_X = 70;

    private final List<SccButton> buttons = new ArrayList<>();
    private SearchBox pattern;
    @Nullable private SccButton listButton;
    private boolean bare;
    private long lastUsed = -1L;
    private long movedAt;
    private int movedDir;
    private float shownFill = -1.0F;
    @Nullable private SccButton hideButton;
    @Nullable private SccButton flowButton;
    @Nullable private SccButton voidButton;
    @Nullable private List<Component> stageTip;

    public SccStorageConnectorScreen(SccStorageConnectorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 270;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Nullable
    private SccStorageConnectorBlockEntity connector() {
        return this.menu.connector();
    }

    private boolean computeBare() {
        return this.connector() instanceof SccStorageBlockEntity storage
                && storage.kind() != SccStorageBlock.Kind.ITEM
                && storage.kind() != SccStorageBlock.Kind.FLUID;
    }

    private static int step() {
        return hasShiftDown() ? 10 : 1;
    }

    @Override
    protected boolean hasRail() {
        return true;
    }

    @Override
    protected void init() {
        super.init();
        this.buttons.clear();
        this.bare = this.computeBare();
        boolean itemStorage = this.connector() instanceof SccStorageBlockEntity storage
                && storage.kind() == SccStorageBlock.Kind.ITEM;
        SccStorageConnectorBlockEntity current = this.connector();

        SccButton flow = new SccButton(flowLabel(this.menu.flow()), () -> {
            this.send(3);
            this.rebuildFlow();
        });
        this.flowButton = flow;
        this.buttons.add(this.rail(flow));

        SccButton voidMode = new SccButton(Component.translatable("scc.gui.connector.void").getString(), () -> {
            this.send(4);
            this.rebuildVoid();
        });
        boolean showVoid = !this.bare || current != null && current.supportsVoidPerKind();
        this.voidButton = showVoid ? voidMode : null;
        if (showVoid) this.buttons.add(this.rail(voidMode));

        SccButton list = new SccButton(listLabel(this.menu.blacklist()), () -> {
            this.send(8);
            this.rebuildList();
        });
        this.listButton = this.bare ? null : list;
        if (!this.bare) this.buttons.add(this.rail(list));

        if (!(current instanceof SccStorageBlockEntity) && !(current instanceof CreativeStorageBlockEntity)) {
            SccButton hide = new SccButton(Component.translatable("scc.gui.connector.hide").getString(), () -> {
                this.send(7);
                this.rebuildHide();
            });
            this.hideButton = hide;
            this.buttons.add(this.rail(hide));
        } else {
            this.hideButton = null;
        }

        if (!this.bare) {
            if (itemStorage) {
                this.buttons.add(this.rail(SccSettings.action(
                        new SccButton(Component.translatable("scc.gui.connector.drain").getString(), () -> this.send(6)),
                        "drain",
                        Component.translatable("scc.gui.connector.drain"),
                        Component.translatable("scc.gui.connector.drain.tip"))));
            } else {
                this.buttons.add(this.rail(SccSettings.action(
                        new SccButton(Component.translatable("scc.gui.connector.lock").getString(), () -> this.send(0)),
                        "lock",
                        Component.translatable("scc.gui.connector.lock.title"),
                        Component.translatable("scc.gui.connector.lock.tip"))));
                this.buttons.add(this.rail(SccSettings.action(
                        new SccButton(Component.translatable("scc.gui.connector.bucket").getString(), () -> this.send(2)),
                        "bucket",
                        Component.translatable("scc.gui.connector.bucket.title"),
                        Component.translatable("scc.gui.connector.bucket.tip"))));
                this.buttons.add(this.rail(SccSettings.action(
                        new SccButton(Component.translatable("scc.gui.connector.clear").getString(), () -> this.send(1)),
                        "unlock",
                        Component.translatable("scc.gui.connector.clear.title"),
                        Component.translatable("scc.gui.connector.clear.tip"))));
            }
        }

        MutableComponent priorityTip = Component.translatable("scc.gui.connector.priority.tip");
        int priorityY = this.topPos + PRIO_Y;
        int priorityX = this.leftPos + this.imageWidth - 8 - 48 + 2;
        this.buttons.add(SccSettings.action(
                new SccButton("-1", () -> this.priority(-step())),
                "minus",
                Component.translatable("scc.gui.connector.priority.less"),
                priorityTip).bounds(priorityX, priorityY, 14, 14));
        this.buttons.add(SccSettings.action(
                new SccButton("+1", () -> this.priority(step())),
                "plus",
                Component.translatable("scc.gui.connector.priority.more"),
                priorityTip).bounds(priorityX + 16, priorityY, 14, 14));
        this.buttons.add(SccSettings.action(
                new SccButton("0", () -> this.priority(-this.menu.priority())),
                "zero",
                Component.translatable("scc.gui.connector.priority.reset"),
                priorityTip).bounds(priorityX + 32, priorityY, 14, 14));
        MutableComponent extractTip = Component.translatable("scc.gui.connector.priority.out.tip");
        int extractY = priorityY + 16;
        this.buttons.add(SccSettings.action(
                new SccButton("-1", () -> this.takePriority(-step())),
                "minus",
                Component.translatable("scc.gui.connector.priority.less"),
                extractTip).bounds(priorityX, extractY, 14, 14));
        this.buttons.add(SccSettings.action(
                new SccButton("+1", () -> this.takePriority(step())),
                "plus",
                Component.translatable("scc.gui.connector.priority.more"),
                extractTip).bounds(priorityX + 16, extractY, 14, 14));
        this.buttons.add(SccSettings.action(
                new SccButton("=", () -> this.send(5)),
                "equal",
                Component.translatable("scc.gui.connector.priority.same"),
                Component.translatable("scc.gui.connector.priority.same.tip")).bounds(priorityX + 32, extractY, 14, 14));

        int noteY = this.topPos + 110;
        if (this.bare) {
            this.pattern = null;
        } else {
            this.pattern = new SearchBox(
                    this.font, this.leftPos + 44, noteY + 2, this.imageWidth - 52, 12,
                    Component.translatable("scc.gui.connector.filter.pattern"));
            this.pattern.setMaxLength(200);
            this.addRenderableWidget(this.pattern);
        }

        this.rebuildFlow();
        this.rebuildVoid();
        this.rebuildList();
        this.rebuildHide();
    }

    private void priority(int delta) {
        this.send(600 + delta);
    }

    private void takePriority(int delta) {
        this.send(2500 + delta);
    }

    private void send(int id) {
        if (this.minecraft != null && this.minecraft.gameMode != null) {
            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, id);
        }
    }

    private void clearEntry(int slot) {
        this.send(SccStorageConnectorMenu.FILTER_CLEAR_BASE + slot);
    }

    private void setEntryFromCarried(int slot) {
        this.send(SccStorageConnectorMenu.FILTER_SET_FROM_CARRIED_BASE + slot);
    }

    private void lockFluid(@Nullable SccFluidStack stack) {
        if (stack == null || stack.isEmpty()) return;
        this.send(SccStorageConnectorMenu.lockFluidButton(stack.getFluid()));
    }

    private void addPattern() {
        if (this.pattern == null) return;
        String raw = this.pattern.getValue().trim();
        if (raw.isEmpty()) return;
        Item item = ItemFilter.itemOf(raw);
        if (item == null && raw.startsWith("f:")) {
            Fluid fluid = ItemFilter.fluidOf(raw.substring(2));
            if (fluid != null) item = fluid.getBucket();
        }
        if (item == null || item == Items.AIR) return;
        this.send(SccStorageConnectorMenu.PATTERN_ITEM_BASE + BuiltInRegistries.ITEM.getId(item));
        this.pattern.setValue("");
    }

    private void rebuildFlow() {
        SccStorageConnectorBlockEntity connector = this.connector();
        if (this.flowButton == null || connector == null) return;
        this.flowButton.label = flowLabel(this.menu.flow());
        this.flowButton.icon(flowIcon(this.menu.flow()));
        this.flowButton.describe(
                Component.translatable("scc.gui.connector.flow.title"),
                Component.literal(this.flowButton.label),
                Component.translatable("scc.gui.connector.flow.tip"));
    }

    private static String flowIcon(SccStorageConnectorBlockEntity.Flow flow) {
        return switch (flow) {
            case IMPORT -> "dir_in";
            case EXPORT -> "dir_out";
            default -> "dir_both";
        };
    }

    private static String flowLabel(SccStorageConnectorBlockEntity.Flow flow) {
        return Component.translatable("scc.gui.connector.flow." + flow.name().toLowerCase(Locale.ROOT)).getString();
    }

    private void rebuildVoid() {
        SccStorageConnectorBlockEntity connector = this.connector();
        if (this.voidButton == null || connector == null) return;
        boolean on = this.menu.voidOverflow() || this.menu.voidPerKind();
        SccSettings.toggle(
                this.voidButton, "void", on,
                "scc.gui.connector.void", "scc.gui.connector.void.tip",
                Component.translatable("scc.gui.connector.void").getString());
        if (connector.supportsVoidPerKind()) {
            MutableComponent kindTip = Component.translatable("scc.gui.connector.void.kind.tip", slotText(connector));
            Component state = this.menu.voidPerKind()
                    ? Component.translatable("scc.gui.connector.void.kind")
                    : SccSettings.state(on);
            MutableComponent tip = !connector.supportsVoidByFilter()
                    ? kindTip
                    : Component.empty()
                            .append(Component.translatable("scc.gui.connector.void.tip"))
                            .append("\n\n")
                            .append(kindTip)
                            .append("\n\n")
                            .append(Component.translatable("scc.gui.connector.void.cycle"));
            this.voidButton.describe(Component.translatable("scc.gui.connector.void"), state, tip);
        }
    }

    private void rebuildList() {
        if (this.listButton != null && this.connector() != null) {
            SccSettings.filterList(this.listButton, this.menu.blacklist(), "scc.gui.connector.filter.list.tip");
        }
    }

    private void rebuildHide() {
        if (this.hideButton != null && this.connector() != null) {
            SccSettings.toggle(
                    this.hideButton, "eye", this.menu.filterReads(),
                    "scc.gui.connector.hide", "scc.gui.connector.hide.tip",
                    Component.translatable("scc.gui.connector.hide").getString());
        }
    }

    private static String listLabel(boolean blacklist) {
        return Component.translatable(blacklist ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist").getString();
    }

    @Override
    public List<ViewerAreas.GhostSlot> sccGhostSlots() {
        if (this.bare) return List.of();
        SccStorageConnectorBlockEntity connector = this.connector();
        boolean fluidCapable = !(connector instanceof SccStorageBlockEntity storage)
                || storage.kind() == SccStorageBlock.Kind.FLUID;
        if (fluidCapable && !(connector instanceof SccStorageBlockEntity)) {
            return List.of(ViewerAreas.GhostSlot.fluid(
                    new Rect2i(this.leftPos + 8, this.topPos + STAGE_Y, this.imageWidth - 16, STAGE_H),
                    this::lockFluid));
        }
        return List.of();
    }

    @Override
    protected int frameRgb() {
        return this.connector() instanceof SccStorageBlockEntity storage
                ? tierRgb(storage.grade().tier())
                : super.frameRgb();
    }

    @Override
    protected String frameBadge() {
        if (this.connector() instanceof SccStorageBlockEntity storage) {
            String tier = tierName(storage.grade().tier());
            return this.title.getString().contains(tier) ? null : tier;
        }
        return null;
    }

    private static int kindRgb(@Nullable SccStorageConnectorBlockEntity connector) {
        if (connector instanceof SccStorageBlockEntity storage) {
            return switch (storage.kind()) {
                case ITEM -> 6277624;
                case FLUID -> 4164863;
                case ENERGY -> 16734794;
                case CHEMICAL -> 8116367;
                case SOURCE -> 13073919;
                case SOUL -> 7332832;
            };
        }
        return connector != null && firstFluid(connector) != null ? 4164863 : 6277624;
    }

    @Nullable
    private static Fluid firstFluid(SccStorageConnectorBlockEntity connector) {
        if (connector.getLevel() == null) return null;
        Storage<FluidVariant> storage = FluidStorage.SIDED.find(
                connector.getLevel(), connector.storagePos(), connector.facing().getOpposite());
        if (storage == null) return null;
        for (StorageView<FluidVariant> view : storage) {
            if (!view.isResourceBlank() && view.getAmount() > 0L) return view.getResource().getFluid();
        }
        return null;
    }

    private void stage(GuiGraphics graphics, @Nullable SccStorageConnectorBlockEntity connector,
                       int x, int y, int width, int height) {
        int color = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong() * 31L);
        float time = StarFx.time();
        int kindColor = kindRgb(connector);
        boolean endless = false;
        float fill;
        if (connector instanceof SccStorageBlockEntity) {
            long used = this.menu.fillUsed();
            long total = this.menu.fillTotal();
            endless = total <= 0L;
            fill = endless
                    ? (used > 0L ? 0.55F : 0.0F)
                    : (total > 0L ? Math.min(1.0F, (float) used / (float) total) : 0.0F);
            if (this.lastUsed >= 0L && used != this.lastUsed) {
                this.movedDir = used > this.lastUsed ? 1 : -1;
                this.movedAt = Util.getMillis();
            }
            this.lastUsed = used;
        } else {
            boolean hasTank = connector != null && firstFluid(connector) != null;
            fill = hasTank ? 0.6F : 0.0F;
        }

        if (this.shownFill < 0.0F) this.shownFill = fill;
        this.shownFill += (fill - this.shownFill) * 0.12F;
        boolean moved = Util.getMillis() - this.movedAt < 2500L;
        int centerX = x + 18;
        int top = y + 5;
        int bottom = y + height - 5;
        int half = 7;
        StarFx.glow(graphics, centerX, (top + bottom) / 2, 18, kindColor, moved ? 0.9F : 0.45F);
        int innerTop = top + 5;
        int innerBottom = bottom - 5;
        int level = innerBottom - Math.round((innerBottom - innerTop) * this.shownFill);

        for (int row = top; row < bottom; row++) {
            int halfWidth = row < innerTop
                    ? Math.round(half * (row - top + 1) / 6.0F)
                    : (row >= innerBottom ? Math.round(half * (bottom - row) / 6.0F) : half);
            if (halfWidth <= 0) continue;
            int track = StarFx.argb(12572912, 0.1F);
            graphics.fill(centerX - halfWidth, row, centerX + halfWidth + 1, row + 1, track);
            if (row >= level && row < innerBottom || row >= innerBottom && this.shownFill > 0.01F) {
                float depth = (float) (row - level) / Math.max(1, bottom - level);
                int filled = StarFx.blend(0xFF000000 | kindColor, -16117728, 0.15F + 0.45F * depth);
                graphics.fill(centerX - halfWidth, row, centerX + halfWidth + 1, row + 1, filled);
            }
            graphics.fill(centerX - halfWidth, row, centerX - halfWidth + 1, row + 1, StarFx.argb(14546175, 0.55F));
            graphics.fill(centerX + halfWidth, row, centerX + halfWidth + 1, row + 1, StarFx.argb(14546175, 0.35F));
        }

        if (this.shownFill > 0.01F && this.shownFill < 0.995F) {
            for (int offset = -half + 1; offset < half; offset++) {
                float wave = (float) Math.sin(time * 0.15F + offset * 0.9F);
                graphics.fill(centerX + offset, level, centerX + offset + 1, level + 1, StarFx.argb(16777215, 0.35F + 0.25F * wave));
            }
        }

        if (moved) {
            float phase = time * 0.05F % 1.0F;
            int sparkY = innerBottom - Math.round(phase * (innerBottom - innerTop));
            StarFx.star(graphics, centerX - 2 + Math.round((float) Math.sin(time * 0.2F) * 2.0F), sparkY, 2, StarFx.argb(16777215, 0.9F));
        }

        graphics.fill(centerX - 2, top + 2, centerX - 1, bottom - 2, StarFx.argb(16777215, 0.18F));
        SccStorageConnectorBlockEntity.Flow flow = this.menu.flow();
        boolean reads = flow != SccStorageConnectorBlockEntity.Flow.IMPORT;
        boolean writes = flow != SccStorageConnectorBlockEntity.Flow.EXPORT;
        int laneStart = centerX + half + 5;
        int laneEnd = x + STAGE_TEXT_X - 10;
        this.lane(graphics, laneStart, laneEnd, y + height / 2 - 7, -1, reads, moved && this.movedDir > 0, kindColor, time);
        this.lane(graphics, laneStart, laneEnd, y + height / 2 + 6, 1, writes, moved && this.movedDir < 0, kindColor, time);
        if (endless) {
            graphics.drawString(this.font, "∞", centerX - this.font.width("∞") / 2 + 1, y + height / 2 - 4, -1, false);
        }
    }

    private void lane(GuiGraphics graphics, int fromX, int toX, int y, int direction,
                      boolean open, boolean active, int color, float time) {
        graphics.fill(fromX, y, toX, y + 1, StarFx.argb(open ? color : 6122890, open ? 0.25F : 0.15F));
        int step = 8;
        float speed = active ? 0.6F : 0.12F;
        int phase = Math.round(time * speed % step);
        for (int x = fromX + 2; x < toX - 2; x += step) {
            int arrowX = direction > 0 ? x + phase : x + step - 1 - phase;
            if (arrowX < fromX + 1 || arrowX > toX - 3) continue;
            float alpha = !open ? 0.18F : (active ? 0.95F : 0.4F);
            int arrowColor = StarFx.argb(
                    open ? StarFx.blend(0xFF000000 | color, -1, active ? 0.4F : 0.0F) & 16777215 : 6122890,
                    alpha);
            graphics.fill(arrowX, y - 2, arrowX + 1, y - 1, arrowColor);
            graphics.fill(arrowX + direction, y - 1, arrowX + direction + 1, y, arrowColor);
            graphics.fill(arrowX + 2 * direction, y, arrowX + 2 * direction + 1, y + 1, arrowColor);
            graphics.fill(arrowX + direction, y + 1, arrowX + direction + 1, y + 2, arrowColor);
            graphics.fill(arrowX, y + 2, arrowX + 1, y + 3, arrowColor);
        }

        if (!open) {
            int middle = (fromX + toX) / 2;
            for (int offset = -3; offset <= 3; offset++) {
                graphics.fill(middle + offset, y + offset, middle + offset + 1, y + offset + 1, StarFx.argb(SccGui.BAD & 16777215, 0.8F));
                graphics.fill(middle + offset, y - offset, middle + offset + 1, y - offset + 1, StarFx.argb(SccGui.BAD & 16777215, 0.8F));
            }
        }
    }

    private boolean overStage(int mouseX, int mouseY) {
        return mouseX >= this.leftPos + 7
                && mouseX < this.leftPos + this.imageWidth - 7
                && mouseY >= this.topPos + STAGE_Y
                && mouseY < this.topPos + STAGE_Y + STAGE_H;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.connector(), this.leftPos + 7, this.topPos + STAGE_Y, this.imageWidth - 14, STAGE_H);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 188, 9, 3);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 188 + 58, 9, 1);
        if (!this.bare) {
            SccGui.slotGrid(graphics, this.leftPos + 8, this.topPos + 126, 9, 3);
        }
    }

    private void renderFill(GuiGraphics graphics, SccStorageBlockEntity storage) {
        long used = this.menu.fillUsed();
        long total = this.menu.fillTotal();
        boolean endless = total <= 0L;
        String text = endless
                ? Component.translatable("scc.gui.connector.fill.endless", unit(storage, used)).getString()
                : Component.translatable("scc.gui.connector.fill", unit(storage, used), unit(storage, total)).getString();
        int textX = this.leftPos + 7 + STAGE_TEXT_X;
        int width = this.imageWidth - 7 - 6 - STAGE_TEXT_X;
        int textY = this.topPos + STAGE_Y + 6;
        int color = endless ? 0xFF000000 | kindRgb(storage) : -1511947;
        if (this.font.width(text) <= width) {
            graphics.drawString(this.font, text, textX, textY, color, false);
        } else {
            List<FormattedCharSequence> lines = this.font.split(Component.literal(text), width);
            for (int line = 0; line < Math.min(2, lines.size()); line++) {
                graphics.drawString(this.font, lines.get(line), textX, textY + line * 10, color, false);
            }
        }

        int barY = this.topPos + STAGE_Y + 26;
        float fill = !endless && total > 0L ? Math.min(1.0F, (float) used / (float) total) : 0.0F;
        boolean tight = !endless && total > 0L && used * 10L >= total * 9L;
        String percent = !endless && total > 0L ? (int) Math.floor(fill * 100.0F) + "%" : "";
        int percentWidth = percent.isEmpty() ? 0 : this.font.width(percent) + 3;
        StarFx.glassBar(graphics, textX, barY, width - percentWidth, 6, fill,
                tight ? SccGui.BAR_TIGHT & 16777215 : kindRgb(storage));
        if (!percent.isEmpty()) {
            graphics.drawString(this.font, percent, textX + width - this.font.width(percent), barY - 1, -6310968, false);
        }
        this.stageTip = List.of(Component.literal(text));
    }

    private static String unit(SccStorageBlockEntity storage, long amount) {
        return switch (storage.kind()) {
            case ITEM -> Component.translatable("scc.gui.connector.fill.items", SccGui.num(amount)).getString();
            case FLUID -> Component.translatable("scc.gui.connector.fill.mb", SccGui.num(amount)).getString();
            case ENERGY -> Component.translatable("scc.gui.connector.fill.fe", SccGui.num(amount)).getString();
            case CHEMICAL -> Component.translatable("scc.gui.connector.fill.mb", SccGui.num(amount)).getString();
            case SOURCE -> Component.translatable("scc.gui.connector.fill.source", SccGui.num(amount)).getString();
            case SOUL -> Component.translatable("scc.gui.connector.fill.souls", SccGui.num(amount)).getString();
        };
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        SccStorageConnectorBlockEntity connector = this.connector();
        if (connector instanceof SccStorageBlockEntity storage) {
            this.renderFill(graphics, storage);
        } else {
            Fluid fluid = connector == null ? null : firstFluid(connector);
            Fluid locked = this.menu.lockedFluid();
            int textX = this.leftPos + 7 + STAGE_TEXT_X;
            int width = this.imageWidth - 7 - 6 - STAGE_TEXT_X;
            String tank = Component.translatable("scc.gui.connector.tank", nameOf(fluid)).getString();
            String lockedText = Component.translatable(
                    "scc.gui.connector.locked",
                    locked == null
                            ? Component.translatable("scc.gui.connector.any").getString()
                            : nameOf(locked)).getString();
            SccGui.clipped(graphics, this.font, tank, textX, this.topPos + STAGE_Y + 6, width,
                    fluid == null ? -6310968 : -1511947);
            SccGui.clipped(graphics, this.font, lockedText, textX, this.topPos + STAGE_Y + 18, width,
                    locked == null ? -6310968 : SccGui.GOOD);
            this.stageTip = List.of(
                    Component.literal(tank),
                    Component.literal(lockedText).withStyle(locked == null ? ChatFormatting.GRAY : ChatFormatting.GREEN));
        }

        if (connector != null) {
            String flow = flowLabel(this.menu.flow());
            SccGui.clipped(graphics, this.font, flow, this.leftPos + 7 + STAGE_TEXT_X,
                    this.topPos + STAGE_Y + STAGE_H - 10, this.imageWidth - 13 - STAGE_TEXT_X, -6310968);
            if (this.stageTip != null) {
                ArrayList<Component> lines = new ArrayList<>(this.stageTip);
                lines.add(Component.translatable("scc.gui.connector.flow")
                        .append(" ")
                        .append(flow)
                        .withStyle(ChatFormatting.DARK_GRAY));
                this.stageTip = lines;
            }
        }

        int priority = this.menu.priority();
        int textWidth = this.imageWidth - 8 - 48 - 10;
        SccGui.clipped(graphics, this.font,
                Component.translatable("scc.gui.connector.priority", priority).getString(),
                this.leftPos + 8, this.topPos + PRIO_Y + 3, textWidth,
                priority == 0 ? SccGui.MUTED : SccGui.ACCENT);
        boolean ownExtract = this.menu.hasOwnExtractPriority();
        String extract = ownExtract
                ? Component.translatable("scc.gui.connector.priority.out", this.menu.extractPriority()).getString()
                : Component.translatable("scc.gui.connector.priority.out.same").getString();
        SccGui.clipped(graphics, this.font, extract, this.leftPos + 8, this.topPos + PRIO_Y + 19, textWidth,
                ownExtract ? SccGui.ACCENT : SccGui.MUTED);

        this.rebuildFlow();
        this.rebuildVoid();
        this.rebuildHide();

        Fluid carried = carriedFluid();
        if (carried != null) {
            SccGui.clipped(graphics, this.font,
                    Component.translatable("scc.gui.connector.held", nameOf(carried)).getString(),
                    this.leftPos + 8, this.topPos + NOTE_Y, this.imageWidth - 16, SccGui.ACCENT);
        } else if (this.menu.voidPerKind()) {
            SccGui.clipped(graphics, this.font,
                    Component.translatable("scc.gui.connector.void.kind.on", voidedText()).getString(),
                    this.leftPos + 8, this.topPos + NOTE_Y, this.imageWidth - 16, SccGui.GOOD);
        } else if (this.menu.voidOverflow() && !this.bare) {
            boolean voidsNow = !this.menu.blacklist() && !this.menu.filterEmpty();
            String text = voidsNow
                    ? Component.translatable("scc.gui.connector.void.on", voidedText()).getString()
                    : Component.translatable("scc.gui.connector.void.needfilter").getString();
            SccGui.clipped(graphics, this.font, text, this.leftPos + 8, this.topPos + NOTE_Y,
                    this.imageWidth - 16, voidsNow ? SccGui.GOOD : SccGui.BAD);
            if (!voidsNow) {
                SccGui.outline(graphics, this.leftPos + 8 - 1, this.topPos + 126 - 1, 164, 56, SccGui.BAD);
            }
        }

        this.rebuildList();
        int noteY = this.topPos + 110;
        if (this.bare) {
            int lineY = noteY + 4;
            for (FormattedCharSequence line : this.font.split(
                    Component.translatable("scc.gui.connector.nofilter"), this.imageWidth - 16)) {
                graphics.drawString(this.font, line, this.leftPos + 8, lineY, SccGui.MUTED, false);
                lineY += 10;
            }
        } else {
            graphics.drawString(this.font, Component.translatable("scc.gui.connector.filter").getString(),
                    this.leftPos + 8, noteY + 4, SccGui.TEXT, false);
        }

        if (this.pattern != null) {
            this.pattern.renderInto(graphics, this.font, this.leftPos + 44, noteY + 2,
                    this.imageWidth - 52, 12,
                    Component.translatable("scc.gui.connector.filter.pattern").getString());
        }

        SccButton.renderAll(this.buttons, graphics, this.font, mouseX, mouseY);
        if (!SccButton.renderTooltips(this.buttons, graphics, this.font, mouseX, mouseY)) {
            List<Component> tip = this.stageTip;
            this.stageTip = null;
            if (tip != null && this.overStage(mouseX, mouseY)) {
                SccGui.tooltip(graphics, this.font, tip, mouseX, mouseY);
            } else if (!this.bare && this.hoveredSlot != null
                    && this.hoveredSlot.index < SLOTS && !this.hoveredSlot.hasItem()) {
                SccGui.tooltip(graphics, this.font, this.emptyFilterTooltip(), mouseX, mouseY);
            } else if (this.pattern != null && this.pattern.isMouseOver(mouseX, mouseY)
                    && this.pattern.getValue().isEmpty()) {
                SccGui.tooltip(graphics, this.font,
                        Component.translatable("scc.gui.connector.filter.pattern.tip"), mouseX, mouseY);
            } else {
                this.renderTooltip(graphics, mouseX, mouseY);
            }
        }
    }

    private static List<Component> emptyFilterTooltip() {
        return List.of(
                Component.translatable("scc.gui.connector.filter.empty"),
                Component.translatable("scc.gui.connector.filter.empty.tip").withStyle(ChatFormatting.DARK_GRAY),
                Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
    }

    /**
     * Adds the right-click hint to the vanilla item tooltip of a filter slot.
     * The original screen drew this tooltip itself because its filter slots
     * were fake; the Fabric menu uses real slots, so vanilla owns the tooltip.
     */
    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        List<Component> lines = super.getTooltipFromContainerItem(stack);
        if (!this.bare && this.hoveredSlot != null && this.hoveredSlot.index < SLOTS) {
            lines = new ArrayList<>(lines);
            lines.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
        }
        return lines;
    }

    private String voidedText() {
        SccStorageConnectorBlockEntity connector = this.connector();
        long items = this.menu.voidedItems();
        long fluid = this.menu.voidedFluid();
        boolean fluidKind = connector instanceof SccStorageBlockEntity storage
                && (storage.isFluid() || storage.isChemical());
        if (!fluidKind && (fluid <= 0L || items != 0L)) {
            return fluid > 0L ? SccGui.num(items) + " + " + SccGui.num(fluid) + " mB" : SccGui.num(items);
        }
        return SccGui.num(fluid) + " mB";
    }

    private static String slotText(SccStorageConnectorBlockEntity connector) {
        boolean item = connector instanceof SccStorageBlockEntity storage
                && storage.kind() == SccStorageBlock.Kind.ITEM;
        return SccGui.num(connector.kindSlotSize()) + (item ? "" : " mB");
    }

    private static String nameOf(@Nullable Fluid fluid) {
        if (fluid != null && fluid != Fluids.EMPTY) {
            try {
                Item bucket = fluid.getBucket();
                if (bucket != Items.AIR) return new ItemStack(bucket).getHoverName().getString();
            } catch (Throwable ignored) {
                // Fall through to the registry id below.
            }
            return String.valueOf(BuiltInRegistries.FLUID.getKey(fluid));
        }
        return Component.translatable("scc.gui.connector.none").getString();
    }

    @Nullable
    private Fluid carriedFluid() {
        if (this.minecraft == null || this.minecraft.player == null) return null;
        Storage<FluidVariant> storage = ContainerItemContext
                .ofPlayerCursor(this.minecraft.player, this.menu)
                .find(FluidStorage.ITEM);
        if (storage == null) return null;
        for (StorageView<FluidVariant> view : storage) {
            if (!view.isResourceBlank() && view.getAmount() > 0L) return view.getResource().getFluid();
        }
        return null;
    }

    private int slotAt(double mouseX, double mouseY) {
        if (this.bare) return -1;
        int top = this.topPos + 126;
        int row = (int) Math.floor(mouseY - top);
        if (row < 0 || row >= 54) return -1;
        int column = (int) Math.floor(mouseX - (this.leftPos + 8));
        return column >= 0 && column < 162 ? row / 18 * 9 + column / 18 : -1;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        for (SccButton widget : this.buttons) {
            if (widget.click(mouseX, mouseY)) return true;
        }

        int slot = this.slotAt(mouseX, mouseY);
        if (slot < 0) {
            if (this.pattern != null && !this.pattern.isMouseOver(mouseX, mouseY) && this.pattern.isFocused()) {
                this.pattern.setFocused(false);
                this.setFocused(null);
            }
            return super.sccMouseClicked(mouseX, mouseY, button);
        }

        if (button == 1) {
            this.clearEntry(slot);
            return true;
        }
        if (button == 0 && !this.menu.getCarried().isEmpty()) {
            this.setEntryFromCarried(slot);
        }
        return true;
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

}
