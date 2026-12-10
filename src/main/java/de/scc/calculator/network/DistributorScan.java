package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Scans the blocks around a Stellar Distributor for energy endpoints.
 *
 * <p>Fabric port of SCC 1.6.5 {@code DistributorScan}: NeoForge capabilities
 * become Fabric/Team Reborn lookups ({@link EnergyStorage#SIDED},
 * {@link ItemStorage#SIDED}, {@link FluidStorage#SIDED}) and the NeoForge chunk
 * events become Fabric lifecycle events, installed by {@link #install()}.</p>
 */
public final class DistributorScan {
    public static final int RESCAN = 100;
    public static final TagKey<Block> IGNORED = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "distributor_ignored"));
    public static final TagKey<Block> CONSUMER = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "distributor_consumer"));
    public static final TagKey<Block> NEVER = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "distributor_never"));
    public static final TagKey<Block> BATTERY = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "distributor_battery"));
    static final int SMALL_BUFFER = 25000;
    private static final Set<String> MACHINE_STORAGES = Set.of(
            "com.hrznstudio.titanium.component.energy.EnergyStorageComponent",
            "com.direwolf20.justdirethings.common.capabilities.MachineEnergyStorage",
            "dev.ftb.mods.ftbstuffnthings.capabilities.EmittingEnergy"
    );
    private static final Set<String> STORAGE_WORDS = Set.of(
            "battery", "batteries", "batterybox", "battery_box", "cell", "cells",
            "powercell", "energycell", "capacitor", "capacitors", "accumulator",
            "accumulators", "energy_cube", "energycube", "induction", "flux_storage",
            "energy_storage", "power_storage", "energy_core", "energy_pylon",
            "power_bank", "energy_bank"
    );
    static final int QUIET = 600;
    static final int KNOWN = 300;
    private static final int MEMO_SPREAD = 200;
    private static final DistributorScan.Hit NO_ENERGY = new DistributorScan.Hit(BlockPos.ZERO, null, false, false);
    static final int PROBE = 1000;
    private static final Map<ResourceKey<Level>, Map<Long, DistributorScan.ChunkScan>> CACHE = new ConcurrentHashMap<>();
    private static final int WARM_PARTS = 9;
    private static final int WARM_EVERY = 10;
    private static final Map<ResourceKey<Level>, Long> WARM_NEXT = new ConcurrentHashMap<>();
    private static final int WARM_AGE = 10;
    private static final Map<ResourceKey<Level>, DistributorScan.Snapshot> SNAPSHOTS = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, Integer> WARM_AT = new ConcurrentHashMap<>();
    private static final Map<ResourceKey<Level>, Set<Long>> LOADED = new ConcurrentHashMap<>();

    /** Registers the chunk lifecycle hooks this scan relies on. Called once at registry init. */
    public static void install() {
        ServerChunkEvents.CHUNK_LOAD.register((world, chunk) ->
                LOADED.computeIfAbsent(world.dimension(), ignored -> ConcurrentHashMap.newKeySet())
                        .add(chunk.getPos().toLong()));
        ServerChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> {
            Set<Long> loaded = LOADED.get(world.dimension());
            if (loaded != null) {
                loaded.remove(chunk.getPos().toLong());
            }
            Map<Long, DistributorScan.ChunkScan> cache = CACHE.get(world.dimension());
            if (cache != null) {
                cache.remove(chunk.getPos().toLong());
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LOADED.clear();
            CACHE.clear();
            SNAPSHOTS.clear();
            WARM_NEXT.clear();
            WARM_AT.clear();
        });
    }

    public static boolean never(@Nullable BlockEntity entity) {
        return entity != null && entity.getBlockState().is(NEVER);
    }

    private DistributorScan() {
    }

    public static List<DistributorScan.Hit> within(ServerLevel level, BlockPos center, int radius) {
        List<DistributorScan.Hit> hits = new ArrayList<>();
        int minX = center.getX() - radius >> 4;
        int maxX = center.getX() + radius >> 4;
        int minZ = center.getZ() - radius >> 4;
        int maxZ = center.getZ() + radius >> 4;

        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (DistributorScan.Hit hit : chunk(level, x, z)) {
                    BlockPos pos = hit.pos();
                    if (Math.abs(pos.getX() - center.getX()) <= radius
                            && Math.abs(pos.getY() - center.getY()) <= radius
                            && Math.abs(pos.getZ() - center.getZ()) <= radius) {
                        hits.add(hit);
                    }
                }
            }
        }

        return hits;
    }

    public static List<DistributorScan.Hit> all(ServerLevel level) {
        List<DistributorScan.Hit> hits = new ArrayList<>();
        Set<Long> loaded = LOADED.get(level.dimension());
        if (loaded == null) {
            return hits;
        }
        for (Long packed : List.copyOf(loaded)) {
            hits.addAll(chunk(level, ChunkPos.getX(packed), ChunkPos.getZ(packed)));
        }
        return hits;
    }

    public static void warm(ServerLevel level) {
        List<Long> chunks = snapshot(level);
        int size = chunks.size();
        if (size == 0) {
            return;
        }
        long now = level.getGameTime();
        Long next = WARM_NEXT.get(level.dimension());
        if (next == null || now >= next || next - now > 10L) {
            WARM_NEXT.put(level.dimension(), now + 10L);
            Map<Long, DistributorScan.ChunkScan> cache =
                    CACHE.computeIfAbsent(level.dimension(), ignored -> new ConcurrentHashMap<>());
            int start = Math.floorMod(WARM_AT.getOrDefault(level.dimension(), 0), size);
            int count = (size + WARM_PARTS - 1) / WARM_PARTS;

            for (int index = 0; index < count; index++) {
                long packed = chunks.get((start + index) % size);
                DistributorScan.ChunkScan scan = cache.get(packed);
                if (scan == null || now - scan.time() < 0L || now - scan.time() >= WARM_AGE) {
                    examineChunk(level, cache, packed, now);
                }
            }

            WARM_AT.put(level.dimension(), (start + count) % size);
        }
    }

    private static List<Long> snapshot(ServerLevel level) {
        long now = level.getGameTime();
        DistributorScan.Snapshot snapshot = SNAPSHOTS.get(level.dimension());
        if (snapshot == null || now - snapshot.time() >= 20L || now < snapshot.time()) {
            Set<Long> loaded = LOADED.get(level.dimension());
            snapshot = new DistributorScan.Snapshot(now, loaded == null ? List.of() : List.copyOf(loaded));
            SNAPSHOTS.put(level.dimension(), snapshot);
        }
        return snapshot.chunks();
    }

    private static List<DistributorScan.Hit> chunk(ServerLevel level, int chunkX, int chunkZ) {
        long packed = ChunkPos.asLong(chunkX, chunkZ);
        long now = level.getGameTime();
        Map<Long, DistributorScan.ChunkScan> cache =
                CACHE.computeIfAbsent(level.dimension(), ignored -> new ConcurrentHashMap<>());
        DistributorScan.ChunkScan scan = cache.get(packed);
        return scan != null && now - scan.time() >= 0L && now - scan.time() < RESCAN
                ? scan.hits() : examineChunk(level, cache, packed, now);
    }

    private static List<DistributorScan.Hit> examineChunk(ServerLevel level, Map<Long, DistributorScan.ChunkScan> cache,
                                                          long packed, long now) {
        int chunkX = ChunkPos.getX(packed);
        int chunkZ = ChunkPos.getZ(packed);
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            cache.remove(packed);
            return List.of();
        }

        Map<BlockPos, BlockEntity> entities = chunk.getBlockEntities();
        if (entities.isEmpty()) {
            cache.put(packed, new DistributorScan.ChunkScan(now, List.of(), Map.of()));
            return List.of();
        }

        List<DistributorScan.Hit> hits = null;
        DistributorScan.ChunkScan previous = cache.get(packed);
        Map<BlockEntity, DistributorScan.Memo> memo = previous == null ? Map.of() : previous.memo();
        IdentityHashMap<BlockEntity, DistributorScan.Memo> fresh = null;

        for (BlockEntity entity : entities.values()) {
            DistributorScan.Memo remembered = memo.get(entity);
            DistributorScan.Hit hit;
            if (remembered != null && now < remembered.until() && remembered.until() - now <= 800L && !entity.isRemoved()) {
                hit = remembered.hit();
            } else {
                hit = check(level, entity);
                if (hit != null) {
                    int ttl = hit == NO_ENERGY ? QUIET : KNOWN;
                    remembered = new DistributorScan.Memo(hit, now + ttl + Math.floorMod(System.identityHashCode(entity), MEMO_SPREAD));
                } else {
                    remembered = null;
                }
            }

            if (remembered != null) {
                if (fresh == null) {
                    fresh = new IdentityHashMap<>();
                }
                fresh.put(entity, remembered);
            }

            if (hit != null && hit != NO_ENERGY) {
                if (hits == null) {
                    hits = new ArrayList<>();
                }
                hits.add(hit);
            }
        }

        List<DistributorScan.Hit> result = hits == null ? List.of() : List.copyOf(hits);
        cache.put(packed, new DistributorScan.ChunkScan(now, result, fresh == null ? Map.of() : fresh));
        return result;
    }

    public static boolean isOwn(@Nullable BlockEntity entity) {
        if (entity == null || entity instanceof DistributorTarget) {
            return false;
        }
        if (entity instanceof NetworkNode) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
        return id != null && "scc".equals(id.getNamespace());
    }

    @Nullable
    public static DistributorScan.Hit examine(ServerLevel level, @Nullable BlockEntity entity) {
        DistributorScan.Hit hit = check(level, entity);
        return hit == NO_ENERGY ? null : hit;
    }

    @Nullable
    private static DistributorScan.Hit check(ServerLevel level, @Nullable BlockEntity entity) {
        if (entity == null || entity.isRemoved()) {
            return null;
        }
        if (isOwn(entity) || never(entity)) {
            return NO_ENERGY;
        }

        BlockPos pos = entity.getBlockPos();
        boolean ignored = entity.getBlockState().is(IGNORED);

        try {
            Direction preferred = null;
            boolean canReceiveAny = false;
            boolean canReceiveNow = false;
            boolean canExtract = false;
            boolean extractBlocked = false;
            boolean hasStorage = false;
            boolean machineStorage = false;
            long capacity = 0L;

            for (Direction side : Direction.values()) {
                EnergyStorage storage = EnergyStorage.SIDED.find(level, pos, side);
                if (storage == null) {
                    continue;
                }
                hasStorage = true;
                long received = storage.supportsInsertion() ? simulateInsert(storage, PROBE) : 0L;
                if (storage.supportsExtraction() && simulateExtract(storage, PROBE) > 0L) {
                    canExtract = true;
                    capacity = Math.max(capacity, storage.getCapacity());
                    if (isMachineStorage(storage)) {
                        machineStorage = true;
                    }
                }
                if (storage.supportsExtraction() && received <= 0L) {
                    extractBlocked = true;
                }
                if (storage.supportsInsertion()) {
                    if (!canReceiveAny) {
                        preferred = side;
                    }
                    canReceiveAny = true;
                    if (received > 0L && !canReceiveNow) {
                        canReceiveNow = true;
                        preferred = side;
                    }
                }
            }

            if (extractBlocked && canReceiveNow) {
                canExtract = true;
            }

            if (hasStorage) {
                return !canReceiveAny ? null : new DistributorScan.Hit(pos.immutable(), preferred,
                        battery(level, entity, canExtract, extractBlocked && canReceiveNow, machineStorage, capacity), ignored);
            }

            EnergyStorage whole = EnergyStorage.SIDED.find(level, pos, (Direction) null);
            if (whole == null) {
                return NO_ENERGY;
            }
            if (whole.supportsInsertion() && simulateInsert(whole, PROBE) > 0L) {
                boolean canGive = whole.supportsExtraction() && simulateExtract(whole, PROBE) > 0L;
                return new DistributorScan.Hit(pos.immutable(), null,
                        battery(level, entity, canGive, false, canGive && isMachineStorage(whole),
                                canGive ? whole.getCapacity() : 0L), ignored);
            }
        } catch (Throwable failure) {
            SccLog.caught("distributor", "energy capability of " + pos.toShortString(), failure);
        }

        return null;
    }

    private static long simulateInsert(EnergyStorage storage, long amount) {
        try (Transaction transaction = SccTransactions.open()) {
            return storage.insert(amount, transaction);
        }
    }

    private static long simulateExtract(EnergyStorage storage, long amount) {
        try (Transaction transaction = SccTransactions.open()) {
            return storage.extract(amount, transaction);
        }
    }

    private static boolean battery(ServerLevel level, BlockEntity entity, boolean givesPower,
                                   boolean bothWays, boolean machineStorage, long capacity) {
        if (entity.getBlockState().is(BATTERY)) {
            return true;
        }
        if (entity.getBlockState().is(CONSUMER)) {
            return false;
        }
        if (!givesPower) {
            return false;
        }
        if (bothWays) {
            return true;
        }
        if (machineStorage) {
            return false;
        }
        if (namedStorage(entity)) {
            return true;
        }
        return !hasItemsOrFluids(level, entity) && (capacity <= 0L || capacity > SMALL_BUFFER);
    }

    static boolean namedStorage(BlockEntity entity) {
        ResourceLocation block = BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock());
        ResourceLocation type = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType());
        return storageName(block.getPath()) || type != null && storageName(type.getPath());
    }

    static boolean storageName(String name) {
        String[] words = name.toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        for (int index = 0; index < words.length; index++) {
            if (STORAGE_WORDS.contains(words[index])) {
                return true;
            }
            if (index + 1 < words.length && STORAGE_WORDS.contains(words[index] + "_" + words[index + 1])) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMachineStorage(EnergyStorage storage) {
        for (Class<?> type = storage.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if (MACHINE_STORAGES.contains(type.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasItemsOrFluids(ServerLevel level, BlockEntity entity) {
        BlockPos pos = entity.getBlockPos();
        if (ItemStorage.SIDED.find(level, pos, (Direction) null) != null
                || FluidStorage.SIDED.find(level, pos, (Direction) null) != null) {
            return true;
        }
        for (Direction side : Direction.values()) {
            if (ItemStorage.SIDED.find(level, pos, side) != null
                    || FluidStorage.SIDED.find(level, pos, side) != null) {
                return true;
            }
        }
        return false;
    }

    private record ChunkScan(long time, List<DistributorScan.Hit> hits, Map<BlockEntity, DistributorScan.Memo> memo) {
    }

    public record Hit(BlockPos pos, @Nullable Direction side, boolean battery, boolean ignored) {
    }

    private record Memo(DistributorScan.Hit hit, long until) {
    }

    private record Snapshot(long time, List<Long> chunks) {
    }
}
