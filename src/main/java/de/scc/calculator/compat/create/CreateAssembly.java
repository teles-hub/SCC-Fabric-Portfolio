package de.scc.calculator.compat.create;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Reads Create's sequenced assembly recipes through reflection, exactly as SCC
 * 1.6.5 did. Create is not part of this Fabric build: no Create class is ever
 * found, so every entry point keeps the original absence guard and returns the
 * same empty result it returned when Create was missing on NeoForge.
 */
public final class CreateAssembly {
    public static final ResourceLocation TYPE = ResourceLocation.fromNamespaceAndPath("create", "sequenced_assembly");
    public static final String DEPLOYING = "create:deploying";
    public static final String ITEM_APPLICATION = "create:item_application";
    private static final String AS_DEPLOYING = "_using_deployer";
    private static final Map<String, String[]> STATIONS = Map.of(
            "create:filling", new String[]{"create:spout_filling", "create:spout"},
            "create:pressing", new String[]{"create:pressing", "create:mechanical_press"},
            "create:deploying", new String[]{"create:deploying", "create:deployer"},
            "create:cutting", new String[]{"create:sawing", "create:mechanical_saw"});
    private static final Map<Object, Info> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Info NONE = new Info(Ingredient.EMPTY, List.of(), 0, ItemStack.EMPTY);
    @Nullable
    private static volatile DataComponentType<?> component;
    private static volatile boolean componentLooked;
    @Nullable
    private static volatile Class<?> progressClass;
    private static volatile Constructor<?> progressMaker;
    @Nullable
    private static volatile Ingredient sandpaper;
    private static volatile boolean sandpaperLooked;

    private CreateAssembly() {
    }

    public static boolean isAssembly(@Nullable Object recipe) {
        return read(recipe) != null;
    }

    @Nullable
    public static Info read(@Nullable Object recipe) {
        Object value = recipe instanceof RecipeHolder<?> holder ? holder.value() : recipe;
        if (value == null || !isA(value.getClass(), "com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe")) {
            return null;
        }

        Info cached = CACHE.get(value);
        if (cached != null) {
            return cached == NONE ? null : cached;
        }

        Info parsed = parse(value);
        CACHE.put(value, parsed == null ? NONE : parsed);
        return parsed;
    }

    @Nullable
    public static Info byId(@Nullable Level level, @Nullable String recipeId) {
        if (level == null || recipeId == null || recipeId.isEmpty()) {
            return null;
        }

        ResourceLocation id = ResourceLocation.tryParse(recipeId);
        if (id == null) {
            return null;
        }

        try {
            Optional<RecipeHolder<?>> found = level.getRecipeManager().byKey(id);
            return found.isPresent() ? read(found.get().value()) : null;
        } catch (Throwable error) {
            return null;
        }
    }

    private static Info parse(Object recipe) {
        try {
            Class<?> type = recipe.getClass();
            Ingredient base = (Ingredient) type.getMethod("getIngredient").invoke(recipe);
            int loops = ((Number) type.getMethod("getLoops").invoke(recipe)).intValue();
            ItemStack transitional = (ItemStack) type.getMethod("getTransitionalItem").invoke(recipe);
            List<?> sequence = (List<?>) type.getMethod("getSequence").invoke(recipe);
            ArrayList<Step> steps = new ArrayList<>(sequence.size());
            for (Object step : sequence) {
                steps.add(stepOf(step.getClass().getMethod("getRecipe").invoke(step)));
            }

            if (progressClass == null) {
                progressClass = findProgressClass(type);
            }

            return new Info(base, List.copyOf(steps), Math.max(1, loops), transitional.copy());
        } catch (Throwable error) {
            SccLog.caught("create", "sequenced assembly not readable: " + recipe.getClass().getName(), error);
            return null;
        }
    }

    private static Step stepOf(Object recipe) {
        String kind = "?";
        try {
            if (recipe.getClass().getMethod("getType").invoke(recipe) instanceof RecipeType<?> type) {
                ResourceLocation id = BuiltInRegistries.RECIPE_TYPE.getKey(type);
                if (id != null) {
                    kind = id.toString();
                }
            }
        } catch (Throwable ignored) {
        }

        Ingredient held = null;
        if (isA(recipe.getClass(), "com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe")) {
            try {
                held = (Ingredient) recipe.getClass().getMethod("getRequiredHeldItem").invoke(recipe);
            } catch (Throwable ignored) {
            }
        }

        boolean hasFluids = false;
        try {
            hasFluids = recipe.getClass().getMethod("getFluidIngredients").invoke(recipe) instanceof List<?> list
                    && !list.isEmpty();
        } catch (Throwable ignored) {
        }

        List<CreateKit.FluidAmount> fluids = hasFluids ? CreateKit.fluidInputs(recipe) : null;
        return new Step(kind, held, hasFluids, fluids);
    }

    private static boolean isA(Class<?> type, String name) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (name.equals(current.getName())) {
                return true;
            }
        }
        return false;
    }

    public static List<SccRecipe.Input> inputs(Info info) {
        ArrayList<SccRecipe.Input> inputs = new ArrayList<>();
        List<StackKey> base = RecipeUtil.options(info.base());
        if (!base.isEmpty()) {
            inputs.add(new SccRecipe.Input(RecipeUtil.capOptions(base), 1, true));
        }

        LinkedHashMap<List<StackKey>, Integer> held = new LinkedHashMap<>();
        for (Step step : info.steps()) {
            if (step.held() != null) {
                List<StackKey> options = RecipeUtil.options(step.held());
                if (!options.isEmpty()) {
                    held.merge(options, info.loops(), Integer::sum);
                }
            }
        }

        held.forEach((options, count) -> inputs.add(new SccRecipe.Input(RecipeUtil.capOptions(options), count, true)));
        return inputs;
    }

    @Nullable
    private static DataComponentType<?> component() {
        if (!componentLooked) {
            component = BuiltInRegistries.DATA_COMPONENT_TYPE.get(TYPE);
            componentLooked = true;
        }
        return component;
    }

    public static boolean isTransitional(ItemStack stack) {
        DataComponentType<?> type = component();
        return type != null && !stack.isEmpty() && stack.has(type);
    }

    @Nullable
    public static Progress progressOf(ItemStack stack) {
        DataComponentType<?> type = component();
        if (type == null || stack.isEmpty()) {
            return null;
        }

        Object value = stack.get(type);
        if (value == null) {
            return null;
        }

        try {
            Object id = value.getClass().getMethod("id").invoke(value);
            Object step = value.getClass().getMethod("step").invoke(value);
            if (id instanceof ResourceLocation location && step instanceof Number number) {
                return new Progress(location.toString(), number.intValue());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Nullable
    private static Class<?> findProgressClass(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if ("com.simibubi.create.content.processing.sequenced.SequencedAssemblyRecipe".equals(current.getName())) {
                for (Class<?> nested : current.getDeclaredClasses()) {
                    if (nested.isRecord() && nested.getSimpleName().equals("SequencedAssembly")) {
                        return nested;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    public static ItemStack transitionalAt(Info info, ResourceLocation recipeId, int step) {
        DataComponentType<?> type = component();
        Class<?> progressType = progressClass;
        if (type == null || progressType == null || info.transitional().isEmpty() || info.steps().isEmpty()) {
            return null;
        }

        try {
            Constructor<?> maker = progressMaker;
            if (maker == null) {
                maker = progressType.getDeclaredConstructor(ResourceLocation.class, int.class, float.class);
                maker.setAccessible(true);
                progressMaker = maker;
            }

            float progress = (float) step / (info.steps().size() * info.loops());
            Object value = maker.newInstance(recipeId, step, progress);
            ItemStack stack = info.transitional().copyWithCount(1);
            setComponent(stack, type, value);
            return stack;
        } catch (Throwable error) {
            SccLog.caught("create", "sequenced assembly piece not buildable", error);
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void setComponent(ItemStack stack, DataComponentType<?> type, Object value) {
        stack.set((DataComponentType) type, value);
    }

    public static boolean handOff(@Nullable Level level, ItemStack stack) {
        Progress progress = progressOf(stack);
        if (progress == null) {
            return false;
        }

        Info info = byId(level, progress.recipeId());
        return info != null && !info.deployOnly() && info.heldAt(progress.step()) == null;
    }

    public static List<CreateKit.FluidAmount> fluids(Info info) {
        LinkedHashMap<String, Integer> totals = new LinkedHashMap<>();
        for (Step step : info.steps()) {
            for (CreateKit.FluidAmount fluid : step.fluids()) {
                totals.merge(fluid.id(), fluid.amount() * info.loops(), Integer::sum);
            }
        }

        ArrayList<CreateKit.FluidAmount> result = new ArrayList<>();
        totals.forEach((id, amount) -> result.add(new CreateKit.FluidAmount(id, amount)));
        return result;
    }

    @Nullable
    public static Need neededFor(@Nullable Level level, ItemStack stack, @Nullable String recipeId) {
        if (level == null || stack.isEmpty()) {
            return null;
        }

        Progress progress = progressOf(stack);
        if (progress != null) {
            Info info = byId(level, progress.recipeId());
            return info == null ? null : new Need(info.heldAt(progress.step()), info.kindAt(progress.step()), true);
        }

        if (recipeId == null || recipeId.isEmpty()) {
            return null;
        }

        Info info = byId(level, recipeId);
        if (info != null) {
            return !info.base().test(stack) ? null : new Need(info.heldAt(0), info.kindAt(0), true);
        }

        Use use = application(level, recipeId);
        return use != null && use.workpiece().test(stack) ? new Need(use.held(), "create:deploying", false) : null;
    }

    @Nullable
    public static Use application(@Nullable Level level, @Nullable String recipeId) {
        if (level == null || recipeId == null || recipeId.isEmpty()) {
            return null;
        }

        try {
            Object recipe = deployerRecipe(level, recipeId);
            if (recipe == null) {
                return null;
            }

            if (isA(recipe.getClass(), "com.simibubi.create.content.kinetics.deployer.ItemApplicationRecipe")) {
                Ingredient workpiece = (Ingredient) recipe.getClass().getMethod("getProcessedItem").invoke(recipe);
                Ingredient held = (Ingredient) recipe.getClass().getMethod("getRequiredHeldItem").invoke(recipe);
                return new Use(workpiece, held);
            }

            if (isA(recipe.getClass(), "com.simibubi.create.content.equipment.sandPaper.SandPaperPolishingRecipe")) {
                List<?> ingredients = recipe instanceof Recipe<?> r ? r.getIngredients() : List.of();
                if (!ingredients.isEmpty() && ingredients.get(0) instanceof Ingredient workpiece) {
                    Ingredient sandpaper = sandpaper();
                    return sandpaper == null ? null : new Use(workpiece, sandpaper);
                }
                return null;
            }

            return null;
        } catch (Throwable error) {
            return null;
        }
    }

    @Nullable
    private static Object deployerRecipe(Level level, String recipeId) {
        ResourceLocation id = ResourceLocation.tryParse(recipeId);
        if (id == null) {
            return null;
        }

        Optional<RecipeHolder<?>> found = level.getRecipeManager().byKey(id);
        if (found.isEmpty() && id.getPath().endsWith(AS_DEPLOYING)) {
            ResourceLocation base = ResourceLocation.fromNamespaceAndPath(id.getNamespace(),
                    id.getPath().substring(0, id.getPath().length() - AS_DEPLOYING.length()));
            found = level.getRecipeManager().byKey(base);
        }
        return found.isEmpty() ? null : found.get().value();
    }

    @Nullable
    public static String deployerRefuses(@Nullable Level level, @Nullable String recipeId) {
        if (level == null || recipeId == null) {
            return null;
        }

        ResourceLocation id = ResourceLocation.tryParse(recipeId);
        if (id == null || !id.getPath().endsWith(AS_DEPLOYING)) {
            return null;
        }

        try {
            if (level.getRecipeManager().getRecipes().isEmpty()) {
                return null;
            }
            if (level.getRecipeManager().byKey(id).isPresent()) {
                return null;
            }
        } catch (Throwable error) {
            return null;
        }

        return application(level, recipeId) == null ? "unreadable deployer copy" : null;
    }

    @Nullable
    private static Ingredient sandpaper() {
        if (!sandpaperLooked) {
            ArrayList<Item> items = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (isA(item.getClass(), "com.simibubi.create.content.equipment.sandPaper.SandPaperItem")) {
                    items.add(item);
                }
            }
            sandpaper = items.isEmpty() ? null : Ingredient.of(items.toArray(new Item[0]));
            sandpaperLooked = true;
        }
        return sandpaper;
    }

    public static boolean isWorkpiece(@Nullable Level level, @Nullable String recipeId, ItemStack stack) {
        if (level == null || recipeId == null || stack.isEmpty()) {
            return false;
        }

        Info info = byId(level, recipeId);
        if (info != null) {
            if (info.base().test(stack)) {
                return true;
            }
            Progress progress = progressOf(stack);
            return progress != null && progress.recipeId().equals(recipeId) && info.heldAt(progress.step()) != null;
        }

        Use use = application(level, recipeId);
        return use != null && use.workpiece().test(stack);
    }

    public static boolean isPart(@Nullable Level level, @Nullable String recipeId, ItemStack stack) {
        if (level == null || recipeId == null || stack.isEmpty()) {
            return false;
        }

        Info info = byId(level, recipeId);
        if (info != null) {
            for (Step step : info.steps()) {
                if (step.held() != null && step.held().test(stack)) {
                    return true;
                }
            }
            return false;
        }

        Use use = application(level, recipeId);
        return use != null && use.held().test(stack);
    }

    @Nullable
    public static String whyNot(@Nullable Level level, @Nullable String recipeId) {
        Info info = byId(level, recipeId);
        if (info == null) {
            return "unreadable";
        }

        if (info.deployOnly()) {
            return null;
        }

        LinkedHashSet<String> missing = new LinkedHashSet<>();
        for (Segment segment : info.segments()) {
            if (segment.category() == null) {
                missing.add(segment.kind());
            }
        }
        return missing.isEmpty() ? null : String.join(", ", missing);
    }

    public record Info(Ingredient base, List<Step> steps, int loops, ItemStack transitional) {
        public int total() {
            return steps.size() * Math.max(1, loops);
        }

        public List<String> unsupported() {
            LinkedHashSet<String> kinds = new LinkedHashSet<>();
            for (Step step : steps) {
                if (!step.deploying()) {
                    kinds.add(step.kind());
                }
            }
            return List.copyOf(kinds);
        }

        public boolean deployOnly() {
            return !steps.isEmpty() && unsupported().isEmpty();
        }

        public List<Segment> segments() {
            ArrayList<Segment> segments = new ArrayList<>();
            int total = total();
            int from = 0;
            String current = null;
            ArrayList<Ingredient> held = new ArrayList<>();
            LinkedHashMap<String, Integer> fluids = new LinkedHashMap<>();

            for (int index = 0; index <= total; index++) {
                Step step = index < total ? steps.get(index % steps.size()) : null;
                String kind = step == null ? null
                        : step.deploying() ? "create:deploying"
                        : "create:deploying".equals(step.kind()) ? "?" : step.kind();
                boolean fluidSwitch = step != null && current != null && kind.equals(current)
                        && !step.fluids().isEmpty() && !fluids.isEmpty()
                        && !fluids.containsKey(step.fluids().get(0).id());
                if (current != null && (step == null || !kind.equals(current) || fluidSwitch)) {
                    ArrayList<CreateKit.FluidAmount> amounts = new ArrayList<>();
                    fluids.forEach((id, amount) -> amounts.add(new CreateKit.FluidAmount(id, amount)));
                    segments.add(new Segment(from, index, current, List.copyOf(held), List.copyOf(amounts)));
                    from = index;
                    held.clear();
                    fluids.clear();
                }

                if (step == null) {
                    break;
                }

                current = kind;
                if (step.deploying()) {
                    held.add(step.held());
                }
                for (CreateKit.FluidAmount fluid : step.fluids()) {
                    fluids.merge(fluid.id(), fluid.amount(), Integer::sum);
                }
            }
            return segments;
        }

        @Nullable
        public Ingredient heldAt(int step) {
            if (steps.isEmpty()) {
                return null;
            }
            Step value = steps.get(Math.floorMod(step, steps.size()));
            return value.deploying() ? value.held() : null;
        }

        public String kindAt(int step) {
            return steps.isEmpty() ? "?" : steps.get(Math.floorMod(step, steps.size())).kind();
        }
    }

    public record Need(@Nullable Ingredient held, String kind, boolean assembly) {
    }

    public record Progress(String recipeId, int step) {
    }

    public record Segment(int from, int to, String kind, List<Ingredient> held, List<CreateKit.FluidAmount> fluids) {
        @Nullable
        public String category() {
            String[] station = STATIONS.get(kind);
            return station == null ? null : station[0];
        }

        public String machine() {
            String[] station = STATIONS.get(kind);
            return station == null ? kind : station[1];
        }
    }

    public record Step(String kind, @Nullable Ingredient held, boolean fluid, List<CreateKit.FluidAmount> fluids) {
        public Step {
            fluids = fluids == null ? List.of() : List.copyOf(fluids);
        }

        public boolean deploying() {
            return "create:deploying".equals(kind) && held != null;
        }
    }

    public record Use(Ingredient workpiece, Ingredient held) {
    }
}
