package de.scc.calculator.registry;

import de.scc.calculator.network.SccModuleItem;
import de.scc.calculator.network.SccRangeUpgradeItem;
import de.scc.calculator.network.SccTier;
import de.scc.calculator.network.TierUpgradeItem;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.QuarryCardItem;
import de.scc.calculator.network.QuarrySurveyItem;
import de.scc.calculator.network.SccFacadeItem;
import de.scc.calculator.network.WirelessTerminalItem;
import de.scc.calculator.network.DesignBrushItem;
import de.scc.calculator.network.PortableScannerItem;
import de.scc.calculator.network.SettingsCardItem;import de.scc.calculator.network.GuideItem;
import de.scc.calculator.network.WrenchItem;
import de.scc.calculator.network.NetworkToolItem;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;


/** Itens registrados do núcleo SCC: storage, rede, fachada, terminais remotos e materiais estelares. */
public final class SccItems {
    public static final SccHolder<SccFacadeItem> FACADE = PlatformRegistry.registerItem(
            "facade", () -> new SccFacadeItem(new Item.Properties().stacksTo(64)));

    public static final SccHolder<SubstanceItem> SUBSTANCE = PlatformRegistry.registerItem(
            "substance", () -> new SubstanceItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<SccRangeUpgradeItem> RANGE_UPGRADE = PlatformRegistry.registerItem(
            "range_upgrade", () -> new SccRangeUpgradeItem(
                    SccRangeUpgradeItem.Kind.RANGE, new Item.Properties()));

    // The two unique reach upgrades are single items in the original mod: one per
    // antenna/transmitter. Only the stackable range upgrade keeps the default limit.
    public static final SccHolder<SccRangeUpgradeItem> INFINITE_RANGE_UPGRADE = PlatformRegistry.registerItem(
            "infinite_range_upgrade", () -> new SccRangeUpgradeItem(
                    SccRangeUpgradeItem.Kind.INFINITE, new Item.Properties().stacksTo(1)));

    public static final SccHolder<SccRangeUpgradeItem> DIMENSIONAL_UPGRADE = PlatformRegistry.registerItem(
            "dimensional_upgrade", () -> new SccRangeUpgradeItem(
                    SccRangeUpgradeItem.Kind.DIMENSIONAL, new Item.Properties().stacksTo(1)));

    // The nine original tier stones: five sequential upgrades and four direct
    // Basic jumps. They work on every tiered block family the port registers.
    public static final SccHolder<TierUpgradeItem> UPGRADE_BASIC_RED_DWARF =
            upgrade("upgrade_basic_to_red_dwarf", SccTier.BASIC, SccTier.RED_DWARF);
    public static final SccHolder<TierUpgradeItem> UPGRADE_RED_DWARF_YELLOW_STAR =
            upgrade("upgrade_red_dwarf_to_yellow_star", SccTier.RED_DWARF, SccTier.YELLOW_STAR);
    public static final SccHolder<TierUpgradeItem> UPGRADE_YELLOW_STAR_BLUE_GIANT =
            upgrade("upgrade_yellow_star_to_blue_giant", SccTier.YELLOW_STAR, SccTier.BLUE_GIANT);
    public static final SccHolder<TierUpgradeItem> UPGRADE_BLUE_GIANT_NEUTRON_STAR =
            upgrade("upgrade_blue_giant_to_neutron_star", SccTier.BLUE_GIANT, SccTier.NEUTRON_STAR);
    public static final SccHolder<TierUpgradeItem> UPGRADE_NEUTRON_STAR_SINGULARITY =
            upgrade("upgrade_neutron_star_to_singularity", SccTier.NEUTRON_STAR, SccTier.SINGULARITY);
    public static final SccHolder<TierUpgradeItem> UPGRADE_BASIC_YELLOW_STAR =
            upgrade("upgrade_basic_to_yellow_star", SccTier.BASIC, SccTier.YELLOW_STAR);
    public static final SccHolder<TierUpgradeItem> UPGRADE_BASIC_BLUE_GIANT =
            upgrade("upgrade_basic_to_blue_giant", SccTier.BASIC, SccTier.BLUE_GIANT);
    public static final SccHolder<TierUpgradeItem> UPGRADE_BASIC_NEUTRON_STAR =
            upgrade("upgrade_basic_to_neutron_star", SccTier.BASIC, SccTier.NEUTRON_STAR);
    public static final SccHolder<TierUpgradeItem> UPGRADE_BASIC_SINGULARITY =
            upgrade("upgrade_basic_to_singularity", SccTier.BASIC, SccTier.SINGULARITY);

    // Real module items, one item per module (stacks of 16, like the original).
    public static final SccHolder<SccModuleItem> ROUTING_MODULE =
            module(SccModuleItem.Kind.ROUTING);
    public static final SccHolder<SccModuleItem> SUPPLY_MODULE =
            module(SccModuleItem.Kind.SUPPLY);
    public static final SccHolder<SccModuleItem> PATTERN_MODULE =
            module(SccModuleItem.Kind.PATTERN);
    public static final SccHolder<SccModuleItem> FE_MODULE =
            module(SccModuleItem.Kind.FE);
    public static final SccHolder<SccModuleItem> SOURCE_MODULE =
            module(SccModuleItem.Kind.SOURCE);
    public static final SccHolder<SccModuleItem> CHARGING_MODULE =
            module(SccModuleItem.Kind.CHARGING);

    // Legacy alias kept registered so worlds saved before the Cobbleverse
    // substitution keep their Star Shards. Cobbleverse progression uses
    // Amethyst Shards instead (nine already forge a Red Dwarf Ember); the
    // original nine-Star-Shard recipe stays as the migration path.
    public static final SccHolder<Item> STAR_SHARD = PlatformRegistry.registerItem(
            "star_shard", () -> new Item(new Item.Properties().rarity(Rarity.UNCOMMON)));

    public static final SccHolder<Item> RED_DWARF_EMBER = PlatformRegistry.registerItem(
            "red_dwarf_ember", () -> new Item(new Item.Properties()));

    public static final SccHolder<WirelessTerminalItem> WIRELESS_TERMINAL = PlatformRegistry.registerItem(
            "wireless_terminal", () -> new WirelessTerminalItem(new Item.Properties(), false));

    public static final SccHolder<WirelessTerminalItem> WIRELESS_CRAFTING_TERMINAL = PlatformRegistry.registerItem(
            "wireless_crafting_terminal", () -> new WirelessTerminalItem(new Item.Properties(), true));

    public static final SccHolder<QuarrySurveyItem> QUARRY_SURVEY_TOOL = PlatformRegistry.registerItem(
            "quarry_survey_tool", () -> new QuarrySurveyItem(new Item.Properties().stacksTo(1)));
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_VOID = card(QuarryCardItem.Kind.VOID);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_SILK = card(QuarryCardItem.Kind.SILK);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_FORTUNE = card(QuarryCardItem.Kind.FORTUNE);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_ORES = card(QuarryCardItem.Kind.ORES);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_FLUIDS = card(QuarryCardItem.Kind.FLUIDS);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_FILL = card(QuarryCardItem.Kind.FILL);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_SMELT = card(QuarryCardItem.Kind.SMELT);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_ORBITAL = card(QuarryCardItem.Kind.ORBITAL);
    public static final SccHolder<QuarryCardItem> QUARRY_CARD_FILTER = card(QuarryCardItem.Kind.FILTER);

    public static final SccHolder<DesignBrushItem> DESIGN_BRUSH = PlatformRegistry.registerItem(
            "design_brush", () -> new DesignBrushItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<WrenchItem> WRENCH = PlatformRegistry.registerItem(
            "wrench", () -> new WrenchItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<NetworkToolItem> NETWORK_TOOL = PlatformRegistry.registerItem(
            "network_tool", () -> new NetworkToolItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<PortableScannerItem> PORTABLE_SCANNER = PlatformRegistry.registerItem(
            "portable_scanner", () -> new PortableScannerItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<SettingsCardItem> SETTINGS_CARD = PlatformRegistry.registerItem(
            "settings_card", () -> new SettingsCardItem(new Item.Properties().stacksTo(1)));

    public static final SccHolder<GuideItem> GUIDE = PlatformRegistry.registerItem(
            "guide", () -> new GuideItem(new Item.Properties().stacksTo(1)));

    private static SccHolder<QuarryCardItem> card(QuarryCardItem.Kind kind) {
        return PlatformRegistry.registerItem(kind.itemName(),
                () -> new QuarryCardItem(kind, new Item.Properties().stacksTo(1)));
    }

    private static SccHolder<TierUpgradeItem> upgrade(String name, SccTier from, SccTier to) {
        return PlatformRegistry.registerItem(name,
                () -> new TierUpgradeItem(from, to, new Item.Properties()));
    }

    private static SccHolder<SccModuleItem> module(SccModuleItem.Kind kind) {
        return PlatformRegistry.registerItem(kind.id(),
                () -> new SccModuleItem(kind, new Item.Properties().stacksTo(16)));
    }

    private SccItems() { }

    public static void init() { }
}
