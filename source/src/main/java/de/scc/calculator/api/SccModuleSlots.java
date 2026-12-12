package de.scc.calculator.api;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.ModuleSlots;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Public facade over {@link ModuleSlots}, matching the original 1.7.1 API.
 *
 * <p>The Fabric port keys module slots by {@link StackKey}, so each
 * {@link ItemStack} argument is normalized to a single-count key. Empty stacks
 * map to no key and are ignored, like the original's empty-stack guards.</p>
 */
public final class SccModuleSlots {
    private SccModuleSlots() { }

    public static int installMany(@Nullable Player player, ModuleSlots.Host host, int slot,
                                  ItemStack stack, int limit) {
        StackKey key = key(stack);
        return key == null ? 0 : ModuleSlots.installMany(player, host, slot, key, limit);
    }

    public static void expect(Level level, BlockPos pos, int slot, ItemStack stack, int amount) {
        StackKey key = key(stack);
        if (key != null) ModuleSlots.expect(level, pos, slot, key, amount);
    }

    public static int waitingLeft(Level level, BlockPos pos, int slot) {
        return ModuleSlots.waitingLeft(level, pos, slot);
    }

    public static int room(ModuleSlots.Host host, int slot, ItemStack stack) {
        return ModuleSlots.room(host, slot, key(stack));
    }

    @Nullable
    private static StackKey key(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : StackKey.of(stack.copyWithCount(1));
    }
}
