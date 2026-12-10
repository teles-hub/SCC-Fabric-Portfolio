package de.scc.calculator.client.jei;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.client.jei.JeiIntegration;
import de.scc.calculator.client.screen.BreakingCalculatorScreen;
import de.scc.calculator.client.screen.CalculatorControllerScreen;
import de.scc.calculator.client.screen.ConstructorScreen;
import de.scc.calculator.client.screen.CustomRecipeScreen;
import de.scc.calculator.client.screen.DestructorScreen;
import de.scc.calculator.client.screen.InterfaceScreen;
import de.scc.calculator.client.screen.ItemCollectorScreen;
import de.scc.calculator.client.screen.ProcessingCalculatorScreen;
import de.scc.calculator.client.screen.RestockScreen;
import de.scc.calculator.client.screen.SccCraftingTerminalScreen;
import de.scc.calculator.client.screen.SccRedstoneEmitterScreen;
import de.scc.calculator.client.screen.SccRequesterScreen;
import de.scc.calculator.client.screen.SccStorageConnectorScreen;
import de.scc.calculator.client.screen.SccTerminalScreen;
import de.scc.calculator.client.screen.StarQuarryScreen;
import de.scc.calculator.client.screen.TransferCalculatorScreen;
import de.scc.calculator.network.SccRequesterMenu;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.registry.SccMenus;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.constants.RecipeTypes;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.resources.ResourceLocation;

/**
 * Optional JEI bridge. This class is only loaded by JEI when JEI is installed;
 * the SCC common/runtime path has no hard dependency on JEI.
 */
@JeiPlugin
public final class SccJeiPlugin implements IModPlugin {
    private static final SccJeiRecipeProvider PROVIDER = new SccJeiRecipeProvider();

    public SccJeiPlugin() {
        SccRecipeProviders.register(ResourceLocation.fromNamespaceAndPath("scc", "jei_recipes"), PROVIDER);
    }

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("scc", "jei_plugin");
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        try {
            registration.addRecipeTransferHandler(
                    new SccCraftingTerminalTransferHandler(), RecipeTypes.CRAFTING);
            registration.addUniversalRecipeTransferHandler(new SccUniversalTransferHandler<>(
                    SccTerminalMenu.class, SccMenus.TERMINAL::get));
            registration.addUniversalRecipeTransferHandler(new SccUniversalTransferHandler<>(
                    SccRequesterMenu.class, SccMenus.REQUESTER::get));
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] JEI transfer handlers could not be registered.", error);
        }
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        // Ported from the original SccJeiPlugin.registerGuiHandlers.
        try {
            registration.addGenericGuiContainerHandler(AbstractContainerScreen.class,
                    new SccGuiAreas(registration.getJeiHelpers().getIngredientManager()));
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] JEI areas could not be registered.", error);
        }

        try {
            registration.addGuiScreenHandler(SccTerminalScreen.class, new SccScreenBounds<>());
            registration.addGuiScreenHandler(SccCraftingTerminalScreen.class, new SccScreenBounds<>());
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] JEI window bounds could not be registered.", error);
        }

        try {
            registration.addGhostIngredientHandler(SccStorageConnectorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(ItemCollectorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(BreakingCalculatorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(TransferCalculatorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(ProcessingCalculatorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(CustomRecipeScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(InterfaceScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(ConstructorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(DestructorScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(SccRequesterScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(RestockScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(SccRedstoneEmitterScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(CalculatorControllerScreen.class, new SccGhostSlots<>());
            registration.addGhostIngredientHandler(StarQuarryScreen.class, new SccGhostSlots<>());
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] JEI ghost slots could not be registered.", error);
        }
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        PROVIDER.setRuntime(runtime);
        JeiIntegration.setRuntime(runtime);
        SccRecipeProviders.changed();
    }

    @Override
    public void onRuntimeUnavailable() {
        PROVIDER.setRuntime(null);
        JeiIntegration.setRuntime(null);
        SccRecipeProviders.changed();
    }
}
