package de.scc.calculator.client.jei;

import de.scc.calculator.client.JeiTransfer;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import mezz.jei.api.fabric.constants.FabricTypes;
import mezz.jei.api.fabric.ingredients.fluids.IJeiFluidIngredient;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IUniversalRecipeTransferHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Universal JEI transfer handler for the network terminal and the requester,
 * ported from SCC 1.6.5 {@code compat/jei/CustomRecipeTransferHandler}.
 *
 * <p>Fabric adaptation: the NeoForge fluid ingredient became JEI Fabric's
 * {@link IJeiFluidIngredient}, converted to the port's {@link SccFluidStack}.
 * {@code StockTransferError} ({@code compat/jei/StockTransferError.java:29-73})
 * is not part of the port because it needs the unported
 * {@code MissingIngredients}, so the stock-shortage overlay is not drawn
 * before the transfer; the recipe is still offered when JEI performs it.</p>
 */
final class SccUniversalTransferHandler<C extends AbstractContainerMenu>
        implements IUniversalRecipeTransferHandler<C> {
    private final Class<C> menuClass;
    private final Supplier<MenuType<C>> menuType;

    SccUniversalTransferHandler(Class<C> menuClass, Supplier<MenuType<C>> menuType) {
        this.menuClass = menuClass;
        this.menuType = menuType;
    }

    @Override
    public Class<? extends C> getContainerClass() {
        return this.menuClass;
    }

    @Override
    public Optional<MenuType<C>> getMenuType() {
        return Optional.of(this.menuType.get());
    }

    @Nullable
    @Override
    public IRecipeTransferError transferRecipe(
            C menu,
            Object recipe,
            IRecipeSlotsView recipeSlots,
            Player player,
            boolean maxTransfer,
            boolean doTransfer) {
        if (!doTransfer) {
            return null;
        }

        List<ItemStack> outputs = new ArrayList<>();
        List<ItemStack> outputSubstances = new ArrayList<>();
        List<ItemStack> inputs = new ArrayList<>();
        List<SccFluidStack> fluids = new ArrayList<>();

        for (IRecipeSlotView slot : recipeSlots.getSlotViews()) {
            RecipeIngredientRole role = slot.getRole();
            if (role != RecipeIngredientRole.INPUT && role != RecipeIngredientRole.OUTPUT) {
                continue;
            }

            Optional<ItemStack> displayed = slot.getDisplayedItemStack();
            if (displayed.isPresent() && !displayed.get().isEmpty()) {
                (role == RecipeIngredientRole.OUTPUT ? outputs : inputs).add(displayed.get().copy());
                continue;
            }

            Optional<IJeiFluidIngredient> fluid = slot.getDisplayedIngredient(FabricTypes.FLUID_STACK);
            if (role == RecipeIngredientRole.OUTPUT) {
                if (fluid.isPresent()) {
                    ItemStack substance = JeiTransfer.substanceOf(fluidOf(fluid.get()));
                    if (!substance.isEmpty()) {
                        outputSubstances.add(substance);
                    }
                }
            } else if (fluid.isPresent()) {
                fluids.add(fluidOf(fluid.get()));
            } else {
                inputs.add(ItemStack.EMPTY);
            }
        }

        outputs.addAll(outputSubstances);
        JeiTransfer.offer(new JeiTransfer.Recipe(
                menu.containerId, outputs, inputs, fluids, Screen.hasShiftDown()));
        return null;
    }

    private static SccFluidStack fluidOf(IJeiFluidIngredient ingredient) {
        return SccFluidStack.fromVariant(ingredient.getFluidVariant(), ingredient.getAmount());
    }
}
