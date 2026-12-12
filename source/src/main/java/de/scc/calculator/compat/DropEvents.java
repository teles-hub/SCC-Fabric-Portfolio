package de.scc.calculator.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Compatibility seam for mods that modify block drops.
 *
 * <p>The original SCC fired NeoForge's {@code BlockDropsEvent} here. Fabric has
 * no equivalent event in the API version used by this port, so drops are
 * returned unchanged. The signature is kept so a Fabric drop hook can be
 * plugged in later without touching the Breaking Calculator.</p>
 */
public final class DropEvents {
    private DropEvents() {
    }

    public static List<ItemStack> apply(ServerLevel level, BlockPos pos, BlockState state,
                                       List<ItemStack> drops, ItemStack tool, @Nullable Entity breaker) {
        return drops;
    }
}
