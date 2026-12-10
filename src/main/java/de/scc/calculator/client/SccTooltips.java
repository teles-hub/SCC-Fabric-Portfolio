package de.scc.calculator.client;

import de.scc.calculator.SccServerConfig;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.BreakingCalculatorBlock;
import de.scc.calculator.network.BreakingGrade;
import de.scc.calculator.network.BreakingOverdrive;
import de.scc.calculator.network.ChiselCalculatorBlock;
import de.scc.calculator.network.ProcessingCalculatorBlock;
import de.scc.calculator.network.QuarryTierProfile;
import de.scc.calculator.network.SccCalculationCrafterBlock;
import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.SccTierFamilies;
import de.scc.calculator.network.StarQuarryBlock;
import de.scc.calculator.network.StarQuarryBlockEntity;
import de.scc.calculator.network.StellarDistributorBlock;
import de.scc.calculator.network.StorageTier;
import de.scc.calculator.network.WirelessLink;
import de.scc.calculator.network.WrenchItem;
import de.scc.calculator.network.WrenchModes;
import de.scc.calculator.registry.SccItems;
import de.scc.calculator.registry.SccNetworkBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

/**
 * Extra tooltip lines for SCC items, ported from SCC 1.6.5 {@code SccTooltips}.
 *
 * <p>The NeoForge {@code ItemTooltipEvent} subscriber is called from Fabric's
 * {@code ItemTooltipCallback} in {@link PlatformClientEvents}. Lines that need
 * a subsystem this port does not have are omitted at their original site:</p>
 * <ul>
 *   <li>{@code SccTooltips.java:68-81} ({@code RenderTooltipEvent.GatherComponents}
 *       max width): Fabric has no tooltip-gather event.</li>
 *   <li>{@code :87-89} Create clipboard: the Create integration is not ported
 *       ({@code UI_PORT_QUEUE.md} Q29).</li>
 *   <li>{@code :107-109} Sky Harvester photons: stellar subsystem, out of scope.</li>
 *   <li>{@code :121-123} AE2 antenna line, {@code :125-127} IfSouls,
 *       {@code :129-131} Ars Nouveau, {@code :133-135} Powah,
 *       {@code :137-139} Replication: those compat mods are not in this port.</li>
 * </ul>
 * <p>The registries were renamed in the port: {@code SccRegistry.X} is
 * {@code SccItems.X} or {@code SccNetworkBlocks.X}, and
 * {@code SccRegistry.tierOf} is {@link SccTierFamilies#tierOf}. The quarry
 * figures come from {@link QuarryTierProfile} instead of the original
 * {@code StarQuarryBlockEntity.Stats}.</p>
 */
@Environment(EnvType.CLIENT)
public final class SccTooltips {
    private static final String[] SUFFIXES = new String[]{"_red_dwarf", "_yellow_star", "_blue_giant", "_neutron_star", "_singularity"};
    static int maxWidth = 240;
    private static final int LONG_TEXT = 640;

    private SccTooltips() {
    }

    /** Original {@code SccTooltips.onTooltip}. */
    public static void append(ItemStack stack, List<Component> tooltip) {
        if (stack.isEmpty()) {
            return;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !"scc".equals(id.getNamespace())) {
            return;
        }
        String path = id.getPath();

        for (String suffix : SUFFIXES) {
            if (path.endsWith(suffix)) {
                path = path.substring(0, path.length() - suffix.length());
                break;
            }
        }

        String key = "scc.tip." + path;
        MutableComponent text = Component.translatable(key);
        if (!key.equals(text.getString())) {
            describe(tooltip, text.getString());
        }

        if (stack.is(SccItems.RANGE_UPGRADE.get())
                || stack.is(SccItems.INFINITE_RANGE_UPGRADE.get())
                || stack.is(SccItems.DIMENSIONAL_UPGRADE.get())) {
            tooltip.add(Component.translatable("scc.tip.range.distributor").withStyle(ChatFormatting.GRAY));
        }

        if (stack.is(SccNetworkBlocks.INTERFACE.get().asItem())) {
            tooltip.add(Component.translatable("scc.tip.interface.whole").withStyle(ChatFormatting.GRAY));
        }

        Component tier = tierLine(stack);
        if (tier != null) {
            tooltip.add(tier);
        }

        Component power = quarryPowerLine(stack);
        if (power != null) {
            tooltip.add(power);
        }

        Component perk = perkLine(stack);
        if (perk != null) {
            tooltip.add(perk);
        }

        Component link = linkLine(stack);
        if (link != null) {
            tooltip.add(link);
        }

        Component wrench = wrenchMode(stack);
        if (wrench != null) {
            tooltip.add(wrench);
        }

        for (Component line : storageLines(stack)) {
            tooltip.add(line);
        }
    }

    /** Original {@code SccTooltips.describe}. */
    private static void describe(List<Component> tooltip, String text) {
        int first = -1;
        if (!Screen.hasShiftDown() && Minecraft.getInstance().font.width(text) > LONG_TEXT) {
            first = firstSentence(text);
        }

        if (first > 0 && first <= text.length() - 20) {
            tooltip.add(Component.literal(text.substring(0, first).trim()).withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("scc.tip.shift").withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.add(Component.literal(text).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Original {@code SccTooltips.firstSentence}. */
    private static int firstSentence(String text) {
        for (int index = 12; index < text.length() - 1; index++) {
            char at = text.charAt(index);
            if (at == 12290 || at == '！' || at == '？') {
                return index + 1;
            }

            if ((at == '.' || at == '!' || at == '?') && text.charAt(index + 1) == ' ') {
                return index + 1;
            }
        }

        return -1;
    }

    /** Original {@code SccTooltips.wrenchMode}. */
    @Nullable
    private static Component wrenchMode(ItemStack stack) {
        if (!(stack.getItem() instanceof WrenchItem)) {
            return null;
        }

        Item selected = WrenchModes.selected(stack);
        return selected == null ? null
                : Component.literal("» ").append(new ItemStack(selected).getHoverName()).withStyle(ChatFormatting.AQUA);
    }

    /** Original {@code SccTooltips.storageLines}. */
    private static List<Component> storageLines(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof SccStorageBlock storage) {
            ArrayList<Component> lines = new ArrayList<>(2);
            StorageTier tier = storage.tier();

            String size = switch (storage.kind()) {
                case ITEM -> tier.items() < 0L ? null : SccGui.num(tier.items()) + " items";
                case FLUID -> tier.tanks() < 0 && tier.perTank() < 0 ? null : tanks(tier.tanks()) + " x " + buckets(tier.perTank());
                case ENERGY -> tier.energy() < 0L ? null : SccGui.num(tier.energy()) + " FE";
                case CHEMICAL -> tier.tanks() < 0 && tier.perChemicalTank() < 0L ? null : tanks(tier.tanks()) + " x " + buckets(tier.perChemicalTank());
                case SOURCE -> tier.source() < 0L ? null : SccGui.num(tier.source()) + " Source";
                case SOUL -> tier.souls() < 0L ? null : SccGui.num(tier.souls()) + " Souls";
            };
            lines.add(size == null
                    ? Component.translatable("scc.tip.storage.endless").withStyle(ChatFormatting.LIGHT_PURPLE)
                    : Component.translatable("scc.tip.storage.size", size).withStyle(ChatFormatting.DARK_GRAY));
            Component content = contentLine(stack, storage);
            if (content != null) {
                lines.add(content);
            }

            return lines;
        }
        return List.of();
    }

    private static String tanks(long value) {
        return value < 0L ? "∞" : String.valueOf(value);
    }

    private static String buckets(long value) {
        if (value < 0L) {
            return "∞";
        }
        return value % 1000L == 0L ? SccGui.num(value / 1000L) + " B" : SccGui.num(value) + " mB";
    }

    /** Original {@code SccTooltips.contentLine}. */
    @Nullable
    private static Component contentLine(ItemStack stack, SccStorageBlock storage) {
        try {
            CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data == null) {
                return null;
            }

            CompoundTag tag = data.copyTag();
            if (!tag.contains("store")) {
                return null;
            }

            CompoundTag store = tag.getCompound("store");
            long amount = switch (storage.kind()) {
                case ITEM -> store.getList("items", 10).size();
                case FLUID -> store.getList("tanks", 10).size();
                case ENERGY -> store.getLong("fe");
                case CHEMICAL -> store.getList("tanks", 10).size();
                case SOURCE -> store.getLong("source");
                case SOUL -> store.getLong("souls");
            };
            if (amount <= 0L) {
                return null;
            }

            String shown = switch (storage.kind()) {
                case ITEM -> amount + " stacks";
                case FLUID -> amount + " fluids";
                case ENERGY -> amount + " FE";
                case CHEMICAL -> amount + " chemicals";
                case SOURCE -> SccGui.num(amount) + " Source";
                case SOUL -> SccGui.num(amount) + " Souls";
            };
            return Component.translatable("scc.tip.storage.filled", shown).withStyle(ChatFormatting.AQUA);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Original {@code SccTooltips.linkLine}. */
    @Nullable
    private static Component linkLine(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem blockItem
                && blockItem.getBlock() == SccNetworkBlocks.WIRELESS_RECEIVER.get()) {
            var pos = WirelessLink.posOf(stack);
            String dim = WirelessLink.dimNameOf(stack);
            return pos != null && dim != null
                    ? Component.translatable("scc.tip.receiver.linked", pos.getX(), pos.getY(), pos.getZ(), dim)
                            .withStyle(ChatFormatting.AQUA)
                    : Component.translatable("scc.tip.receiver.unlinked").withStyle(ChatFormatting.GRAY);
        }
        return null;
    }

    /** Original {@code SccTooltips.perkLine}. */
    @Nullable
    private static Component perkLine(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return null;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null || !id.getPath().endsWith("_singularity")) {
            return null;
        }
        String name = id.getPath().substring(0, id.getPath().length() - "_singularity".length());
        if (name.startsWith("wall_")) {
            name = name.substring("wall_".length());
        }

        if (blockItem.getBlock() instanceof SccStorageBlock storage && !storage.tier().unlimited(storage.kind())) {
            return null;
        }
        String key = "scc.perk." + name;
        MutableComponent text = Component.translatable(key);
        return key.equals(text.getString()) ? null
                : Component.literal("✦ ").append(text).withStyle(ChatFormatting.GOLD);
    }

    /** Original {@code SccTooltips.quarryPowerLine}. */
    @Nullable
    private static Component quarryPowerLine(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof StarQuarryBlock) {
            SccTier tier = SccTierFamilies.tierOf(blockItem.getBlock());
            if (tier == null) {
                return null;
            }
            QuarryTierProfile profile = QuarryTierProfile.defaults(tier);
            long perBlock = profile.energyPerBlock();
            long perTick = profile.fePerTick(perBlock);
            int cards = Math.min(StarQuarryBlockEntity.CARD_SLOTS, tier.ordinal() + 1);
            return Component.translatable("scc.tip.quarry.power",
                            String.format(Locale.ROOT, "%,d", perBlock),
                            String.format(Locale.ROOT, "%,d", perTick), cards)
                    .withStyle(ChatFormatting.DARK_AQUA);
        }
        return null;
    }

    /** Original {@code SccTooltips.tierLine}. */
    @Nullable
    private static Component tierLine(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem blockItem)) {
            return null;
        }
        var block = blockItem.getBlock();
        boolean crafter = block instanceof SccCalculationCrafterBlock;
        boolean processing = block instanceof ProcessingCalculatorBlock
                && !(block instanceof ChiselCalculatorBlock);
        if (block instanceof BreakingCalculatorBlock) {
            return breakingLine(block);
        }

        SccTier tier = SccTierFamilies.tierOf(block);
        if (tier == null) {
            return null;
        }
        if (block instanceof StarQuarryBlock) {
            QuarryTierProfile profile = QuarryTierProfile.defaults(tier);
            String perSecond = profile.blocksPerSecond() == Math.floor(profile.blocksPerSecond())
                    ? String.valueOf((int) profile.blocksPerSecond())
                    : String.valueOf(profile.blocksPerSecond());
            return Component.literal(Component.translatable("scc.tier." + tier.id()).getString()
                            + "  -  "
                            + Component.translatable("scc.tip.quarry.tier",
                            perSecond, profile.maxSide(), profile.maxSide(), profile.maxDepth()).getString())
                    .withStyle(ChatFormatting.DARK_AQUA);
        }

        if (block instanceof StellarDistributorBlock) {
            SccServerConfig config = SccServerConfig.get();
            int rate = config.distRate(tier.ordinal());
            return Component.literal(Component.translatable("scc.tier." + tier.id()).getString()
                            + "  -  "
                            + Component.translatable("scc.tip.distributor.tier",
                            rate <= 0
                                    ? Component.translatable("scc.gui.distributor.rate.unlimited").getString()
                                    : String.format(Locale.ROOT, "%,d FE/t", rate),
                            config.distTargets(tier.ordinal())).getString())
                    .withStyle(ChatFormatting.DARK_AQUA);
        }

        if (!crafter && !processing) {
            return null;
        }

        StringBuilder line = new StringBuilder();
        line.append(Component.translatable("scc.tier." + tier.id()).getString());
        if (crafter) {
            line.append("  -  ").append(seconds(tier.ticksPerOperation))
                    .append(Component.translatable("scc.tip.per_craft").getString());
            line.append("  -  ").append(tier.parallelJobs)
                    .append(Component.translatable("scc.tip.parallel").getString());
        } else {
            line.append("  -  ").append(seconds(Math.max(1, tier.ticksPerOperation / 10)))
                    .append(Component.translatable("scc.tip.per_check").getString());
        }

        return Component.literal(line.toString()).withStyle(ChatFormatting.DARK_AQUA);
    }

    /** Original {@code SccTooltips.breakingLine}. */
    private static Component breakingLine(net.minecraft.world.level.block.Block block) {
        BreakingGrade grade = BreakingGrade.of(block);
        StringBuilder line = new StringBuilder();
        line.append(seconds(grade.configuredTicks())).append(Component.translatable("scc.tip.per_check").getString());
        line.append("  -  ").append(grade.configuredBlocks()).append(Component.translatable("scc.tip.blocks").getString());
        if (grade.bonusFortune > 0) {
            line.append("  -  +").append(grade.bonusFortune).append(Component.translatable("scc.tip.fortune").getString());
        }

        line.append("  (").append(BreakingOverdrive.shown(grade.blocksPerSecond()))
                .append(Component.translatable("scc.tip.per_second").getString()).append(")");
        if (BreakingOverdrive.available(grade)) {
            line.append("  -  ")
                    .append(Component.translatable("scc.tip.overdrive",
                            BreakingOverdrive.shown(BreakingOverdrive.rate(grade, 4))).getString());
        }

        return Component.literal(line.toString()).withStyle(ChatFormatting.DARK_AQUA);
    }

    private static String seconds(int ticks) {
        return String.format(Locale.ROOT, "%.1f", ticks / 20.0) + " s";
    }
}
