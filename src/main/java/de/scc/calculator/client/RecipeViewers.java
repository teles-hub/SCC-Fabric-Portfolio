package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.emi.EmiIntegration;
import de.scc.calculator.client.jei.JeiIntegration;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Recipe-viewer bridge, ported from SCC 1.6.5.
 *
 * <p>JEI and EMI are wired; each viewer call stays guarded by try/catch, so a
 * broken or absent viewer degrades to the other one exactly like the original.
 * REI indexes recipes through its own provider but is not used for interactive
 * lookups here (the original only bridged JEI and EMI).</p>
 */
public final class RecipeViewers {
    private static final Set<String> RECIPE_KEYS = Set.of("key.jei.showRecipe", "key.jei.showRecipe2", "key.emi.view_recipes");
    private static final Set<String> USES_KEYS = Set.of("key.jei.showUses", "key.jei.showUses2", "key.emi.view_uses");

    private RecipeViewers() {
    }

    public static boolean jei() {
        return FabricLoader.getInstance().isModLoaded("jei");
    }

    public static boolean emi() {
        return FabricLoader.getInstance().isModLoaded("emi");
    }

    public static boolean any() {
        return jei() || emi();
    }

    public static String name() {
        return !jei() && emi() ? "EMI" : "JEI";
    }

    public static boolean useJeiSource() {
        return SccConfig.get().useJei && jei();
    }

    public static boolean useEmiSource() {
        return SccConfig.get().useEmi && emi() && !useJeiSource();
    }

    public static boolean emiFallback() {
        return SccConfig.get().useEmi && emi();
    }

    public static ItemStack hoveredStack(@Nullable Screen screen) {
        if (jei()) {
            try {
                ItemStack stack = JeiIntegration.hoveredStack();
                if (!stack.isEmpty()) {
                    return stack;
                }
            } catch (Throwable ignored) {
            }
        }

        if (emi()) {
            try {
                return EmiIntegration.hoveredStack(screen);
            } catch (Throwable ignored) {
            }
        }

        return ItemStack.EMPTY;
    }

    public static String hoverReport() {
        if (jei()) {
            try {
                return JeiIntegration.hoverReport();
            } catch (Throwable error) {
                return "JEI: " + error;
            }
        }
        return emi() ? "EMI" : "no viewer";
    }

    public static boolean hasKeyboardFocus() {
        if (jei()) {
            try {
                if (JeiIntegration.hasKeyboardFocus()) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }

        if (emi()) {
            try {
                return EmiIntegration.hasKeyboardFocus();
            } catch (Throwable ignored) {
            }
        }

        return false;
    }

    public static boolean showInfo(ItemStack stack) {
        if (!jei()) {
            return false;
        }

        try {
            return JeiIntegration.showInfo(stack);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int viewerKey(int keyCode, int scanCode) {
        if (!any()) {
            return 0;
        }

        try {
            for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
                String name = mapping.getName();
                boolean recipe = RECIPE_KEYS.contains(name);
                if ((recipe || USES_KEYS.contains(name)) && mapping.matches(keyCode, scanCode)) {
                    return recipe ? 1 : 2;
                }
            }
        } catch (Throwable ignored) {
        }

        return 0;
    }

    public static boolean showRecipes(ItemStack stack, boolean uses) {
        if (emi()) {
            try {
                if (EmiIntegration.showRecipes(stack, uses)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }

        if (jei()) {
            try {
                return JeiIntegration.showRecipes(stack, uses);
            } catch (Throwable ignored) {
            }
        }

        return false;
    }

    public static boolean showMachineRecipes(ItemStack stack) {
        if (emi()) {
            try {
                if (EmiIntegration.showMachineRecipes(stack)) {
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }

        if (jei()) {
            try {
                return JeiIntegration.showMachineRecipes(stack);
            } catch (Throwable ignored) {
            }
        }

        return false;
    }

    public static void setFilterText(String text) {
        if (jei()) {
            try {
                JeiIntegration.setFilterText(text);
            } catch (Throwable ignored) {
            }
        }

        if (emi()) {
            try {
                EmiIntegration.setFilterText(text);
            } catch (Throwable ignored) {
            }
        }
    }
}
