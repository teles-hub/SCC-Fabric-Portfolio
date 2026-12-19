package de.scc.calculator.client.rei;

import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.client.screen.SccContainerScreen;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import dev.architectury.event.CompoundEventResult;
import me.shedaniel.rei.api.client.plugins.REIClientPlugin;
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry;
import me.shedaniel.rei.api.client.registry.entry.CollapsibleEntryRegistry;
import me.shedaniel.rei.api.client.registry.screen.ScreenRegistry;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandlerRegistry;
import me.shedaniel.rei.api.common.entry.EntryStack;
import me.shedaniel.rei.api.common.plugins.PluginManager;
import me.shedaniel.rei.api.common.registry.ReloadStage;
import me.shedaniel.rei.api.common.util.EntryStacks;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.resources.ResourceLocation;

/**
 * Optional REI bridge entrypoint.
 *
 * <p>REI is the recipe viewer shipped by Cobbleverse 1.8.x. The provider is
 * registered only when REI loads this entrypoint; SCC keeps no runtime
 * dependency on REI for players that do not install it.</p>
 */
public final class SccReiClientPlugin implements REIClientPlugin {
    private static final SccReiRecipeProvider PROVIDER = new SccReiRecipeProvider();
    private static boolean tickHookRegistered;
    private static volatile boolean refreshPending = true;

    public SccReiClientPlugin() {
        SccRecipeProviders.register(
                ResourceLocation.fromNamespaceAndPath("scc", "rei_recipes"), PROVIDER);
        if (!tickHookRegistered) {
            tickHookRegistered = true;
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (client == null || client.level == null || !refreshPending) return;
                if (PROVIDER.displayCount() <= 0) return;
                refreshPending = false;
                SccRecipeProviders.changed();
            });
        }
    }

    @Override
    public void registerDisplays(DisplayRegistry registry) {
        PROVIDER.markReloaded();
        refreshPending = true;
    }

    @Override
    public void registerScreens(ScreenRegistry registry) {
        // Extra SCC panel areas must not be covered by REI's overlay (JEI equivalent: SccGuiAreas).
        registry.exclusionZones().register(SccContainerScreen.class, new SccReiGuiAreas());
        // Terminal panel bounds (JEI equivalent: SccScreenBounds).
        registry.registerDecider(new SccReiScreenBounds());
        // Ghost-slot drag targets (JEI equivalent: SccGhostSlots).
        registry.registerDraggableStackVisitor(new SccReiGhostSlots());

        // The terminal storage grid is virtual (drawn from a snapshot, not backed by
        // slots), so the default focused-slot provider cannot see the hovered stack.
        // Priority 0 beats REI's default -10 provider; pass() keeps every other screen intact.
        registry.registerFocusedStack((screen, mouse) -> {
            if (!(screen instanceof SccNetworkTerminalScreen<?> terminal)) {
                return CompoundEventResult.pass();
            }
            TerminalSnapshotPayload.Entry entry = terminal.storageEntryAt(mouse.x, mouse.y);
            if (entry == null || entry.display().isEmpty()) {
                return CompoundEventResult.pass();
            }
            return CompoundEventResult.<EntryStack<?>>interruptTrue(EntryStacks.of(entry.display()));
        });
    }

    @Override
    public void registerTransferHandlers(TransferHandlerRegistry registry) {
        registry.register(new SccReiTransferHandler());
    }

    @Override
    public void registerCollapsibleEntries(CollapsibleEntryRegistry registry) {
        ReiIntegration.registerCollapsibleEntries(registry);
    }

    @Override
    public void postStage(PluginManager<REIClientPlugin> manager, ReloadStage stage) {
        if (stage == ReloadStage.END) {
            PROVIDER.markReloaded();
            refreshPending = true;
        }
    }
}
