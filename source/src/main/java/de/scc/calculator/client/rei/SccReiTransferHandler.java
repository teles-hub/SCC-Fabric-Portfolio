package de.scc.calculator.client.rei;

import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.JeiTransfer;
import de.scc.calculator.client.PlatformNetworkClient;
import de.scc.calculator.network.SccCraftingTerminalMenu;
import de.scc.calculator.network.SccRequesterMenu;
import de.scc.calculator.network.SccTerminalMenu;
import de.scc.calculator.network.payload.CraftingGridTransferPayload;
import de.scc.calculator.platform.storage.SccFluidStack;
import me.shedaniel.rei.api.client.registry.transfer.TransferHandler;
import me.shedaniel.rei.api.common.display.Display;
import me.shedaniel.rei.api.common.display.SimpleGridMenuDisplay;
import me.shedaniel.rei.api.common.entry.EntryIngredient;
import me.shedaniel.rei.api.common.entry.EntryStack;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * REI transfer bridge for the network-backed crafting terminal.
 *
 * <p>REI resolves the displayed recipe on the client, then this handler sends
 * only the recipe id and nine grid entries. The server reconstructs and
 * validates the grid against its own RecipeManager before touching storage, so
 * a stale or malicious client cannot inject items.</p>
 *
 * <p>Both the viewer-aligned layout and the recipe's own layout are built and
 * checked against the client RecipeManager before a packet is sent, so an
 * invalid grid returns an error result instead of silently doing nothing. The
 * class is only loaded by the REI entrypoint and never references REI
 * implementation classes, keeping LumyREI/REI version drift out of SCC's
 * common path.</p>
 *
 * <p>For the network terminal and the requester (the menus the original JEI
 * universal handler covered) the viewed recipe is offered to
 * {@link JeiTransfer} instead: the screen pre-fills the order dialog or the
 * first empty requester row on its next tick.</p>
 */
final class SccReiTransferHandler implements TransferHandler {
    private static final String EMPTY = "";
    private static final int GRID = 9;

    @Override
    public double getPriority() {
        // Run before REI's generic crafting handlers, which cannot fill an SCC
        // terminal because its grid is a ghost pattern backed by network storage.
        return 1.0;
    }

    @Override
    public ApplicabilityResult checkApplicable(Context context) {
        if (context == null) {
            return ApplicabilityResult.createNotApplicable();
        }
        AbstractContainerMenu menu = context.getMenu();
        if (menu instanceof SccTerminalMenu || menu instanceof SccRequesterMenu) {
            return context.getDisplay() == null
                    ? ApplicabilityResult.createNotApplicable()
                    : ApplicabilityResult.createApplicable();
        }
        if (!(menu instanceof SccCraftingTerminalMenu)) {
            return ApplicabilityResult.createNotApplicable();
        }
        Display display = context.getDisplay();
        if (display == null) return ApplicabilityResult.createNotApplicable();
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.level == null) return ApplicabilityResult.createNotApplicable();
        if (recipeOf(client, display) != null) return ApplicabilityResult.createApplicable();

        // The display points at a real recipe that is not a crafting recipe
        // (smelting, smithing, ...): never guess a crafting recipe for it.
        if (hasLocation(display)) return ApplicabilityResult.createNotApplicable();

        // A viewer-only display has no recipe location. Only accept it when it
        // still looks like a crafting grid with an item output; the click path
        // resolves the real recipe by matching the built pattern.
        if (!(display instanceof SimpleGridMenuDisplay)) return ApplicabilityResult.createNotApplicable();
        return firstItem(inputEntries(display)) != null && firstItem(outputEntries(display)) != null
                ? ApplicabilityResult.createApplicable()
                : ApplicabilityResult.createNotApplicable();
    }

    @Override
    public Result handle(Context context) {
        if (context == null) {
            return Result.createNotApplicable();
        }
        AbstractContainerMenu menu = context.getMenu();
        if (menu instanceof SccTerminalMenu || menu instanceof SccRequesterMenu) {
            if (!context.isActuallyCrafting()) {
                return Result.createSuccessful();
            }
            return offer(menu, context.getDisplay())
                    ? Result.createSuccessful()
                    : Result.createNotApplicable();
        }
        if (!(menu instanceof SccCraftingTerminalMenu craftingMenu)) {
            return Result.createNotApplicable();
        }
        Display display = context.getDisplay();
        Minecraft client = Minecraft.getInstance();
        if (display == null || client == null || client.level == null || client.player == null) {
            return Result.createNotApplicable();
        }

        RecipeHolder<CraftingRecipe> holder = recipeOf(client, display);
        List<List<String>> candidates = patternsFor(display, craftingMenu, holder);
        if (candidates.isEmpty()) {
            return context.isActuallyCrafting()
                    ? Result.createFailed(Component.translatable("scc.msg.craft.norecipe"))
                    : Result.createNotApplicable();
        }
        if (!context.isActuallyCrafting()) {
            // The plus button is being rendered/hovered; do not send a packet.
            return Result.createSuccessful();
        }

        for (List<String> pattern : candidates) {
            if (!sendable(pattern)) continue;
            CraftingInput input = inputOf(pattern);
            if (input == null) continue;

            if (holder == null) {
                holder = infer(client, display, input);
                if (holder == null) continue;
            } else if (!matches(client, holder, input)) {
                continue;
            }

            String recipeId = holder.id().toString();
            if (recipeId.isBlank() || recipeId.length() > CraftingGridTransferPayload.MAX_RECIPE_ID_LENGTH) {
                continue;
            }
            PlatformNetworkClient.transferCraftingRecipe(craftingMenu.pos(), craftingMenu.containerId,
                    holder.id().toString(), pattern);
            // REI only returns to the terminal when a successful, blocking
            // result explicitly asks to return to the previous screen.
            return Result.createSuccessful().blocksFurtherHandling(true);
        }
        return Result.createFailed(Component.translatable("scc.msg.craft.norecipe"));
    }

    /** Offers the viewed recipe to the terminal/requester pre-fill queue. */
    private static boolean offer(AbstractContainerMenu menu, @Nullable Display display) {
        if (display == null) {
            return false;
        }

        List<ItemStack> outputs = new ArrayList<>();
        List<ItemStack> outputSubstances = new ArrayList<>();
        List<EntryIngredient> outputEntries = outputEntries(display);
        if (outputEntries != null) {
            for (EntryIngredient entry : outputEntries) {
                EntryStack<?> stack = firstEntry(entry);
                if (stack == null) continue;
                ItemStack item = itemOf(stack);
                if (item != null && !item.isEmpty()) {
                    outputs.add(item.copy());
                    continue;
                }
                SccFluidStack fluid = fluidOf(stack);
                if (!fluid.isEmpty()) {
                    ItemStack substance = JeiTransfer.substanceOf(fluid);
                    if (!substance.isEmpty()) outputSubstances.add(substance);
                }
            }
        }

        List<ItemStack> inputs = new ArrayList<>();
        List<SccFluidStack> fluids = new ArrayList<>();
        List<EntryIngredient> inputEntries = inputEntries(display);
        if (inputEntries != null) {
            for (EntryIngredient entry : inputEntries) {
                EntryStack<?> stack = firstEntry(entry);
                if (stack == null) {
                    inputs.add(ItemStack.EMPTY);
                    continue;
                }
                ItemStack item = itemOf(stack);
                if (item != null && !item.isEmpty()) {
                    inputs.add(item.copy());
                    continue;
                }
                SccFluidStack fluid = fluidOf(stack);
                if (!fluid.isEmpty()) fluids.add(fluid);
                else inputs.add(ItemStack.EMPTY);
            }
        }

        outputs.addAll(outputSubstances);
        JeiTransfer.offer(new JeiTransfer.Recipe(
                menu.containerId, outputs, inputs, fluids, Screen.hasShiftDown()));
        return true;
    }

    @Nullable
    private static EntryStack<?> firstEntry(@Nullable EntryIngredient ingredient) {
        if (ingredient == null) return null;
        for (EntryStack<?> stack : ingredient) {
            if (stack != null && !stack.isEmpty()) return stack;
        }
        return null;
    }

    private static SccFluidStack fluidOf(EntryStack<?> stack) {
        try {
            Object value = stack.getValue();
            if (value instanceof dev.architectury.fluid.FluidStack fluid && !fluid.isEmpty()) {
                return SccFluidStack.fromVariant(
                        FluidVariant.of(fluid.getFluid(), fluid.getPatch()), fluid.getAmount());
            }
        } catch (RuntimeException ignored) {
            // A viewer entry with a broken value must not break the transfer.
        }
        return SccFluidStack.EMPTY;
    }

    /**
     * Returns candidate 3x3 layouts in priority order: the viewer-aligned
     * layout first, then the layout derived from the recipe itself.
     */
    private static List<List<String>> patternsFor(Display display, SccCraftingTerminalMenu menu,
                                                  @Nullable RecipeHolder<CraftingRecipe> holder) {
        List<List<String>> patterns = new ArrayList<>(2);
        List<String> fromDisplay = displayPattern(display, menu);
        if (fromDisplay != null) patterns.add(fromDisplay);
        if (holder != null) {
            List<String> fromRecipe = recipePattern(holder.value(), display, menu);
            if (fromRecipe != null && !patterns.contains(fromRecipe)) patterns.add(fromRecipe);
        }
        return patterns;
    }

    /**
     * Uses REI's own slot-wise input mapping. That mapping pads shaped recipes
     * to the 3x3 grid and is the same one REI's generic transfer would use.
     */
    @Nullable
    private static List<String> displayPattern(Display display, SccCraftingTerminalMenu menu) {
        List<EntryIngredient> entries = inputEntries(display);
        if (entries == null || entries.isEmpty()) return null;

        int inputWidth = 0;
        if (display instanceof SimpleGridMenuDisplay grid) {
            try {
                inputWidth = grid.getInputWidth(3, 3);
            } catch (RuntimeException ignored) {
                inputWidth = 0;
            }
        }

        VariantPool pool = VariantPool.of(menu);
        List<String> result = new ArrayList<>(Collections.nCopies(9, EMPTY));
        boolean any = false;
        for (int index = 0; index < entries.size(); index++) {
            EntryIngredient entry = entries.get(index);
            if (entry == null || entry.isEmpty()) continue;
            int slot = slotOf(index, inputWidth);
            if (slot < 0) return null;
            String encoded = encodedVariant(entry, pool);
            if (encoded == null) return null;
            if (encoded.isEmpty()) continue;
            result.set(slot, encoded);
            any = true;
        }
        return any ? List.copyOf(result) : null;
    }

    private static int slotOf(int index, int inputWidth) {
        if (inputWidth <= 0) return index < GRID ? index : -1;
        if (inputWidth > 3) return -1;
        int x = index % inputWidth;
        int y = index / inputWidth;
        if (x >= 3 || y >= 3) return -1;
        return y * 3 + x;
    }

    /**
     * Maps the recipe to the terminal's nine ghost slots. Shaped recipes keep
     * their original row layout; shapeless recipes are packed into the first
     * slots, which vanilla's shapeless matcher accepts regardless of position.
     */
    @Nullable
    private static List<String> recipePattern(CraftingRecipe recipe, Display display,
                                              SccCraftingTerminalMenu menu) {
        List<Ingredient> ingredients = recipe.getIngredients();
        if (ingredients == null || ingredients.isEmpty() || ingredients.size() > GRID) return null;

        int width = 0;
        int height = 0;
        if (recipe instanceof ShapedRecipe vanillaShaped) {
            width = vanillaShaped.getWidth();
            height = vanillaShaped.getHeight();
        } else {
            ShapedRecipePattern shaped = RecipeUtil.shapedPattern(recipe);
            if (shaped != null) {
                width = shaped.width();
                height = shaped.height();
            }
        }
        boolean placedByPattern = width > 0 && height > 0 && width <= 3 && height <= 3
                && ingredients.size() == width * height;

        VariantPool pool = VariantPool.of(menu);
        List<String> result = new ArrayList<>(Collections.nCopies(9, EMPTY));
        if (placedByPattern) {
            for (int row = 0; row < height; row++) {
                for (int column = 0; column < width; column++) {
                    Ingredient ingredient = ingredients.get(row * width + column);
                    String encoded = encodedVariant(ingredient, display, pool);
                    if (encoded == null) return null;
                    result.set(row * 3 + column, encoded);
                }
            }
            return List.copyOf(result);
        }

        for (int index = 0; index < ingredients.size(); index++) {
            Ingredient ingredient = ingredients.get(index);
            String encoded = encodedVariant(ingredient, display, pool);
            if (encoded == null) return null;
            result.set(index, encoded);
        }
        return List.copyOf(result);
    }

    /** Empty ingredients stay empty; non-empty ones prefer a variant already on hand. */
    @Nullable
    private static String encodedVariant(Ingredient ingredient, Display display, VariantPool pool) {
        if (ingredient == null || ingredient.isEmpty()) return EMPTY;
        List<StackKey> options = new ArrayList<>();
        try {
            List<EntryIngredient> inputs = display == null ? null : display.getInputEntries();
            if (inputs != null) {
                for (EntryIngredient input : inputs) {
                    if (input == null || input.isEmpty()) continue;
                    for (EntryStack<?> entry : input) {
                        ItemStack stack = itemOf(entry);
                        if (stack == null || stack.isEmpty()) continue;
                        if (!ingredient.test(stack)) continue;
                        StackKey key = StackKey.of(stack);
                        if (key != null && !options.contains(key)) options.add(key);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back to the recipe's own variants.
        }
        for (ItemStack candidate : ingredient.getItems()) {
            if (candidate == null || candidate.isEmpty()) continue;
            StackKey key = StackKey.of(candidate);
            if (key != null && !options.contains(key)) options.add(key);
        }
        return pool.choose(options);
    }

    @Nullable
    private static String encodedVariant(EntryIngredient entry, VariantPool pool) {
        if (entry == null || entry.isEmpty()) return EMPTY;
        List<StackKey> options = new ArrayList<>();
        for (EntryStack<?> stack : entry) {
            ItemStack item = itemOf(stack);
            if (item == null || item.isEmpty()) continue;
            StackKey key = StackKey.of(item);
            if (key != null && !options.contains(key)) options.add(key);
        }
        return pool.choose(options);
    }

    private static boolean sendable(List<String> pattern) {
        if (pattern == null || pattern.size() != GRID) return false;
        for (String key : pattern) {
            if (key != null && key.length() > CraftingGridTransferPayload.MAX_STACK_KEY_LENGTH) return false;
        }
        return true;
    }

    @Nullable
    private static CraftingInput inputOf(List<String> pattern) {
        if (pattern == null || pattern.size() != GRID) return null;
        List<ItemStack> items = new ArrayList<>(GRID);
        try {
            for (String encoded : pattern) {
                if (encoded == null || encoded.isEmpty()) {
                    items.add(ItemStack.EMPTY);
                    continue;
                }
                StackKey key = StackKey.decode(encoded);
                if (key == null || key.item() == null) return null;
                items.add(key.stack(1));
            }
        } catch (RuntimeException ignored) {
            return null;
        }
        return CraftingInput.of(3, 3, items);
    }

    /** Mirrors the server check: the exact recipe id must match the built grid. */
    private static boolean matches(Minecraft client, RecipeHolder<CraftingRecipe> holder, CraftingInput input) {
        if (client.level == null || holder == null) return false;
        try {
            Optional<RecipeHolder<CraftingRecipe>> found = client.level.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, input, client.level, holder.id());
            return found.isPresent() && found.get().id().equals(holder.id());
        } catch (RuntimeException ignored) {
            // A broken third-party recipe must not break the viewer.
            return false;
        }
    }

    /** Resolves a viewer-only display to a real recipe by matching grid and output. */
    @Nullable
    private static RecipeHolder<CraftingRecipe> infer(Minecraft client, Display display, CraftingInput input) {
        if (client.level == null) return null;
        ItemStack wanted = firstItem(outputEntries(display));
        if (wanted == null || wanted.isEmpty()) return null;
        try {
            for (RecipeHolder<CraftingRecipe> holder : client.level.getRecipeManager()
                    .getRecipesFor(RecipeType.CRAFTING, input, client.level)) {
                if (!holder.value().matches(input, client.level)) continue;
                ItemStack output = holder.value().getResultItem(client.level.registryAccess());
                if (output != null && !output.isEmpty()
                        && ItemStack.isSameItemSameComponents(output, wanted)) {
                    return holder;
                }
            }
        } catch (RuntimeException ignored) {
            // Same reasoning as matches().
        }
        return null;
    }

    @Nullable
    private static RecipeHolder<CraftingRecipe> recipeOf(Minecraft client, Display display) {
        if (display == null || client == null || client.level == null) return null;

        RecipeHolder<CraftingRecipe> direct = recipeOfLocation(client, display);
        if (direct != null) return direct;

        try {
            Display internal = display.provideInternalDisplay();
            if (internal != null && internal != display) {
                RecipeHolder<CraftingRecipe> nested = recipeOfLocation(client, internal);
                if (nested != null) return nested;
            }
        } catch (RuntimeException ignored) {
            // A viewer implementation with an unusual display must not break
            // the remaining lookup paths.
        }

        try {
            for (ResourceLocation id : display.provideInternalDisplayIds()) {
                RecipeHolder<CraftingRecipe> nested = craftingHolder(client, id);
                if (nested != null) return nested;
            }
        } catch (RuntimeException ignored) {
            // Same reasoning as above.
        }
        return null;
    }

    @Nullable
    private static RecipeHolder<CraftingRecipe> recipeOfLocation(Minecraft client, Display display) {
        Optional<ResourceLocation> location;
        try {
            location = display.getDisplayLocation();
        } catch (RuntimeException ignored) {
            return null;
        }
        if (location == null || location.isEmpty()) return null;
        return craftingHolder(client, location.get());
    }

    /** Whether the display names a recipe id at all, even a non-crafting one. */
    private static boolean hasLocation(Display display) {
        if (display == null) return false;
        try {
            Optional<ResourceLocation> location = display.getDisplayLocation();
            if (location != null && location.isPresent()) return true;
            return !display.provideInternalDisplayIds().isEmpty();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @Nullable
    private static RecipeHolder<CraftingRecipe> craftingHolder(Minecraft client, ResourceLocation id) {
        if (id == null || client.level == null) return null;
        RecipeHolder<?> holder = client.level.getRecipeManager().byKey(id).orElse(null);
        if (holder == null) return null;
        Recipe<?> recipe = holder.value();
        if (!(recipe instanceof CraftingRecipe) || recipe.getType() != RecipeType.CRAFTING) {
            return null;
        }
        @SuppressWarnings("unchecked")
        RecipeHolder<CraftingRecipe> casting = (RecipeHolder<CraftingRecipe>) holder;
        return casting;
    }

    @Nullable
    private static List<EntryIngredient> inputEntries(Display display) {
        if (display == null) return null;
        try {
            return display.getInputEntries();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static List<EntryIngredient> outputEntries(Display display) {
        if (display == null) return null;
        try {
            return display.getOutputEntries();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @Nullable
    private static ItemStack firstItem(@Nullable List<EntryIngredient> entries) {
        if (entries == null) return null;
        for (EntryIngredient ingredient : entries) {
            if (ingredient == null) continue;
            for (EntryStack<?> stack : ingredient) {
                ItemStack item = itemOf(stack);
                if (item != null && !item.isEmpty()) return item;
            }
        }
        return null;
    }

    @Nullable
    private static ItemStack itemOf(@Nullable EntryStack<?> stack) {
        if (stack == null) return null;
        try {
            return stack.getValue() instanceof ItemStack item ? item : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Tracks which variants are already in the grid or the player inventory,
     * so a recipe is not sent with an unavailable variant when the same
     * ingredient has another one on hand.
     */
    private static final class VariantPool {
        private final Map<StackKey, Integer> counts = new LinkedHashMap<>();

        private VariantPool() { }

        static VariantPool of(@Nullable SccCraftingTerminalMenu menu) {
            VariantPool pool = new VariantPool();
            if (menu == null) return pool;
            for (int index = 1; index < menu.slots.size(); index++) {
                Slot slot = menu.slots.get(index);
                if (slot == null || slot.x < -1000 || slot.y < -1000) continue;
                ItemStack stack = slot.getItem();
                if (stack == null || stack.isEmpty()) continue;
                StackKey key = StackKey.of(stack);
                if (key != null) pool.counts.merge(key, stack.getCount(), Integer::sum);
            }
            return pool;
        }

        @Nullable
        String choose(List<StackKey> options) {
            if (options == null || options.isEmpty()) return null;
            StackKey best = options.getFirst();
            int bestCount = counts.getOrDefault(best, 0);
            for (int index = 1; index < options.size(); index++) {
                StackKey key = options.get(index);
                int count = counts.getOrDefault(key, 0);
                if (count > bestCount) { best = key; bestCount = count; }
            }
            if (bestCount > 0) {
                counts.merge(best, -1, Integer::sum);
                if (counts.getOrDefault(best, 0) <= 0) counts.remove(best);
            }
            return best.encode();
        }
    }
}
