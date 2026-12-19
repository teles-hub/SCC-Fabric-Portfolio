package de.scc.calculator.client.emi;

import de.scc.calculator.calc.RecipeSource;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.client.screen.ViewerRects;
import dev.emi.emi.api.EmiApi;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.recipe.EmiRecipeManager;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * EMI runtime bridge, ported from SCC 1.7.1 {@code compat.emi.EmiIntegration}.
 *
 * <p>Fabric adaptation: the original's window test used
 * {@code ViewerRects.terminalBounds} for terminals and
 * {@code getGuiLeft()}/{@code getGuiTop}/{@code getXSize()}/{@code getYSize()} for any
 * other container screen. {@code ViewerRects.terminalBounds} is ported and used
 * for terminals; this 1.21.1 mapping set exposes the other container bounds only
 * as protected fields, so other screens return false like the original when no
 * bounds are available. Every EMI call keeps the original's {@code Throwable}
 * guards.</p>
 */
public final class EmiIntegration {
    private EmiIntegration() {
    }

    public static boolean isReady() {
        if (!EmiProbe.isPresent()) {
            return false;
        }
        try {
            Class<?> reloadManager = Class.forName("dev.emi.emi.runtime.EmiReloadManager");
            if (reloadManager.getMethod("isLoaded").invoke(null) instanceof Boolean loaded) {
                return loaded;
            }
        } catch (Throwable ignored) {
        }

        try {
            return !EmiApi.getRecipeManager().getRecipes().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    public static RecipeSource createSource() {
        try {
            return isReady() ? new EmiRecipeSource() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static ItemStack hoveredStack(@Nullable Screen screen) {
        try {
            Minecraft client = Minecraft.getInstance();
            double scale = (double) client.getWindow().getGuiScaledWidth() / client.getWindow().getScreenWidth();
            int mouseX = (int) (client.mouseHandler.xpos() * scale);
            int mouseY = (int) (client.mouseHandler.ypos() * scale);
            if (insideWindow(screen, mouseX, mouseY)) {
                return ItemStack.EMPTY;
            }

            EmiStackInteraction hovered = EmiApi.getHoveredStack(mouseX, mouseY, false);
            return hovered != null && !hovered.isEmpty() ? Api.firstItem(hovered.getStack()) : ItemStack.EMPTY;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static boolean insideWindow(@Nullable Screen screen, int mouseX, int mouseY) {
        // The original used ViewerRects.terminalBounds for the terminal and the
        // container's getGuiLeft/getGuiTop/getXSize/getYSize for any other screen.
        // Those bounds are only protected fields in this 1.21.1 mapping set, so
        // non-terminal container screens have no public bounds to report.
        if (screen instanceof SccNetworkTerminalScreen<?> terminal) {
            Rect2i bounds = ViewerRects.terminalBounds(terminal);
            if (bounds != null) {
                return bounds.contains(mouseX, mouseY);
            }
        }

        return false;
    }

    public static boolean hasKeyboardFocus() {
        try {
            return EmiApi.isSearchFocused();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean showRecipes(ItemStack stack, boolean uses) {
        if (stack != null && !stack.isEmpty()) {
            try {
                EmiStack emiStack = EmiStack.of(stack);
                if (uses) {
                    EmiApi.displayUses(emiStack);
                } else {
                    EmiApi.displayRecipes(emiStack);
                }

                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        return false;
    }

    public static boolean showMachineRecipes(ItemStack stack) {
        if (stack != null && !stack.isEmpty()) {
            try {
                EmiStack emiStack = EmiStack.of(stack);
                EmiRecipeManager manager = EmiApi.getRecipeManager();
                EmiRecipeCategory category = null;
                int matches = 0;

                for (EmiRecipeCategory candidate : manager.getCategories()) {
                    for (EmiIngredient workstation : manager.getWorkstations(candidate)) {
                        boolean equal = false;
                        for (EmiStack other : workstation.getEmiStacks()) {
                            if (other.isEqual(emiStack)) {
                                equal = true;
                                break;
                            }
                        }
                        if (equal) {
                            category = candidate;
                            matches++;
                            break;
                        }
                    }
                }

                if (matches == 1) {
                    EmiApi.displayRecipeCategory(category);
                } else {
                    EmiApi.displayUses(emiStack);
                }

                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        return false;
    }

    public static void setFilterText(String text) {
        try {
            EmiApi.setSearchText(text == null ? "" : text);
        } catch (Throwable ignored) {
        }
    }

    public static String searchText() {
        try {
            return EmiApi.getSearchText();
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * EMI-typed helpers. Kept in a nested class so no method descriptor of
     * {@link EmiIntegration} mentions an EMI type: this class is only loaded
     * when a call actually reaches it, i.e. when EMI is present.
     */
    static final class Api {
        private Api() {
        }

        static ItemStack firstItem(@Nullable EmiIngredient ingredient) {
            if (ingredient == null) {
                return ItemStack.EMPTY;
            }

            for (EmiStack stack : ingredient.getEmiStacks()) {
                if (stack != null && !stack.isEmpty() && stack.getKey() instanceof Item) {
                    ItemStack item = stack.getItemStack();
                    if (!item.isEmpty()) {
                        return item;
                    }
                }
            }

            return ItemStack.EMPTY;
        }
    }
}
