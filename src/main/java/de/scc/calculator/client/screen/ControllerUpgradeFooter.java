package de.scc.calculator.client.screen;

import de.scc.calculator.network.AsleepAreas;
import de.scc.calculator.network.CalculatorControllerBlockEntity;
import de.scc.calculator.network.CalculatorControllerMenu;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.UpgradeResult;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Upgrade footer of {@link CalculatorControllerScreen}, split from it so both
 * files stay under 500 lines. Ported from the footer half of SCC 1.6.5
 * {@code CalculatorControllerScreen}: live progress, wait/detail line with
 * skipped count and missing materials, partial-plan tooltip, last result and
 * the per-tier start buttons.
 */
final class ControllerUpgradeFooter {
    private static final int FOOT = 30;
    private static final long RESULT_TICKS = 12000L;
    private static final List<SccTier> TARGETS = List.of(SccTier.RED_DWARF, SccTier.YELLOW_STAR,
            SccTier.BLUE_GIANT, SccTier.NEUTRON_STAR, SccTier.SINGULARITY);

    private final Font font;
    private final CalculatorControllerMenu menu;
    private final long[] budget;
    private final Consumer<SccTier> requestUpgrade;
    private final Runnable stopUpgrade;
    private final List<SccButton> tierButtons = new ArrayList<>();
    private SccButton stopButton;
    @Nullable private String tip;
    private int asleepRowY = -1;
    private AsleepAreas.Parsed asleep = AsleepAreas.Parsed.EMPTY;
    private boolean active;

    ControllerUpgradeFooter(Font font, CalculatorControllerMenu menu, long[] budget,
                            Consumer<SccTier> requestUpgrade, Runnable stopUpgrade) {
        this.font = font;
        this.menu = menu;
        this.budget = budget;
        this.requestUpgrade = requestUpgrade;
        this.stopUpgrade = stopUpgrade;
    }

    void build(int left, int top, int panelW, int panelH) {
        tierButtons.clear();
        int width = (panelW - 16 - (TARGETS.size() - 1)) / TARGETS.size();
        int y = top + panelH - FOOT + 12;
        for (int index = 0; index < TARGETS.size(); index++) {
            SccTier tier = TARGETS.get(index);
            tierButtons.add(new SccButton("", () -> requestUpgrade.accept(tier))
                    .bounds(left + 8 + index * (width + 1), y, width, 14));
        }
        stopButton = new SccButton(Component.translatable("scc.gui.controller.upgrade.stop").getString(),
                () -> stopUpgrade.run()).bounds(left + panelW - 60, y, 52, 14).icon("stop");
    }

    @Nullable
    String tooltip() {
        return tip;
    }

    boolean active() {
        return active;
    }

    int asleepRowY() {
        return asleepRowY;
    }

    AsleepAreas.Parsed asleep() {
        return asleep;
    }

    boolean overAsleep(double mouseX, double mouseY, int left, int panelW) {
        return asleepRowY >= 0 && mouseX >= left + 8 && mouseX < left + panelW - 8
                && mouseY >= asleepRowY && mouseY < asleepRowY + 10;
    }

    boolean clickTier(double mouseX, double mouseY) {
        if (menu.remote()) return false;
        for (SccButton button : tierButtons) {
            if (button.click(mouseX, mouseY)) return true;
        }
        return false;
    }

    boolean clickStop(double mouseX, double mouseY) {
        return stopButton != null && stopButton.active && stopButton.click(mouseX, mouseY);
    }

    void render(GuiGraphics graphics, ControllerScreenState state, int mouseX, int mouseY,
                int left, int top, int panelW, int panelH, long gameTime) {
        int y = top + panelH - FOOT;
        SccGui.hLine(graphics, left + 8, y, panelW - 16, SccGui.BORDER);
        tip = null;
        asleepRowY = -1;
        asleep = AsleepAreas.Parsed.EMPTY;
        CalculatorControllerBlockEntity controller = state.controller();
        SccTier target = menu.upgradeTarget() != null ? menu.upgradeTarget()
                : (controller == null ? null : controller.upgradeTarget());
        active = target != null;
        if (target != null) {
            renderActive(graphics, controller, target, mouseX, mouseY, left, panelW, y);
        } else {
            renderIdle(graphics, controller, mouseX, mouseY, left, panelW, y, gameTime);
        }
    }

    private void renderActive(GuiGraphics graphics, @Nullable CalculatorControllerBlockEntity controller,
                              SccTier target, int mouseX, int mouseY, int left, int panelW, int y) {
        int done = menu.upgradeDone();
        int total = Math.max(1, menu.upgradeTotal());
        String line = Component.translatable("scc.gui.controller.upgrade.running",
                Component.translatable("scc.tier.short." + target.id()), done, total).getString();
        String wait = controller == null ? "" : controller.upgradeWait();
        String[] parts = wait.split("\\|", 3);
        int colour = SccGui.GOOD;
        String detail = null;
        if (parts.length >= 2 && !parts[0].isEmpty()) {
            Component stone = stoneName(parts[1]);
            line = Component.translatable("scc.gui.controller.upgrade.wait." + parts[0], stone).getString();
            colour = "ordered".equals(parts[0]) ? SccGui.WARN : SccGui.BAD;
            if (parts.length > 2) {
                Component missing = missingText(parts[2]);
                String machines = machineText(parts[2]);
                if (missing != null) {
                    detail = Component.translatable("scc.gui.controller.upgrade.wait.nocraft.missing",
                            stone, missing).getString() + (machines.isEmpty() ? "" : " " + machines);
                } else if (!machines.isEmpty()) {
                    detail = machines;
                }
            }
            if (detail == null) {
                detail = Component.translatable("scc.gui.controller.upgrade.wait." + parts[0] + ".tip",
                        stone).getString();
            }
        }
        int skipped = controller == null ? 0 : controller.upgradeSkipped();
        if (skipped > 0) {
            line += "  " + Component.translatable("scc.gui.controller.upgrade.skipped", skipped).getString();
        }
        SccUiTheme.clipped(graphics, font, line, left + 8, y + 3, panelW - 76, colour);
        if (detail != null && over(mouseX, mouseY, left + 8, y + 1, panelW - 68, 24)) tip = detail;
        SccGui.inset(graphics, left + 8, y + 14, panelW - 76, 9);
        int progress = (int) ((long) (panelW - 78) * done / total);
        if (progress > 0) graphics.fill(left + 9, y + 15, left + 9 + progress, y + 22, SccGui.BAR_FILL);

        int blocks = controller == null ? 0 : controller.upgradeBlocks();
        int of = controller == null ? 0 : controller.upgradeOf();
        if (detail == null && blocks > 0 && blocks < of
                && over(mouseX, mouseY, left + 8, y + 1, panelW - 68, 24)) {
            tip = Component.translatable("scc.gui.controller.upgrade.part.tip", blocks, of,
                    Component.translatable("scc.tier." + target.id())).getString();
        }
        stopButton.active = !menu.remote();
        stopButton.render(graphics, font, mouseX, mouseY);
    }

    private void renderIdle(GuiGraphics graphics, @Nullable CalculatorControllerBlockEntity controller,
                            int mouseX, int mouseY, int left, int panelW, int y, long gameTime) {
        String result = controller == null ? "" : controller.upgradeResult();
        boolean recent = !result.isEmpty() && controller != null
                && gameTime - controller.upgradeResultAt() < RESULT_TICKS;
        if (recent) {
            SccUiTheme.clipped(graphics, font, UpgradeResult.brief(result).getString(),
                    left + 8, y + 3, panelW - 16, resultColour(result));
        } else if (controller != null && !controller.asleep().isEmpty()) {
            asleep = AsleepAreas.decode(controller.asleep());
            SccUiTheme.clipped(graphics, font, Component.translatable("scc.gui.controller.asleep",
                    asleep.total()).getString(), left + 8, y + 3, panelW - 16, SccGui.WARN);
            asleepRowY = y + 1;
        } else {
            Map<String, int[]> survey = surveyOf(controller);
            SccUiTheme.clipped(graphics, font,
                    Component.translatable(survey.isEmpty() ? "scc.gui.controller.upgrade.none"
                            : "scc.gui.controller.upgrade").getString(),
                    left + 8, y + 3, panelW - 16, survey.isEmpty() ? SccUiTheme.MUTED : SccUiTheme.TEXT);
        }
        Map<String, int[]> survey = surveyOf(controller);
        for (int index = 0; index < tierButtons.size(); index++) {
            SccTier tier = TARGETS.get(index);
            int[] counts = survey.get(tier.id());
            SccButton button = tierButtons.get(index);
            boolean locked = menu.remote();
            button.active = counts != null && counts[0] > 0 && !locked;
            button.label = Component.translatable("scc.tier.short." + tier.id()).getString();
            button.tooltip = locked
                    ? Component.translatable("scc.gui.controller.remote.locked").getString()
                    : counts != null && counts[0] > 0
                    ? Component.translatable("scc.gui.controller.upgrade.hint", counts[0], counts[1],
                            Component.translatable("scc.tier." + tier.id())).getString()
                    : Component.translatable("scc.gui.controller.upgrade.nothing").getString();
            button.render(graphics, font, mouseX, mouseY);
        }
        for (SccButton button : tierButtons) {
            if (button.isOver(mouseX, mouseY) && button.tooltip != null) {
                tip = button.tooltip;
                break;
            }
        }
    }

    private static Map<String, int[]> surveyOf(@Nullable CalculatorControllerBlockEntity controller) {
        Map<String, int[]> result = new java.util.LinkedHashMap<>();
        if (controller == null || controller.upgradeSurvey().isEmpty()) return result;
        for (String line : controller.upgradeSurvey().split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length < 3) continue;
            try {
                result.put(parts[0], new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2])});
            } catch (NumberFormatException ignored) {
                // Ignore one malformed survey line.
            }
        }
        return result;
    }

    /** Failure is BAD, complete is GOOD and a partial job is WARN. */
    static int resultColour(String encoded) {
        String[] parts = encoded.split("\\|", 6);
        if (parts.length < 4 || !UpgradeResult.DONE.equals(parts[0])) return SccGui.BAD;
        int reached = number(parts[2]);
        int total = number(parts[3]);
        return total > 0 && reached >= total ? SccGui.GOOD : SccGui.WARN;
    }

    private static int number(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Component stoneName(String encoded) {
        ResourceLocation id = ResourceLocation.tryParse(encoded);
        Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
        return item == null ? Component.literal("?") : item.getDescription();
    }

    @Nullable
    private static Component missingText(String encoded) {
        MutableComponent result = Component.empty();
        int shown = 0;
        for (String part : encoded.split(",")) {
            if (part.startsWith("@")) continue;
            int separator = part.lastIndexOf('*');
            if (separator <= 0) continue;
            ResourceLocation id = ResourceLocation.tryParse(part.substring(0, separator));
            if (id == null) continue;
            Item item = BuiltInRegistries.ITEM.get(id);
            long amount;
            try {
                amount = Long.parseLong(part.substring(separator + 1));
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (shown++ > 0) result.append(", ");
            result.append(SccGui.num(amount)).append("× ").append(item.getDescription());
        }
        return shown == 0 ? null : result;
    }

    /**
     * Machine needs from an encoded wait string ({@code @alias>itemId}). The
     * original resolved the alias through CraftSim; this footer does not, so
     * the alias is shown verbatim with the target item name.
     */
    private static String machineText(String encoded) {
        StringBuilder result = new StringBuilder();
        for (String part : encoded.split(",")) {
            int separator = part.lastIndexOf('>');
            if (!part.startsWith("@") || separator < 2) continue;
            ResourceLocation id = ResourceLocation.tryParse(part.substring(separator + 1));
            Item item = id == null ? null : BuiltInRegistries.ITEM.get(id);
            if (item == null) continue;
            if (result.length() > 0) result.append(' ');
            result.append(Component.translatable("scc.gui.order.needs",
                    part.substring(1, separator), item.getDescription()).getString());
        }
        return result.toString();
    }

    private static boolean over(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
