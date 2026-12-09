package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.anim.Flash;
import de.scc.calculator.anim.Glide;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/**
 * Storage monitor: drawer-like display of one watched item, fluid, energy,
 * Source or Soul value, with a one-minute rate window.
 */
public final class StorageMonitorBlockEntity extends SccNetworkBlockEntity
        implements MonitorLook, MonitorSlots.Slotted, MonitorWalls.Shared {
    private static final int SAMPLE = 20;
    private static final int RATE_WINDOW = 60;
    private static final int ENERGY_SAMPLE = 10;
    private static final int ENERGY_WINDOW = 8;

    private String watched = "";
    private String fluid = "";
    private long count;
    private int cooldown;
    private final long[] deltas = new long[RATE_WINDOW];
    private int deltaAt;
    private boolean sampled;
    private boolean rateReady;
    private long rate;
    private boolean energyMode;
    private long energy;
    private long energyMax;
    private long energyRate;
    private final long[] fe = new long[ENERGY_WINDOW];
    private int feAt;
    private int feCount;
    private boolean feSampled;
    private boolean sourceMode;
    private boolean soulMode;
    private long reserved;
    private int slot;
    private boolean display3d;
    private final MonitorWalls.WallSync wallSync = new MonitorWalls.WallSync();
    // Animation state kept on the entity like the original. Glide/Flash only use
    // net.minecraft.Util, so they stay safe on a dedicated server.
    public final Glide shownEnergy = new Glide();
    public final Flash countFlash = new Flash();

    public StorageMonitorBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorBlocks.STORAGE_MONITOR_BE.get(), pos, state);
    }

    public long ratePerMinute() { return rate; }
    public boolean rateReady() { return rateReady; }
    public boolean energyMode() { return energyMode; }
    public boolean sourceMode() { return energyMode && sourceMode; }
    public boolean soulMode() { return energyMode && soulMode; }
    public long energy() { return energy; }
    public long energyMax() { return energyMax; }
    public long energyRate() { return energyRate; }
    public String watched() { return watched; }
    public String watchedFluid() { return fluid; }
    public long count() { return count; }
    public long reserved() { return reserved; }

    public boolean fluidMode() {
        return !energyMode && !fluid.isEmpty();
    }

    @Nullable public Fluid watchedFluidType() {
        return fluid.isEmpty() ? null : FluidBuckets.parse(fluid);
    }

    @Nullable public StackKey watchedKey() {
        return watched.isEmpty() ? null : StackKey.decode(watched);
    }

    public void setSourceMode() {
        boolean already = energyMode && sourceMode;
        setEnergyMode(true);
        if (already) return;
        sourceMode = true;
        soulMode = false;
        energy = 0L;
        energyMax = 0L;
        energyRate = 0L;
        setChanged();
        sync();
    }

    public void setSoulMode() {
        boolean already = energyMode && soulMode;
        setEnergyMode(true);
        if (already) return;
        soulMode = true;
        energy = 0L;
        energyMax = 0L;
        energyRate = 0L;
        setChanged();
        sync();
    }

    public void setEnergyMode(boolean enabled) {
        if (energyMode == enabled) {
            if (!enabled) {
                sourceMode = false;
                soulMode = false;
            }
            return;
        }
        energyMode = enabled;
        sourceMode = false;
        soulMode = false;
        if (enabled) {
            watched = "";
            fluid = "";
            count = 0L;
            rate = 0L;
            rateReady = false;
            sampled = false;
            Arrays.fill(deltas, 0L);
            deltaAt = 0;
        }
        energy = 0L;
        energyMax = 0L;
        energyRate = 0L;
        Arrays.fill(fe, 0L);
        feAt = 0;
        feCount = 0;
        feSampled = false;
        cooldown = 0;
        setChanged();
        sync();
    }

    public void setWatched(@Nullable StackKey key) {
        String encoded = key == null ? "" : key.encode();
        if (encoded.equals(watched) && !energyMode && fluid.isEmpty()) return;
        energyMode = false;
        watched = encoded;
        fluid = "";
        count = 0L;
        cooldown = 0;
        Arrays.fill(deltas, 0L);
        deltaAt = 0;
        sampled = false;
        rateReady = false;
        rate = 0L;
        setChanged();
        sync();
    }

    public void setWatchedFluid(Fluid type) {
        String id = BuiltInRegistries.FLUID.getKey(type).toString();
        if (id.equals(fluid) && !energyMode) return;
        setWatched(null);
        fluid = id;
        setChanged();
        sync();
    }

    private void sampleEnergy() {
        try {
            SccNetworkView view = MonitorBlocks.network(this);
            boolean online = view.online();
            long now = !online ? 0L
                    : soulMode ? view.soulStored()
                    : sourceMode ? view.sourceStored()
                    : view.energyStored();
            // Aggregate capacity from the network's own stores so the face bar
            // has a meaningful maximum (energy via the transfer storage, Source
            // and Soul via their long-store handlers).
            long max = 0L;
            if (online) {
                for (SccStorageBlockEntity storage : view.storages()) {
                    long capacity;
                    if (soulMode) {
                        capacity = storage.soulHandler().capacity();
                    } else if (sourceMode) {
                        capacity = storage.sourceHandler().capacity();
                    } else {
                        var energyStorage = storage.energyTransferStorage();
                        capacity = energyStorage == null ? 0L : energyStorage.getCapacity();
                    }
                    max = saturatedAdd(max, Math.max(0L, capacity));
                }
            }
            long delta = feSampled ? now - energy : 0L;
            feSampled = true;
            fe[feAt] = delta;
            feAt = (feAt + 1) % ENERGY_WINDOW;
            if (feCount < ENERGY_WINDOW) feCount++;
            long sum = 0L;
            for (long value : fe) sum += value;
            long nextRate = sum / (feCount * 10L);
            if (now == energy && max == energyMax && nextRate == energyRate) return;
            energy = now;
            energyMax = max;
            energyRate = nextRate;
            sync();
        } catch (Throwable failure) {
            SccLog.caught("monitor", "power could not be read", failure);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  StorageMonitorBlockEntity monitor) {
        MonitorBlocks.wallTick(monitor);
        if (monitor.cooldown > 0) {
            monitor.cooldown--;
            return;
        }
        monitor.cooldown = monitor.energyMode ? ENERGY_SAMPLE : SAMPLE;
        if (monitor.energyMode) {
            monitor.sampleEnergy();
            return;
        }
        if (monitor.watched.isEmpty() && monitor.fluid.isEmpty()) return;
        try {
            SccNetworkView view = MonitorBlocks.network(monitor);
            long now;
            if (!monitor.fluid.isEmpty()) {
                Fluid type = monitor.watchedFluidType();
                if (type == null) return;
                now = countFluid(view, type);
            } else {
                StackKey key = monitor.watchedKey();
                if (key == null) return;
                now = view.count(key);
            }
            StackKey key = monitor.fluid.isEmpty() ? monitor.watchedKey() : null;
            long reserved = key == null ? 0L : view.reserved(key);
            boolean first = !monitor.sampled;
            monitor.sampled = true;
            long previousRate = monitor.rate;
            monitor.noteDelta(first ? 0L : now - monitor.count);
            if (now == monitor.count && previousRate == monitor.rate
                    && reserved == monitor.reserved) return;
            monitor.count = now;
            monitor.reserved = reserved;
            monitor.sync();
        } catch (Throwable failure) {
            SccLog.caught("monitor", "stock could not be read", failure);
        }
    }

    private static long countFluid(SccNetworkView view, Fluid type) {
        long total = 0L;
        for (Map.Entry<Fluid, Long> entry : view.fluidContents().entrySet()) {
            if (entry.getKey() == type) total += entry.getValue();
        }
        return total;
    }

    private void noteDelta(long delta) {
        deltas[deltaAt] = delta;
        deltaAt = (deltaAt + 1) % RATE_WINDOW;
        if (deltaAt == 0) rateReady = true;
        long sum = 0L;
        for (long value : deltas) sum += value;
        rate = sum;
    }

    public boolean handOut(Player player) {
        StackKey key = watchedKey();
        return key != null && handOut(player, key.display().getMaxStackSize());
    }

    public boolean handOut(Player player, int amount) {
        StackKey key = watchedKey();
        if (key == null || level == null || amount <= 0) return false;
        SccNetworkView view = MonitorBlocks.network(this);
        if (!view.online()) return false;
        int limit = Math.min(amount, key.display().getMaxStackSize());
        ItemStack extracted = view.extractFree(key, key.display(), limit, false);
        if (extracted.isEmpty()) return false;
        if (!player.getInventory().add(extracted)) player.drop(extracted, false);
        count = view.count(key);
        sync();
        return true;
    }

    public boolean takeIn(Player player, InteractionHand hand, boolean all) {
        if (level == null) return false;
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;
        SccNetworkView view = MonitorBlocks.network(this);
        if (!view.online() || view.storages().isEmpty()) return false;
        StackKey key = watchedKey();
        StackKey incoming = StackKey.of(held);
        if (incoming == null) return false;
        if (key == null) {
            setWatched(incoming);
            key = incoming;
        } else if (!key.equals(incoming)) {
            if (all) return false;
            setWatched(incoming);
            key = incoming;
        }
        boolean stored = storeOne(view, player, hand);
        if (all) {
            for (int index = 0; index < player.getInventory().items.size(); index++) {
                ItemStack stack = player.getInventory().getItem(index);
                if (stack.isEmpty() || !key.equals(StackKey.of(stack))) continue;
                ItemStack remainder = view.insert(stack.copy(), false);
                if (remainder.getCount() != stack.getCount()) stored = true;
                player.getInventory().setItem(index, remainder);
            }
        }
        if (!stored) return false;
        count = view.count(key);
        sync();
        return true;
    }

    private boolean storeOne(SccNetworkView view, Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty()) return false;
        ItemStack remainder = view.insert(held.copy(), false);
        if (remainder.getCount() == held.getCount()) return false;
        player.setItemInHand(hand, remainder);
        return true;
    }

    @Override public int slot() { return slot; }

    @Override public void setSlot(int value) {
        slot = Math.max(0, Math.min(MonitorSlots.MAX_SLOT, value));
        setChanged();
        sync();
    }

    @Override public boolean display3d() { return display3d; }

    @Override public void setDisplay3d(boolean value) {
        display3d = value;
        setChanged();
        sync();
    }

    @Override public MonitorWalls.WallSync wallSync() { return wallSync; }

    @Override public CompoundTag wallSettings() {
        CompoundTag tag = new CompoundTag();
        if (energyMode) {
            tag.putBoolean("watchFe", true);
            if (sourceMode) tag.putBoolean("watchSource", true);
            if (soulMode) tag.putBoolean("watchSoul", true);
        } else if (!fluid.isEmpty()) {
            tag.putString("watchFluid", fluid);
        } else if (!watched.isEmpty()) {
            tag.putString("watch", watched);
        }
        if (display3d) tag.putBoolean("display3d", true);
        if (slot > 0) tag.putInt("slot", slot);
        return tag;
    }

    @Override public void applyWallSettings(CompoundTag tag) {
        if (tag.getBoolean("watchFe")) {
            if (tag.getBoolean("watchSource")) {
                setSourceMode();
            } else if (tag.getBoolean("watchSoul")) {
                setSoulMode();
                sourceMode = false;
            } else {
                setEnergyMode(true);
                sourceMode = false;
                soulMode = false;
            }
        } else if (!tag.getString("watchFluid").isEmpty()) {
            Fluid type = FluidBuckets.parse(tag.getString("watchFluid"));
            if (type != null) setWatchedFluid(type);
        } else {
            setEnergyMode(false);
            String key = tag.getString("watch");
            setWatched(key.isEmpty() ? null : StackKey.decode(key));
        }
        if (display3d != tag.getBoolean("display3d")) setDisplay3d(tag.getBoolean("display3d"));
        if (slot != tag.getInt("slot")) setSlot(tag.getInt("slot"));
        setChanged();
        sync();
    }

    public static String fluidAmount(long amount) {
        if (amount < 1000L) return amount + " mB";
        double buckets = amount / 1000.0;
        if (buckets < 100.0) {
            return String.format(Locale.ROOT, buckets < 10.0 ? "%.2f B" : "%.1f B", buckets)
                    .replace(".00 B", " B");
        }
        long whole = (long) buckets;
        if (whole < 100000L) return whole + " B";
        return whole < 100000000L ? whole / 1000L + "K B" : whole / 1000000L + "M B";
    }

    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!watched.isEmpty()) tag.putString("watch", watched);
        if (display3d) tag.putBoolean("display3d", true);
        if (slot > 0) tag.putInt("slot", slot);
        wallSync.save(tag);
        if (!fluid.isEmpty()) tag.putString("watchFluid", fluid);
        if (count != 0L) tag.putLong("watchCount", count);
        if (reserved != 0L) tag.putLong("watchRes", reserved);
        if (rate != 0L) tag.putLong("watchRate", rate);
        if (rateReady) tag.putBoolean("watchRateOk", true);
        if (energyMode) {
            tag.putBoolean("watchFe", true);
            if (sourceMode) tag.putBoolean("watchSource", true);
            if (soulMode) tag.putBoolean("watchSoul", true);
            tag.putLong("watchFeNow", energy);
            tag.putLong("watchFeMax", energyMax);
            tag.putLong("watchFeRate", energyRate);
        }
    }

    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        watched = tag.getString("watch");
        display3d = tag.getBoolean("display3d");
        slot = tag.getInt("slot");
        wallSync.load(tag);
        fluid = tag.getString("watchFluid");
        count = tag.getLong("watchCount");
        reserved = tag.getLong("watchRes");
        rate = tag.getLong("watchRate");
        rateReady = tag.getBoolean("watchRateOk");
        energyMode = tag.getBoolean("watchFe");
        sourceMode = tag.getBoolean("watchSource");
        soulMode = tag.getBoolean("watchSoul");
        energy = tag.getLong("watchFeNow");
        energyMax = tag.getLong("watchFeMax");
        energyRate = tag.getLong("watchFeRate");
    }

    private static long saturatedAdd(long left, long right) {
        if (right > 0L && left > Long.MAX_VALUE - right) return Long.MAX_VALUE;
        return left + right;
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override public void setRemoved() {
        MonitorBlocks.wallRemoved(this);
        super.setRemoved();
    }
}
