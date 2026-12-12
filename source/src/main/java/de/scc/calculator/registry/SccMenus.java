package de.scc.calculator.registry;

import de.scc.calculator.network.RestockMenu;
import de.scc.calculator.network.SccGreatCrafterMenu;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.StarQuarryMenu;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccStorageConnectorMenu;
import de.scc.calculator.network.SccRedstoneEmitterMenu;
import de.scc.calculator.network.SccRequesterMenu;
import de.scc.calculator.network.SccAntennaMenu;
import de.scc.calculator.network.SccTransmitterMenu;
import de.scc.calculator.network.InterfaceMenu;
import de.scc.calculator.network.SecurityTerminalMenu;
import de.scc.calculator.network.ConstructorMenu;
import de.scc.calculator.network.DestructorMenu;
import de.scc.calculator.network.ItemCollectorMenu;
import de.scc.calculator.network.EnergizingSocketMenu;
import de.scc.calculator.network.StellarDistributorMenu;
import de.scc.calculator.network.TerminalMenuOpenData;
import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.MenuType;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;

/** Mensagens e menus reais do SCC, inclusive terminais remotos e antena. */
public final class SccMenus {
    public static final SccHolder<ExtendedScreenHandlerType<SccTerminalMenu, TerminalMenuOpenData>> TERMINAL =
            PlatformRegistry.registerExtendedMenu("terminal", SccTerminalMenu::new, TerminalMenuOpenData.STREAM_CODEC);
    public static final SccHolder<ExtendedScreenHandlerType<SccCraftingTerminalMenu, TerminalMenuOpenData>> CRAFTING_TERMINAL =
            PlatformRegistry.registerExtendedMenu("crafting_terminal", SccCraftingTerminalMenu::new, TerminalMenuOpenData.STREAM_CODEC);
    public static final SccHolder<ExtendedScreenHandlerType<StarQuarryMenu, BlockPos>> QUARRY =
            PlatformRegistry.registerBlockMenu("star_quarry", StarQuarryMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SccGreatCrafterMenu, BlockPos>> GREAT_CRAFTER =
            PlatformRegistry.registerBlockMenu("great_crafter", SccGreatCrafterMenu::new);

    public static final SccHolder<ExtendedScreenHandlerType<SccRedstoneEmitterMenu, BlockPos>> REDSTONE_EMITTER =
            PlatformRegistry.registerBlockMenu("redstone_emitter", SccRedstoneEmitterMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SccStorageConnectorMenu, BlockPos>> STORAGE_CONNECTOR =
            PlatformRegistry.registerBlockMenu("storage_connector", SccStorageConnectorMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SccAntennaMenu, BlockPos>> ANTENNA =
            PlatformRegistry.registerBlockMenu("network_antenna", SccAntennaMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SccTransmitterMenu, BlockPos>> TRANSMITTER =
            PlatformRegistry.registerBlockMenu("wireless_transmitter", SccTransmitterMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SccRequesterMenu, BlockPos>> REQUESTER =
            PlatformRegistry.registerBlockMenu("requester", SccRequesterMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<InterfaceMenu, BlockPos>> INTERFACE =
            PlatformRegistry.registerBlockMenu("interface", InterfaceMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<SecurityTerminalMenu, BlockPos>> SECURITY_TERMINAL =
            PlatformRegistry.registerBlockMenu("security_terminal", SecurityTerminalMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<ConstructorMenu, BlockPos>> CONSTRUCTOR =
            PlatformRegistry.registerBlockMenu("constructor", ConstructorMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<DestructorMenu, BlockPos>> DESTRUCTOR =
            PlatformRegistry.registerBlockMenu("destructor", DestructorMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<ItemCollectorMenu, BlockPos>> ITEM_COLLECTOR =
            PlatformRegistry.registerBlockMenu("item_collector", ItemCollectorMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<EnergizingSocketMenu, BlockPos>> ENERGIZING_SOCKET =
            PlatformRegistry.registerBlockMenu("energizing_socket", EnergizingSocketMenu::new);
    public static final SccHolder<ExtendedScreenHandlerType<StellarDistributorMenu, BlockPos>> STELLAR_DISTRIBUTOR =
            PlatformRegistry.registerBlockMenu("stellar_distributor", StellarDistributorMenu::new);

    /** Portable wireless terminal restock editor (no extra open data). */
    public static final SccHolder<MenuType<RestockMenu>> RESTOCK =
            PlatformRegistry.registerSimpleMenu("restock", RestockMenu::new);

    private SccMenus() { }

    public static void init() { }
}
