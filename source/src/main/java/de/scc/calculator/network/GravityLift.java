package de.scc.calculator.network;

import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;

/**
 * Fabric port of the Gravity Lift ride logic.
 *
 * <p>The ride is a server-authoritative record: the destination column is
 * scanned from the clicked lift, the cost is paid from the lift buffer first
 * and then from the SCC network, and the record is dropped when the rider
 * arrives, leaves the column or times out. The client keeps a local copy so
 * collision can be disabled while passing through the shaft; both copies are
 * derived from the same world scan.</p>
 */
public final class GravityLift {
    public static final int MAX_DISTANCE = 64;
    public static final int FE_BASE = 50;
    public static final int FE_PER_BLOCK = 5;
    public static final double MAX_SPEED = 1.3;

    private static final Map<UUID, Ride> RIDES = new HashMap<>();
    private static final Map<Level, Long> LAST_TICK = new WeakHashMap<>();
    public static BiPredicate<Entity, BlockPos> clientPasses = (entity, pos) -> false;

    /** Client-installed hook; a no-op on a dedicated server. */
    @FunctionalInterface
    public interface LocalRideRequest {
        void request(Level level, BlockPos pos, boolean up);
    }

    public static LocalRideRequest localRideRequest = (level, pos, up) -> { };

    public static void requestLocalRide(Level level, BlockPos pos, boolean up) {
        localRideRequest.request(level, pos, up);
    }

    private GravityLift() { }

    public static boolean passesThrough(Entity entity, BlockPos pos) {
        if (entity == null || pos == null) return false;
        if (entity.level().isClientSide) return clientPasses.test(entity, pos);
        Ride ride = RIDES.get(entity.getUUID());
        return ride != null && ride.passes(pos, entity.getY());
    }

    public static boolean isLift(BlockState state) {
        return state.getBlock() instanceof GravityLiftBlock;
    }

    public static int findUp(Level level, BlockPos pos) {
        for (int distance = 1; distance <= MAX_DISTANCE; distance++) {
            BlockPos current = pos.above(distance);
            if (!level.isLoaded(current)) return 0;
            BlockState state = level.getBlockState(current);
            if (isLift(state)) return distance;
            if (!state.getCollisionShape(level, current).isEmpty()) return 0;
        }
        return 0;
    }

    public static int findDown(Level level, BlockPos pos) {
        for (int distance = 1; distance <= MAX_DISTANCE; distance++) {
            BlockPos current = pos.below(distance);
            if (!level.isLoaded(current)) return 0;
            BlockState state = level.getBlockState(current);
            if (isLift(state)) return distance;
            if (!state.getCollisionShape(level, current).isEmpty()) return 0;
        }
        return 0;
    }

    /** Shared scan used by the server ride and the client collision copy. */
    @Nullable
    public static Ride computeRide(Level level, BlockPos liftPos, boolean up, double playerY) {
        if (level == null || liftPos == null) return null;
        if (!level.isLoaded(liftPos) || !isLift(level.getBlockState(liftPos))) return null;
        if (playerY < liftPos.getY() + 0.5D || playerY > liftPos.getY() + MAX_DISTANCE + 2) return null;
        BlockPos destination = null;
        int passMin;
        int passMax;
        if (up) {
            BlockPos cursor = liftPos;
            for (int guard = 0; guard < MAX_DISTANCE && destination == null; guard++) {
                int found = findUp(level, cursor);
                if (found == 0) break;
                BlockPos next = cursor.above(found);
                if (next.getY() + 1 > playerY + 0.5D) destination = next;
                cursor = next;
            }
            passMin = (int) Math.floor(playerY);
            passMax = destination == null ? 0 : destination.getY();
        } else {
            if (liftPos.getY() + 1 < playerY - 0.5D) {
                destination = liftPos;
            } else {
                int found = findDown(level, liftPos);
                if (found > 0) destination = liftPos.below(found);
            }
            passMin = destination == null ? 0 : destination.getY() + 1;
            passMax = (int) Math.floor(playerY) - 1;
        }
        if (destination == null) return null;
        double targetY = destination.getY() + 1.0D;
        int distance = (int) Math.ceil(Math.abs(targetY - playerY));
        long until = level.getGameTime() + distance * 2L + 60L;
        return new Ride(liftPos.getX(), liftPos.getZ(), passMin, passMax, targetY, up, until);
    }

    public static long costFor(double fromY, double targetY) {
        return FE_BASE + FE_PER_BLOCK * (long) Math.ceil(Math.abs(targetY - fromY));
    }

    public static void start(ServerPlayer player, BlockPos liftPos, boolean up) {
        ServerLevel level = (ServerLevel) player.level();
        Ride existing = RIDES.get(player.getUUID());
        if (existing != null) {
            if (Math.abs(player.getY() - existing.targetY()) > 0.6D) return;
            RIDES.remove(player.getUUID());
        }
        if (player.isPassenger()) return;
        double dx = player.getX() - (liftPos.getX() + 0.5D);
        double dz = player.getZ() - (liftPos.getZ() + 0.5D);
        if (dx * dx + dz * dz > 2.25D) return;
        Ride ride = computeRide(level, liftPos, up, player.getY());
        if (ride == null) {
            player.displayClientMessage(Component.translatable(up ? "scc.lift.none_up" : "scc.lift.none_down"), true);
            return;
        }
        BlockPos destination = BlockPos.containing(ride.x() + 0.5D, ride.targetY() - 1.0D, ride.z() + 0.5D);
        if (!headroom(level, destination, player)) {
            player.displayClientMessage(Component.translatable("scc.lift.blocked"), true);
            return;
        }
        long cost = costFor(player.getY(), ride.targetY());
        if (!pay(level, liftPos, destination, cost)) {
            player.displayClientMessage(Component.translatable("scc.lift.nopower", cost), true);
            return;
        }
        RIDES.put(player.getUUID(), ride);
        player.resetFallDistance();
    }

    public static boolean headroom(Level level, BlockPos pos, Entity entity) {
        int height = entity.getBbHeight() > 1.0F ? 2 : 1;
        for (int offset = 1; offset <= height; offset++) {
            BlockPos above = pos.above(offset);
            if (!level.getBlockState(above).getCollisionShape(level, above).isEmpty()) return false;
        }
        return true;
    }

    private static boolean pay(ServerLevel level, BlockPos from, BlockPos to, long cost) {
        for (BlockPos pos : new BlockPos[]{from, to}) {
            if (level.getBlockEntity(pos) instanceof GravityLiftBlockEntity lift && lift.payFromBuffer(cost)) {
                return true;
            }
        }
        for (BlockPos pos : new BlockPos[]{from, to}) {
            if (!(level.getBlockEntity(pos) instanceof GravityLiftBlockEntity)) continue;
            SccNetworkView view = SccNetworkCache.view(level, pos);
            if (!view.online()) continue;
            try (Transaction transaction = SccTransactions.open()) {
                long drawn = view.energyTransferStorage().extract(cost, transaction);
                if (drawn >= cost) {
                    transaction.commit();
                    return true;
                }
            }
        }
        return false;
    }

    /** Called from every lift block entity; deduplicated per game tick and level. */
    public static void tickServer(ServerLevel level) {
        if (level == null) return;
        long now = level.getGameTime();
        Long last = LAST_TICK.get(level);
        if (last != null && last == now) return;
        LAST_TICK.put(level, now);
        for (ServerPlayer player : level.players()) {
            Ride ride = RIDES.get(player.getUUID());
            if (ride == null) continue;
            player.resetFallDistance();
            checkEnd(player, ride);
        }
    }

    private static void checkEnd(ServerPlayer player, Ride ride) {
        double dx = player.getX() - (ride.x() + 0.5D);
        double dz = player.getZ() - (ride.z() + 0.5D);
        boolean arrived = ride.up()
                ? player.getY() >= ride.targetY() - 0.05D
                : player.onGround() && Math.abs(player.getY() - ride.targetY()) < 0.6D;
        if (arrived || player.level().getGameTime() > ride.until() || dx * dx + dz * dz > 6.25D) {
            RIDES.remove(player.getUUID());
        }
    }

    @Nullable
    public static Ride rideOf(UUID player) {
        return RIDES.get(player);
    }

    /** Drops a player's ride record on logout so it cannot outlive the session. */
    public static void clear(UUID player) {
        if (player != null) RIDES.remove(player);
    }

    /** Clears every ride record when the server stops. */
    public static void clearAll() {
        RIDES.clear();
        LAST_TICK.clear();
    }

    public static Component status(GravityLiftBlockEntity lift) {
        long cost = FE_BASE + FE_PER_BLOCK * Math.max(1, lift.up());
        SccNetworkView view = lift.getLevel() == null ? null
                : SccNetworkCache.view(lift.getLevel(), lift.getBlockPos());
        boolean network = view != null && view.online();
        if (lift.energy() < cost && !network) {
            return Component.translatable("scc.lift.status.empty", lift.energy(), GravityLiftBlockEntity.BUFFER);
        }
        return Component.translatable(network ? "scc.lift.status.net" : "scc.lift.status.buffer",
                lift.energy(), GravityLiftBlockEntity.BUFFER);
    }

    public record Ride(int x, int z, int passMin, int passMax, double targetY, boolean up, long until) {
        public boolean passes(BlockPos pos) {
            return pos.getX() == x && pos.getZ() == z && pos.getY() >= passMin && pos.getY() <= passMax;
        }

        public boolean passes(BlockPos pos, double playerY) {
            if (!passes(pos)) return false;
            return !up || pos.getY() + 1.0D < targetY - 0.001D || playerY < targetY - 0.001D;
        }
    }
}
