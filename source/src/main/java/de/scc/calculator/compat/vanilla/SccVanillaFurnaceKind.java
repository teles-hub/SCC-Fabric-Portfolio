package de.scc.calculator.compat.vanilla;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

/**
 * Vanilla cooking-machine identities exposed to the SCC network.
 *
 * <p>These are real vanilla block entities, not SCC-owned blocks. The adapter
 * only classifies them; recipe execution and durable receipts live in
 * {@link SccVanillaFurnaceProcessor} and {@link SccVanillaFurnaceLedger}.</p>
 */
public enum SccVanillaFurnaceKind {
    SMELTING("scc:vanilla_furnace", "minecraft:smelting", RecipeType.SMELTING, 200, 1),
    BLASTING("scc:vanilla_blast_furnace", "minecraft:blasting", RecipeType.BLASTING, 100, 2),
    SMOKING("scc:vanilla_smoker", "minecraft:smoking", RecipeType.SMOKING, 100, 2);

    private final String aliasId;
    private final String recipeTypeId;
    private final RecipeType<? extends net.minecraft.world.item.crafting.AbstractCookingRecipe> recipeType;
    private final int cookingTicks;
    private final int fuelMultiplier;

    SccVanillaFurnaceKind(String aliasId, String recipeTypeId,
                          RecipeType<? extends net.minecraft.world.item.crafting.AbstractCookingRecipe> recipeType,
                          int cookingTicks, int fuelMultiplier) {
        this.aliasId = aliasId;
        this.recipeTypeId = recipeTypeId;
        this.recipeType = recipeType;
        this.cookingTicks = cookingTicks;
        this.fuelMultiplier = fuelMultiplier;
    }

    public ResourceLocation alias() {
        return ResourceLocation.parse(aliasId);
    }

    public String recipeTypeId() {
        return recipeTypeId;
    }

    public RecipeType<? extends net.minecraft.world.item.crafting.AbstractCookingRecipe> recipeType() {
        return recipeType;
    }

    public int cookingTicks() {
        return cookingTicks;
    }

    /**
     * Converts recipe cooking ticks into base fuel units. Blast furnaces and
     * smokers halve every fuel item's burn duration, so one cooking tick there
     * costs two base fuel units.
     */
    public int fuelMultiplier() {
        return fuelMultiplier;
    }

    public boolean matchesType(String value) {
        return recipeTypeId.equals(value);
    }

    /** Returns the machine kind for a loaded block, or null when it is unrelated. */
    public static SccVanillaFurnaceKind of(BlockEntity entity) {
        if (entity instanceof SmokerBlockEntity) return SMOKING;
        if (entity instanceof BlastFurnaceBlockEntity) return BLASTING;
        if (entity instanceof FurnaceBlockEntity) return SMELTING;
        return null;
    }

    /** Returns the public machine alias only for a loaded vanilla furnace family block. */
    public static ResourceLocation alias(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (!(entity instanceof AbstractFurnaceBlockEntity)) return null;
        SccVanillaFurnaceKind kind = of(entity);
        return kind == null ? null : kind.alias();
    }
}
