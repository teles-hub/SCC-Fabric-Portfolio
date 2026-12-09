package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Contiguous monitor wall geometry, ported from SCC 1.6.5.
 *
 * <p>Monitors hosted on the same face of a cable bus merge into one wall of up
 * to {@link #MAX} x {@link #MAX} blocks. The wall is rebuilt lazily per level
 * and invalidated through a global version counter; settings of every member
 * are reconciled on the server so the whole wall shows the same content.</p>
 */
public final class MonitorWalls {
    public static final int MAX = 8;
    private static final int FLOOD_LIMIT = 320;
    private static final Wall NONE = new Wall(BlockPos.ZERO, Direction.NORTH, 1, 1,
            Direction.NORTH, Direction.WEST, Direction.UP);
    private static final Map<Level, Cache> CACHES =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile long version;

    public static final int LINK_UP = 1;
    public static final int LINK_RIGHT = 2;
    public static final int LINK_DOWN = 4;
    public static final int LINK_LEFT = 8;

    private static final Set<SccCableBusBlockEntity> TRACKED = Collections.synchronizedSet(
            Collections.newSetFromMap(new WeakHashMap<SccCableBusBlockEntity, Boolean>()));
    private static long linksVersion = -1L;
    private static final int RECONCILE_EVERY = 10;

    private MonitorWalls() { }

    /**
     * Implemented by the cable bus once wall-link refresh is wired in.
     * The bus is tracked with {@link MonitorWalls#track} while loaded and
     * removed with {@link MonitorWalls#untrack}; {@link #refreshLinks()} then
     * calls back into it whenever the wall version changed.
     */
    public interface WallLinked {
        void refreshWallLinks();
    }

    public static void changed() {
        version++;
        MonitorSlots.wallsChanged();
    }

    public static Direction right(Direction direction) {
        return switch (direction) {
            case UP, DOWN -> Direction.WEST;
            default -> direction.getCounterClockWise();
        };
    }

    public static Direction up(Direction direction) {
        return switch (direction) {
            case UP -> Direction.SOUTH;
            case DOWN -> Direction.NORTH;
            default -> Direction.UP;
        };
    }

    /** Resolves the wall master behind a monitor part, or the part itself. */
    public static BlockEntity master(BlockEntity entity) {
        Wall wall = of(entity);
        if (wall != null && !wall.isMaster(entity.getBlockPos()) && entity.getLevel() != null) {
            BlockEntity part = partAt(entity.getLevel(), wall.master(), wall.side());
            return part != null && part.getClass() == entity.getClass() ? part : entity;
        }
        return entity;
    }

    public static boolean hiddenMember(BlockEntity entity) {
        Wall wall = of(entity);
        return wall != null && !wall.isMaster(entity.getBlockPos());
    }

    /** The wall this monitor belongs to, or null when it is not an eligible monitor. */
    @Nullable
    public static Wall of(BlockEntity entity) {
        Level level = entity.getLevel();
        if (level == null || !(entity instanceof SccNetworkBlockEntity part)
                || part.sccHostSide() == null) {
            return null;
        }
        BlockPos pos = entity.getBlockPos();
        Direction side = part.sccHostSide();
        if (!eligible(level, pos, side, entity)) return null;

        Cache cache;
        synchronized (CACHES) {
            cache = CACHES.computeIfAbsent(level, ignored -> new Cache());
        }
        synchronized (cache) {
            if (cache.version != version) {
                cache.walls.clear();
                cache.version = version;
            }
            long cell = cell(pos, side);
            Wall wall = cache.walls.get(cell);
            if (wall != null) return wall == NONE ? null : wall;
            build(level, pos, side, entity, cache.walls);
            wall = cache.walls.get(cell);
            return wall != null && wall != NONE ? wall : null;
        }
    }

    /** Bit mask ({@link #LINK_UP} ... {@link #LINK_LEFT}) of neighbours in the same wall. */
    public static int links(BlockEntity entity) {
        Wall wall = of(entity);
        if (wall == null) return 0;
        BlockPos offset = entity.getBlockPos().subtract(wall.master());
        Direction right = wall.right();
        Direction up = wall.up();
        int column = offset.getX() * right.getStepX() + offset.getY() * right.getStepY()
                + offset.getZ() * right.getStepZ();
        int row = -(offset.getX() * up.getStepX() + offset.getY() * up.getStepY()
                + offset.getZ() * up.getStepZ());
        int mask = 0;
        if (row > 0) mask |= LINK_UP;
        if (column < wall.width() - 1) mask |= LINK_RIGHT;
        if (row < wall.height() - 1) mask |= LINK_DOWN;
        if (column > 0) mask |= LINK_LEFT;
        return mask;
    }

    public static void track(SccCableBusBlockEntity bus) {
        TRACKED.add(bus);
    }

    public static void untrack(SccCableBusBlockEntity bus) {
        TRACKED.remove(bus);
    }

    /** Refreshes the link mask of every tracked bus once per wall version. */
    public static void refreshLinks() {
        long current = version;
        if (current == linksVersion) return;
        linksVersion = current;
        SccCableBusBlockEntity[] buses;
        synchronized (TRACKED) {
            buses = TRACKED.toArray(new SccCableBusBlockEntity[0]);
        }
        for (SccCableBusBlockEntity bus : buses) {
            if (bus.isRemoved()) continue;
            // The bus is final and does not implement WallLinked yet. Widening to
            // Object keeps this compiling today and makes it start working as soon
            // as the bus implements the interface (planned integration step).
            Object candidate = bus;
            if (candidate instanceof WallLinked linked) linked.refreshWallLinks();
        }
    }

    @Nullable
    private static BlockEntity partAt(Level level, BlockPos pos, Direction side) {
        return level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus
                ? bus.part(side) : null;
    }

    private static boolean eligible(Level level, BlockPos pos, Direction side,
                                    @Nullable BlockEntity entity) {
        if (entity == null || !(level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus)) {
            return false;
        }
        if (bus.part(side) != entity || bus.facade() != null) return false;
        BlockState state = entity.getBlockState();
        return MonitorRegistry.isMonitor(state.getBlock())
                && !SccPanelProps.flipped(state)
                && state.hasProperty(BlockStateProperties.FACING);
    }

    private static long cell(BlockPos pos, Direction side) {
        return pos.asLong() * 8L + side.get3DDataValue();
    }

    private static void build(Level level, BlockPos origin, Direction side, BlockEntity entity,
                              Map<Long, Wall> walls) {
        Block block = entity.getBlockState().getBlock();
        Direction facing = entity.getBlockState().getValue(BlockStateProperties.FACING);
        Direction right = right(facing);
        Direction up = up(facing);
        Set<BlockPos> members = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(origin);
        members.add(origin);

        while (!queue.isEmpty() && members.size() < FLOOD_LIMIT) {
            BlockPos current = queue.poll();
            BlockPos[] neighbours = {
                    current.relative(right), current.relative(right.getOpposite()),
                    current.relative(up), current.relative(up.getOpposite())
            };
            for (BlockPos neighbour : neighbours) {
                if (members.contains(neighbour) || !level.isLoaded(neighbour)) continue;
                BlockEntity part = partAt(level, neighbour, side);
                if (part == null) continue;
                BlockState state = part.getBlockState();
                if (state.getBlock() == block
                        && state.hasProperty(BlockStateProperties.FACING)
                        && state.getValue(BlockStateProperties.FACING) == facing
                        && eligible(level, neighbour, side, part)) {
                    members.add(neighbour);
                    queue.add(neighbour);
                }
            }
        }

        Map<Long, BlockPos> cells = new HashMap<>();
        List<long[]> order = new ArrayList<>();
        for (BlockPos member : members) {
            BlockPos offset = member.subtract(origin);
            int column = offset.getX() * right.getStepX() + offset.getY() * right.getStepY()
                    + offset.getZ() * right.getStepZ();
            int row = -(offset.getX() * up.getStepX() + offset.getY() * up.getStepY()
                    + offset.getZ() * up.getStepZ());
            cells.put(key(column, row), member);
            order.add(new long[]{row, column});
        }
        order.sort((left, other) -> left[0] != other[0]
                ? Long.compare(left[0], other[0]) : Long.compare(left[1], other[1]));
        Set<Long> used = new HashSet<>();

        for (long[] entry : order) {
            int row = (int) entry[0];
            int column = (int) entry[1];
            if (used.contains(key(column, row))) continue;

            int width = 1;
            while (width < MAX && free(cells, used, column + width, row)) width++;

            int height;
            heightLoop:
            for (height = 1; height < MAX; height++) {
                for (int x = column; x < column + width; x++) {
                    if (!free(cells, used, x, row + height)) break heightLoop;
                }
            }

            BlockPos master = cells.get(key(column, row));
            Wall wall = width == 1 && height == 1 ? NONE
                    : new Wall(master, side, width, height, facing, right, up);

            for (int y = row; y < row + height; y++) {
                for (int x = column; x < column + width; x++) {
                    used.add(key(x, y));
                    walls.put(cell(cells.get(key(x, y)), side), wall);
                }
            }
        }

        walls.putIfAbsent(cell(origin, side), NONE);
    }

    /**
     * Server-side settings reconciliation: every member of a wall converges on
     * the most common settings snapshot, breaking ties by the newest stamp.
     */
    public static void reconcile(BlockEntity entity) {
        Level level = entity.getLevel();
        if (level == null || level.isClientSide || !(entity instanceof Shared shared)) return;
        if (level.getGameTime() % RECONCILE_EVERY != 0L) return;

        Wall wall = of(entity);
        if (wall == null || !wall.isMaster(entity.getBlockPos())) return;

        long wallKey = ((wall.master().asLong() * 31L + wall.width()) * 31L + wall.height())
                * 31L + wall.side().ordinal() + 1L;
        List<Shared> members = new ArrayList<>();
        for (BlockPos pos : wall.blocks()) {
            BlockEntity part = partAt(level, pos, wall.side());
            if (part != null && part.getClass() == entity.getClass()) {
                members.add((Shared) part);
            }
        }

        long gameTime = level.getGameTime();
        boolean sameWall = true;
        for (Shared member : members) {
            WallSync sync = member.wallSync();
            CompoundTag snapshot = member.wallSettings();
            if (sync.last == null) {
                sync.last = snapshot;
            } else if (!snapshot.equals(sync.last)) {
                sync.stamp = gameTime;
                sync.last = snapshot;
            }
            if (sync.wallKey != wallKey) sameWall = false;
        }

        Shared chosen = null;
        if (sameWall) {
            chosen = shared;
            for (Shared member : members) {
                if (member.wallSync().stamp > chosen.wallSync().stamp) chosen = member;
            }
        } else {
            Map<CompoundTag, int[]> votes = new HashMap<>();
            Map<CompoundTag, Shared> freshest = new HashMap<>();
            for (Shared member : members) {
                CompoundTag last = member.wallSync().last;
                if (last == null || last.isEmpty()) continue;
                votes.computeIfAbsent(last, ignored -> new int[1])[0]++;
                Shared previous = freshest.get(last);
                if (previous == null || member.wallSync().stamp < previous.wallSync().stamp) {
                    freshest.put(last, member);
                }
            }
            CompoundTag winner = null;
            for (Map.Entry<CompoundTag, int[]> entry : votes.entrySet()) {
                if (winner == null
                        || entry.getValue()[0] > votes.get(winner)[0]
                        || (entry.getValue()[0] == votes.get(winner)[0]
                        && freshest.get(entry.getKey()).wallSync().stamp
                        < freshest.get(winner).wallSync().stamp)) {
                    winner = entry.getKey();
                }
            }
            if (winner != null) chosen = freshest.get(winner);
        }

        CompoundTag winnerSettings = chosen == null ? null : chosen.wallSync().last;
        for (Shared member : members) {
            WallSync sync = member.wallSync();
            if (winnerSettings != null && member != chosen && !winnerSettings.equals(sync.last)) {
                member.applyWallSettings(winnerSettings.copy());
                sync.last = member.wallSettings();
                sync.stamp = chosen.wallSync().stamp;
            }
            if (sync.wallKey != wallKey) {
                sync.wallKey = wallKey;
                ((BlockEntity) member).setChanged();
            }
        }
    }

    private static boolean free(Map<Long, BlockPos> cells, Set<Long> used, int column, int row) {
        long key = key(column, row);
        return cells.containsKey(key) && !used.contains(key);
    }

    private static long key(int column, int row) {
        return ((long) column << 32) ^ (row & 4294967295L);
    }

    private static final class Cache {
        long version = -1L;
        final Map<Long, Wall> walls = new HashMap<>();
    }

    /** Contract implemented by a monitor block entity that shares wall settings. */
    public interface Shared {
        CompoundTag wallSettings();

        void applyWallSettings(CompoundTag settings);

        WallSync wallSync();
    }

    /** Geometry of one wall: master position, plane facing and grid axes. */
    public record Wall(BlockPos master, Direction side, int width, int height,
                       Direction facing, Direction right, Direction up) {
        public boolean isMaster(BlockPos pos) {
            return master.equals(pos);
        }

        /** Every member position, row by row from the top-left corner. */
        public List<BlockPos> blocks() {
            List<BlockPos> result = new ArrayList<>(width * height);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    result.add(master.relative(right, x).relative(up, -y));
                }
            }
            return result;
        }

        public AABB bounds() {
            BlockPos corner = master.relative(right, width - 1).relative(up, -(height - 1));
            return new AABB(
                    Math.min(master.getX(), corner.getX()),
                    Math.min(master.getY(), corner.getY()),
                    Math.min(master.getZ(), corner.getZ()),
                    Math.max(master.getX(), corner.getX()) + 1,
                    Math.max(master.getY(), corner.getY()) + 1,
                    Math.max(master.getZ(), corner.getZ()) + 1);
        }
    }

    /** Persisted per-member wall synchronization state. */
    public static final class WallSync {
        long stamp;
        long wallKey;
        @Nullable
        CompoundTag last;

        public void save(CompoundTag tag) {
            if (stamp != 0L) tag.putLong("wallStamp", stamp);
            if (wallKey != 0L) tag.putLong("wallKey", wallKey);
        }

        public void load(CompoundTag tag) {
            stamp = tag.getLong("wallStamp");
            wallKey = tag.getLong("wallKey");
            last = null;
        }
    }
}
