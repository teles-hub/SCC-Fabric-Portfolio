package de.scc.calculator.compat.cobblecuisine;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Optional CobbleCuisine Mixer discovery without a hard dependency on the mod.
 *
 * <p>The exact {@code cobblecuisine-2.2.0-1.8.4-alpha1.jar} was inspected with
 * {@code javap}: the Mixer is a 10-slot container (0-5 ingredients, 6-8
 * seasonings, 9 result) with a continuously running {@code serverTick}. SCC
 * drives it through {@link SccCobbleCuisineMixerProcessor}, which never relies
 * on that tick loop: it places one exact operation, calls the machine's own
 * consumption routine once and persists the output receipt before exposing it.
 * Mod classes are matched by binary name so this remains loadable when
 * CobbleCuisine is absent.</p>
 */
public final class CobbleCuisineMixer {
    public static final String MIXER_BLOCK_ENTITY =
            "com.fyre.cobblecuisine.block.entity.MixerBlockEntity";
    public static final String MIXER_RECIPE =
            "com.fyre.cobblecuisine.crafting.recipe.MixerShapelessRecipe";
    public static final ResourceLocation MACHINE_ALIAS =
            ResourceLocation.parse("scc:cobblecuisine_mixer");
    public static final ResourceLocation RECIPE_TYPE =
            ResourceLocation.parse("cobblecuisine:mixer_shapeless");

    public static final int CRAFTING_START = 0;
    public static final int CRAFTING_SLOTS = 6;
    public static final int SEASONING_START = 6;
    public static final int SEASONING_SLOTS = 3;
    public static final int RESULT_SLOT = 9;
    public static final int SIZE = 10;

    private CobbleCuisineMixer() { }

    public static ResourceLocation machineAlias(Level level, BlockPos pos) {
        return mixerEntity(level, pos) == null ? null : MACHINE_ALIAS;
    }

    /**
     * Returns the Mixer block entity only when the exact audited class is
     * present. No CobbleCuisine class is loaded when the optional mod is absent.
     */
    public static BlockEntity mixerEntity(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity == null) return null;
        for (Class<?> type = entity.getClass(); type != null; type = type.getSuperclass()) {
            if (MIXER_BLOCK_ENTITY.equals(type.getName())) return entity;
        }
        return null;
    }

    /** Returns the Mixer inventory, or null for any other block entity. */
    public static Container mixerContainer(Level level, BlockPos pos) {
        BlockEntity entity = mixerEntity(level, pos);
        if (!(entity instanceof Container container)
                || container.getContainerSize() < SIZE) return null;
        return container;
    }

    /** True for the audited MixerShapelessRecipe class without linking it. */
    public static boolean isMixerRecipe(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (MIXER_RECIPE.equals(current.getName())) return true;
        }
        return false;
    }
}
