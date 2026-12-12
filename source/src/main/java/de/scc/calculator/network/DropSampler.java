package de.scc.calculator.network;

import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Small rolling cache of simulated block drops, preserving the original SCC
 * sampling behaviour (32 samples, refresh every fourth roll).
 */
public final class DropSampler {
    static final int SIZE = 32;
    static final int REFRESH = 4;
    private static final int MAX_KINDS = 4096;
    private static final Map<Object, List<List<ItemStack>>> POOLS = new ConcurrentHashMap<>();

    private DropSampler() {
    }

    public static void clear() {
        POOLS.clear();
    }

    public static Object key(Object block, ItemStack tool, Object dimension) {
        return List.of(block, tool.isEmpty() ? 0 : ItemStack.hashItemAndComponents(tool), dimension);
    }

    public static List<ItemStack> roll(Object key, RandomSource random, Supplier<List<ItemStack>> sampler) {
        if (POOLS.size() > MAX_KINDS) POOLS.clear();
        List<List<ItemStack>> pool = POOLS.computeIfAbsent(key, ignored -> new ArrayList<>(SIZE));
        synchronized (pool) {
            if (pool.size() < SIZE) {
                List<ItemStack> rolled = sampler.get();
                pool.add(copy(rolled));
                return rolled;
            }
            if (random.nextInt(REFRESH) == 0) {
                List<ItemStack> rolled = sampler.get();
                pool.set(random.nextInt(SIZE), copy(rolled));
                return rolled;
            }
            return copy(pool.get(random.nextInt(SIZE)));
        }
    }

    private static List<ItemStack> copy(List<ItemStack> stacks) {
        List<ItemStack> copied = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) if (!stack.isEmpty()) copied.add(stack.copy());
        return copied;
    }
}
