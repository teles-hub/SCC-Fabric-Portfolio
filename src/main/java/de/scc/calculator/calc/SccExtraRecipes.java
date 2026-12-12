package de.scc.calculator.calc;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.storage.SccItemStackHandler;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.ComposterBlock;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.Nullable;

/** Fabric implementation of SCC's synthetic vanilla-only recipes. */
public final class SccExtraRecipes {
    public static final ResourceLocation DIRECT = id("network");
    public static final ResourceLocation COMPOSTING = id("composting");
    public static final int BOTTLE_MB = 250;
    private static final int BUCKET_MB = 1000;
    // 1.7.1 derives tank-fed variants of crafting recipes from the filled-bucket ones.
    private static final String FLUID_CRAFT = "scc:fluid_craft/";
    // 1.7.1 ids container fill steps as scc:fill_bucket/<fluid namespace>/<path>.
    private static final String FILL_BUCKET = "scc:fill_bucket/";

    private SccExtraRecipes() { }

    public static boolean isDirect(ResourceLocation type) {
        return DIRECT.equals(type);
    }

    public static boolean isComposting(ResourceLocation type) {
        return COMPOSTING.equals(type);
    }

    public static StackKey waterBottle() {
        try {
            ItemStack bottle = new ItemStack(Items.POTION);
            bottle.set(net.minecraft.core.component.DataComponents.POTION_CONTENTS, new PotionContents(Potions.WATER));
            return StackKey.of(bottle);
        } catch (Throwable error) {
            SccLog.caught("analysis", "Could not create water bottle stack key", error);
            return null;
        }
    }

    public static void add(RecipeBook book) {
        if (book == null) return;
        addBottle(book);
        addContainers(book);
        addFluidCrafts(book);
        addComposting(book);
    }

    private static void addBottle(RecipeBook book) {
        StackKey waterBottle = waterBottle();
        StackKey glassBottle = StackKey.of(Items.GLASS_BOTTLE);
        if (waterBottle == null || glassBottle == null) return;
        book.add(new SccRecipe("scc:fill_bottle", DIRECT, "SCC", waterBottle, 1,
                List.of(new SccRecipe.Input(List.of(glassBottle), 1, true)),
                List.of(new SccRecipe.Fluid("minecraft:water", BOTTLE_MB))));
    }

    /**
     * 1.7.1 {@code addContainers}: every source fluid whose bucket item exposes a
     * Fabric {@link FluidStorage#ITEM} handler gets a "fill this container from a
     * tank" step. The handler is drained and refilled for real, so only containers
     * that round-trip exactly are registered.
     */
    private static void addContainers(RecipeBook book) {
        int added = 0;
        for (Fluid fluid : BuiltInRegistries.FLUID) {
            try {
                if (addContainer(book, fluid)) added++;
            } catch (Throwable ignored) {
                // One broken fluid container must not abort the registry sweep.
            }
        }
        SccLog.warn("analysis", added + " fill steps for containers added (bucket from tank)");
    }

    private static boolean addContainer(RecipeBook book, @Nullable Fluid fluid) {
        if (fluid == null || fluid == Fluids.EMPTY) return false;
        if (!fluid.isSource(fluid.defaultFluidState())) return false;
        ResourceLocation fluidId = BuiltInRegistries.FLUID.getKey(fluid);
        if (fluidId == null) return false;
        Item bucketItem = fluid.getBucket();
        if (bucketItem == null || bucketItem == Items.AIR) return false;

        ItemStack filled = new ItemStack(bucketItem);
        StackKey filledKey = StackKey.of(filled.copy());
        if (filledKey == null) return false;
        FluidVariant variant = FluidVariant.of(fluid);

        SccItemStackHandler drain = new SccItemStackHandler(1);
        drain.setStackInSlot(0, filled.copyWithCount(1));
        Storage<FluidVariant> storage = ContainerItemContext.ofSingleSlot(drain.getSlot(0)).find(FluidStorage.ITEM);
        if (storage == null) return false;
        long drained;
        try (Transaction transaction = SccTransactions.open()) {
            drained = storage.extract(variant, BUCKET_MB, transaction);
            if (drained <= 0) return false;
            transaction.commit();
        }

        ItemStack container = drain.getStackInSlot(0);
        if (container.isEmpty() || container.getCount() != 1) return false;
        StackKey containerKey = StackKey.of(container.copy());
        if (containerKey == null || containerKey.equals(filledKey)) return false;

        SccItemStackHandler refill = new SccItemStackHandler(1);
        refill.setStackInSlot(0, container.copyWithCount(1));
        Storage<FluidVariant> back = ContainerItemContext.ofSingleSlot(refill.getSlot(0)).find(FluidStorage.ITEM);
        if (back == null) return false;
        try (Transaction transaction = SccTransactions.open()) {
            if (back.insert(variant, drained, transaction) != drained) return false;
            transaction.commit();
        }

        ItemStack result = refill.getStackInSlot(0);
        if (result.getCount() != 1 || !ItemStack.isSameItemSameComponents(result, filled)) return false;

        book.add(new SccRecipe(FILL_BUCKET + fluidId.getNamespace() + "/" + fluidId.getPath(),
                DIRECT, "SCC", filledKey, 1,
                List.of(new SccRecipe.Input(List.of(containerKey), 1, true)),
                List.of(new SccRecipe.Fluid(fluidId.toString(), (int) drained))));
        return true;
    }

    /**
     * 1.7.1 {@code addFluidCrafts}: a crafting recipe that consumes a filled
     * bucket becomes a variant that takes the same fluid from a network tank.
     */
    private static void addFluidCrafts(RecipeBook book) {
        Map<StackKey, SccRecipe> buckets = new HashMap<>();
        for (SccRecipe recipe : book.all().values()) {
            if (recipe.id().startsWith(FILL_BUCKET)) buckets.put(recipe.output(), recipe);
        }
        if (buckets.isEmpty()) return;
        List<SccRecipe> converted = new ArrayList<>();
        for (SccRecipe recipe : book.all().values()) {
            if (!recipe.typeId().toString().startsWith("minecraft:crafting") || recipe.chancy()) continue;
            try {
                SccRecipe fluidRecipe = withoutBuckets(recipe, buckets);
                if (fluidRecipe != null) converted.add(fluidRecipe);
            } catch (Throwable ignored) {
                // One malformed recipe must not abort the whole derivation.
            }
        }
        for (SccRecipe recipe : converted) book.add(recipe);
        SccLog.warn("analysis", converted.size() + " crafting recipes can take their fluid from a tank");
    }

    @Nullable
    private static SccRecipe withoutBuckets(SccRecipe recipe, Map<StackKey, SccRecipe> buckets) {
        List<SccRecipe.Input> inputs = new ArrayList<>();
        Map<String, Integer> fluids = new LinkedHashMap<>();
        for (SccRecipe.Fluid fluid : recipe.fluids()) {
            fluids.merge(fluid.id(), fluid.amount(), Integer::sum);
        }
        boolean replaced = false;
        for (SccRecipe.Input input : recipe.inputs()) {
            SccRecipe bucket = null;
            for (StackKey option : input.options()) {
                SccRecipe candidate = buckets.get(option);
                if (candidate != null && returnsEmpty(option, candidate)) {
                    bucket = candidate;
                    break;
                }
            }
            if (bucket == null) {
                for (StackKey option : input.options()) {
                    if (!RecipeUtil.containerReturn(option.display()).isEmpty()) return null;
                }
                inputs.add(input);
            } else {
                if (!input.consumed()) return null;
                for (SccRecipe.Fluid fluid : bucket.fluids()) {
                    fluids.merge(fluid.id(), fluid.amount() * input.count(), Integer::sum);
                }
                replaced = true;
            }
        }
        if (!replaced) return null;
        List<SccRecipe.Fluid> resultFluids = new ArrayList<>();
        fluids.forEach((id, amount) -> resultFluids.add(new SccRecipe.Fluid(id, amount)));
        return new SccRecipe(FLUID_CRAFT + recipe.id().replace(':', '/'), DIRECT, "SCC",
                recipe.output(), recipe.outputCount(), inputs, resultFluids);
    }

    private static boolean returnsEmpty(StackKey option, SccRecipe bucket) {
        ItemStack remaining = RecipeUtil.containerReturn(option.display());
        if (!remaining.isEmpty() && !bucket.inputs().isEmpty()) {
            StackKey key = StackKey.of(remaining.copy());
            return key != null && bucket.inputs().get(0).options().contains(key);
        }
        return false;
    }

    private static void addComposting(RecipeBook book) {        StackKey boneMeal = StackKey.of(Items.BONE_MEAL);
        if (boneMeal == null) return;

        Map<Integer, List<StackKey>> byChance = new TreeMap<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR || item == Items.BONE_MEAL) continue;
            float compostChance;
            try {
                compostChance = ComposterBlock.COMPOSTABLES.getFloat(item);
            } catch (Throwable ignored) {
                continue;
            }
            if (!(compostChance > 0.0f)) continue;
            StackKey input = StackKey.of(item);
            if (input == null) continue;
            int chancePercent = Math.max(1, Math.min(100, Math.round(compostChance * 100.0f)));
            byChance.computeIfAbsent(chancePercent, ignored -> new ArrayList<>()).add(input);
        }

        String typeName = Component.translatable("scc.type.composting").getString();
        int added = 0;
        for (Map.Entry<Integer, List<StackKey>> entry : byChance.entrySet()) {
            List<StackKey> options = entry.getValue();
            // 1.7.1 orders each group vanilla first, then by the item id string.
            options.sort(Comparator.<StackKey, Boolean>comparing(
                            key -> !"minecraft".equals(BuiltInRegistries.ITEM.getKey(key.item()).getNamespace()))
                    .thenComparing(key -> BuiltInRegistries.ITEM.getKey(key.item()).toString()));
            float layerChance = entry.getKey() / 100.0f;
            float effectiveChance = layerChance / (layerChance + 6.0f);
            SccRecipe recipe = new SccRecipe("scc:composting/" + entry.getKey(), COMPOSTING, typeName,
                    boneMeal, 1,
                    List.of(new SccRecipe.Input(List.copyOf(options), 1, true)), List.of(), effectiveChance);
            book.add(recipe);
            added++;
        }
        if (added > 0) book.addCatalyst(COMPOSTING.toString(), "minecraft:composter");
        SccLog.info("analysis", "Added " + added + " synthetic composting recipe groups");
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("scc", path);
    }
}
