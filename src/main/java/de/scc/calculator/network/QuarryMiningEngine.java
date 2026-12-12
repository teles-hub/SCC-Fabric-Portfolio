package de.scc.calculator.network;

import de.scc.calculator.compat.QuarryDropHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Real bounded server-side mining engine for the Star Quarry.
 *
 * <p>Every operation is loaded-chunk-only and protection-checked. Energy remains
 * registered and visible, but the machine-facing supply is always full, so a
 * missing or empty battery never gates work. Vanilla loot tables produce drops;
 * optional hooks may post-process but never replace the vanilla result with an
 * empty list unless an integration explicitly does so.</p>
 */
public final class QuarryMiningEngine implements QuarryExecutionAccess.Engine {

    private static final Logger LOGGER = LoggerFactory.getLogger("SCC-Quarry");

    /** Filler destroyed by the VOID card; orbital ore drops are never in this tag. */
    private static final TagKey<Item> QUARRY_VOID = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("scc", "quarry_void"));

    @Override
    public void tick(ServerLevel level, BlockPos pos, StarQuarryBlockEntity quarry) {
        if (!QuarryChunkAccess.mayProcess(level, pos, pos)) {
            quarry.await("waiting_for_chunk");
            return;
        }
        if (!quarry.operationReady()) return;

        SccNetworkView network = quarry.network();
        if (network == null) {
            quarry.await("no_energy_network");
            return;
        }

        QuarryTierProfile profile = quarry.profile();
        if (quarry.orbital()) {
            orbital(level, pos, quarry, network, profile);
            return;
        }

        if (quarry.refillPit()) quarry.refillOne(level);
        QuarryArea area = quarry.area();
        if (quarry.cursor() >= area.total() && quarry.hasSettle()) {
            settle(level, pos, quarry, network, profile);
            return;
        }
        int budget = Math.max(1, profile.columns());
        int minedThisTick = 0;
        int scanned = 0;
        boolean worked = false;
        // Prior output drains into the network or adjacent chests once per tick.
        quarry.flushBuffer(network);

        // Air and filtered blocks do not count against the mining budget, so a
        // high configured area top cannot make the quarry crawl through air at
        // one block per operation period. The 512 cap is the original scan bound.
        while (minedThisTick < budget && scanned < 512) {
            BlockPos target = area.at(quarry.cursor());
            if (target == null) {
                if (quarry.hasSettle()) {
                    quarry.await("settling");
                    return;
                }
                if (quarry.refillPit() && !quarry.holes().isEmpty()) {
                    quarry.await("filling");
                    return;
                }
                quarry.pause("area_complete");
                return;
            }
            if (!QuarryChunkAccess.mayProcess(level, pos, target)) {
                quarry.await("waiting_for_chunk");
                return;
            }

            BlockState state = level.getBlockState(target);
            if (state.isAir()) {
                // Air is not a hole: advancing without recording it keeps the
                // refill map for blocks the quarry actually removed.
                quarry.advanceCursor();
                scanned++;
                continue;
            }
            if (StarQuarryBlockEntity.isFluidTarget(state)) {
                // Original liquid branch: replace-fluids seals a source, the
                // FLUIDS card pumps it; without either the block is skipped.
                int step = quarry.handleFluid(level, network, target, state);
                if (step == StarQuarryBlockEntity.FLUID_WAIT) {
                    return;
                }
                scanned++;
                if (step == StarQuarryBlockEntity.FLUID_MINED) {
                    minedThisTick++;
                    worked = true;
                } else {
                    quarry.skip(target);
                }
                continue;
            }
            if (!mineable(level, target, state, quarry)) {
                quarry.skip(target);
                scanned++;
                continue;
            }
            if (!quarry.filterAccepts(state)) {
                quarry.skip(target);
                scanned++;
                continue;
            }
            if (!QuarryProtection.mayEdit(level, quarry.owner(), target)) {
                quarry.await("protected");
                return;
            }
            if (!quarry.consumeEnergy(network, quarry.energyCost())) {
                quarry.await("no_energy");
                return;
            }

            ItemStack tool = tool(level, quarry, profile);
            BlockEntity blockEntity = level.getBlockEntity(target);
            List<ItemStack> drops;
            try {
                drops = Block.getDrops(state, level, target, blockEntity, null, tool);
                drops = QuarryDropHooks.apply(level, target, state, drops, tool);
            } catch (RuntimeException failure) {
                // A broken modded loot table must not destroy the quarry tick.
                LOGGER.warn("Star Quarry could not sample drops for {} at {}", state, target, failure);
                quarry.skip(target);
                minedThisTick++;
                continue;
            }
            if (quarry.hasCard(QuarryCardItem.Kind.VOID)) {
                quarry.addVoided(drops.size());
                drops = List.of();
            }
            quarry.routeDrops(drops, network);
            level.setBlock(target, Blocks.AIR.defaultBlockState(), 3);
            quarry.recordMined(target, drops.size());
            quarry.watchAbove(target);
            if (quarry.hasCard(QuarryCardItem.Kind.FLUIDS) || quarry.replaceFluids()) {
                quarry.seal(level, network, target);
            }
            if (quarry.hasCard(QuarryCardItem.Kind.FILL)) {
                quarry.fill(level, network, target, state);
            }
            minedThisTick++;
            worked = true;
        }
        if (worked) quarry.setStatus("mining");
    }

    /**
     * Post-area cleanup of falling blocks that dropped in behind the cursor.
     * Mirrors the original settle(): one column per pass, loaded chunks only,
     * a 10-tick defer while a falling entity is still in the air and a 40-tick
     * re-check when the column dropped something.
     */
    private static void settle(ServerLevel level, BlockPos pos, StarQuarryBlockEntity quarry,
                               SccNetworkView network, QuarryTierProfile profile) {
        if (level.getGameTime() < quarry.settleAt()) return;
        Long packed = quarry.firstSettle();
        if (packed == null) return;
        int x = BlockPos.getX(packed);
        int z = BlockPos.getZ(packed);
        QuarryArea area = quarry.area();
        if (!QuarryChunkAccess.mayProcess(level, pos, new BlockPos(x, area.minY(), z))) {
            quarry.await("waiting_for_chunk");
            return;
        }
        AABB bounds = new AABB(x, area.minY(), z, x + 1, area.maxY() + 3, z + 1);
        if (!level.getEntitiesOfClass(FallingBlockEntity.class, bounds).isEmpty()) {
            quarry.deferSettle(10L);
            return;
        }
        ItemStack tool = tool(level, quarry, profile);
        int dropped = 0;
        for (int y = area.maxY(); y >= area.minY(); y--) {
            BlockPos candidate = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(candidate);
            if (state.isAir() || !(state.getBlock() instanceof FallingBlock)) continue;
            if (!QuarryProtection.mayEdit(level, quarry.owner(), candidate)) {
                quarry.await("protected");
                return;
            }
            if (!quarry.consumeEnergy(network, quarry.energyCost())) {
                quarry.await("no_energy");
                return;
            }
            List<ItemStack> drops;
            try {
                drops = Block.getDrops(state, level, candidate, null, null, tool);
            } catch (RuntimeException failure) {
                LOGGER.warn("Star Quarry could not sample settle drops for {} at {}", state, candidate, failure);
                continue;
            }
            quarry.routeDrops(drops, network);
            level.setBlock(candidate, Blocks.AIR.defaultBlockState(), 3);
            dropped++;
        }
        quarry.finishSettleColumn(packed, dropped, level.getGameTime());
    }

    /**
     * One orbital haul. The chunk gate in {@link #tick} already guarantees that
     * the quarry's own chunk is loaded, so this path never loads a chunk and
     * never touches the area cursor, the hole map or the world blocks.
     */
    private static void orbital(ServerLevel level, BlockPos pos, StarQuarryBlockEntity quarry,
                                SccNetworkView network, QuarryTierProfile profile) {
        quarry.flushBuffer(network);
        if (!quarry.consumeEnergy(network, StarQuarryBlockEntity.orbitalFe())) {
            quarry.await("no_energy");
            return;
        }

        ItemStack tool = tool(level, quarry, profile);
        List<ItemStack> drops;
        try {
            drops = OrbitalOres.haul(level, pos, quarry.tier(), profile.harvest(), tool);
        } catch (RuntimeException failure) {
            LOGGER.warn("Orbital haul failed at {}; falling back to the tier loot table", pos, failure);
            drops = null;
        }
        if (drops == null) drops = orbitalLoot(level, pos, quarry.tier());
        if (quarry.hasCard(QuarryCardItem.Kind.VOID)) drops = voidTagged(quarry, drops);

        quarry.routeDrops(drops, network);
        quarry.setOrbitalKinds(OrbitalOres.kinds(level, quarry.tier(), profile.harvest()));
        quarry.recordOrbitalHaul();
        quarry.setStatus("orbital");
    }

    /** Tier loot-table fallback used when the dimension has no worldgen ore pool. */
    private static List<ItemStack> orbitalLoot(ServerLevel level, BlockPos pos, SccTier tier) {
        try {
            if (level.getServer() == null) return List.of();
            ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.fromNamespaceAndPath("scc", "quarry/orbital/" + tier.id()));
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos))
                    .create(LootContextParamSets.CHEST);
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            if (table == LootTable.EMPTY) return List.of();
            List<ItemStack> loot = table.getRandomItems(params);
            return loot == null ? List.of() : loot;
        } catch (RuntimeException failure) {
            LOGGER.warn("Orbital loot table failed for tier {}", tier.id(), failure);
            return List.of();
        }
    }

    /** Destroys only tagged filler; real orbital ore drops pass through untouched. */
    private static List<ItemStack> voidTagged(StarQuarryBlockEntity quarry, List<ItemStack> drops) {
        if (drops == null || drops.isEmpty()) return List.of();
        List<ItemStack> kept = new ArrayList<>(drops.size());
        long voided = 0L;
        for (ItemStack drop : drops) {
            if (drop == null || drop.isEmpty()) continue;
            if (drop.is(QUARRY_VOID)) {
                voided += drop.getCount();
            } else {
                kept.add(drop);
            }
        }
        quarry.addVoided(voided);
        return kept;
    }

    private static boolean mineable(ServerLevel level, BlockPos pos, BlockState state,
                                    StarQuarryBlockEntity quarry) {
        if (state == null || state.isAir() || !state.getFluidState().isEmpty()) return false;
        if (state.is(Blocks.BEDROCK) || state.getDestroySpeed(level, pos) < 0.0F) return false;
        Block block = state.getBlock();
        if (block instanceof StarQuarryBlock || block instanceof QuarryMarkerBlock) return false;
        return !quarry.hasCard(QuarryCardItem.Kind.ORES) || QuarryOreTags.isOre(state);
    }

    private static ItemStack tool(ServerLevel level, StarQuarryBlockEntity quarry, QuarryTierProfile profile) {
        ItemStack tool = new ItemStack(switch (profile.harvest()) {
            case 0 -> Items.IRON_PICKAXE;
            case 1 -> Items.DIAMOND_PICKAXE;
            default -> Items.NETHERITE_PICKAXE;
        });
        boolean silk = quarry.hasCard(QuarryCardItem.Kind.SILK);
        boolean fortune = quarry.hasCard(QuarryCardItem.Kind.FORTUNE);
        if (!silk && !fortune) return tool;

        try {
            var registry = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            if (silk) {
                enchantments.set(registry.getHolderOrThrow(Enchantments.SILK_TOUCH), 1);
            } else {
                enchantments.set(registry.getHolderOrThrow(Enchantments.FORTUNE),
                        Math.max(1, Math.min(profile.fortune(), 5)));
            }
            EnchantmentHelper.setEnchantments(tool, enchantments.toImmutable());
        } catch (RuntimeException failure) {
            // A datapack without the enchantment must not stop the quarry.
            LOGGER.warn("Star Quarry could not apply card enchantments: {}", failure.toString());
        }
        return tool;
    }
}
