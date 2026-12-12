package de.scc.calculator.network;

import de.scc.calculator.platform.PlatformCapabilities;
import net.minecraft.core.Direction;

/**
 * Fabric capability registration for the optional network-extension machines.
 *
 * <p>Kept outside {@link de.scc.calculator.registry.SccRegistry} so the core
 * registry stays independent of optional families; the mod initializer calls
 * {@link #register()} once after the core registry is published.</p>
 */
public final class NetworkExtrasIntegration {
    private static boolean registered;

    private NetworkExtrasIntegration() { }

    public static synchronized void register() {
        if (registered) return;
        registered = true;

        var interfaceType = de.scc.calculator.registry.SccBlockEntities.INTERFACE.get();
        PlatformCapabilities.registerItemStorage(interfaceType,
                (InterfaceBlockEntity blockEntity, Direction side) ->
                        blockEntity.itemTransferStorage(side));
        PlatformCapabilities.registerFluidStorage(interfaceType,
                (InterfaceBlockEntity blockEntity, Direction side) ->
                        blockEntity.fluidTransferStorage());

        var matterLinkType = de.scc.calculator.registry.SccBlockEntities.MATTER_LINK.get();
        PlatformCapabilities.registerItemStorage(matterLinkType,
                (MatterLinkBlockEntity blockEntity, Direction side) ->
                        blockEntity.outputStorage());
        PlatformCapabilities.registerFluidStorage(matterLinkType,
                (MatterLinkBlockEntity blockEntity, Direction side) ->
                        blockEntity.fluidHandler());

        var creativeStorageType = de.scc.calculator.registry.SccBlockEntities.CREATIVE_STORAGE.get();
        PlatformCapabilities.registerItemStorage(creativeStorageType,
                (CreativeStorageBlockEntity blockEntity, Direction side) ->
                        blockEntity.itemTransferStorage());
    }
}
