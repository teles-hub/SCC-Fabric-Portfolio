package de.scc.calculator.client.screen;

import com.mojang.math.Axis;
import de.scc.calculator.SccConfig;
import de.scc.calculator.network.BreakingCalculatorBlockEntity;
import de.scc.calculator.network.BreakingCalculatorMenu;
import de.scc.calculator.network.BreakingOverdrive;
import de.scc.calculator.network.ItemFilter;
import de.scc.calculator.network.payload.BreakingFilterPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Breaking Calculator screen, ported faithfully from SCC 1.6.5
 * ({@code BreakingCalculatorScreen}, 527 decompiled lines): layout, rail
 * buttons, animated stage, filter gestures, tooltips and every state are
 * preserved.
 *
 * <p>Fabric adaptations only:</p>
 * <ul>
 *   <li>{@code SccServerConfig.get().overdriveRampSeconds} became
 *       {@link SccConfig#breakingOverdriveRampSeconds}; the port keeps all
 *       gameplay settings in the single {@code SccConfig}.</li>
 *   <li>{@code PacketDistributor.sendToServer(new ConnectorFilterPayload(...))}
 *       became {@code ClientPlayNetworking.send(new BreakingFilterPayload(...))};
 *       both carry position, filter slot and entry.</li>
 *   <li>The block entity is resolved through
 *       {@link BreakingCalculatorBlockEntity#findAt} instead of
 *       {@code level.getBlockEntity(menu.pos())}, because the port may host
 *       the calculator as a cable-bus part; the menu resolves it the same way.</li>
 * </ul>
 *
 * <p>No original component is omitted.</p>
 */
public class BreakingCalculatorScreen extends SccContainerScreen<BreakingCalculatorMenu> implements ViewerAreas.Ghost {
    private static final int SLOTS = 27;
    private SccButton redstoneButton;
    private SccButton overdriveButton;
    private SccButton keepButton;

    public BreakingCalculatorScreen(BreakingCalculatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = 176;
        this.imageHeight = 222;
        this.titleLabelX = 8;
        this.titleLabelY = 4;
    }

    @Override
    protected boolean hasRail() {
        return true;
    }

    @Override
    protected void init() {
        super.init();
        this.redstoneButton = new SccButton("", () -> {
            BreakingCalculatorBlockEntity calculator = this.block();
            if (calculator != null) calculator.setRedstoneLocal(calculator.redstone() + 1);
            if (this.minecraft != null && this.minecraft.gameMode != null) this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, BreakingCalculatorMenu.ACTION_REDSTONE);
        });
        this.rail(this.redstoneButton);
        this.keepButton = new SccButton(Component.translatable("scc.gui.breaking.keep").getString(), () -> {
            BreakingCalculatorBlockEntity calculator = this.block();
            if (calculator != null) calculator.setKeepToolLocal(!calculator.keepTool());
            if (this.minecraft != null && this.minecraft.gameMode != null) this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, BreakingCalculatorMenu.ACTION_KEEP_TOOL);
        });
        BreakingCalculatorBlockEntity calculator = this.block();
        if (calculator != null && calculator.toolWears()) this.rail(this.keepButton);
        this.overdriveButton = new SccButton(Component.translatable("scc.gui.breaking.overdrive").getString(), () -> {
            BreakingCalculatorBlockEntity current = this.block();
            if (current != null) current.setOverdriveOnLocal(!current.overdriveOn());
            if (this.minecraft != null && this.minecraft.gameMode != null) this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, BreakingCalculatorMenu.ACTION_OVERDRIVE);
        });
        if (this.overdriveShown()) this.rail(this.overdriveButton);
    }

    private boolean overdriveShown() {
        BreakingCalculatorBlockEntity calculator = this.block();
        return this.overdriveButton != null && calculator != null && BreakingOverdrive.available(calculator.grade());
    }

    private void describeOverdrive(BreakingCalculatorBlockEntity calculator) {
        boolean on = calculator.overdriveOn();
        this.overdriveButton.icon("clock");
        this.overdriveButton.toggled(on);
        int step = calculator.overdriveStep();
        this.overdriveButton.label = on && step > 0 ? "x" + step : Component.translatable("scc.gui.breaking.overdrive").getString();
        MutableComponent state;
        if (!on) {
            state = Component.translatable("scc.gui.state.off");
        } else if (step <= 0) {
            state = Component.translatable(calculator.overdriveStarved() ? "scc.gui.breaking.overdrive.starved" : "scc.gui.breaking.overdrive.base");
        } else {
            state = Component.translatable("scc.gui.breaking.overdrive.state", step, 4, BreakingOverdrive.shown(calculator.currentRate()), calculator.currentChrononCost());
        }
        StringBuilder costs = new StringBuilder();
        for (int index = 1; index <= 4; index++) {
            if (index > 1) costs.append(", ");
            costs.append(BreakingOverdrive.cost(index));
        }
        SccConfig config = SccConfig.get();
        this.overdriveButton.describe(
                Component.translatable("scc.gui.breaking.overdrive.title"),
                state,
                Component.translatable("scc.gui.breaking.overdrive.tip", config.breakingOverdriveRampSeconds,
                        BreakingOverdrive.shown(BreakingOverdrive.rate(calculator.grade(), 4)), costs.toString()));
    }

    private String rateText(BreakingCalculatorBlockEntity calculator) {
        String rate = BreakingOverdrive.shown(calculator.currentRate());
        if (calculator.overdriveStep() > 0) return Component.translatable("scc.gui.breaking.rate.od", rate, calculator.currentChrononCost()).getString();
        return calculator.overdriveOn() && calculator.overdriveStarved() && this.overdriveShown()
                ? Component.translatable("scc.gui.breaking.rate.starved", rate).getString()
                : Component.translatable("scc.gui.breaking.rate", rate).getString();
    }

    private boolean keepShown() {
        BreakingCalculatorBlockEntity calculator = this.block();
        return this.keepButton != null && calculator != null && calculator.toolWears();
    }

    @Nullable
    private BreakingCalculatorBlockEntity block() {
        return this.minecraft == null || this.minecraft.level == null ? null : BreakingCalculatorBlockEntity.findAt(this.minecraft.level, this.menu.pos());
    }

    private void sendFilter(int slot, @Nullable String entry) {
        ClientPlayNetworking.send(new BreakingFilterPayload(this.menu.pos(), slot, entry == null ? "" : entry));
    }

    private void setEntry(int slot, @Nullable String entry) {
        BreakingCalculatorBlockEntity calculator = this.block();
        if (calculator != null && (entry == null || breakable(entry))) calculator.setFilterEntry(slot, entry);
        this.sendFilter(slot, entry);
    }

    private static boolean breakable(String entry) {
        if (ItemFilter.tagOf(entry) != null) return true;
        Item icon = ItemFilter.iconOf(entry);
        return icon != null && Block.byItem(icon) != Blocks.AIR;
    }

    private void cycleTag(int slot, int direction) {
        BreakingCalculatorBlockEntity calculator = this.block();
        if (calculator == null) return;
        String entry = calculator.filterEntry(slot);
        Item icon = ItemFilter.iconOf(entry);
        if (entry == null || icon == null) return;
        List<String> tags = ItemFilter.tagsOf(icon);
        if (tags.isEmpty()) return;
        String current = ItemFilter.tagOf(entry);
        int index = current == null ? -1 : tags.indexOf(current);
        int next = index + direction;
        if (next < -1) next = tags.size() - 1;
        if (next >= tags.size()) next = -1;
        this.setEntry(slot, next < 0 ? ItemFilter.itemEntry(icon) : ItemFilter.tagEntry(tags.get(next), icon));
    }

    private static ItemStack iconFor(@Nullable String entry) {
        Item icon = ItemFilter.iconOf(entry);
        return icon == null ? ItemStack.EMPTY : new ItemStack(icon);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        SccGui.panel(graphics, this.leftPos, this.topPos, this.imageWidth, this.imageHeight, SccGui.BG);
        SccGui.header(graphics, this.leftPos + 1, this.topPos + 1, this.imageWidth - 2, 14);
        this.stage(graphics, this.block(), this.leftPos + 7, this.topPos + 18, this.imageWidth - 14, 44);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 68, 9, 3);
        SccGui.inset(graphics, this.leftPos + 7, this.topPos + 125 - 3, this.imageWidth - 14, 14);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 140, 9, 3);
        SccGui.slotsAround(graphics, this.leftPos + 8, this.topPos + 140 + 58, 9, 1);
    }

    @Override
    protected int frameRgb() {
        BreakingCalculatorBlockEntity calculator = this.block();
        return calculator == null ? super.frameRgb() : tierRgb(calculator.grade().tier());
    }

    @Override
    protected String frameBadge() {
        BreakingCalculatorBlockEntity calculator = this.block();
        return calculator == null ? null : tierName(calculator.grade().tier());
    }

    private void stage(GuiGraphics graphics, @Nullable BreakingCalculatorBlockEntity calculator, int x, int y, int width, int height) {
        int color = this.frameRgb();
        StarFx.stage(graphics, x, y, width, height, color, this.menu.pos().asLong());
        boolean working = calculator != null && "working".equals(calculator.status());
        float time = StarFx.time();
        int discX = this.leftPos + 14 + 8;
        int discY = this.topPos + 32 + 8;
        StarFx.disc(graphics, discX, discY, 13, -1072687582);
        StarFx.ring(graphics, discX, discY, 13, StarFx.argb(color, 0.35F));
        if (working) {
            float sweep = time * 0.012F % 1.0F;
            StarFx.arc(graphics, discX, discY, 13, sweep, sweep + 0.3F, color, 0.9F);
        }
        SccGui.slotAround(graphics, this.leftPos + 14, this.topPos + 32);
        ItemStack preview = ItemStack.EMPTY;
        if (calculator != null) {
            for (int slot = 0; slot < SLOTS && preview.isEmpty(); slot++) {
                String entry = calculator.filterEntry(slot);
                if (entry != null && !ItemFilter.denied(entry)) preview = iconFor(entry);
            }
        }
        if (preview.isEmpty()) preview = new ItemStack(Items.STONE);

        int centerX = x + width / 2 - 8;
        int centerY = y + height / 2 - 1;
        int ticks = calculator == null ? 20 : Math.max(4, calculator.grade().configuredTicks());
        long cycle = (long) (time / ticks);
        float progress = working ? time % ticks / ticks : 0.0F;
        StarFx.glow(graphics, centerX, centerY, 22, color, working ? 1.0F : 0.35F);
        graphics.fill(centerX - 18, centerY + 16, centerX + 18, centerY + 18, -13879737);
        graphics.fill(centerX - 18, centerY + 16, centerX + 18, centerY + 17, StarFx.argb(color, 0.7F));
        float shake = working && progress < 0.15F ? (float) Math.sin(progress * 90.0F) * 1.3F : 0.0F;
        graphics.pose().pushPose();
        graphics.pose().translate(centerX - 16 + shake, centerY - 16, 0.0F);
        graphics.pose().scale(2.0F, 2.0F, 2.0F);
        graphics.renderItem(preview, 0, 0);
        graphics.pose().popPose();
        StarFx.flat(graphics);
        if (working) {
            Random sparks = new Random(this.menu.pos().asLong() ^ cycle * 31L);
            int trails = 1 + (int) (progress * 8.0F);
            for (int trail = 0; trail < trails; trail++) {
                int px = centerX - 12 + sparks.nextInt(24);
                int py = centerY - 10 + sparks.nextInt(22);
                int length = 4 + sparks.nextInt(6);
                int stepX = sparks.nextBoolean() ? 1 : -1;
                int stepY = sparks.nextBoolean() ? 1 : -1;
                for (int step = 0; step < length; step++) {
                    graphics.fill(px, py, px + 1, py + 1, -1073741824);
                    if (sparks.nextBoolean()) px += stepX; else py += stepY;
                }
            }

            int burstX = centerX + 10;
            int burstY = centerY - 10;
            Random particles = new Random(cycle * 7L);
            float burst = progress / 0.5F;
            if (burst <= 1.0F) {
                for (int particle = 0; particle < 14; particle++) {
                    double angle = -Math.PI * (0.05 + particles.nextDouble() * 0.9);
                    float radius = 8.0F + particles.nextFloat() * 14.0F;
                    int px = burstX + (int) Math.round(Math.cos(angle) * radius * burst);
                    int py = burstY + (int) Math.round(Math.sin(angle) * radius * burst + 14.0F * burst * burst);
                    int tint = particle % 3 == 0 ? 10129280 : color;
                    int size = particle % 3 == 0 ? 2 : 1;
                    graphics.fill(px, py, px + size + 1, py + size + 1, StarFx.argb(tint, 1.0F - burst));
                }
            }

            if (progress < 0.7F) {
                String count = "+" + calculator.grade().configuredBlocks();
                int alpha = Math.max(8, Math.round(255.0F * (1.0F - progress / 0.7F)));
                graphics.drawString(this.font, count, centerX - 22 - this.font.width(count),
                        centerY - 12 - Math.round(progress * 12.0F), alpha << 24 | 16777215, false);
            }
        }

        ItemStack tool = calculator == null ? ItemStack.EMPTY : calculator.toolSlot().getStackInSlot(0);
        ItemStack shownTool = tool.isEmpty() ? new ItemStack(Items.IRON_PICKAXE) : tool;
        float swing = !working ? 0.35F
                : (progress < 0.1F ? 0.0F : (progress < 0.85F ? (progress - 0.1F) / 0.75F : 1.0F - (progress - 0.85F) / 0.15F));
        float angle = -100.0F + 80.0F * swing;
        graphics.pose().pushPose();
        graphics.pose().translate(centerX + 30, centerY + 8, 0.0F);
        graphics.pose().mulPose(Axis.ZP.rotation((float) Math.toRadians(angle)));
        graphics.pose().scale(1.4F, 1.4F, 1.4F);
        graphics.pose().translate(-2.0F, -14.0F, 0.0F);
        graphics.renderItem(shownTool, 0, 0);
        graphics.pose().popPose();
        StarFx.flat(graphics);
        int right = x + width - 6;
        int fortune = calculator == null ? 0 : calculator.bonusFortune();
        String fortuneLabel = Component.translatable("scc.gui.breaking.fortune_short").getString();
        graphics.drawString(this.font, fortuneLabel, right - this.font.width(fortuneLabel), y + 7, SccGui.MUTED, false);
        String fortuneValue = fortune > 0 ? "+" + fortune : "-";
        graphics.pose().pushPose();
        graphics.pose().translate(right - this.font.width(fortuneValue) * 2, y + 18, 0.0F);
        graphics.pose().scale(2.0F, 2.0F, 1.0F);
        graphics.drawString(this.font, fortuneValue, 0, 0, fortune > 0 ? 0xFF000000 | color : SccGui.MUTED, false);
        graphics.pose().popPose();
    }

    private int slotX(int slot) {
        return this.leftPos + 8 + slot % 9 * 18;
    }

    private int slotY(int slot) {
        return this.topPos + 68 + slot / 9 * 18;
    }

    @Override
    protected void sccRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.sccRender(graphics, mouseX, mouseY, partialTick);
        BreakingCalculatorBlockEntity calculator = this.block();
        if (calculator != null) {
            for (int slot = 0; slot < SLOTS; slot++) {
                String entry = calculator.filterEntry(slot);
                if (entry == null) continue;
                ItemStack icon = iconFor(entry);
                if (icon.isEmpty()) continue;
                int x = this.slotX(slot);
                int y = this.slotY(slot);
                graphics.setColor(1.0F, 1.0F, 1.0F, 0.75F);
                graphics.renderItem(icon, x, y);
                graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                if (ItemFilter.denied(entry)) SccGui.denyMark(graphics, x - 1, y - 1);
                if (ItemFilter.tagOf(entry) != null) {
                    graphics.pose().pushPose();
                    graphics.pose().translate(0.0F, 0.0F, 232.0F);
                    graphics.fill(x + 8, y + 8, x + 16, y + 16, SccGui.ITEM_SHADE);
                    graphics.drawString(this.font, "#", x + 10, y + 9, SccGui.ACCENT, false);
                    graphics.pose().popPose();
                }
            }
        }

        if (this.redstoneButton != null) {
            SccSettings.redstone(this.redstoneButton, calculator == null ? 0 : calculator.redstone(), "scc.gui.transfer.redstone.tip");
            this.redstoneButton.render(graphics, this.font, mouseX, mouseY);
        }
        if (this.keepShown()) {
            SccSettings.toggle(this.keepButton, "keep_tool", calculator.keepTool(), "scc.gui.breaking.keep",
                    "scc.gui.breaking.keep.tip", Component.translatable("scc.gui.breaking.keep").getString());
            this.keepButton.render(graphics, this.font, mouseX, mouseY);
        }
        if (this.overdriveShown()) {
            this.describeOverdrive(calculator);
            this.overdriveButton.render(graphics, this.font, mouseX, mouseY);
        }

        int rateWidth = 0;
        if (calculator != null) {
            String rate = this.rateText(calculator);
            rateWidth = this.font.width(rate) + 6;
            graphics.drawString(this.font, rate, this.leftPos + this.imageWidth - 8 - this.font.width(rate), this.topPos + 125,
                    calculator.overdriveStep() > 0 ? SccGui.ACCENT
                            : (calculator.overdriveStarved() && calculator.overdriveOn() ? SccGui.WARN : SccGui.MUTED), false);
        }

        String status = calculator == null ? "" : calculator.status();
        if (!status.isEmpty()) {
            int color = colourOf(status);
            StarFx.statusDot(graphics, this.leftPos + 10, this.topPos + 125 + 1, color & 16777215, "working".equals(status));
            SccGui.clipped(graphics, this.font, Component.translatable("scc.gui.breaking.state." + status).getString(),
                    this.leftPos + 19, this.topPos + 125, this.imageWidth - 27 - rateWidth, color);
        }

        ArrayList<SccButton> buttons = new ArrayList<>(3);
        if (this.redstoneButton != null) buttons.add(this.redstoneButton);
        if (this.keepShown()) buttons.add(this.keepButton);
        if (this.overdriveShown()) buttons.add(this.overdriveButton);

        if (!SccButton.renderTooltips(buttons, graphics, this.font, mouseX, mouseY)) {
            int filter = this.filterAt(mouseX, mouseY);
            if (calculator != null && filter >= 0) {
                SccGui.tooltip(graphics, this.font, this.tooltipFor(calculator.filterEntry(filter)), mouseX, mouseY);
            } else if (calculator != null && this.hoveredSlot == null && this.overStage(mouseX, mouseY)) {
                int fortune = calculator.bonusFortune();
                SccGui.tooltip(graphics, this.font,
                        List.of(Component.translatable(calculator.toolWears() ? "scc.gui.breaking.tool.wears" : "scc.gui.breaking.tool"),
                                fortune > 0 ? Component.translatable("scc.gui.breaking.bonus", fortune)
                                        : Component.translatable("scc.gui.breaking.nobonus")),
                        mouseX, mouseY);
            } else {
                this.renderTooltip(graphics, mouseX, mouseY);
            }
        }
    }

    private boolean overStage(int mouseX, int mouseY) {
        int y = this.topPos + 18;
        return mouseX >= this.leftPos + 7 && mouseX < this.leftPos + this.imageWidth - 7 && mouseY >= y && mouseY < y + 44;
    }

    private List<Component> tooltipFor(@Nullable String entry) {
        ArrayList<Component> lines = new ArrayList<>(4);
        if (entry == null) {
            lines.add(Component.translatable("scc.gui.connector.filter.empty"));
            lines.add(Component.translatable("scc.gui.connector.filter.empty.tip").withStyle(ChatFormatting.DARK_GRAY));
            return lines;
        }
        String tag = ItemFilter.tagOf(entry);
        ItemStack icon = iconFor(entry);
        if (tag != null) {
            lines.add(Component.literal("#" + tag).withStyle(ChatFormatting.AQUA));
            if (!icon.isEmpty()) lines.add(Component.translatable("scc.gui.connector.filter.example", icon.getHoverName()).withStyle(ChatFormatting.GRAY));
        } else if (!icon.isEmpty()) {
            lines.addAll(SccGui.itemTooltip(this.minecraft, icon));
        } else {
            lines.add(Component.literal(entry).withStyle(ChatFormatting.GRAY));
        }
        if (ItemFilter.iconOf(entry) != null) lines.add(Component.translatable("scc.gui.connector.filter.scroll").withStyle(ChatFormatting.DARK_GRAY));
        if (ItemFilter.denied(entry)) lines.add(Component.translatable("scc.gui.connector.filter.deny").withStyle(ChatFormatting.RED));
        lines.add(Component.translatable("scc.gui.connector.filter.deny.tip").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.translatable("scc.gui.connector.filter.clear").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    private static int colourOf(String status) {
        return switch (status) {
            case "working" -> SccGui.GOOD;
            case "full", "notool", "nooutput" -> SccGui.BAD;
            case "noenergy", "redstone", "spent", "shed" -> SccGui.WARN;
            default -> SccGui.MUTED;
        };
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        this.drawTitle(graphics);
    }

    @Override
    protected boolean sccMouseClicked(double mouseX, double mouseY, int button) {
        if (this.redstoneButton != null && this.redstoneButton.click(mouseX, mouseY)) return true;
        if (this.keepShown() && this.keepButton.click(mouseX, mouseY)) return true;
        if (this.overdriveShown() && this.overdriveButton.click(mouseX, mouseY)) return true;
        int slot = this.filterAt(mouseX, mouseY);
        if (slot < 0) return super.sccMouseClicked(mouseX, mouseY, button);
        if (button == 1) {
            this.setEntry(slot, null);
            return true;
        }
        BreakingCalculatorBlockEntity calculator = this.block();
        String entry = calculator == null ? null : calculator.filterEntry(slot);
        if (button == 0 && hasShiftDown() && entry != null) {
            this.setEntry(slot, ItemFilter.flip(entry));
            return true;
        }
        ItemStack carried = this.menu.getCarried();
        if (!carried.isEmpty()) this.setEntry(slot, ItemFilter.itemEntry(carried.getItem()));
        return true;
    }

    @Override
    protected boolean sccMouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int slot = this.filterAt(mouseX, mouseY);
        if (slot < 0) return super.sccMouseScrolled(mouseX, mouseY, scrollX, scrollY);
        this.cycleTag(slot, scrollY < 0.0 ? 1 : -1);
        return true;
    }

    @Override
    public List<ViewerAreas.GhostSlot> sccGhostSlots() {
        ArrayList<ViewerAreas.GhostSlot> ghosts = new ArrayList<>(SLOTS);
        for (int index = 0; index < SLOTS; index++) {
            int slot = index;
            ghosts.add(new ViewerAreas.GhostSlot(new Rect2i(this.slotX(index), this.slotY(index), 18, 18),
                    stack -> this.setEntry(slot, ItemFilter.itemEntry(stack.getItem()))));
        }
        return ghosts;
    }

    private int filterAt(double mouseX, double mouseY) {
        int x = this.leftPos + 8;
        int y = this.topPos + 68;
        int column = (int) ((mouseX - x) / 18.0);
        int row = (int) ((mouseY - y) / 18.0);
        return !(mouseX < x) && !(mouseY < y) && column >= 0 && column < 9 && row >= 0 && row < 3 ? row * 9 + column : -1;
    }
}
