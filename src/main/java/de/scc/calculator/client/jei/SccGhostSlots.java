package de.scc.calculator.client.jei;

import de.scc.calculator.client.screen.ViewerAreas;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.fabric.constants.FabricTypes;
import mezz.jei.api.fabric.ingredients.fluids.IJeiFluidIngredient;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler.Target;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

/**
 * Ghost-slot targets for JEI drag and drop, ported from SCC 1.6.5
 * {@code compat/jei/SccGhostSlots}.
 *
 * <p>Fabric adaptations: NeoForge's {@code FluidStack} ingredient became JEI
 * Fabric's {@link IJeiFluidIngredient}, converted to the port's
 * {@link SccFluidStack}. The chemical branch is omitted because
 * {@code MekChemicals} is not part of the Fabric port; the original consults it
 * at {@code SccGhostSlots.java:20}, so chemical ingredients simply produce no
 * target here instead of a stub.</p>
 */
public class SccGhostSlots<T extends AbstractContainerScreen<?>> implements IGhostIngredientHandler<T> {
    @Override
    public <I> List<Target<I>> getTargetsTyped(T screen, ITypedIngredient<I> ingredient, boolean doCreate) {
        final ItemStack item = ingredient.getItemStack().orElse(ItemStack.EMPTY);
        final SccFluidStack fluid = item.isEmpty()
                ? ingredient.getIngredient(FabricTypes.FLUID_STACK).map(SccGhostSlots::fluidOf).orElse(SccFluidStack.EMPTY)
                : SccFluidStack.EMPTY;
        if (item.isEmpty() && fluid.isEmpty()) {
            return List.of();
        }

        if (screen instanceof ViewerAreas.Ghost ghost) {
            List<ViewerAreas.GhostSlot> slots;
            try {
                slots = ghost.sccGhostSlots();
            } catch (Throwable error) {
                return List.of();
            }

            if (slots != null && !slots.isEmpty()) {
                ArrayList<Target<I>> targets = new ArrayList<>(slots.size());
                ArrayList<Rect2i> areas = new ArrayList<>(slots.size());

                for (final ViewerAreas.GhostSlot slot : slots) {
                    if ((item.isEmpty() || slot.accept() != null)
                            && (fluid.isEmpty() || slot.acceptFluid() != null)) {
                        areas.add(slot.area());
                        targets.add(new Target<I>() {
                            @Override
                            public Rect2i getArea() {
                                return slot.area();
                            }

                            @Override
                            public void accept(I value) {
                                try {
                                    if (!item.isEmpty()) {
                                        slot.accept().accept(item);
                                    } else if (!fluid.isEmpty()) {
                                        slot.acceptFluid().accept(fluid.copy());
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        });
                    }
                }

                if (doCreate) {
                    ViewerAreas.dragTargets = List.copyOf(areas);
                    ViewerAreas.dragScreen = screen;
                }

                return targets;
            }
        }

        return List.of();
    }

    private static SccFluidStack fluidOf(IJeiFluidIngredient ingredient) {
        return SccFluidStack.fromVariant(ingredient.getFluidVariant(), ingredient.getAmount());
    }

    @Override
    public boolean shouldHighlightTargets() {
        return false;
    }

    @Override
    public void onComplete() {
        ViewerAreas.dragTargets = List.of();
        ViewerAreas.dragScreen = null;
    }
}
