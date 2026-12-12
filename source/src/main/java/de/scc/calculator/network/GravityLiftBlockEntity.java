package de.scc.calculator.network;

import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;
import team.reborn.energy.api.base.SimpleEnergyStorage;

/**
 * Fabric Gravity Lift block entity: tracks the lift column height, keeps the
 * buffer that pays for rides and resets fall distance for everyone inside the
 * beam. Rides themselves live in {@link GravityLift}.
 */
public final class GravityLiftBlockEntity extends SccNetworkBlockEntity {
    public static final int BUFFER = 4_000;
    public static final int INPUT = 1_000;

    private int up;
    private int timer;
    private final SimpleEnergyStorage energy = new SimpleEnergyStorage(BUFFER, INPUT, 0) {
        @Override protected void onFinalCommit() {
            GravityLiftBlockEntity.this.setChanged();
        }
    };

    public GravityLiftBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_GRAVITY_LIFT.get(), pos, state);
    }

    public int up() { return up; }
    public long energy() { return energy.amount; }
    public EnergyStorage energyStorage() { return energy; }

    public boolean payFromBuffer(long amount) {
        if (amount <= 0L) return true;
        if (amount > energy.amount) return false;
        energy.amount -= amount;
        setChanged();
        return true;
    }

    public AABB renderBox() {
        return new AABB(worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(),
                worldPosition.getX() + 1, worldPosition.getY() + up + 1, worldPosition.getZ() + 1);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, GravityLiftBlockEntity lift) {
        if (level.isClientSide) return;
        if (++lift.timer >= 10) {
            lift.timer = 0;
            int found = GravityLift.findUp(level, pos);
            if (found != lift.up) {
                lift.up = found;
                lift.sync();
            }
        }
        if (lift.up > 0) {
            AABB beam = new AABB(pos.getX() + 0.05D, pos.getY() + 1.0D, pos.getZ() + 0.05D,
                    pos.getX() + 0.95D, pos.getY() + lift.up + 1.0D, pos.getZ() + 0.95D);
            for (Player player : level.getEntitiesOfClass(Player.class, beam)) {
                player.resetFallDistance();
            }
        }
        if (level instanceof ServerLevel server) GravityLift.tickServer(server);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (up > 0) tag.putInt("LiftUp", up);
        if (energy.amount > 0L) tag.putLong("LiftFE", energy.amount);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        up = Math.max(0, Math.min(GravityLift.MAX_DISTANCE, tag.getInt("LiftUp")));
        energy.amount = Math.max(0L, Math.min(BUFFER, tag.getLong("LiftFE")));
        timer = 0;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
