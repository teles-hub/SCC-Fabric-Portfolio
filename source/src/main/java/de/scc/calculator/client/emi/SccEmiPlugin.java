package de.scc.calculator.client.emi;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.api.SccRecipeProviders;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.JeiTransfer;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.client.screen.SccNetworkTerminalScreen;
import de.scc.calculator.client.screen.TerminalIngredients;
import de.scc.calculator.client.screen.ViewerAreas;
import de.scc.calculator.client.screen.ViewerRects;
import de.scc.calculator.network.LegacyCalculators;
import de.scc.calculator.network.SccCalculationCrafterBlock;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccRequesterMenu;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.payload.CraftingGridTransferPayload;
import de.scc.calculator.platform.registry.SccHolder;
import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.registry.SccItems;
import de.scc.calculator.registry.SccMenus;
import de.scc.calculator.registry.SccNetworkBlocks;
import dev.emi.emi.api.EmiDragDropHandler;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.recipe.EmiPlayerInventory;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.VanillaEmiRecipeCategories;
import dev.emi.emi.api.recipe.handler.EmiCraftContext;
import dev.emi.emi.api.recipe.handler.EmiRecipeHandler;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.stack.EmiStackInteraction;
import dev.emi.emi.api.widget.Bounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * EMI plugin, ported from SCC 1.7.1 {@code compat.emi.SccEmiPlugin}.
 *
 * <p>Registered through the {@code emi} entrypoint of {@code fabric.mod.json}
 * (the {@code @EmiEntrypoint} annotation is a Forge-only marker and is omitted).
 * It also registers {@link EmiRecipeSource} as an SCC recipe provider.</p>
 *
 * <p><b>Degradações documentadas</b></p>
 * <ul>
 *    <li>Star forging EMI category ({@code StarForgingEmi}): the port has no
 *    star subsystem ({@code StarForgingRecipe}/ {@code SccRegistry.STAR_FORGE}),
 *    as already documented by {@code GuideRecipes}.</li>
 *    <li>Info pages ({@code SccInfoPages}) are not in the port, and the
 *    {@code STAR_MATTER}/{@code STAR_FORGE}/{@code SKY_HARVESTER} items they
 *    describe do not exist.</li>
 *    <li>{@code SccRegistry.isRetired}/ {@code isSoulStorageItem},
 *    {@code IfSouls} and {@code MagicMods} are not in the port, so EMI only
 *    hides the substance placeholder and legacy calculators.</li>
 *    <li>{@code MissingIngredients} is not in the port, so the recipe tinting
 *    decorator is not registered.</li>
 *    <li>{@code CraftingGridFill} is not in the port. For the crafting terminal
 *    the transfer handler sends the recipe id plus the nine grid keys through
 *    {@link PlatformNetworkClient#transferCraftingRecipe}, the same server-side
 *    validated path used by the JEI/REI transfer handlers. The terminal and the
 *    requester offer the viewed recipe to {@link JeiTransfer}, like the
 *    original; the custom recipe and restock menus are outside this port
 *    scope.</li>
 *    <li>{@code MekChemicals} has no port subsystem, so ghost drops only
 *    accept items and fluids.</li>
 * </ul>
 */
public final class SccEmiPlugin implements EmiPlugin {
    private static final EmiRecipeSource SOURCE = new EmiRecipeSource();
    private static final int TARGET = 1430306912;

    public SccEmiPlugin() {
        SccRecipeProviders.register(ResourceLocation.fromNamespaceAndPath("scc", "emi_recipes"), SOURCE);
    }

    @Override
    public void register(EmiRegistry registry) {
        try {
            registry.addWorkstation(VanillaEmiRecipeCategories.CRAFTING, EmiStack.of(SccNetworkBlocks.CRAFTING_TERMINAL.get()));
            registry.addWorkstation(VanillaEmiRecipeCategories.CRAFTING, EmiStack.of(SccNetworkBlocks.WALL_CRAFTING_TERMINAL.get()));
            registry.addWorkstation(VanillaEmiRecipeCategories.CRAFTING, EmiStack.of(SccItems.WIRELESS_CRAFTING_TERMINAL.get()));

            for (SccHolder<SccCalculationCrafterBlock> crafter : SccNetworkBlocks.crafterBlocks()) {
                registry.addWorkstation(VanillaEmiRecipeCategories.CRAFTING, EmiStack.of(crafter.get()));
            }
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI workstations could not be registered.", error);
        }

        try {
            registry.addGenericExclusionArea(SccEmiPlugin::exclusions);
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI exclusion areas could not be registered.", error);
        }

        try {
            registry.removeEmiStacks(stack -> stack.getItemStack().getItem() == SccItems.SUBSTANCE.get());
            registry.removeEmiStacks(stack -> LegacyCalculators.isLegacyItem(stack.getItemStack().getItem()));
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI could not hide the substance placeholder.", error);
        }

        try {
            registry.addGenericDragDropHandler(new GhostDrop());
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI drag and drop could not be registered.", error);
        }

        try {
            registry.addGenericStackProvider(SccEmiPlugin::stackAt);
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI stack provider could not be registered.", error);
        }

        try {
            registry.addRecipeHandler(SccMenus.CRAFTING_TERMINAL.get(), new Offer<>());
        } catch (Throwable error) {
            SuperCoolCalculator.LOGGER.warn("[SCC] EMI recipe handlers could not be registered.", error);
        }

        SuperCoolCalculator.LOGGER.info("[SCC] EMI integration active.");
    }

    private static void exclusions(Screen screen, Consumer<Bounds> consumer) {
        try {
            if (screen instanceof SccNetworkTerminalScreen<?> terminal) {
                Rect2i bounds = ViewerRects.terminalBounds(terminal);
                if (bounds != null) {
                    consumer.accept(bounds(bounds));
                }
            }

            if (screen instanceof AbstractContainerScreen<?> container && screen instanceof ViewerAreas.Extra extra) {
                for (Rect2i area : ViewerRects.toScreen(container, extra.sccExtraAreas())) {
                    consumer.accept(bounds(area));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Bounds bounds(Rect2i rect) {
        return new Bounds(rect.getX(), rect.getY(), rect.getWidth(), rect.getHeight());
    }

    private static EmiStackInteraction stackAt(Screen screen, int mouseX, int mouseY) {
        try {
            if (screen instanceof AbstractContainerScreen<?> container) {
                ViewerAreas.Spot spot = TerminalIngredients.at(container, mouseX, mouseY);
                if (spot != null && !spot.stack().isEmpty()) {
                    return new EmiStackInteraction(EmiStack.of(spot.stack()), null, false);
                }
            }
        } catch (Throwable ignored) {
        }

        return EmiStackInteraction.EMPTY;
    }

    private static SccFluidStack fluidOf(@Nullable EmiIngredient ingredient) {
        if (ingredient == null) {
            return SccFluidStack.EMPTY;
        }

        for (EmiStack stack : ingredient.getEmiStacks()) {
            if (stack != null && !stack.isEmpty() && stack.getKey() instanceof Fluid fluid) {
                long amount = stack.getAmount() > 0L ? stack.getAmount() : 1000L;
                if (!(ingredient instanceof EmiStack) && ingredient.getAmount() > amount) {
                    amount = ingredient.getAmount();
                }

                return new SccFluidStack(fluid, (int) Math.max(1L, Math.min(Integer.MAX_VALUE, amount)));
            }
        }

        return SccFluidStack.EMPTY;
    }

    private static final class GhostDrop implements EmiDragDropHandler<Screen> {
        @Override
        public boolean dropStack(Screen screen, EmiIngredient ingredient, int mouseX, int mouseY) {
            List<ViewerAreas.GhostSlot> slots = slotsOf(screen);
            if (slots.isEmpty()) {
                return false;
            }

            ItemStack item = EmiIntegration.Api.firstItem(ingredient);
            SccFluidStack fluid = item.isEmpty() ? fluidOf(ingredient) : SccFluidStack.EMPTY;
            if (item.isEmpty() && fluid.isEmpty()) {
                return false;
            }

            for (ViewerAreas.GhostSlot slot : slots) {
                if (slot.area().contains(mouseX, mouseY)) {
                    try {
                        if (!item.isEmpty() && slot.accept() != null) {
                            slot.accept().accept(item.copyWithCount(1));
                            return true;
                        }

                        if (!fluid.isEmpty() && slot.acceptFluid() != null) {
                            slot.acceptFluid().accept(fluid.copy());
                            return true;
                        }
                    } catch (Throwable ignored) {
                        return false;
                    }
                }
            }

            return false;
        }

        @Override
        public void render(Screen screen, EmiIngredient dragged, GuiGraphics graphics,
                           int mouseX, int mouseY, float delta) {
            List<ViewerAreas.GhostSlot> slots = slotsOf(screen);
            if (!slots.isEmpty()) {
                boolean item = !EmiIntegration.Api.firstItem(dragged).isEmpty();
                boolean fluid = !item && !fluidOf(dragged).isEmpty();

                for (ViewerAreas.GhostSlot slot : slots) {
                    if ((!item || slot.accept() != null)
                            && (!fluid || slot.acceptFluid() != null)
                            && (item || fluid)) {
                        Rect2i area = slot.area();
                        graphics.fill(area.getX(), area.getY(),
                                area.getX() + area.getWidth(), area.getY() + area.getHeight(), TARGET);
                    }
                }
            }
        }

        private static List<ViewerAreas.GhostSlot> slotsOf(Screen screen) {
            if (screen instanceof ViewerAreas.Ghost ghost) {
                try {
                    List<ViewerAreas.GhostSlot> slots = ghost.sccGhostSlots();
                    return slots == null ? List.of() : slots;
                } catch (Throwable ignored) {
                    return List.of();
                }
            }

            return List.of();
        }
    }

    private static final class Offer<T extends AbstractContainerMenu> implements EmiRecipeHandler<T> {
        @Override
        public EmiPlayerInventory getInventory(AbstractContainerScreen<T> screen) {
            return new EmiPlayerInventory(List.of());
        }

        @Override
        public boolean supportsRecipe(EmiRecipe recipe) {
            return recipe != null;
        }

        @Override
        public boolean canCraft(EmiRecipe recipe, EmiCraftContext<T> context) {
            try {
                if (recipe == null) {
                    return false;
                }

                AbstractContainerMenu menu = context.getScreenHandler();
                if (menu instanceof SccCraftingTerminalMenu) {
                    return VanillaEmiRecipeCategories.CRAFTING.equals(recipe.getCategory());
                }
                return menu instanceof SccTerminalMenu || menu instanceof SccRequesterMenu;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean craft(EmiRecipe recipe, EmiCraftContext<T> context) {
            try {
                AbstractContainerMenu menu = context.getScreenHandler();
                if (menu instanceof SccCraftingTerminalMenu craftingMenu
                        && VanillaEmiRecipeCategories.CRAFTING.equals(recipe.getCategory())) {
                    RecipeHolder<?> holder = recipe.getBackingRecipe();
                    if (holder == null || !(holder.value() instanceof CraftingRecipe crafting)) {
                        return false;
                    }

                    List<String> pattern = patternFor(crafting);
                    if (pattern == null) {
                        return false;
                    }

                    String recipeId = holder.id().toString();
                    if (recipeId.isBlank() || recipeId.length() > CraftingGridTransferPayload.MAX_RECIPE_ID_LENGTH) {
                        return false;
                    }
                    for (String key : pattern) {
                        if (key != null && key.length() > CraftingGridTransferPayload.MAX_STACK_KEY_LENGTH) {
                            return false;
                        }
                    }

                    PlatformNetworkClient.transferCraftingRecipe(
                            craftingMenu.pos(), craftingMenu.containerId, recipeId, pattern);
                } else if (menu instanceof SccTerminalMenu || menu instanceof SccRequesterMenu) {
                    offer(menu, recipe);
                } else {
                    return false;
                }

                Minecraft.getInstance().setScreen(context.getScreen());
                return true;
            } catch (Throwable error) {
                SuperCoolCalculator.LOGGER.warn("[SCC] EMI transfer failed.", error);
                return false;
            }
        }

        private static void offer(AbstractContainerMenu menu, EmiRecipe recipe) {
            List<ItemStack> outputs = new ArrayList<>();
            for (EmiStack stack : recipe.getOutputs()) {
                if (stack != null && !stack.isEmpty() && stack.getKey() instanceof Item) {
                    ItemStack item = stack.getItemStack().copy();
                    if (stack.getAmount() > 0L) {
                        item.setCount((int) Math.min(item.getMaxStackSize(), stack.getAmount()));
                    }
                    outputs.add(item);
                }
            }

            for (EmiStack stack : recipe.getOutputs()) {
                if (stack != null && !stack.isEmpty() && !(stack.getKey() instanceof Item)) {
                    ItemStack substance = JeiTransfer.substanceOf(fluidOf(stack));
                    if (!substance.isEmpty()) {
                        outputs.add(substance);
                    }
                }
            }

            List<ItemStack> inputs = new ArrayList<>();
            List<SccFluidStack> fluids = new ArrayList<>();
            for (EmiIngredient ingredient : recipe.getInputs()) {
                ItemStack item = EmiIntegration.Api.firstItem(ingredient);
                if (!item.isEmpty()) {
                    inputs.add(item.copyWithCount(
                            (int) Math.max(1L, Math.min(item.getMaxStackSize(), ingredient.getAmount()))));
                } else {
                    SccFluidStack fluid = fluidOf(ingredient);
                    if (!fluid.isEmpty()) {
                        fluids.add(fluid);
                    } else if (ingredient == null || ingredient.isEmpty()) {
                        inputs.add(ItemStack.EMPTY);
                    }
                }
            }

            JeiTransfer.offer(new JeiTransfer.Recipe(
                    menu.containerId, outputs, inputs, fluids, Screen.hasShiftDown()));
        }

        @Nullable
        private static List<String> patternFor(CraftingRecipe recipe) {
            List<Ingredient> ingredients = recipe.getIngredients();
            if (ingredients == null || ingredients.isEmpty() || ingredients.size() > 9) {
                return null;
            }

            int width = 0;
            int height = 0;
            if (recipe instanceof ShapedRecipe shaped) {
                width = shaped.getWidth();
                height = shaped.getHeight();
            } else {
                ShapedRecipePattern shapedPattern = RecipeUtil.shapedPattern(recipe);
                if (shapedPattern != null) {
                    width = shapedPattern.width();
                    height = shapedPattern.height();
                }
            }

            boolean placed = width > 0 && height > 0 && width <= 3 && height <= 3
                    && ingredients.size() == width * height;
            List<String> pattern = new ArrayList<>(Collections.nCopies(9, ""));

            for (int index = 0; index < ingredients.size(); index++) {
                Ingredient ingredient = ingredients.get(index);
                if (ingredient == null || ingredient.isEmpty()) {
                    continue;
                }

                String encoded = firstVariant(ingredient);
                if (encoded == null) {
                    return null;
                }

                int slot = placed ? (index / width) * 3 + (index % width) : index;
                pattern.set(slot, encoded);
            }

            return List.copyOf(pattern);
        }

        @Nullable
        private static String firstVariant(Ingredient ingredient) {
            for (ItemStack candidate : ingredient.getItems()) {
                if (candidate == null || candidate.isEmpty()) {
                    continue;
                }

                StackKey key = StackKey.of(candidate);
                if (key != null) {
                    return key.encode();
                }
            }

            return null;
        }
    }
}
