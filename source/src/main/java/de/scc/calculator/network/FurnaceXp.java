package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.platform.storage.SccFluidStack;
import de.scc.calculator.platform.storage.SccTransactions;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Turns the experience a vanilla furnace has accumulated into liquid experience
 * in the network (SCC 1.7.1 {@code FurnaceXp}).
 *
 * <p>The furnace keeps its own XP in {@code recipesUsed}; this class converts the
 * counter into XP points and inserts them as fluid, then decrements the counter so
 * the same experience is never collected twice.</p>
 *
 * <p>Fabric adaptations, all behaviour-preserving:</p>
 * <ul>
 *   <li>NeoForge {@code Tags.Fluids.EXPERIENCE} does not exist here; the
 *       conventional {@code c:experience} tag is used, plus the registry-path
 *       convention already used by {@link XpRepair} ({@code experience},
 *       {@code xp}, {@code *_experience}) so packs without the tag still work.</li>
 *   <li>NeoForge {@code NetworkView.insertFluid(FluidStack, boolean)} has no direct
 *       port equivalent; insertion goes through the aggregate Fabric
 *       {@link Storage} with {@link SccTransactions}, converting mB to droplets via
 *       {@link SccFluidStack#DROPLETS_PER_MB}. Amounts are accounted in whole mB,
 *       exactly like the 1.7.1 fluid stacks.</li>
 *   <li>{@code recipesUsed} is private vanilla state whose name is remapped in
 *       production, so it is located by its stable fastutil type
 *       ({@code Object2IntMap}) instead of by name.</li>
 * </ul>
 */
final class FurnaceXp {
    /** Conventional replacement for NeoForge's experience fluid tag. */
    private static final TagKey<Fluid> EXPERIENCE = TagKey.create(Registries.FLUID,
            ResourceLocation.fromNamespaceAndPath("c", "experience"));
    private static final int MB_PER_XP = 20;

    @Nullable
    private static Field recipesUsed;
    private static boolean missing;

    private FurnaceXp() {
    }

    /**
     * Collects the XP of the furnace behind {@code calculator} into {@code view}.
     *
     * @return the XP points actually inserted this call, or {@code 0}
     */
    static int collect(ProcessingCalculatorBlockEntity calculator, SccNetworkView view) {
        if (!SccServerConfig.get().furnaceXp) {
            return 0;
        }

        if (!(calculator.getLevel() instanceof ServerLevel level)) {
            return 0;
        }
        if (!(level.getBlockEntity(calculator.machinePos()) instanceof AbstractFurnaceBlockEntity furnace)) {
            return 0;
        }

        Object2IntMap<ResourceLocation> used = used(furnace);
        if (used == null || used.isEmpty()) {
            return 0;
        }

        List<Fluid> candidates = null;
        int xp = 0;
        int millibuckets = 0;
        Fluid lastFluid = null;
        int smelts = 0;
        ObjectIterator<Object2IntMap.Entry<ResourceLocation>> iterator = used.object2IntEntrySet().iterator();

        while (iterator.hasNext()) {
            Object2IntMap.Entry<ResourceLocation> entry = iterator.next();
            int cooked = entry.getIntValue();
            if (cooked <= 0) {
                continue;
            }
            float perSmelt = level.getRecipeManager()
                    .byKey(entry.getKey())
                    .map(holder -> holder.value() instanceof AbstractCookingRecipe cooking
                            ? cooking.getExperience() : 0.0F)
                    .orElse(0.0F);
            if (perSmelt <= 0.0F) {
                continue;
            }
            if (candidates == null) {
                candidates = candidates(view);
                if (candidates.isEmpty()) {
                    return 0;
                }
            }

            int wantedXp = Mth.ceil(cooked * perSmelt);
            Fluid target = null;
            int room = 0;
            for (Fluid fluid : candidates) {
                room = roomFor(view, fluid, wantedXp);
                if (room > 0) {
                    target = fluid;
                    break;
                }
            }
            if (target == null) {
                break;
            }

            int taken = cooked;
            if (room < wantedXp) {
                taken = Math.min(cooked, (int) Math.floor(room / perSmelt));
                if (taken <= 0) {
                    continue;
                }
            }

            int points = Math.min(room, points(level, taken, perSmelt));
            int amount = points * MB_PER_XP;
            if (amount > 0) {
                amount = insertMb(view, target, amount, false);
            }

            xp += amount / MB_PER_XP;
            millibuckets += amount;
            lastFluid = target;
            smelts += taken;
            if (taken >= cooked) {
                iterator.remove();
            } else {
                entry.setValue(cooked - taken);
            }
        }

        if (smelts > 0) {
            furnace.setChanged();
            SccLog.info("machine", "furnace xp: " + smelts + " smelts -> " + xp + " XP ("
                    + millibuckets + " mB " + BuiltInRegistries.FLUID.getKey(lastFluid) + ") from "
                    + BuiltInRegistries.BLOCK.getKey(furnace.getBlockState().getBlock()) + " at "
                    + furnace.getBlockPos().getX() + " " + furnace.getBlockPos().getY() + " "
                    + furnace.getBlockPos().getZ() + " into the network, "
                    + used.values().intStream().sum() + " smelts left in the furnace");
        }

        return xp;
    }

    /** Exact XP with the fractional remainder rolled, like the 1.7.1 original. */
    private static int points(ServerLevel level, int smelts, float perSmelt) {
        float exact = smelts * perSmelt;
        int whole = Mth.floor(exact);
        float fraction = Mth.frac(exact);
        if (fraction != 0.0F && level.random.nextFloat() < fraction) {
            whole++;
        }
        return whole;
    }

    /** XP points that still fit in the network, measured by a simulated insert. */
    private static int roomFor(SccNetworkView view, Fluid fluid, int xp) {
        int wanted = (int) Math.min(Integer.MAX_VALUE, (long) xp * MB_PER_XP);
        return insertMb(view, fluid, wanted, true) / MB_PER_XP;
    }

    /**
     * Inserts up to {@code millibuckets} of {@code fluid} into the network.
     *
     * @return the whole mB actually inserted (floored, like the 1.7.1 mB stacks)
     */
    private static int insertMb(SccNetworkView view, Fluid fluid, int millibuckets, boolean simulate) {
        if (fluid == null || fluid == Fluids.EMPTY || millibuckets <= 0) {
            return 0;
        }
        Storage<FluidVariant> storage = view.fluidTransferStorage();
        long droplets = (long) millibuckets * SccFluidStack.DROPLETS_PER_MB;
        try (Transaction transaction = SccTransactions.open()) {
            long inserted = storage.insert(FluidVariant.of(fluid), droplets, transaction);
            if (!simulate && inserted > 0L) {
                transaction.commit();
            }
            return (int) Math.min(Integer.MAX_VALUE, inserted / SccFluidStack.DROPLETS_PER_MB);
        }
    }

    /**
     * Fluids already stored in the network plus every registered experience fluid.
     * The tag list replaces NeoForge's {@code Fluids.EXPERIENCE} registry tag.
     */
    private static List<Fluid> candidates(SccNetworkView view) {
        List<Fluid> result = new ArrayList<>(4);
        for (Map.Entry<Fluid, Long> entry : view.fluidContents().entrySet()) {
            Fluid fluid = entry.getKey();
            if (entry.getValue() > 0L && isXp(fluid) && !result.contains(fluid)) {
                result.add(fluid);
            }
        }
        for (Holder<Fluid> holder : BuiltInRegistries.FLUID.getTagOrEmpty(EXPERIENCE)) {
            Fluid fluid = holder.value();
            if (fluid != Fluids.EMPTY && fluid.isSource(fluid.defaultFluidState())
                    && !result.contains(fluid)) {
                result.add(fluid);
            }
        }
        return result;
    }

    private static boolean isXp(Fluid fluid) {
        return fluid != null && fluid != Fluids.EMPTY
                && (fluid.defaultFluidState().is(EXPERIENCE) || XpRepair.isExperience(fluid));
    }

    /**
     * Reads the furnace's private {@code recipesUsed} counter. Fabric remaps
     * vanilla field names at runtime, so the field is found by its fastutil type
     * (unique in the furnace class) instead of by name. A failure disables the
     * feature instead of spamming the log.
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private static Object2IntMap<ResourceLocation> used(AbstractFurnaceBlockEntity furnace) {
        if (missing) {
            return null;
        }
        try {
            if (recipesUsed == null) {
                for (Field field : AbstractFurnaceBlockEntity.class.getDeclaredFields()) {
                    if (!Object2IntMap.class.isAssignableFrom(field.getType())) {
                        continue;
                    }
                    if (recipesUsed != null) {
                        throw new IllegalStateException("ambiguous recipe counter field");
                    }
                    field.setAccessible(true);
                    recipesUsed = field;
                }
                if (recipesUsed == null) {
                    throw new NoSuchFieldException("recipesUsed");
                }
            }
            return (Object2IntMap<ResourceLocation>) recipesUsed.get(furnace);
        } catch (ReflectiveOperationException | RuntimeException problem) {
            missing = true;
            SccLog.warn("machine", "furnace xp: cannot read the furnace's recipe counter ("
                    + problem + ") - experience stays in furnaces");
            return null;
        }
    }
}
