package de.scc.calculator.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Fabric-native post-processing hook for machine-mining drops.
 *
 * <p>NeoForge BlockDropsEvent is not referenced. Fabric integrations may
 * register a deterministic hook; every hook receives defensive copies and
 * may return an empty list to cancel drops.</p>
 */
public final class QuarryDropHooks {
    private static final List<Hook> HOOKS = new CopyOnWriteArrayList<>();

    private QuarryDropHooks() { }

    public static void register(Hook hook) {
        if (hook != null && !HOOKS.contains(hook)) HOOKS.add(hook);
    }

    public static List<ItemStack> apply(ServerLevel level, BlockPos pos, BlockState state,
                                        List<ItemStack> drops, ItemStack tool) {
        List<ItemStack> current = copy(drops);
        for (Hook hook : HOOKS) {
            try {
                current = copy(hook.apply(level, pos, state, copy(current), tool.copy()));
            } catch (RuntimeException failure) {
                // A failed optional integration must not erase vanilla drops.
                return copy(drops);
            }
        }
        return current;
    }

    public static void clearForTests() {
        HOOKS.clear();
    }

    private static List<ItemStack> copy(List<ItemStack> stacks) {
        if (stacks == null || stacks.isEmpty()) return List.of();
        List<ItemStack> result = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) if (stack != null && !stack.isEmpty()) result.add(stack.copy());
        return List.copyOf(result);
    }

    @FunctionalInterface
    public interface Hook {
        List<ItemStack> apply(ServerLevel level, BlockPos pos, BlockState state,
                              List<ItemStack> drops, ItemStack tool);
    }
}
