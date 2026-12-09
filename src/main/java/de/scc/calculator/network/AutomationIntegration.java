package de.scc.calculator.network;

import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.Direction;

/**
 * Fabric capability registration for the physical automation machines.
 *
 * <p>Kept outside the core registry so optional families stay independent;
 * the mod initializer calls {@link #register()} once after the core registry.</p>
 */
public final class AutomationIntegration {
    private static boolean registered;

    private AutomationIntegration() { }

    public static synchronized void register() {
        if (registered) return;
        registered = true;

        var socketType = SccBlockEntities.SCC_ENERGIZING_SOCKET.get();
        PlatformCapabilities.registerEnergyStorage(socketType,
                (EnergizingSocketBlockEntity blockEntity, Direction side) ->
                        blockEntity.energyStorage());
        PlatformCapabilities.registerItemStorage(socketType,
                (EnergizingSocketBlockEntity blockEntity, Direction side) ->
                        blockEntity.automationStorage());

        var liftType = SccBlockEntities.SCC_GRAVITY_LIFT.get();
        PlatformCapabilities.registerEnergyStorage(liftType,
                (GravityLiftBlockEntity blockEntity, Direction side) ->
                        blockEntity.energyStorage());
    }
}
