package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Common geometry exposed by the storage and crafting terminal menus.
 *
 * <p>Both menus carry the resized rows/cols in their opening data, so the
 * client can size the shell before the first frame and keep slot coordinates
 * identical on both sides.</p>
 */
public interface SccTerminalView {
    BlockPos pos();

    int rows();

    int cols();

    int shift();

    boolean wireless();

    boolean wirelessCrafting();

    ResourceKey<Level> remoteDimension();
}
