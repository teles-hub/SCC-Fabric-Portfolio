package de.scc.calculator.network;

import de.scc.calculator.SccConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Breaking Calculator grades, reconstructed from SCC 1.6.5. The ordinal is
 * shared with {@link SccTier}: BASIC(0) .. SINGULARITY(5).
 */
public enum BreakingGrade {
    BASIC(1, 0, 40),
    RED_DWARF(1, 1, 20),
    YELLOW_STAR(1, 2, 10),
    BLUE_GIANT(4, 3, 10),
    NEUTRON_STAR(8, 5, 10),
    SINGULARITY(16, 7, 10);

    public final int blocks;
    public final int bonusFortune;
    public final int ticksPerOperation;
    private static final Map<Block, BreakingGrade> CACHE = new IdentityHashMap<>();

    BreakingGrade(int blocks, int bonusFortune, int ticksPerOperation) {
        this.blocks = blocks;
        this.bonusFortune = bonusFortune;
        this.ticksPerOperation = ticksPerOperation;
    }

    public int configuredBlocks() {
        int[] configured = SccConfig.get().breakingBlocks;
        int value = configured != null && ordinal() < configured.length ? configured[ordinal()] : blocks;
        return Math.max(1, value);
    }

    public int configuredTicks() {
        int[] configured = SccConfig.get().breakingTicks;
        int value = configured != null && ordinal() < configured.length ? configured[ordinal()] : ticksPerOperation;
        return Math.max(1, value);
    }

    public double blocksPerSecond() {
        return configuredBlocks() * 20.0 / configuredTicks();
    }

    public String blockName() {
        return this == BASIC ? "breaking_calculator" : "breaking_calculator_" + tier().id();
    }

    public SccTier tier() {
        return SccTier.values()[ordinal()];
    }

    public int color() {
        return tier().color();
    }

    public float step() {
        return ordinal() / (float) (values().length - 1);
    }

    @Nullable
    public static BreakingGrade of(@Nullable SccTier tier) {
        return tier == null ? null : values()[tier.ordinal()];
    }

    public static synchronized BreakingGrade of(Block block) {
        BreakingGrade cached = CACHE.get(block);
        if (cached != null) return cached;
        BreakingGrade grade = BASIC;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        if (id != null) {
            String path = id.getPath();
            for (BreakingGrade candidate : values()) {
                if (path.equals(candidate.blockName())) {
                    grade = candidate;
                    break;
                }
            }
        }
        CACHE.put(block, grade);
        return grade;
    }
}
