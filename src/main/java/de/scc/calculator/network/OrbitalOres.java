package de.scc.calculator.network;

import de.scc.calculator.data.SccBalance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.feature.configurations.ReplaceBlockConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Dimension-aware orbital ore pool for the Star Quarry.
 *
 * <p>This is the Fabric extraction of the original 1.6.5 orbital miner. It
 * reads the worldgen ore features of the quarry's own dimension, applies the
 * shipped balance weights and returns real block drops with the quarry tool.
 * When worldgen cannot be inspected, callers fall back to the tier loot table.
 * Every scan is cached per dimension and never loads a chunk.</p>
 */
public final class OrbitalOres {
    private static final Logger LOGGER = LoggerFactory.getLogger("SCC-Orbital");
    public static final TagKey<Block> BLACKLIST = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath("scc", "orbital_blacklist"));

    private static final int SAMPLES = 32;
    private static final int DROP_SAMPLES = 8;
    private static final int LOOT_SAMPLES = 200;
    private static final double MIN_DENSITY = 0.2;
    private static final Pool EMPTY = new Pool(List.of(), 0.0, 0.0, 0.0);
    private static final Map<ResourceKey<Level>, Map<BlockState, Double>> RAW = new ConcurrentHashMap<>();
    private static final Map<String, Pool> POOLS = new ConcurrentHashMap<>();
    private static final Set<BlockState> FAILED_DROPS = ConcurrentHashMap.newKeySet();

    private OrbitalOres() { }

    public static void clear() {
        RAW.clear();
        POOLS.clear();
        FAILED_DROPS.clear();
    }

    public static Pool pool(ServerLevel level, SccTier tier, int harvest) {
        if (level == null || tier == null || !SccBalance.orbital().useWorldgen()) return EMPTY;
        String key = level.dimension().location() + "|" + tier.id() + "|" + harvest;
        Pool cached = POOLS.get(key);
        if (cached != null) return cached;
        Pool built;
        try {
            built = build(level, tier, harvest);
        } catch (Throwable failure) {
            // Modded worldgen can fail with Errors (missing classes, bad configs),
            // not only RuntimeExceptions; a failed scan must only fall back.
            LOGGER.warn("Orbital ore scan failed for {}", level.dimension().location(), failure);
            built = EMPTY;
        }
        POOLS.put(key, built);
        return built;
    }

    public static int kinds(ServerLevel level, SccTier tier, int harvest) {
        Pool pool = pool(level, tier, harvest);
        return pool.isEmpty() ? 0 : pool.ores().size();
    }

    /**
     * Returns one haul from the dimension's worldgen pool, or {@code null} when
     * no worldgen pool exists and the caller should use the tier loot table.
     */
    @Nullable
    public static List<ItemStack> haul(ServerLevel level, BlockPos origin, SccTier tier,
                                       int harvest, ItemStack tool) {
        if (level == null || origin == null) return null;
        Pool pool = pool(level, tier, harvest);
        if (pool.isEmpty()) return null;
        RandomSource random = level.getRandom();
        ItemStack effectiveTool = tool == null ? ItemStack.EMPTY : tool;
        double rolls = pool.rollsPerHaul();
        int count = (int) Math.floor(rolls);
        if (random.nextDouble() < rolls - count) count++;
        count = Math.max(1, Math.min(256, count));

        List<ItemStack> drops = new ArrayList<>();
        for (int roll = 0; roll < count; roll++) {
            Ore ore = pool.pick(random);
            if (ore == null) continue;
            drops.addAll(sampleDrops(level, origin, ore.state(), effectiveTool));
        }
        return drops;
    }

    /**
     * One ore roll, isolated: a modded ore whose loot table needs a block
     * entity or entity context must not abort the haul or the server tick.
     */
    private static List<ItemStack> sampleDrops(ServerLevel level, BlockPos origin, BlockState state,
                                              ItemStack tool) {
        try {
            List<ItemStack> rolled = Block.getDrops(state, level, origin, null, null, tool);
            if (rolled == null || rolled.isEmpty()) return List.of();
            List<ItemStack> drops = new ArrayList<>(rolled.size());
            for (ItemStack stack : rolled) {
                if (stack != null && !stack.isEmpty()) drops.add(stack.copy());
            }
            return drops;
        } catch (Throwable failure) {
            if (FAILED_DROPS.add(state)) {
                LOGGER.warn("Orbital drop sampling failed for {}; using its plain item", state, failure);
            }
            Item item = state.getBlock().asItem();
            return item == Items.AIR ? List.of() : List.of(new ItemStack(item));
        }
    }

    private static Pool build(ServerLevel level, SccTier tier, int harvest) {
        SccBalance.OrbitalValues balance = SccBalance.orbital();
        Map<BlockState, Double> raw = RAW.computeIfAbsent(level.dimension(), ignored -> scan(level));
        LinkedHashMap<BlockState, Double> merged = new LinkedHashMap<>(raw);
        Map<String, Double> extra = balance.extra().get(level.dimension().location().toString());
        if (extra != null) {
            extra.forEach((id, weight) -> {
                Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
                if (block != Blocks.AIR && weight != null && weight > 0.0) {
                    merged.merge(block.defaultBlockState(), weight, Double::sum);
                }
            });
        }
        if (merged.isEmpty()) return EMPTY;

        ItemStack tool = new ItemStack(switch (harvest) {
            case 0 -> Items.IRON_PICKAXE;
            case 1 -> Items.DIAMOND_PICKAXE;
            default -> Items.NETHERITE_PICKAXE;
        });
        double exponent = balance.rarityExponent(tier);
        List<Ore> ores = new ArrayList<>();
        double total = 0.0;
        double weightedDrops = 0.0;
        for (Map.Entry<BlockState, Double> entry : merged.entrySet()) {
            BlockState state = entry.getKey();
            if (state == null || state.isAir() || state.is(BLACKLIST)) continue;
            double weight = balance.weights().getOrDefault(
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(), 1.0);
            if (weight <= 0.0) continue;
            // Harvest 0/1 use iron/diamond: never pull blocks the tier tool cannot harvest.
            if (harvest < 2 && state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) continue;
            double mean = meanDrops(level, state, tool);
            if (mean <= 0.0) continue;
            double weighted = Math.pow(entry.getValue() * weight, exponent);
            if (weighted <= 0.0 || Double.isInfinite(weighted)) continue;
            ores.add(new Ore(state, weighted, mean));
            total += weighted;
            weightedDrops += weighted * mean;
        }
        if (ores.isEmpty() || total <= 0.0) return EMPTY;

        ores.sort((first, second) -> Double.compare(second.weight(), first.weight()));
        double meanWeighted = weightedDrops / total;
        double lootMean = lootMean(level, tier);
        double rollsPerHaul = Math.max(1.0, lootMean / Math.max(0.1, meanWeighted));
        double reference = referenceTotal(level, balance, exponent);
        double fill = reference <= 0.0 ? 1.0 : Math.min(1.0, total / (MIN_DENSITY * reference));
        LOGGER.info("Orbital {} {}: {} ores, {} rolls/haul, density {}",
                level.dimension().location(), tier.id(), ores.size(),
                String.format(Locale.ROOT, "%.2f", rollsPerHaul),
                String.format(Locale.ROOT, "%.3f", fill));
        return new Pool(List.copyOf(ores), total, rollsPerHaul, fill);
    }

    private static Map<BlockState, Double> scan(ServerLevel level) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        Set<Holder<net.minecraft.world.level.biome.Biome>> biomes = generator.getBiomeSource().possibleBiomes();
        int biomeCount = Math.max(1, biomes.size());
        Map<PlacedFeature, Integer> features = new IdentityHashMap<>();
        for (Holder<net.minecraft.world.level.biome.Biome> biome : biomes) {
            Set<PlacedFeature> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (HolderSet<PlacedFeature> set : generator.getBiomeGenerationSettings(biome).features()) {
                for (Holder<PlacedFeature> holder : set) {
                    PlacedFeature placed = holder.value();
                    if (seen.add(placed)) features.merge(placed, 1, Integer::sum);
                }
            }
        }

        Map<BlockState, Double> result = new HashMap<>();
        RandomSource random = RandomSource.create(1234L);
        for (Map.Entry<PlacedFeature, Integer> entry : features.entrySet()) {
            PlacedFeature placed = entry.getKey();
            List<Target> targeted = new ArrayList<>();
            List<Target> embedded = new ArrayList<>();
            try {
                placed.feature().value().getFeatures().forEach(feature -> {
                    targets(feature, targeted);
                    embedded(feature, embedded);
                });
            } catch (Throwable ignored) {
                continue;
            }
            targeted.removeIf(target -> !isOre(target.state()));
            if (targeted.isEmpty() && embedded.isEmpty()) continue;
            double placements = placements(placed.placement(), random);
            double biomeShare = entry.getValue().doubleValue() / biomeCount;
            for (Target target : embedded) {
                double weight = placements * target.size() * biomeShare;
                if (weight > 0.0) result.merge(target.state(), weight, Double::sum);
            }
            for (Target target : targeted) {
                double weight = placements * target.size() * biomeShare / targeted.size();
                if (weight > 0.0) result.merge(target.state(), weight, Double::sum);
            }
        }
        LOGGER.info("Orbital scan {}: {} ore blocks from {} features in {} biomes",
                level.dimension().location(), result.size(), features.size(), biomeCount);
        return result;
    }

    private static double referenceTotal(ServerLevel level, SccBalance.OrbitalValues balance, double exponent) {
        ServerLevel overworld = level.getServer() == null ? null : level.getServer().overworld();
        if (overworld == null) return 0.0;
        Map<BlockState, Double> raw = RAW.computeIfAbsent(overworld.dimension(), ignored -> scan(overworld));
        double total = 0.0;
        for (Map.Entry<BlockState, Double> entry : raw.entrySet()) {
            if (entry.getKey().is(BLACKLIST)) continue;
            double weight = balance.weights().getOrDefault(
                    BuiltInRegistries.BLOCK.getKey(entry.getKey().getBlock()).toString(), 1.0);
            if (weight > 0.0) total += Math.pow(entry.getValue() * weight, exponent);
        }
        return total;
    }

    private static double meanDrops(ServerLevel level, BlockState state, ItemStack tool) {
        long total = 0L;
        try {
            for (int sample = 0; sample < DROP_SAMPLES; sample++) {
                for (ItemStack stack : Block.getDrops(state, level, BlockPos.ZERO, null, null, tool)) {
                    total += stack.getCount();
                }
            }
        } catch (Throwable failure) {
            return 0.0;
        }
        return (double) total / DROP_SAMPLES;
    }

    private static double lootMean(ServerLevel level, SccTier tier) {
        try {
            if (level.getServer() == null) return 1.0;
            ResourceKey<LootTable> key = ResourceKey.create(Registries.LOOT_TABLE,
                    ResourceLocation.fromNamespaceAndPath("scc", "quarry/orbital/" + tier.id()));
            LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
            if (table == LootTable.EMPTY) return 1.0;
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                    .create(LootContextParamSets.CHEST);
            long total = 0L;
            for (int sample = 0; sample < LOOT_SAMPLES; sample++) {
                for (ItemStack stack : table.getRandomItems(params)) total += stack.getCount();
            }
            return Math.max(1.0, (double) total / LOOT_SAMPLES);
        } catch (RuntimeException failure) {
            return 1.0;
        }
    }

    static boolean isOre(BlockState state) {
        if (state == null || state.isAir()) return false;
        if (QuarryOreTags.isOre(state)) return true;
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        return path.endsWith("_ore") || path.startsWith("ore_") || path.contains("_ore_") || path.equals("ore");
    }

    private static void targets(ConfiguredFeature<?, ?> feature, List<Target> out) {
        if (feature.config() instanceof OreConfiguration ore) {
            for (OreConfiguration.TargetBlockState target : ore.targetStates) {
                out.add(new Target(target.state, Math.max(1, ore.size)));
            }
        } else if (feature.config() instanceof ReplaceBlockConfiguration replace) {
            for (OreConfiguration.TargetBlockState target : replace.targetStates) {
                out.add(new Target(target.state, 1.0));
            }
        } else {
            try {
                double size = 8.0;
                List<BlockState> states = new ArrayList<>();
                for (Field field : feature.config().getClass().getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) continue;
                    field.setAccessible(true);
                    Object value = field.get(feature.config());
                    if (value instanceof List<?> list) {
                        for (Object element : list) {
                            if (element instanceof OreConfiguration.TargetBlockState target) states.add(target.state);
                        }
                    } else if (value instanceof OreConfiguration.TargetBlockState target) {
                        states.add(target.state);
                    } else if (field.getName().toLowerCase(Locale.ROOT).contains("size") && value instanceof Number number) {
                        size = Math.max(1.0, number.doubleValue());
                    }
                }
                for (BlockState state : states) out.add(new Target(state, size));
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Optional modded configuration: skip it rather than failing the scan.
            }
        }
    }

    private static void embedded(ConfiguredFeature<?, ?> feature, List<Target> out) {
        ResourceLocation id = BuiltInRegistries.FEATURE.getKey(feature.feature());
        if (id == null || !(feature.config() instanceof OreConfiguration ore)) return;
        if (!id.toString().equals("mysticalagriculture:soulstone")) return;
        Block block = BuiltInRegistries.BLOCK.get(
                ResourceLocation.fromNamespaceAndPath("mysticalagriculture", "soulium_ore"));
        if (block != Blocks.AIR) out.add(new Target(block.defaultBlockState(), Math.max(1, ore.size) * 0.05));
    }

    private static double placements(List<PlacementModifier> modifiers, RandomSource random) {
        long total = 0L;
        for (int sample = 0; sample < SAMPLES; sample++) {
            List<BlockPos> positions = List.of(BlockPos.ZERO);
            for (PlacementModifier modifier : modifiers) {
                List<BlockPos> next = new ArrayList<>();
                for (BlockPos pos : positions) {
                    try {
                        modifier.getPositions(null, random, pos).limit(4096L).forEach(next::add);
                    } catch (Throwable failure) {
                        // A placement modifier that needs a real generation
                        // context is expected here; keep the seed position.
                        next.add(pos);
                    }
                    if (next.size() > 4096) break;
                }
                positions = next;
                if (positions.isEmpty()) break;
            }
            total += positions.size();
        }
        return total / (double) SAMPLES;
    }

    public record Ore(BlockState state, double weight, double meanDrops) { }

    public record Pool(List<Ore> ores, double total, double rollsPerHaul, double fill) {
        public boolean isEmpty() {
            return ores.isEmpty() || total <= 0.0;
        }

        @Nullable
        Ore pick(RandomSource random) {
            if (fill < 1.0 && random.nextDouble() >= fill) return null;
            double value = random.nextDouble() * total;
            for (Ore ore : ores) {
                value -= ore.weight();
                if (value <= 0.0) return ore;
            }
            return ores.isEmpty() ? null : ores.get(ores.size() - 1);
        }
    }

    private record Target(BlockState state, double size) { }
}