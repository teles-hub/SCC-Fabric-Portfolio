package de.scc.calculator.network;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.CraftChoicesPayload;
import de.scc.calculator.platform.PlatformNetwork;
import de.scc.calculator.registry.SccMenus;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Server-authoritative resizable 3x3 crafting terminal.
 *
 * <p>The layout mirrors 1.7.1 exactly: rows 2..16, cols 9..18, the side-by-side
 * arrangement at 16 columns and the same grid/result/inventory anchors. Recipe
 * choices are sent as distinct result stacks and picked by index, matching the
 * original {@code CraftChoicesPayload} and {@code ACTION_PICK_RECIPE} flow.</p>
 */
public final class SccCraftingTerminalMenu extends AbstractContainerMenu implements SccTerminalView {
    public static final int GRID_SLOT_X = 26;
    public static final int GRID_SLOT_Y = 92;
    public static final int RESULT_X = 116;
    public static final int RESULT_Y = 110;
    public static final int INV_Y = 152;
    public static final int SIDE_COLS = 16;
    public static final int SIDE_INV_Y = 100;

    public static final int ACTION_REFILL = 2_000_000;
    public static final int ACTION_CLEAR = 2_000_001;
    public static final int ACTION_CRAFT_1 = 2_000_002;
    public static final int ACTION_CRAFT_64 = 2_000_003;
    public static final int ACTION_CRAFT_STOP = 2_000_004;
    public static final int ACTION_PATTERN_APPLY = 2_000_006;
    public static final int ACTION_PATTERN_CLEAR = 2_000_007;
    public static final int ACTION_PICK_RECIPE = 2_000_600;
    public static final int PICK_MAX = 64;

    /** Detailed outcome of a recipe transfer; the boolean overload keeps old callers working. */
    public enum TransferStatus {
        APPLIED(true),
        APPLIED_WITH_LEFTOVER(true),
        APPLIED_INCOMPLETE(true),
        REJECTED_PATTERN(false),
        REJECTED_RECIPE(false),
        REJECTED_NETWORK(false);

        private final boolean applied;

        TransferStatus(boolean applied) {
            this.applied = applied;
        }

        public boolean applied() {
            return applied;
        }
    }

    /**
     * Result of {@link #applyRecipeTransferResult}.
     *
     * @param returnedToPlayer old grid leftovers the network could not absorb
     *                         that fitted into the player inventory
     * @param dropped          old grid leftovers dropped at the player because
     *                         the inventory was full
     * @param missingSlots     pattern slots the network (and player inventory)
     *                         could not refill
     */
    public record TransferResult(TransferStatus status, int returnedToPlayer,
                                 int dropped, int missingSlots) {
        public TransferResult {
            if (status == null) throw new IllegalArgumentException("Missing transfer status");
            returnedToPlayer = Math.max(0, returnedToPlayer);
            dropped = Math.max(0, dropped);
            missingSlots = Math.max(0, missingSlots);
        }

        public boolean applied() {
            return status.applied();
        }

        private static TransferResult rejected(TransferStatus status) {
            return new TransferResult(status, 0, 0, 0);
        }
    }

    private final BlockPos pos;
    private final ResourceKey<Level> remoteDimension;
    private final boolean wireless;
    private final Player player;
    private final CraftingContainer grid;
    private final ResultContainer result = new ResultContainer();
    private final SimpleContainer patternSync = new SimpleContainer(9);
    private final ItemStack[] pattern = new ItemStack[9];
    private final int rows;
    private final int cols;
    private final int shift;
    private final boolean sharedGrid;
    private boolean refilling;
    private boolean pendingRefill = true;
    private int refillCooldown = 20;
    private long seenGridVersion = Long.MIN_VALUE;
    private boolean tookResult;
    private boolean shiftCrafting;
    private String menuPicked = "";
    private String sentChoices = "";
    private List<RecipeHolder<CraftingRecipe>> lastMatches = List.of();
    private List<ItemStack> choices = List.of();
    private int choice = -1;

    public static boolean side(int cols) {
        return SccTerminalLayouts.clampCols(cols) >= SIDE_COLS;
    }

    private static int halfOf(int cols) {
        return (SccTerminalLayouts.clampCols(cols) - 9) * 18 / 2;
    }

    public static int gridX(int cols) {
        return side(cols) ? 180 : 26 + halfOf(cols);
    }

    public static int gridY(int cols) {
        return side(cols) ? 111 : 92;
    }

    public static int resultX(int cols) {
        return gridX(cols) + 90;
    }

    public static int resultY(int cols) {
        return gridY(cols) + 18;
    }

    public static int invX(int cols) {
        return side(cols) ? 8 : 8 + halfOf(cols);
    }

    public static int invY(int cols) {
        return side(cols) ? SIDE_INV_Y : INV_Y;
    }

    public static int widthOf(int cols) {
        return 8 + SccTerminalLayouts.clampCols(cols) * 18 + 24;
    }

    public SccCraftingTerminalMenu(int containerId, Inventory playerInventory,
                                   TerminalMenuOpenData openingData) {
        super(SccMenus.CRAFTING_TERMINAL.get(), containerId);
        this.pos = openingData.pos();
        this.remoteDimension = openingData.dimension();
        this.wireless = openingData.wireless();
        this.player = playerInventory.player;
        this.rows = SccTerminalLayouts.clampCraftingRows(openingData.rows());
        this.cols = SccTerminalLayouts.clampCols(openingData.cols());
        this.shift = (rows - 3) * 18;

        SccCraftingTerminalBlockEntity terminal = crafting();
        if (terminal != null) {
            this.grid = terminal.grid();
            this.seenGridVersion = terminal.gridVersion();
            this.sharedGrid = true;
        } else {
            this.grid = new TransientCraftingContainer(this, 3, 3);
            this.sharedGrid = false;
        }
        Arrays.fill(pattern, ItemStack.EMPTY);
        loadPattern();

        addSlot(new NetworkResultSlot(player, grid, result, 0,
                resultX(cols), resultY(cols) + shift));
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                addSlot(new Slot(grid, column + row * 3,
                        gridX(cols) + column * 18, gridY(cols) + shift + row * 18));
            }
        }
        addPlayerInventory(playerInventory);

        for (int slot = 0; slot < 9; slot++) {
            final int patternSlot = slot;
            addSlot(new Slot(patternSync, slot, -10_000, -10_000) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            });
            syncPatternSlot(patternSlot);
        }
    }

    /** Local-menu compatibility constructor retained for block interaction and existing tests. */
    public SccCraftingTerminalMenu(int containerId, Inventory playerInventory, BlockPos pos) {
        this(containerId, playerInventory, new TerminalMenuOpenData(pos,
                playerInventory.player.level().dimension(), false, true,
                SccTerminalLayouts.CRAFTING_DEFAULT_ROWS, SccTerminalLayouts.DEFAULT_COLS));
    }

    @org.jetbrains.annotations.Nullable
    private Level networkLevel() {
        if (wireless && player.level().isClientSide) return null;
        if (wireless && !player.level().isClientSide
                && player instanceof ServerPlayer serverPlayer && serverPlayer.getServer() != null) {
            return serverPlayer.getServer().getLevel(remoteDimension);
        }
        return player.level();
    }

    private Level dataLevel() {
        Level level = networkLevel();
        return level == null ? player.level() : level;
    }

    @Override public BlockPos pos() { return pos; }
    @Override public boolean wireless() { return wireless; }
    public boolean wirelessCrafting() { return true; }
    @Override public ResourceKey<Level> remoteDimension() { return remoteDimension; }
    @Override public int rows() { return rows; }
    @Override public int cols() { return cols; }
    @Override public int shift() { return shift; }

    public List<ItemStack> choices() { return choices; }
    public int choice() { return choice; }

    public void setChoices(List<ItemStack> results, int selected) {
        this.choices = results == null ? List.of() : List.copyOf(results);
        this.choice = selected >= 0 && selected < choices.size() ? selected : -1;
    }

    public ItemStack patternItem(int slot) {
        return slot >= 0 && slot < 9 ? patternSync.getItem(slot) : ItemStack.EMPTY;
    }

    private SccCraftingTerminalBlockEntity crafting() {
        Level level = networkLevel();
        return level != null && SccTerminalBlockEntity.findAt(level, pos) instanceof SccCraftingTerminalBlockEntity terminal
                ? terminal : null;
    }

    private SccNetworkView network() {
        Level level = networkLevel();
        return level == null ? SccNetworkView.empty(player.level(), pos) : SccNetworkCache.view(level, pos);
    }

    private long gridVersion() {
        SccCraftingTerminalBlockEntity terminal = crafting();
        return terminal == null ? 0L : terminal.gridVersion();
    }

    /**
     * Re-derives the result when another player changed the shared grid since
     * this menu last saw it. The result is cached per menu but the grid is not:
     * {@code ResultSlot.onTake} consumes from whatever is in the grid at take
     * time, so acting on a stale result would deliver a phantom craft and
     * consume ingredients that belong to someone else's.
     */
    private void syncResult() {
        if (!sharedGrid || player.level().isClientSide) return;
        SccCraftingTerminalBlockEntity terminal = crafting();
        if (terminal == null) {
            // Unloaded or removed terminal: the grid this menu holds can be an
            // orphan, so drop the cached result instead of letting it be taken.
            result.setItem(0, ItemStack.EMPTY);
            lastMatches = List.of();
            seenGridVersion = Long.MIN_VALUE;
            return;
        }
        if (terminal.gridVersion() == seenGridVersion) return;
        updateResult();
    }

    private void syncPatternSlot(int slot) {
        if (slot < 0 || slot >= 9) return;
        patternSync.setItem(slot, pattern[slot].isEmpty()
                ? ItemStack.EMPTY : pattern[slot].copyWithCount(1));
    }

    private void setPattern(int slot, ItemStack stack) {
        if (slot < 0 || slot >= 9) return;
        ItemStack next = stack == null || stack.isEmpty()
                ? ItemStack.EMPTY : stack.copyWithCount(1);
        pattern[slot] = next;
        syncPatternSlot(slot);
        SccCraftingTerminalBlockEntity terminal = crafting();
        if (terminal != null && !player.level().isClientSide) terminal.setPattern(slot, next);
    }

    /** Original signature used by recipe transfer and pattern actions. */
    public void setPatternSlot(int slot, StackKey key) {
        setPattern(slot, key == null ? ItemStack.EMPTY : key.stack(1));
    }

    private void loadPattern() {
        if (player.level().isClientSide) return;
        SccCraftingTerminalBlockEntity terminal = crafting();
        if (terminal == null) return;
        for (int slot = 0; slot < pattern.length; slot++) {
            StackKey key = terminal.patternAt(slot);
            pattern[slot] = key == null ? ItemStack.EMPTY : key.stack(1);
            syncPatternSlot(slot);
        }
    }

    @Override
    public void broadcastChanges() {
        if (!player.level().isClientSide) {
            if (pendingRefill) {
                pendingRefill = false;
                refillFromNetwork();
            }
            SccCraftingTerminalBlockEntity terminal = crafting();
            if (terminal != null && terminal.gridVersion() != seenGridVersion) {
                updateResult();
            }
            if (!refilling && --refillCooldown <= 0) {
                refillCooldown = 20;
                if (needsRefill()) refillFromNetwork();
            }
        }
        super.broadcastChanges();
    }

    @Override
    public void slotsChanged(Container container) {
        super.slotsChanged(container);
        if (container == grid) {
            rememberPattern();
            updateResult();
        }
    }

    private void rememberPattern() {
        if (refilling || player.level().isClientSide) return;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = grid.getItem(slot);
            pattern[slot] = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1);
            syncPatternSlot(slot);
            SccCraftingTerminalBlockEntity terminal = crafting();
            if (terminal != null) terminal.setPattern(slot, stack);
        }
    }

    private CraftingInput input() {
        List<ItemStack> items = new ArrayList<>(9);
        for (int slot = 0; slot < 9; slot++) items.add(grid.getItem(slot));
        return CraftingInput.of(3, 3, items);
    }

    private record Matches(List<RecipeHolder<CraftingRecipe>> recipes, List<ItemStack> outputs) { }

    private Matches matchingRecipes(CraftingInput craftingInput) {
        List<RecipeHolder<CraftingRecipe>> matches = new ArrayList<>();
        List<ItemStack> distinctOutputs = new ArrayList<>();
        for (RecipeHolder<CraftingRecipe> holder : dataLevel().getRecipeManager()
                .getRecipesFor(RecipeType.CRAFTING, craftingInput, dataLevel())) {
            ItemStack output = holder.value().assemble(craftingInput, dataLevel().registryAccess());
            if (output.isEmpty()) continue;
            boolean duplicateOutput = false;
            for (ItemStack existing : distinctOutputs) {
                if (ItemStack.isSameItemSameComponents(existing, output)
                        && existing.getCount() == output.getCount()) {
                    duplicateOutput = true;
                    break;
                }
            }
            if (!duplicateOutput) {
                matches.add(holder);
                distinctOutputs.add(output);
                if (matches.size() >= PICK_MAX) break;
            }
        }
        return new Matches(List.copyOf(matches), List.copyOf(distinctOutputs));
    }

    private void updateResult() {
        if (!(player instanceof ServerPlayer serverPlayer) || player.level().isClientSide) return;
        // Capture the version now but only commit it after the result is set:
        // if recipe matching throws, the cached result must stay marked stale.
        SccCraftingTerminalBlockEntity terminal = sharedGrid ? crafting() : null;
        long version = terminal == null ? Long.MIN_VALUE : terminal.gridVersion();
        CraftingInput craftingInput = input();
        Optional<RecipeHolder<CraftingRecipe>> vanillaMatch = dataLevel().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, craftingInput, dataLevel());
        Matches matches = matchingRecipes(craftingInput);
        lastMatches = matches.recipes();
        if (lastMatches.isEmpty()) {
            result.setItem(0, ItemStack.EMPTY);
            sendChoices(serverPlayer, List.of(), -1);
        } else if (lastMatches.size() < 2) {
            result.setItem(0, lastMatches.getFirst().value()
                    .assemble(craftingInput, dataLevel().registryAccess()));
            sendChoices(serverPlayer, List.of(), -1);
        } else {
            int selected = indexOf(picked());
            if (selected < 0 && vanillaMatch.isPresent()) {
                selected = indexOf(vanillaMatch.get().id().toString());
            }
            if (selected < 0) selected = 0;
            result.setItem(0, lastMatches.get(selected).value()
                    .assemble(craftingInput, dataLevel().registryAccess()));
            sendChoices(serverPlayer, matches.outputs(), selected);
        }
        if (terminal != null) seenGridVersion = version;
    }

    private int indexOf(String recipeId) {
        if (recipeId == null || recipeId.isBlank()) return -1;
        for (int index = 0; index < lastMatches.size(); index++) {
            if (lastMatches.get(index).id().toString().equals(recipeId)) return index;
        }
        return -1;
    }

    private String picked() {
        SccCraftingTerminalBlockEntity terminal = sharedGrid ? crafting() : null;
        return terminal != null ? terminal.pickedRecipe() : menuPicked;
    }

    private void setPicked(String recipeId) {
        SccCraftingTerminalBlockEntity terminal = sharedGrid ? crafting() : null;
        if (terminal != null) terminal.setPickedRecipe(recipeId);
        else menuPicked = recipeId;
    }

    private void sendChoices(ServerPlayer serverPlayer, List<ItemStack> results, int selected) {
        StringBuilder signature = new StringBuilder().append(selected);
        for (ItemStack stack : results) {
            StackKey key = StackKey.of(stack);
            signature.append('|').append(key == null ? "" : key.encode())
                    .append('x').append(stack.getCount());
        }
        if (!signature.toString().equals(sentChoices)) {
            sentChoices = signature.toString();
            PlatformNetwork.sendToPlayer(serverPlayer,
                    new CraftChoicesPayload(containerId, results, selected));
        }
    }

    private void pick(int index) {
        if (index < 0 || index >= lastMatches.size()) return;
        setPicked(lastMatches.get(index).id().toString());
        updateResult();
        broadcastChanges();
    }

    private boolean needsRefill() {
        return missingPatternSlots() > 0;
    }

    /** Empty grid slots that still have a pattern entry to fill. */
    private int missingPatternSlots() {
        int missing = 0;
        for (int slot = 0; slot < 9; slot++) {
            if (grid.getItem(slot).isEmpty() && !pattern[slot].isEmpty()) missing++;
        }
        return missing;
    }

    private ItemStack takeFromPlayer(StackKey key) {
        if (key == null) return ItemStack.EMPTY;
        Inventory inventory = player.getInventory();
        for (int slot = inventory.items.size() - 1; slot >= 0; slot--) {
            ItemStack held = inventory.items.get(slot);
            if (held.isEmpty() || !key.matches(held)) continue;
            ItemStack taken = held.copyWithCount(1);
            held.shrink(1);
            if (held.isEmpty()) inventory.items.set(slot, ItemStack.EMPTY);
            inventory.setChanged();
            return taken;
        }
        return ItemStack.EMPTY;
    }

    /**
     * Fills empty grid slots from the network and returns how many pattern
     * slots are still empty.
     *
     * <p>The viewer may display one variant of an ingredient while the network
     * holds another variant of the same ingredient (tag members, damage values,
     * components). The exact variant is tried first; if it is absent, any
     * network variant accepted by that slot's recipe ingredient is used.</p>
     */
    public int refillFromNetwork() {
        if (player.level().isClientSide || refilling) return 0;
        if (!needsRefill()) return 0;
        SccNetworkView view = network();
        if (view.truncated()) return missingPatternSlots();
        refilling = true;
        int missing = 0;
        try {
            for (int slot = 0; slot < 9; slot++) {
                if (!grid.getItem(slot).isEmpty() || pattern[slot].isEmpty()) continue;
                ItemStack exemplar = pattern[slot];
                StackKey key = StackKey.of(exemplar);
                ItemStack extracted = view.extract(key, exemplar, 1, false);
                if (extracted.isEmpty()) extracted = extractEquivalent(view, ingredientForSlot(slot), 1);
                if (extracted.isEmpty()) extracted = takeFromPlayer(key);
                if (extracted.isEmpty()) missing++;
                else grid.setItem(slot, extracted);
            }
        } finally {
            refilling = false;
        }
        SccCraftingTerminalBlockEntity terminal = crafting();
        if (terminal != null) terminal.setChanged();
        updateResult();
        return missing;
    }

    /**
     * Variant-tolerant fallback for one recipe ingredient. Only variants the
     * ingredient actually accepts are extracted, so this never pulls an item
     * the recipe would reject.
     */
    private ItemStack extractEquivalent(SccNetworkView view, Ingredient ingredient, int amount) {
        if (ingredient == null || ingredient.isEmpty()) return ItemStack.EMPTY;
        for (var entry : view.itemContents().entrySet()) {
            StackKey candidate = entry.getKey();
            if (candidate == null || candidate.item() == null || entry.getValue() <= 0L) continue;
            ItemStack sample = candidate.stack(1);
            if (sample.isEmpty() || !ingredient.test(sample)) continue;
            ItemStack extracted = view.extract(candidate, sample, amount, false);
            if (!extracted.isEmpty()) return extracted;
        }
        return ItemStack.EMPTY;
    }

    /**
     * The recipe ingredient for a grid slot, derived from the selected recipe.
     * Matching the pattern stack against the ingredient list also covers
     * shaped recipes whose pattern is offset inside the 3x3 grid.
     */
    @org.jetbrains.annotations.Nullable
    private Ingredient ingredientForSlot(int slot) {
        if (slot < 0 || slot >= 9 || pattern[slot].isEmpty()) return null;
        CraftingRecipe recipe = selectedCraftingRecipe();
        if (recipe == null) return null;
        try {
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient != null && !ingredient.isEmpty() && ingredient.test(pattern[slot])) {
                    return ingredient;
                }
            }
        } catch (RuntimeException ignored) {
            // Malformed custom recipe: keep the exact-variant behavior.
        }
        return null;
    }

    @org.jetbrains.annotations.Nullable
    private CraftingRecipe selectedCraftingRecipe() {
        String recipeId = picked();
        ResourceLocation id = recipeId == null || recipeId.isBlank()
                ? null : ResourceLocation.tryParse(recipeId);
        if (id != null) {
            Optional<RecipeHolder<?>> holder = dataLevel().getRecipeManager().byKey(id);
            if (holder.isPresent() && holder.get().value() instanceof CraftingRecipe crafting) {
                return crafting;
            }
        }
        int index = indexOf(recipeId);
        return index >= 0 && index < lastMatches.size() ? lastMatches.get(index).value() : null;
    }

    private void emptyGridKeepPattern() {
        if (player.level().isClientSide) return;
        SccNetworkView view = network();
        if (view.truncated()) return;
        refilling = true;
        try {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack current = grid.getItem(slot);
                if (current.isEmpty()) continue;
                grid.setItem(slot, view.insert(current.copy(), false));
            }
        } finally {
            refilling = false;
        }
    }

    private void clearToNetwork() {
        if (player.level().isClientSide) return;
        emptyGridKeepPattern();
        for (int slot = 0; slot < 9; slot++) setPattern(slot, ItemStack.EMPTY);
        updateResult();
        super.broadcastChanges();
    }

    /**
     * Applies a JEI/REI-selected grid on the server and reports a detailed
     * status. The supplied variants are not trusted: the selected recipe must
     * still match them in the server RecipeManager.
     *
     * <p>Existing grid contents are returned to the network in one Fabric
     * transfer transaction. Leftovers the network cannot absorb go back to the
     * player instead of aborting the transfer. Only one item per grid slot is
     * represented by the nine transferred StackKeys; recipes with sized
     * ingredients (more than one item per slot) are a documented protocol
     * limitation and are not expanded here.</p>
     */
    public TransferResult applyRecipeTransferResult(String recipeId, List<String> encodedPattern) {
        if (!(player instanceof ServerPlayer) || player.level().isClientSide
                || encodedPattern == null || encodedPattern.size() != 9) {
            return TransferResult.rejected(TransferStatus.REJECTED_PATTERN);
        }
        ResourceLocation id = ResourceLocation.tryParse(recipeId);
        if (id == null) return TransferResult.rejected(TransferStatus.REJECTED_PATTERN);

        List<ItemStack> selectedItems = new ArrayList<>(9);
        try {
            for (String encoded : encodedPattern) {
                if (encoded == null || encoded.isEmpty()) {
                    selectedItems.add(ItemStack.EMPTY);
                } else {
                    StackKey key = StackKey.decode(encoded);
                    if (key == null || key.item() == null) {
                        return TransferResult.rejected(TransferStatus.REJECTED_PATTERN);
                    }
                    selectedItems.add(key.stack(1));
                }
            }
        } catch (RuntimeException invalidPattern) {
            return TransferResult.rejected(TransferStatus.REJECTED_PATTERN);
        }

        CraftingInput selectedInput = CraftingInput.of(3, 3, selectedItems);
        RecipeHolder<CraftingRecipe> selectedRecipe = null;
        for (RecipeHolder<CraftingRecipe> holder : dataLevel().getRecipeManager()
                .getRecipesFor(RecipeType.CRAFTING, selectedInput, dataLevel())) {
            if (holder.id().equals(id)) {
                selectedRecipe = holder;
                break;
            }
        }
        if (selectedRecipe == null || !selectedRecipe.value().matches(selectedInput, dataLevel())) {
            return TransferResult.rejected(TransferStatus.REJECTED_RECIPE);
        }

        SccNetworkView view = network();
        if (view.truncated()) return TransferResult.rejected(TransferStatus.REJECTED_NETWORK);

        long[] inserted = new long[9];
        try (Transaction transaction = Transaction.openOuter()) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack current = grid.getItem(slot);
                if (current.isEmpty()) continue;
                inserted[slot] = view.itemTransferStorage().insert(
                        ItemVariant.of(current), current.getCount(), transaction);
            }
            transaction.commit();
        }

        int returned = 0;
        int dropped = 0;
        refilling = true;
        try {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack current = grid.getItem(slot);
                if (current.isEmpty()) continue;
                int moved = (int) Math.min(inserted[slot], current.getCount());
                ItemStack remainder = current.copyWithCount(current.getCount() - moved);
                grid.setItem(slot, ItemStack.EMPTY);
                if (remainder.isEmpty()) continue;
                int before = remainder.getCount();
                player.getInventory().add(remainder);
                returned += before - remainder.getCount();
                if (!remainder.isEmpty()) {
                    player.drop(remainder, false);
                    dropped += remainder.getCount();
                }
            }
            for (int slot = 0; slot < 9; slot++) {
                setPattern(slot, selectedItems.get(slot));
            }
            setPicked(id.toString());
        } finally {
            refilling = false;
        }
        int missing = refillFromNetwork();
        updateResult();
        super.broadcastChanges();

        TransferStatus status;
        if (missing > 0) status = TransferStatus.APPLIED_INCOMPLETE;
        else if (returned + dropped > 0) status = TransferStatus.APPLIED_WITH_LEFTOVER;
        else status = TransferStatus.APPLIED;
        return new TransferResult(status, returned, dropped, missing);
    }

    /** Backwards-compatible boolean view of {@link #applyRecipeTransferResult}. */
    public boolean applyRecipeTransfer(String recipeId, List<String> encodedPattern) {
        return applyRecipeTransferResult(recipeId, encodedPattern).applied();
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player != this.player) return false;
        if (player.level().isClientSide) return true;
        if (id == ACTION_REFILL) {
            refillFromNetwork();
            return true;
        }
        if (id == ACTION_CLEAR) {
            clearToNetwork();
            return true;
        }
        if (id == ACTION_PATTERN_APPLY) {
            emptyGridKeepPattern();
            refillFromNetwork();
            return true;
        }
        if (id == ACTION_PATTERN_CLEAR) {
            clearToNetwork();
            return true;
        }
        if (id >= ACTION_PICK_RECIPE && id < ACTION_PICK_RECIPE + PICK_MAX) {
            pick(id - ACTION_PICK_RECIPE);
            return true;
        }
        if (id == ACTION_CRAFT_1) return startAutoCraft(1);
        if (id == ACTION_CRAFT_64) return startAutoCraft(64);
        if (id == ACTION_CRAFT_STOP) {
            stopCrafting();
            return true;
        }
        if (id == SccTerminalMenu.ACTION_STOP_CRAFT) {
            stopCrafting();
            return true;
        }
        return false;
    }

    /**
     * Original 1.7.1 craft actions: the grid result becomes the planner target and
     * the request is queued on this terminal. The calculation crafter executes the
     * planned steps through the shared machine scheduler.
     */
    private boolean startAutoCraft(int crafts) {
        ItemStack output = slots.get(0).getItem();
        StackKey target = StackKey.of(output);
        if (target == null) {
            tell("scc.msg.craft.norecipe");
            return true;
        }
        Level level = networkLevel();
        if (!(level instanceof ServerLevel serverLevel)) return false;
        long amount = Math.min(SccCraftJobQueue.MAX_AMOUNT, (long) output.getCount() * crafts);
        SccServerRecipePlanner.Outcome outcome = SccServerRecipePlanner.plan(
                serverLevel, pos, target.encode(), amount, player.getUUID());
        if (outcome.successful()) {
            tell("scc.msg.craft.started", outcome.job().amount(), output.getHoverName().getString());
            updateResult();
            broadcastChanges();
            return true;
        }
        tell(craftFailureKey(outcome.status()));
        return true;
    }

    private static String craftFailureKey(String status) {
        if (status == null || status.isBlank()) return "screen.scc.terminal.job_no_plan";
        if ("job_no_plan".equals(status) || "job_no_recipes".equals(status)) return "scc.msg.craft.norecipe";
        return switch (status) {
            case "job_already_active", "job_invalid", "job_unavailable", "job_network_unavailable",
                 "job_providers_busy", "job_recipe_limit", "job_calculation_failed",
                 "job_calculation_limited" -> "screen.scc.terminal." + status;
            default -> "screen.scc.terminal.job_no_plan";
        };
    }

    /** Cancels this player's queued plans on every terminal reachable through the network. */
    private void stopCrafting() {
        SccNetworkView view = network();
        SccTerminalBlockEntity own = crafting();
        if (own == null) return;
        Level level = dataLevel();
        int stopped = SccTerminalMenu.stopOwnCraftJobs(level, view, player, pos);
        tell("scc.msg.craft.stopped", stopped);
    }

    private void tell(String key, Object... arguments) {
        SccNotices.say(player, Component.translatable(key, arguments));
    }

    private void addPlayerInventory(Inventory inventory) {
        int x = invX(cols);
        int y = invY(cols) + shift;
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(new Slot(inventory, column + row * 9 + 9, x + column * 18, y + row * 18));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(inventory, column, x + column * 18, y + 58));
        }
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (slotId >= 46 && slotId < 55) return;
        // Every click type (pickup, swap, throw, pick-all) can take the result,
        // so refresh it before vanilla or the storage delivery reads it.
        if (slotId == 0) syncResult();
        // Every way of taking the result goes straight to the connected storage:
        // the crafted item must never need a free player-inventory slot.
        if (slotId == 0 && slots.get(0).hasItem()
                && (clickType == ClickType.PICKUP || clickType == ClickType.QUICK_MOVE)) {
            deliverResultToNetwork(player, clickType == ClickType.QUICK_MOVE ? 64 : 1);
            noteEdit();
            return;
        }
        super.clicked(slotId, button, clickType, player);
        noteEdit();
    }

    private void noteEdit() {
        boolean took = tookResult;
        tookResult = false;
        if (!took && sharedGrid && !player.level().isClientSide && !refilling) {
            rememberPattern();
            updateResult();
        }
    }

    /**
     * Hands the crafting result to the connected storage instead of the player.
     *
     * <p>Each iteration is one craft. The result is only taken out of its slot
     * after a simulated insert proved that the whole stack fits, so a full
     * destination leaves ingredients and result untouched. A real insert that
     * still fails keeps the remaining stack in the grid or hands it to the
     * player: nothing is ever duplicated or deleted.</p>
     *
     * @return number of crafts delivered to storage
     */
    private int deliverResultToNetwork(Player player, int maxCrafts) {
        if (player.level().isClientSide || maxCrafts <= 0) return 0;
        SccNetworkView view = network();
        if (view.truncated()) {
            tell("screen.scc.terminal.job_network_unavailable");
            return 0;
        }
        // The grid is shared: another player may have consumed or changed it
        // since this menu's result was computed. Never deliver or take a
        // stale result.
        syncResult();
        int delivered = 0;
        boolean full = false;
        while (delivered < maxCrafts) {
            ItemStack current = slots.get(0).getItem();
            if (current.isEmpty()) break;
            // Simulate first: a full destination must not consume ingredients.
            if (!view.insert(current.copy(), true).isEmpty()) {
                full = true;
                break;
            }
            ItemStack taken = slots.get(0).remove(current.getCount());
            if (taken.isEmpty()) break;
            ItemStack remainder = view.insert(taken.copy(), false);
            shiftCrafting = true;
            try {
                slots.get(0).onTake(player, taken);
            } finally {
                shiftCrafting = false;
            }
            if (!remainder.isEmpty()) {
                // Storage changed between simulation and commit. The craft was
                // consumed, so keep the undelivered part instead of dropping it.
                returnToGrid(remainder);
                full = true;
                break;
            }
            delivered++;
        }
        if (delivered > 0) SccAdvancements.itemStored(player);
        if (full) tell("screen.scc.network.deposit.full");
        // One take per click: shiftCrafting suppresses the result refill and the
        // shared grid's setChanged() does not notify menus, so the result slot is
        // empty on the loop's second iteration. A single take refills like
        // vanilla; a shift take refills on the next tick.
        if (maxCrafts == 1) refillFromNetwork();
        updateResult();
        broadcastChanges();
        return delivered;
    }

    /** Keeps a crafted stack that storage could not take in the persistent grid or the player. */
    private void returnToGrid(ItemStack stack) {
        for (int slot = 0; slot < 9 && !stack.isEmpty(); slot++) {
            ItemStack existing = grid.getItem(slot);
            if (existing.isEmpty()) {
                grid.setItem(slot, stack.copy());
                stack.setCount(0);
            } else if (ItemStack.isSameItemSameComponents(existing, stack)) {
                int room = Math.min(existing.getMaxStackSize() - existing.getCount(), stack.getCount());
                if (room > 0) {
                    existing.grow(room);
                    stack.shrink(room);
                    grid.setItem(slot, existing);
                }
            }
        }
        // Never park the remainder in the result slot: updateResult() would
        // overwrite it. The player inventory is the last non-lossy destination.
        if (!stack.isEmpty() && !player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= 46 || index >= slots.size()) return ItemStack.EMPTY;
        Slot source = slots.get(index);
        if (!source.hasItem()) return ItemStack.EMPTY;

        if (index == 0) {
            if (player.level().isClientSide) return ItemStack.EMPTY;
            deliverResultToNetwork(player, 64);
            return ItemStack.EMPTY;
        }

        if (player.level().isClientSide) return ItemStack.EMPTY;
        SccNetworkView view = network();
        if (view.truncated()) return ItemStack.EMPTY;
        int before = source.getItem().getCount();
        ItemStack remainder = view.insert(source.getItem().copy(), false);
        source.set(remainder);
        if (remainder.getCount() < before) SccAdvancements.itemStored(player);
        updateResult();
        broadcastChanges();
        return ItemStack.EMPTY;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (wireless() && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
            WirelessPose.clear(serverPlayer);
        }
        if (player.level().isClientSide || sharedGrid) return;
        SccNetworkView view = network();
        refilling = true;
        try {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack current = grid.getItem(slot);
                if (current.isEmpty()) continue;
                ItemStack remainder = view.insert(current.copy(), false);
                if (!remainder.isEmpty() && !player.getInventory().add(remainder)) {
                    player.drop(remainder, false);
                }
                grid.setItem(slot, ItemStack.EMPTY);
            }
        } finally {
            refilling = false;
        }
    }

    @Override
    public boolean stillValid(Player player) {
        if (wireless) {
            return player instanceof ServerPlayer
                    && WirelessAccess.stillValid(player, pos, remoteDimension, true);
        }
        Level level = networkLevel();
        return level != null && SccTerminalBlockEntity.findAt(level, pos) instanceof SccCraftingTerminalBlockEntity
                && player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D,
                    pos.getZ() + 0.5D) <= 64.0D;
    }

    private final class NetworkResultSlot extends ResultSlot {
        private NetworkResultSlot(Player player, CraftingContainer crafting,
                                  Container resultContainer, int slot, int x, int y) {
            super(player, crafting, resultContainer, slot, x, y);
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            tookResult = true;
            refilling = true;
            try {
                super.onTake(player, stack);
            } finally {
                refilling = false;
            }
            if (!shiftCrafting) {
                refillFromNetwork();
                updateResult();
            }
        }
    }
}
