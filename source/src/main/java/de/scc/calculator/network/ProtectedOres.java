package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * FTB Armory protected-ore handling of the original SCC Quarry, shared with
 * the Breaking Calculator. The class is optional: when FTB Armory is absent
 * the normal {@link Block#getDrops} path is used.
 */
public final class ProtectedOres {
    private static final String FTB_ARMORY = "dev.ftb.mods.ftbarmory.common.block.ProtectedOreBlock";

    private ProtectedOres() {
    }

    public static boolean is(BlockState state) {
        return state.getBlock().getClass().getName().equals(FTB_ARMORY);
    }

    public static boolean allowed(BlockState state, SccTier tier, int fortune) {
        if (fortune < 2) return false;
        return new ItemStack(Items.NETHERITE_PICKAXE).isCorrectToolForDrops(state) || tier == SccTier.SINGULARITY;
    }

    public static List<ItemStack> drops(ServerLevel level, BlockPos pos, BlockState state, ItemStack tool) {
        if (!is(state)) {
            return Block.getDrops(state, level, pos, null, null, tool);
        }
        try {
            ResourceKey<LootTable> key = state.getBlock().getLootTable();
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            if (table == LootTable.EMPTY) return List.of();
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                    .withParameter(LootContextParams.TOOL, tool)
                    .withParameter(LootContextParams.BLOCK_STATE, state)
                    .create(LootContextParamSets.BLOCK);
            return table.getRandomItems(params);
        } catch (Throwable error) {
            SccLog.caught("quarry", "protected ore drops of " + state, error);
            return List.of();
        }
    }
}
