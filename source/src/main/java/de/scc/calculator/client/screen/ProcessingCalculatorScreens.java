package de.scc.calculator.client.screen;

import de.scc.calculator.network.CustomRecipeMenu;
import de.scc.calculator.network.ProcessingCalculatorRegistry;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.screens.MenuScreens;

/**
 * Client screen wiring for the calculator families.
 *
 * <p>Kept out of the shared client registry so the family stays self-contained:
 * the integration owner only calls {@link #register()} once during client init.</p>
 */
@Environment(EnvType.CLIENT)
public final class ProcessingCalculatorScreens {
    private ProcessingCalculatorScreens() { }

    public static void register() {
        MenuScreens.register(ProcessingCalculatorRegistry.PROCESSING_MENU.get(), ProcessingCalculatorScreen::new);
        MenuScreens.register(ProcessingCalculatorRegistry.TRANSFER_MENU.get(), TransferCalculatorScreen::new);
        MenuScreens.register(CustomRecipeMenu.TYPE.get(), CustomRecipeScreen::new);
    }
}
