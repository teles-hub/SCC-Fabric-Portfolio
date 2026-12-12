package de.scc.calculator.network;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Durable, dimension-scoped receipt ledger for Calculation Crafter operations.
 *
 * <p>The crafter has no physical inventory: the scheduler reserves materials in
 * SCC storage, the processor records a write-ahead receipt, and the output is
 * virtual until the scheduler inserts it and acknowledges the operation. This
 * ledger therefore is the machine state. Repeating an operation ID is
 * idempotent, and a world restart cannot duplicate an output or lose the
 * operation identity.</p>
 */
public final class SccCalculationCrafterLedger extends SavedData {
    public static final String DATA_ID = "scc_calculation_crafter_operations";
    public static final Factory<SccCalculationCrafterLedger> FACTORY = new Factory<>(
            SccCalculationCrafterLedger::new,
            SccCalculationCrafterLedger::load,
            DataFixTypes.LEVEL);

    public static final int MAX_ENTRIES = 256;
    public static final int MAX_TEXT = 4_000;
    public static final long MAX_AMOUNT = 1_000_000_000_000L;

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final Map<String, Long> completedByMachine = new LinkedHashMap<>();

    public SccCalculationCrafterLedger() { }

    /** Returns the ledger for the dimension that owns the crafter, or null off-server. */
    public static SccCalculationCrafterLedger get(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    /** Read-only lookup used by every five-tick poll; never creates a SavedData. */
    public static SccCalculationCrafterLedger peek(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().get(FACTORY, DATA_ID);
    }

    public static SccCalculationCrafterLedger fromNbt(CompoundTag tag) {
        SccCalculationCrafterLedger ledger = new SccCalculationCrafterLedger();
        ledger.loadInternal(tag);
        return ledger;
    }

    public synchronized Entry byOperationId(String operationId) {
        return operationId == null ? null : entries.get(operationId);
    }

    /** Number of operations still occupying a machine slot. Ready outputs count until acknowledged. */
    public synchronized int busyCount(String machineKey) {
        int busy = 0;
        for (Entry entry : entries.values()) {
            if (entry.phase() == Phase.PREPARING && entry.machineKey().equals(machineKey)) busy++;
        }
        return busy;
    }

    public synchronized boolean hasBusy(String machineKey) {
        for (Entry entry : entries.values()) {
            if (entry.phase() == Phase.PREPARING && entry.machineKey().equals(machineKey)) return true;
        }
        return false;
    }

    public synchronized long remainingTicks(String machineKey, long gameTime) {
        long remaining = 0L;
        for (Entry entry : entries.values()) {
            if (entry.phase() != Phase.PREPARING || !entry.machineKey().equals(machineKey)) continue;
            remaining = Math.max(remaining, Math.max(0L, entry.readyAt() - gameTime));
        }
        return remaining;
    }

    /** Operations acknowledged by one crafter, matching the original per-machine counter. */
    public synchronized long completed(String machineKey) {
        return machineKey == null ? 0L : completedByMachine.getOrDefault(machineKey, 0L);
    }

    /** Creates a write-ahead intent; an existing ID is accepted only with an identical digest. */
    public synchronized boolean begin(String operationId, String digest, String machineKey,
                                      String productKey, long productAmount, long readyAt) {
        if (!validToken(operationId) || !validToken(digest) || !validText(machineKey)
                || !validText(productKey) || productAmount < 1L || productAmount > MAX_AMOUNT
                || readyAt < 0L) return false;
        Entry existing = entries.get(operationId);
        if (existing != null) return existing.digest().equals(digest)
                && existing.machineKey().equals(machineKey);
        if (entries.size() >= MAX_ENTRIES) pruneTerminal();
        if (entries.size() >= MAX_ENTRIES) return false;
        entries.put(operationId, new Entry(operationId, digest, machineKey, Phase.PREPARING,
                productKey, productAmount, readyAt, false, ""));
        setDirty();
        return true;
    }

    public synchronized boolean markEscrowConsumed(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() != Phase.PREPARING || current.escrowConsumed()) return false;
        entries.put(operationId, current.with(Phase.PREPARING, current.readyAt(), true, current.reason()));
        setDirty();
        return true;
    }

    public synchronized boolean markAcknowledged(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null) return false;
        if (current.phase() == Phase.ACKNOWLEDGED) return true;
        if (current.phase() != Phase.PREPARING) return false;
        entries.put(operationId, current.with(Phase.ACKNOWLEDGED, current.readyAt(), true, ""));
        completedByMachine.merge(current.machineKey(), 1L, (left, right) -> left + right);
        setDirty();
        return true;
    }

    public synchronized boolean markFailed(String operationId, String reason) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() == Phase.ACKNOWLEDGED || current.phase() == Phase.FAILED) return false;
        entries.put(operationId, current.with(Phase.FAILED, current.readyAt(),
                current.escrowConsumed(), safeText(reason)));
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        CompoundTag completedTag = new CompoundTag();
        synchronized (this) {
            for (Entry entry : entries.values()) list.add(entry.write());
            for (Map.Entry<String, Long> entry : completedByMachine.entrySet()) {
                completedTag.putLong(entry.getKey(), entry.getValue());
            }
        }
        tag.put(DATA_ID, list);
        tag.put("completed_by_machine", completedTag);
        return tag;
    }

    private static SccCalculationCrafterLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        SccCalculationCrafterLedger ledger = new SccCalculationCrafterLedger();
        ledger.loadInternal(tag);
        return ledger;
    }

    private void loadInternal(CompoundTag tag) {
        entries.clear();
        completedByMachine.clear();
        if (tag != null && tag.contains("completed_by_machine")) {
            CompoundTag completedTag = tag.getCompound("completed_by_machine");
            for (String key : completedTag.getAllKeys()) {
                long value = completedTag.getLong(key);
                if (value > 0L) completedByMachine.put(key, value);
            }
        }
        if (tag == null || !tag.contains(DATA_ID)) return;
        ListTag list = tag.getList(DATA_ID, 10);
        if (list.size() > MAX_ENTRIES) return;
        for (int i = 0; i < list.size(); i++) {
            Entry decoded = Entry.read(list.getCompound(i));
            if (decoded == null || entries.containsKey(decoded.operationId())) {
                entries.clear();
                return;
            }
            // A PREPARING receipt is safe to keep: completion is derived from
            // readyAt, not from a live machine inventory. That makes a restart
            // mid-craft equivalent to simply waiting longer.
            entries.put(decoded.operationId(), decoded);
        }
    }

    private void pruneTerminal() {
        entries.entrySet().removeIf(entry -> entry.getValue().phase() == Phase.ACKNOWLEDGED
                || entry.getValue().phase() == Phase.FAILED);
    }

    private static String safeText(String value) {
        if (value == null) return "";
        return value.length() <= 128 ? value : value.substring(0, 128);
    }

    private static boolean validToken(String value) {
        return value != null && !value.isBlank() && value.length() <= 256
                && value.matches("[A-Za-z0-9_.:-]+");
    }

    private static boolean validText(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_TEXT;
    }

    public enum Phase {
        PREPARING("preparing"), ACKNOWLEDGED("acknowledged"), FAILED("failed");
        private final String key;
        Phase(String key) { this.key = key; }
        public String key() { return key; }
        public static Phase from(String key) {
            for (Phase phase : values()) if (phase.key.equals(key)) return phase;
            return null;
        }
    }

    public record Entry(String operationId, String digest, String machineKey, Phase phase,
                        String productKey, long productAmount, long readyAt,
                        boolean escrowConsumed, String reason) {
        public Entry {
            if (!validToken(operationId) || !validToken(digest) || !validText(machineKey)
                    || phase == null || !validText(productKey)
                    || productAmount < 1L || productAmount > MAX_AMOUNT || readyAt < 0L) {
                throw new IllegalArgumentException("Invalid crafter ledger entry");
            }
            reason = safeText(reason);
        }

        private Entry with(Phase nextPhase, long nextReadyAt, boolean consumed, String nextReason) {
            return new Entry(operationId, digest, machineKey, nextPhase, productKey,
                    productAmount, nextReadyAt, consumed, nextReason);
        }

        private CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("operation", operationId);
            tag.putString("digest", digest);
            tag.putString("machine", machineKey);
            tag.putString("phase", phase.key());
            tag.putString("product", productKey);
            tag.putLong("amount", productAmount);
            tag.putLong("ready", readyAt);
            tag.putBoolean("consumed", escrowConsumed);
            tag.putString("reason", reason);
            return tag;
        }

        private static Entry read(CompoundTag tag) {
            try {
                return new Entry(tag.getString("operation"), tag.getString("digest"),
                        tag.getString("machine"), Phase.from(tag.getString("phase")),
                        tag.getString("product"), tag.getLong("amount"), tag.getLong("ready"),
                        tag.getBoolean("consumed"), tag.getString("reason"));
            } catch (RuntimeException invalid) {
                return null;
            }
        }
    }
}
