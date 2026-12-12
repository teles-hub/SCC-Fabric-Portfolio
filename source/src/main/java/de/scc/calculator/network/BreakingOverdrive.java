package de.scc.calculator.network;

import de.scc.calculator.SccConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Overdrive ramp of the original SCC Breaking Calculator. The ramp is only
 * offered to the SINGULARITY grade and is paid with Chronon items extracted
 * from the network.
 */
public final class BreakingOverdrive {
    public static final int STEPS = 4;
    private static final ResourceLocation CHRONON_ID = ResourceLocation.fromNamespaceAndPath("scc", "chronon");

    private BreakingOverdrive() {
    }

    /** The SCC Chronon item, or null when this port does not register it. */
    @Nullable
    public static Item chronon() {
        Item item = BuiltInRegistries.ITEM.get(CHRONON_ID);
        return item == Items.AIR ? null : item;
    }

    public static boolean available(BreakingGrade grade) {
        SccConfig config = SccConfig.get();
        return grade == BreakingGrade.SINGULARITY
                && config.breakingOverdrive
                && chronon() != null
                && config.breakingOverdriveMax > grade.blocksPerSecond();
    }

    public static double rate(BreakingGrade grade, int step) {
        double base = grade.blocksPerSecond();
        double max = SccConfig.get().breakingOverdriveMax;
        if (step <= 0 || max <= base) return base;
        int clamped = Math.min(STEPS, step);
        return base * Math.pow(max / base, clamped / (double) STEPS);
    }

    public static int cost(int step) {
        if (step <= 0) return 0;
        int[] costs = SccConfig.get().breakingOverdriveCost;
        int index = Math.min(STEPS, step);
        if (costs == null || costs.length == 0) return 0;
        return costs[Math.min(index, costs.length - 1)];
    }

    public static int rampTicks() {
        return Math.max(0, SccConfig.get().breakingOverdriveRampSeconds) * 20;
    }

    public static String shown(double value) {
        return value >= 10.0 ? String.valueOf(Math.round(value)) : String.format(Locale.ROOT, "%.1f", value);
    }
}
