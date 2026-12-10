package de.scc.calculator.compat.create;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.platform.storage.SccItemHandler;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

/**
 * Shared Create helpers. Ported from SCC 1.6.5 {@code compat.create.CreateKit}.
 *
 * <p>Fabric adaptation: NeoForge {@code IItemHandler}/{@code ItemStackHandler}/
 * {@code FluidStack} and {@code getCapability(ItemHandler.BLOCK, ...)} are the
 * port's {@link SccItemHandler}, {@link SccItemStackHandler},
 * {@link SccFluidStack} and {@link PlatformCapabilities#getItemHandler}. Create
 * itself is not part of this build; every reflective path below therefore takes
 * the same absence guard the original had (Create classes are never found), and
 * the capability helpers only run if Create is installed. {@link #fuelKind}
 * reads the vanilla furnace fuel table because {@code ItemStack.getBurnTime} is
 * NeoForge-only.</p>
 */
public final class CreateKit {
    public static final String MODID = "create";
    public static final ResourceLocation BASIN = ResourceLocation.fromNamespaceAndPath("create", "basin");
    public static final ResourceLocation DEPOT = ResourceLocation.fromNamespaceAndPath("create", "depot");
    public static final ResourceLocation MIXER = ResourceLocation.fromNamespaceAndPath("create", "mechanical_mixer");
    public static final ResourceLocation PRESS = ResourceLocation.fromNamespaceAndPath("create", "mechanical_press");
    public static final ResourceLocation DEPLOYER = ResourceLocation.fromNamespaceAndPath("create", "deployer");
    public static final ResourceLocation SPOUT = ResourceLocation.fromNamespaceAndPath("create", "spout");
    private static final Map<String, Set<String>> LIMITS = Map.of(
            key(BASIN, MIXER), Set.of("create:mixing", "create:automatic_shapeless", "create:automatic_brewing"),
            key(BASIN, PRESS), Set.of("create:packing", "create:automatic_packing"),
            key(DEPOT, PRESS), Set.of("create:pressing"),
            key(DEPOT, DEPLOYER), Set.of("create:deploying", "create:item_application", CreateAssembly.TYPE.toString()),
            key(DEPOT, SPOUT), Set.of("create:spout_filling"),
            key(DEPLOYER, DEPLOYER), Set.of());
    private static final Set<ResourceLocation> KNOWN = Set.of(BASIN, DEPOT, MIXER, PRESS, DEPLOYER, SPOUT);
    private static final Map<String, Integer> HEAT = new ConcurrentHashMap<>();
    public static final int HEAT_UNKNOWN = -1;
    public static final int HEAT_NONE = 0;
    public static final int HEAT_HEATED = 1;
    public static final int HEAT_SUPERHEATED = 2;
    public static final TagKey<Item> SPECIAL_FUEL =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("create", "blaze_burner_fuel/special"));
    private static final TagKey<Item> REGULAR_FUEL =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("create", "blaze_burner_fuel/regular"));
    public static final TagKey<Item> SCC_BURNER_FUEL =
            TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("scc", "blaze_burner_fuel"));
    private static volatile Method tryUpdateFuel;
    private static volatile boolean reflectFailed;
    private static final Map<BlockEntity, SccItemHandler> SAW_SLOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Field sawInventory;
    private static volatile Field appliedField;
    private static volatile Field remainingField;
    private static volatile Field durationField;
    private static volatile boolean sawFailed;
    public static final int STEER_IDLE = 0;
    public static final int STEER_KEPT = 1;
    public static final int STEER_CHANGED = 2;
    public static final int STEER_MISSING = 3;
    private static volatile Method sawRecipes;
    private static volatile Field sawRecipeIndex;
    private static volatile boolean steerFailed;
    public static final ResourceLocation CRUSHING_WHEEL = ResourceLocation.fromNamespaceAndPath("create", "crushing_wheel");
    public static final ResourceLocation CRUSHING_CONTROLLER =
            ResourceLocation.fromNamespaceAndPath("create", "crushing_wheel_controller");
    private static final Map<BlockEntity, SccItemHandler> CRUSHER_SLOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile Field crusherInventory;
    private static volatile boolean crusherFailed;
    public static final ResourceLocation ITEM_DRAIN = ResourceLocation.fromNamespaceAndPath("create", "item_drain");
    @Nullable
    private static volatile Class<?> kinetic;
    @Nullable
    private static volatile Method getSpeed;
    private static volatile boolean kineticFailed;

    private static String key(ResourceLocation left, ResourceLocation right) {
        return left + ">" + right;
    }

    private CreateKit() {
    }

    @Nullable
    public static Set<String> categoryLimit(@Nullable ResourceLocation machine, @Nullable ResourceLocation catalyst) {
        return machine != null && catalyst != null ? LIMITS.get(key(machine, catalyst)) : null;
    }

    public static boolean pairs(ResourceLocation left, ResourceLocation right) {
        return KNOWN.contains(left) && KNOWN.contains(right) ? LIMITS.containsKey(key(left, right)) : true;
    }

    public static boolean worksFrom(ResourceLocation machine, int slot, BlockState state) {
        if (SPOUT.equals(machine)) {
            return slot == 2;
        }
        if (!DEPLOYER.equals(machine)) {
            return true;
        }
        return slot == 2 && state.hasProperty(BlockStateProperties.FACING)
                && state.getValue(BlockStateProperties.FACING) == Direction.DOWN;
    }

    public static int requiredHeat(@Nullable Level level, @Nullable String recipeId, @Nullable String typeId) {
        if (level == null || recipeId == null || recipeId.isEmpty()) {
            return HEAT_UNKNOWN;
        }

        if (typeId != null && typeId.startsWith("create:automatic_")) {
            return HEAT_NONE;
        }

        Integer cached = HEAT.get(recipeId);
        if (cached != null) {
            return cached;
        }

        int heat = HEAT_UNKNOWN;
        try {
            ResourceLocation id = ResourceLocation.tryParse(recipeId);
            if (id != null) {
                Optional<RecipeHolder<?>> found = level.getRecipeManager().byKey(id);
                if (found.isPresent()) {
                    Recipe<?> recipe = found.get().value();
                    Method method = recipe.getClass().getMethod("getRequiredHeat");
                    Object value = method.invoke(recipe);
                    String name = value instanceof Enum<?> constant ? constant.name() : String.valueOf(value);
                    heat = switch (name) {
                        case "HEATED" -> HEAT_HEATED;
                        case "SUPERHEATED" -> HEAT_SUPERHEATED;
                        default -> HEAT_NONE;
                    };
                }
            }
        } catch (NoSuchMethodException ignored) {
            heat = HEAT_NONE;
        } catch (Throwable error) {
            SccLog.caught("create", "heat of " + recipeId, error);
        }

        HEAT.put(recipeId, heat);
        return heat;
    }

    public static boolean isBurner(@Nullable BlockEntity entity) {
        if (entity == null) {
            return false;
        }

        for (Class<?> type = entity.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if ("com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity".equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static BlockEntity burnerUnder(@Nullable Level level, BlockPos pos) {
        if (level == null) {
            return null;
        }

        BlockPos below = pos.below();
        if (!level.isLoaded(below)) {
            return null;
        }

        BlockEntity entity = level.getBlockEntity(below);
        return isBurner(entity) ? entity : null;
    }

    public static int fuelKind(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        if (stack.is(SPECIAL_FUEL)) {
            return 2;
        }

        try {
            if (AbstractFurnaceBlockEntity.isFuel(stack)) {
                return 1;
            }
        } catch (Throwable ignored) {
        }

        return stack.is(REGULAR_FUEL) ? 1 : 0;
    }

    public static int heatOf(@Nullable BlockEntity entity) {
        if (entity == null) {
            return HEAT_NONE;
        }

        BlockState state = entity.getBlockState();
        for (Property<?> property : state.getProperties()) {
            if ("blaze".equals(property.getName())) {
                String value = String.valueOf(state.getValue(property)).toLowerCase(Locale.ROOT);
                return switch (value) {
                    case "seething" -> HEAT_SUPERHEATED;
                    case "kindled", "fading" -> HEAT_HEATED;
                    default -> HEAT_NONE;
                };
            }
        }
        return HEAT_NONE;
    }

    public static boolean fuel(@Nullable BlockEntity entity, ItemStack stack, boolean simulate) {
        if (entity == null || stack.isEmpty() || reflectFailed) {
            return false;
        }

        try {
            Method method = tryUpdateFuel;
            if (method == null) {
                Class<?> type = entity.getClass();
                while (type != null
                        && !"com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity".equals(type.getName())) {
                    type = type.getSuperclass();
                }
                if (type == null) {
                    return false;
                }

                method = type.getDeclaredMethod("tryUpdateFuel", ItemStack.class, boolean.class, boolean.class);
                method.setAccessible(true);
                tryUpdateFuel = method;
            }

            return Boolean.TRUE.equals(method.invoke(entity, stack.copyWithCount(1), false, simulate));
        } catch (Throwable error) {
            reflectFailed = true;
            SccLog.caught("create", "Blaze Burner fuel - SCC cannot fuel burners with this Create version", error);
            return false;
        }
    }

    @Nullable
    public static SccItemHandler fuelSlot(@Nullable Level level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return null;
        }

        BlockEntity burner = level.getBlockEntity(pos);
        if (!isBurner(burner)) {
            return null;
        }

        return new SccItemHandler() {
            @Override
            public int getSlots() {
                return 1;
            }

            @Override
            public ItemStack getStackInSlot(int slot) {
                return ItemStack.EMPTY;
            }

            @Override
            public void setStackInSlot(int slot, ItemStack stack) {
                throw new UnsupportedOperationException("burner fuel slot is insert-only");
            }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (stack.isEmpty() || fuelKind(stack) == 0) {
                    return stack;
                }
                return !fuel(burner, stack, simulate) ? stack : stack.copyWithCount(stack.getCount() - 1);
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return ItemStack.EMPTY;
            }

            @Override
            public int getSlotLimit(int slot) {
                return 1;
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return fuelKind(stack) > 0;
            }
        };
    }

    @Nullable
    public static List<FluidAmount> fluidInputs(@Nullable Object recipe) {
        return fluids(recipe, "getFluidIngredients");
    }

    @Nullable
    public static List<FluidAmount> fluidResults(@Nullable Object recipe) {
        return fluids(recipe, "getFluidResults");
    }

    @Nullable
    private static List<FluidAmount> fluids(@Nullable Object recipe, String getter) {
        Object value = recipe instanceof RecipeHolder<?> holder ? holder.value() : recipe;
        if (value == null || !value.getClass().getName().startsWith("com.simibubi.create.")) {
            return null;
        }

        try {
            Method method = value.getClass().getMethod(getter);
            if (!(method.invoke(value) instanceof Iterable<?> iterable)) {
                return null;
            }

            ArrayList<FluidAmount> result = new ArrayList<>();
            for (Object element : iterable) {
                if (element instanceof SccFluidStack fluid) {
                    if (!fluid.isEmpty()) {
                        result.add(new FluidAmount(fluidId(fluid), fluid.getAmount()));
                    }
                    continue;
                }

                if (element == null) {
                    continue;
                }

                Object matching;
                Object required;
                try {
                    matching = element.getClass().getMethod("getMatchingFluidStacks").invoke(element);
                    required = element.getClass().getMethod("getRequiredAmount").invoke(element);
                } catch (NoSuchMethodException ignored) {
                    matching = element.getClass().getMethod("getFluids").invoke(element);
                    required = element.getClass().getMethod("amount").invoke(element);
                }

                if (matching instanceof Object[] array) {
                    matching = Arrays.asList(array);
                }

                if (matching instanceof List<?> list && !list.isEmpty() && list.get(0) instanceof SccFluidStack fluid
                        && !fluid.isEmpty()) {
                    int amount = required instanceof Number number ? number.intValue() : fluid.getAmount();
                    if (amount > 0) {
                        result.add(new FluidAmount(fluidId(fluid), amount));
                    }
                }
            }
            return result;
        } catch (NoSuchMethodException ignored) {
            return null;
        } catch (Throwable error) {
            SccLog.caught("create", "fluids of " + value.getClass().getName(), error);
            return null;
        }
    }

    private static String fluidId(SccFluidStack stack) {
        return BuiltInRegistries.FLUID.getKey(stack.getFluid()).toString();
    }

    public static boolean isSaw(@Nullable BlockEntity entity) {
        if (entity == null) {
            return false;
        }

        for (Class<?> type = entity.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if ("com.simibubi.create.content.kinetics.saw.SawBlockEntity".equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    public static boolean sawFacesUp(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                && state.getValue(BlockStateProperties.FACING) == Direction.UP;
    }

    @Nullable
    public static SccItemHandler sawSlots(@Nullable Level level, BlockPos pos) {
        if (level == null || sawFailed || !level.isLoaded(pos)) {
            return null;
        }

        BlockEntity entity = level.getBlockEntity(pos);
        if (!isSaw(entity)) {
            return null;
        }

        SccItemHandler cached = SAW_SLOTS.get(entity);
        if (cached != null) {
            return cached;
        }

        try {
            Field field = sawInventory;
            if (field == null) {
                Class<?> type = entity.getClass();
                while (type != null && !"com.simibubi.create.content.kinetics.saw.SawBlockEntity".equals(type.getName())) {
                    type = type.getSuperclass();
                }
                if (type == null) {
                    return null;
                }
                field = type.getField("inventory");
                sawInventory = field;
            }

            Object inventory = field.get(entity);
            if (inventory instanceof SccItemStackHandler handler) {
                processingFields(inventory);
                ProcessingSlots slots = new ProcessingSlots(entity, handler, CreateKit::sawWorks);
                SAW_SLOTS.put(entity, slots);
                return slots;
            }
            return null;
        } catch (Throwable error) {
            sawFailed = true;
            SccLog.caught("create", "Mechanical Saw - SCC cannot reach the saw's inventory with this Create version", error);
            return null;
        }
    }

    private static boolean sawWorks(BlockEntity entity) {
        return !entity.isRemoved() && sawFacesUp(entity.getBlockState());
    }

    public static int steerSaw(@Nullable Level level, BlockPos pos, @Nullable String recipeId,
                               @Nullable Predicate<ItemStack> outputFilter) {
        if (level == null || level.isClientSide || steerFailed || sawFailed || !level.isLoaded(pos)) {
            return STEER_IDLE;
        }

        if ((recipeId == null || recipeId.isEmpty()) && outputFilter == null) {
            return STEER_IDLE;
        }

        BlockEntity entity = level.getBlockEntity(pos);
        if (!isSaw(entity)) {
            return STEER_IDLE;
        }

        try {
            Method recipes = sawRecipes;
            Field recipeIndex = sawRecipeIndex;
            Field inventoryField = sawInventory;
            if (recipes == null || recipeIndex == null || inventoryField == null) {
                Class<?> type = entity.getClass();
                while (type != null && !"com.simibubi.create.content.kinetics.saw.SawBlockEntity".equals(type.getName())) {
                    type = type.getSuperclass();
                }
                if (type == null) {
                    return STEER_IDLE;
                }

                recipes = type.getDeclaredMethod("getRecipes");
                recipes.setAccessible(true);
                recipeIndex = type.getDeclaredField("recipeIndex");
                recipeIndex.setAccessible(true);
                inventoryField = type.getField("inventory");
                sawRecipes = recipes;
                sawRecipeIndex = recipeIndex;
                sawInventory = inventoryField;
            }

            Object inventory = inventoryField.get(entity);
            if (!(inventory instanceof SccItemStackHandler handler)) {
                return STEER_IDLE;
            }

            processingFields(inventory);
            ItemStack input = handler.getStackInSlot(0);
            if (input.isEmpty() || appliedField.getBoolean(inventory)) {
                return STEER_IDLE;
            }

            if (!(recipes.invoke(entity) instanceof List<?> available) || available.isEmpty()) {
                return STEER_MISSING;
            }

            int wanted = -1;
            int byOutput = -1;
            for (int index = 0; index < available.size(); index++) {
                if (available.get(index) instanceof RecipeHolder<?> holder) {
                    if (recipeId != null && holder.id().toString().equals(recipeId)) {
                        wanted = index;
                        break;
                    }
                    if (byOutput < 0 && outputFilter != null) {
                        ItemStack result = holder.value().getResultItem(level.registryAccess());
                        if (!result.isEmpty() && outputFilter.test(result)) {
                            byOutput = index;
                        }
                    }
                }
            }

            int pick = wanted >= 0 ? wanted : byOutput;
            if (pick < 0) {
                return STEER_MISSING;
            }

            int current = recipeIndex.getInt(entity);
            if (current >= available.size() || current < 0) {
                current = 0;
            }

            if (current == pick) {
                return STEER_KEPT;
            }

            recipeIndex.setInt(entity, pick);
            float duration = durationField.getFloat(inventory);
            float remaining = remainingField.getFloat(inventory);
            if (remaining > 0.0F && duration > 0.0F) {
                int defaultDuration = 50;
                Recipe<?> recipe = ((RecipeHolder<?>) available.get(pick)).value();
                try {
                    if (recipe.getClass().getMethod("getProcessingDuration").invoke(recipe) instanceof Number number
                            && number.intValue() > 0) {
                        defaultDuration = number.intValue();
                    }
                } catch (NoSuchMethodException ignored) {
                }

                float newDuration = defaultDuration * Math.max(1, input.getCount() / 5);
                float done = Math.max(0.0F, duration - remaining);
                durationField.setFloat(inventory, newDuration);
                remainingField.setFloat(inventory, Math.max(1.0F, newDuration - done));
            }

            entity.setChanged();
            level.sendBlockUpdated(pos, entity.getBlockState(), entity.getBlockState(), 3);
            return STEER_CHANGED;
        } catch (Throwable error) {
            steerFailed = true;
            SccLog.caught("create", "Mechanical Saw recipe choice - SCC cannot pick the saw's recipe with this Create version", error);
            return STEER_IDLE;
        }
    }

    private static void processingFields(Object inventory) throws NoSuchFieldException {
        if (appliedField == null) {
            Class<?> type = inventory.getClass();
            remainingField = type.getField("remainingTime");
            durationField = type.getField("recipeDuration");
            appliedField = type.getField("appliedRecipe");
        }
    }

    @Nullable
    public static BlockPos crusherController(@Nullable Level level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return null;
        }

        ResourceLocation id = idAt(level, pos);
        if (CRUSHING_CONTROLLER.equals(id)) {
            return pos;
        }
        if (!CRUSHING_WHEEL.equals(id)) {
            return null;
        }

        for (Direction direction : Direction.values()) {
            BlockPos next = pos.relative(direction);
            if (level.isLoaded(next) && CRUSHING_CONTROLLER.equals(idAt(level, next))) {
                return next;
            }
        }
        return null;
    }

    @Nullable
    public static ResourceLocation machineAlias(@Nullable Level level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) {
            return null;
        }
        return CRUSHING_CONTROLLER.equals(idAt(level, pos)) ? CRUSHING_WHEEL : null;
    }

    public static boolean isCrusher(@Nullable BlockEntity entity) {
        if (entity == null) {
            return false;
        }

        for (Class<?> type = entity.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if ("com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity".equals(type.getName())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static SccItemHandler crusherSlots(@Nullable Level level, BlockPos pos) {
        if (crusherFailed || level == null) {
            return null;
        }

        BlockPos controller = crusherController(level, pos);
        if (controller == null) {
            return null;
        }

        BlockEntity entity = level.getBlockEntity(controller);
        if (!isCrusher(entity)) {
            return null;
        }

        SccItemHandler cached = CRUSHER_SLOTS.get(entity);
        if (cached != null) {
            return cached;
        }

        try {
            Field field = crusherInventory;
            if (field == null) {
                Class<?> type = entity.getClass();
                while (type != null
                        && !"com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity".equals(type.getName())) {
                    type = type.getSuperclass();
                }
                if (type == null) {
                    return null;
                }
                field = type.getField("inventory");
                crusherInventory = field;
            }

            Object inventory = field.get(entity);
            if (inventory instanceof SccItemStackHandler handler) {
                processingFields(inventory);
                ProcessingSlots slots = new ProcessingSlots(entity, handler, ignored -> !ignored.isRemoved());
                CRUSHER_SLOTS.put(entity, slots);
                return slots;
            }
            return null;
        } catch (Throwable error) {
            crusherFailed = true;
            SccLog.caught("create", "Crushing Wheels - SCC cannot reach the crusher's inventory with this Create version", error);
            return null;
        }
    }

    @Nullable
    public static SccItemHandler machineSlots(@Nullable Level level, BlockPos pos) {
        SccItemHandler slots = sawSlots(level, pos);
        return slots != null ? slots : crusherSlots(level, pos);
    }

    @Nullable
    public static SccItemHandler drainSlots(@Nullable Level level, BlockPos pos, Direction side) {
        if (level == null || !level.isLoaded(pos) || !ITEM_DRAIN.equals(idAt(level, pos))) {
            return null;
        }
        Direction exit = drainExit(level, pos, side);
        return PlatformCapabilities.getItemHandler(level, pos, exit.getOpposite());
    }

    private static Direction drainExit(Level level, BlockPos pos, Direction side) {
        ArrayList<Direction> order = new ArrayList<>(4);
        if (side.getAxis().isHorizontal()) {
            order.add(side);
        }
        for (Direction direction : Plane.HORIZONTAL) {
            if (direction != side) {
                order.add(direction);
            }
        }

        for (Direction direction : order) {
            BlockPos next = pos.relative(direction);
            if (level.isLoaded(next)) {
                BlockState state = level.getBlockState(next);
                if (Block.isFaceFull(state.getCollisionShape(level, next), direction.getOpposite())) {
                    return direction;
                }
            }
        }
        return order.get(0);
    }

    public static boolean isDrain(@Nullable Level level, BlockPos pos) {
        return level != null && level.isLoaded(pos) && ITEM_DRAIN.equals(idAt(level, pos));
    }

    public static ResourceLocation idAt(Level level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
    }

    @Nullable
    public static Float kineticSpeed(@Nullable Level level, BlockPos pos) {
        if (level == null || kineticFailed || !level.isLoaded(pos)) {
            return null;
        }

        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) {
            return null;
        }

        try {
            if (kinetic == null) {
                Class<?> type = Class.forName("com.simibubi.create.content.kinetics.base.KineticBlockEntity",
                        false, CreateKit.class.getClassLoader());
                getSpeed = type.getMethod("getSpeed");
                kinetic = type;
            }

            if (!kinetic.isInstance(entity)) {
                return null;
            }
            return getSpeed.invoke(entity) instanceof Number number ? number.floatValue() : null;
        } catch (ClassNotFoundException missing) {
            kineticFailed = true;
            return null;
        } catch (Throwable error) {
            kineticFailed = true;
            SccLog.caught("create", "rotation check - SCC cannot read Create speeds with this version", error);
            return null;
        }
    }

    public record FluidAmount(String id, int amount) {
    }

    private static final class ProcessingSlots implements SccItemHandler {
        private final BlockEntity owner;
        private final SccItemStackHandler inventory;
        private final Predicate<BlockEntity> works;

        ProcessingSlots(BlockEntity owner, SccItemStackHandler inventory, Predicate<BlockEntity> works) {
            this.owner = owner;
            this.inventory = inventory;
            this.works = works;
        }

        private boolean applied() {
            try {
                return appliedField.getBoolean(inventory);
            } catch (Throwable error) {
                return false;
            }
        }

        private boolean facesUp() {
            return works.test(owner);
        }

        @Override
        public int getSlots() {
            return inventory.getSlots();
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return inventory.getStackInSlot(slot);
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            inventory.setStackInSlot(slot, stack);
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return !facesUp() ? stack : inventory.insertItem(slot, stack, simulate);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0 || !applied()) {
                return ItemStack.EMPTY;
            }

            ItemStack current = inventory.getStackInSlot(slot);
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }

            int taken = Math.min(amount, current.getCount());
            ItemStack extracted = current.copyWithCount(taken);
            if (!simulate) {
                inventory.setStackInSlot(slot, current.copyWithCount(current.getCount() - taken));
                boolean empty = true;
                for (int index = 0; index < inventory.getSlots(); index++) {
                    if (!inventory.getStackInSlot(index).isEmpty()) {
                        empty = false;
                        break;
                    }
                }

                if (empty) {
                    try {
                        appliedField.setBoolean(inventory, false);
                        durationField.setFloat(inventory, 0.0F);
                        remainingField.setFloat(inventory, -1.0F);
                    } catch (Throwable ignored) {
                    }
                }

                owner.setChanged();
                Level level = owner.getLevel();
                if (level != null) {
                    level.sendBlockUpdated(owner.getBlockPos(), owner.getBlockState(), owner.getBlockState(), 3);
                }
            }

            return extracted;
        }

        @Override
        public int getSlotLimit(int slot) {
            return inventory.getSlotLimit(slot);
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return facesUp() && inventory.isItemValid(slot, stack);
        }
    }
}
