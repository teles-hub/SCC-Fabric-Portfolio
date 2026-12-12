package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.PlatformUtils;
import de.scc.calculator.platform.storage.SccItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Ender IO enchanter bridge of the Processing Calculator, ported from SCC 1.7.1.
 *
 * <p>The original never links against Ender IO: it only compares class names and calls
 * methods reflectively, so the integration stays inert when Ender IO is absent. On Fabric
 * the same probes simply never match, because Ender IO is a NeoForge mod.</p>
 *
 * <p>Port adaptations (no Fabric equivalent exists for the NeoForge pieces):</p>
 * <ul>
 *   <li>NeoForge {@code IItemHandler} becomes the loader-neutral {@link SccItemHandler},
 *   which also declares {@code setStackInSlot}; the original view had no direct slot
 *   write, so {@link View#setStackInSlot} delegates to the live menu slot.</li>
 *   <li>The original {@code NetworkView} becomes {@link SccNetworkView}.</li>
 *   <li>NeoForge {@code SizedIngredient} has no Fabric counterpart, so the recipe input
 *   is read duck-typed through reflection ({@code ingredient().test(stack)} and
 *   {@code count()}) instead of a compile-time cast.</li>
 *   <li>The original borrowed {@code BreakingCalculatorBlockEntity.breaker(ServerLevel,
 *   BlockPos)} for its placeholder player; the port has no such helper, so
 *   {@link View#player()} builds the Fabric fake player via
 *   {@link PlatformUtils#getFakePlayer(ServerLevel)} and positions it at the owner.</li>
 * </ul>
 */
public final class EnderEnchanter {
    private static final String BE_CLASS = "com.enderio.enderio.content.enchanter.EnchanterBlockEntity";
    private static final String RECIPE_CLASS = "com.enderio.enderio.content.enchanter.EnchanterRecipe";
    private static final Map<Class<?>, Map<String, Optional<Method>>> METHODS = new ConcurrentHashMap<>();

    private EnderEnchanter() {
    }

    public static boolean isEnchanter(@Nullable BlockEntity entity) {
        return entity != null && BE_CLASS.equals(entity.getClass().getName());
    }

    @Nullable
    private static Object call(@Nullable Object target, String name, Object... args) {
        if (target == null) return null;
        try {
            Method method = METHODS.computeIfAbsent(target.getClass(), ignored -> new ConcurrentHashMap<>())
                    .computeIfAbsent(name + "/" + args.length, ignored -> {
                        for (Method candidate : target.getClass().getMethods()) {
                            if (candidate.getName().equals(name) && candidate.getParameterCount() == args.length) {
                                return Optional.of(candidate);
                            }
                        }
                        return Optional.empty();
                    }).orElse(null);
            if (method != null) {
                return method.invoke(target, args);
            }
        } catch (Throwable error) {
            SccLog.debug("machine", "Ender IO enchanter: " + name + " failed: " + error);
        }
        return null;
    }

    private static int callInt(@Nullable Object target, String name, Object... args) {
        return call(target, name, args) instanceof Integer value ? value : -1;
    }

    /**
     * NeoForge's {@code SizedIngredient} does not exist on Fabric. The Ender IO input is
     * therefore probed like the original's {@code input().ingredient().test(stack)}, with
     * a vanilla {@link Ingredient} fast path.
     */
    private static boolean inputMatches(@Nullable Object input, ItemStack stack) {
        if (input == null || stack.isEmpty()) return false;
        Object ingredient = call(input, "ingredient");
        Object testable = ingredient != null ? ingredient : input;
        if (testable instanceof Ingredient vanilla) {
            return vanilla.test(stack);
        }
        return Boolean.TRUE.equals(call(testable, "test", stack));
    }

    /** NeoForge {@code SizedIngredient.count()} without the NeoForge type. */
    private static int inputCount(@Nullable Object input) {
        return call(input, "count") instanceof Integer count ? count : -1;
    }

    public static final class View implements SccItemHandler {
        private static final int BOOK = 0;
        private static final int CATALYST = 1;
        private static final int LAPIS = 2;
        private static final int OUTPUT = 3;
        private final Supplier<Level> level;
        private final BlockPos pos;
        private final BlockPos owner;
        private final Supplier<SccNetworkView> network;
        private final Supplier<ItemStack> wanted;
        @Nullable
        private BlockEntity menuFor;
        @Nullable
        private AbstractContainerMenu menu;
        private final Slot[] slots = new Slot[4];
        private String hint = "";

        public View(Supplier<Level> level, BlockPos pos, BlockPos owner,
                    Supplier<SccNetworkView> network, Supplier<ItemStack> wanted) {
            this.level = level;
            this.pos = pos.immutable();
            this.owner = owner.immutable();
            this.network = network;
            this.wanted = wanted;
        }

        public boolean samePos(BlockPos other) {
            return pos.equals(other);
        }

        public String hint() {
            return hint;
        }

        @Nullable
        private ServerPlayer player() {
            if (!(level.get() instanceof ServerLevel server)) return null;
            try {
                ServerPlayer fake = PlatformUtils.getFakePlayer(server);
                if (fake == null) return null;
                fake.setPos(owner.getX() + 0.5, owner.getY() + 0.5, owner.getZ() + 0.5);
                return fake;
            } catch (Throwable error) {
                SccLog.caught("machine", "Ender IO enchanter placeholder player", error);
                return null;
            }
        }

        private boolean ready() {
            Level current = level.get();
            if (current == null || !current.isLoaded(pos)) return false;
            BlockEntity entity = current.getBlockEntity(pos);
            if (!isEnchanter(entity) || !(entity instanceof MenuProvider provider)) return false;
            if (entity == menuFor && menu != null) return true;
            ServerPlayer player = player();
            if (player == null) return false;
            try {
                AbstractContainerMenu created = provider.createMenu(0, player.getInventory(), player);
                if (created == null) return false;
                Slot[] found = new Slot[4];
                ArrayList<Slot> others = new ArrayList<>();
                for (Slot candidate : created.slots) {
                    if (candidate.container instanceof Inventory) continue;
                    others.add(candidate);
                    if (candidate.getClass().getSimpleName().contains("Output")) {
                        found[OUTPUT] = candidate;
                    } else if (candidate.mayPlace(new ItemStack(Items.STICK))) {
                        found[CATALYST] = candidate;
                    } else if (candidate.mayPlace(new ItemStack(Items.WRITABLE_BOOK))) {
                        found[BOOK] = candidate;
                    } else if (candidate.mayPlace(new ItemStack(Items.LAPIS_LAZULI))) {
                        found[LAPIS] = candidate;
                    }
                }
                for (int index = 0; index < 4; index++) {
                    if (found[index] == null && others.size() >= 4) {
                        found[index] = others.get(index);
                    }
                    if (found[index] == null) {
                        SccLog.warn("machine", "Ender IO enchanter at " + pos.toShortString()
                                + ": slot " + index + " not found");
                        return false;
                    }
                }
                System.arraycopy(found, 0, slots, 0, 4);
                menu = created;
                menuFor = entity;
                return true;
            } catch (Throwable error) {
                SccLog.warn("machine", "Ender IO enchanter at " + pos.toShortString()
                        + ": menu failed: " + error);
                return false;
            }
        }

        @Nullable
        private Recipe<?> recipeFor(ItemStack stack) {
            Level current = level.get();
            if (current == null || stack.isEmpty()) return null;
            ItemEnchantments wanted = wantedEnchantments();
            for (RecipeHolder<?> holder : current.getRecipeManager().getRecipes()) {
                Recipe<?> recipe = holder.value();
                if (RECIPE_CLASS.equals(recipe.getClass().getName())
                        && inputMatches(call(recipe, "input"), stack)
                        && (wanted == null || wantedLevel(recipe, wanted) > 0)) {
                    return recipe;
                }
            }
            return null;
        }

        @Nullable
        private ItemEnchantments wantedEnchantments() {
            ItemStack stack = wanted.get();
            if (stack == null || stack.isEmpty()) return null;
            ItemEnchantments stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
            return stored != null && !stored.isEmpty() ? stored : null;
        }

        @SuppressWarnings("unchecked")
        private static int wantedLevel(Recipe<?> recipe, ItemEnchantments wanted) {
            if (!(call(recipe, "enchantment") instanceof Holder<?> holder)) return 0;
            return wanted.getLevel((Holder<Enchantment>) holder);
        }

        private int cap(int slot, ItemStack stack) {
            if (slot == BOOK) return 1;
            ItemEnchantments wanted = wantedEnchantments();
            if (wanted == null) return Integer.MAX_VALUE;
            ItemStack sample = slot == CATALYST ? stack : slots[CATALYST].getItem();
            Recipe<?> recipe = recipeFor(sample);
            if (recipe == null) return Integer.MAX_VALUE;
            int levelWanted = wantedLevel(recipe, wanted);
            if (levelWanted <= 0) return Integer.MAX_VALUE;
            if (slot == LAPIS) return Math.max(1, callInt(recipe, "getLapisForLevel", levelWanted));
            int perCraft = inputCount(call(recipe, "input"));
            return perCraft <= 0 ? Integer.MAX_VALUE : perCraft * levelWanted;
        }

        @Override
        public int getSlots() {
            return 4;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return slot >= 0 && slot <= 3 && ready() ? slots[slot].getItem() : ItemStack.EMPTY;
        }

        /**
         * The port's handler contract merges NeoForge's modifiable variant; the original
         * view only implemented the plain one. Writes go to the live menu slot while ready.
         */
        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            if (slot < 0 || slot > 3 || !ready()) return;
            slots[slot].set(stack == null ? ItemStack.EMPTY : stack);
        }

        @Override
        public int getSlotLimit(int slot) {
            return slot == BOOK ? 1 : 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            if (slot < 0 || slot >= 3 || stack.isEmpty() || !ready()) return false;
            if (slot != CATALYST) return slots[slot].mayPlace(stack);
            if (stack.is(Items.WRITABLE_BOOK) || slots[LAPIS].mayPlace(stack)) return false;
            return slots[CATALYST].mayPlace(stack);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (!isItemValid(slot, stack)) return stack;
            Slot target = slots[slot];
            ItemStack current = target.getItem();
            if (!current.isEmpty() && !ItemStack.isSameItemSameComponents(current, stack)) {
                return stack;
            }
            int room = Math.min(Math.min(stack.getMaxStackSize(), target.getMaxStackSize(stack)),
                    cap(slot, stack)) - current.getCount();
            if (room <= 0) return stack;
            int moved = Math.min(room, stack.getCount());
            if (!simulate) {
                target.set(current.isEmpty()
                        ? stack.copyWithCount(moved)
                        : current.copyWithCount(current.getCount() + moved));
                hint = "";
            }
            return moved >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - moved);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0 || slot < 0 || slot > 3 || !ready()) return ItemStack.EMPTY;
            Slot target = slots[slot];
            ItemStack current = target.getItem();
            if (current.isEmpty()) return ItemStack.EMPTY;
            if (slot != OUTPUT) {
                if (!slots[OUTPUT].getItem().isEmpty()) return ItemStack.EMPTY;
                int moved = Math.min(amount, current.getCount());
                if (!simulate) {
                    target.set(current.copyWithCount(current.getCount() - moved));
                }
                return current.copyWithCount(moved);
            }
            BlockEntity entity = menuFor;
            Object recipe = entity == null ? null : call(entity, "getCurrentRecipe");
            Object input = entity == null ? null : call(entity, "createRecipeInput");
            int cost = recipe != null && input != null ? callInt(recipe, "getXPCost", input) : -1;
            if (cost < 0) return ItemStack.EMPTY;
            SccNetworkView view = network.get();
            long needed = XpRepair.pointsForLevel(cost);
            long available = view == null ? 0L : XpRepair.points(view);
            if (needed > 0L && (view == null || available < needed
                    || !XpRepair.drainPoints(view, needed, true))) {
                hint = "needs level " + cost + ": " + needed
                        + " XP of liquid experience, the network has " + available;
                return ItemStack.EMPTY;
            }
            hint = "";
            if (simulate) return current.copy();
            ServerPlayer player = player();
            if (player == null) return ItemStack.EMPTY;
            player.experienceLevel = cost;
            player.experienceProgress = 0.0F;
            player.totalExperience = (int) Math.min(Integer.MAX_VALUE, needed);
            if (!target.mayPickup(player)) return ItemStack.EMPTY;
            ItemStack taken = target.remove(current.getCount());
            if (taken.isEmpty()) return ItemStack.EMPTY;
            target.onTake(player, taken);
            if (needed > 0L) XpRepair.drainPoints(view, needed, false);
            player.experienceLevel = 0;
            player.totalExperience = 0;
            Slot book = slots[BOOK];
            book.set(book.getItem().copy());
            SccLog.info("machine", "Ender IO enchanter at " + pos.toShortString() + ": "
                    + taken.getHoverName().getString() + " for " + cost + " levels (" + needed + " XP)");
            return taken;
        }
    }
}
