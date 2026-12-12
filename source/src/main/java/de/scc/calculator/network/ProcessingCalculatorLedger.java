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
 * Durable, dimension-scoped receipt ledger for Processing Calculator
 * operations.
 *
 * <p>Mirrors the vanilla furnace ledger contract: a write-ahead entry records
 * the operation identity, expected product, machine baseline and a bounded
 * deadline before the machine is touched. Entries survive world saves and are
 * resolved from the live machine inventory, never from a guessed result.</p>
 */
public final class ProcessingCalculatorLedger extends SavedData {
    public static final String DATA_ID = "scc_processing_calculator_operations";
    public static final Factory<ProcessingCalculatorLedger> FACTORY = new Factory<>(
            ProcessingCalculatorLedger::new, ProcessingCalculatorLedger::load, DataFixTypes.LEVEL);
    public static final int MAX_ENTRIES = 256;
    private static final int MAX_TEXT = 4_000;
    private static final long MAX_AMOUNT = 1_000_000_000_000L;

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public ProcessingCalculatorLedger() { }

    public static ProcessingCalculatorLedger get(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    public static ProcessingCalculatorLedger peek(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().get(FACTORY, DATA_ID);
    }

    public synchronized Entry byOperationId(String operationId) {
        return operationId == null ? null : entries.get(operationId);
    }

    public synchronized boolean begin(String operationId, String digest, String machineKey,
                                      String productKey, long productAmount,
                                      int baselineResult, long deadline) {
        if (!validToken(operationId) || digest == null || !digest.matches("[0-9a-f]{64}")
                || !validText(machineKey) || !validText(productKey)
                || productAmount < 1L || productAmount > MAX_AMOUNT
                || baselineResult < 0 || deadline < 0L) return false;
        Entry existing = entries.get(operationId);
        if (existing != null) {
            return existing.digest().equals(digest) && existing.machineKey().equals(machineKey);
        }
        if (entries.size() >= MAX_ENTRIES) pruneTerminal();
        if (entries.size() >= MAX_ENTRIES) return false;
        entries.put(operationId, new Entry(operationId, digest, machineKey, productKey,
                productAmount, baselineResult, deadline, false, false, Phase.PREPARING, ""));
        setDirty();
        return true;
    }

    public synchronized boolean markPushed(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() != Phase.PREPARING || current.pushed()) return false;
        entries.put(operationId, current.with(current.phase(), current.escrowConsumed(), true, current.reason()));
        setDirty();
        return true;
    }

    public synchronized boolean markEscrowConsumed(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() != Phase.PREPARING || current.escrowConsumed()) return false;
        entries.put(operationId, current.with(current.phase(), true, current.pushed(), current.reason()));
        setDirty();
        return true;
    }

    public synchronized boolean markAcknowledged(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null) return false;
        if (current.phase() == Phase.ACKNOWLEDGED) return true;
        if (current.phase() != Phase.PREPARING) return false;
        entries.put(operationId, current.with(Phase.ACKNOWLEDGED, current.escrowConsumed(), current.pushed(), ""));
        setDirty();
        return true;
    }

    public synchronized boolean markFailed(String operationId, String reason) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() == Phase.ACKNOWLEDGED || current.phase() == Phase.FAILED) return false;
        entries.put(operationId, current.with(Phase.FAILED, current.escrowConsumed(), current.pushed(), safeText(reason)));
        setDirty();
        return true;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        synchronized (this) {
            for (Entry entry : entries.values()) list.add(entry.write());
        }
        tag.put(DATA_ID, list);
        return tag;
    }

    private static ProcessingCalculatorLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        ProcessingCalculatorLedger ledger = new ProcessingCalculatorLedger();
        if (tag == null || !tag.contains(DATA_ID)) return ledger;
        ListTag list = tag.getList(DATA_ID, 10);
        if (list.size() > MAX_ENTRIES) return ledger;
        for (int index = 0; index < list.size(); index++) {
            Entry decoded = Entry.read(list.getCompound(index));
            if (decoded == null || ledger.entries.containsKey(decoded.operationId())) {
                ledger.entries.clear();
                return ledger;
            }
            ledger.entries.put(decoded.operationId(), decoded);
        }
        return ledger;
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

    public record Entry(String operationId, String digest, String machineKey,
                        String productKey, long productAmount, int baselineResult,
                        long deadline, boolean escrowConsumed, boolean pushed,
                        Phase phase, String reason) {
        public Entry {
            if (!validToken(operationId) || digest == null || !digest.matches("[0-9a-f]{64}")
                    || !validText(machineKey) || !validText(productKey)
                    || productAmount < 1L || productAmount > MAX_AMOUNT
                    || baselineResult < 0 || deadline < 0L || phase == null) {
                throw new IllegalArgumentException("Invalid processing calculator ledger entry");
            }
            reason = safeText(reason);
        }

        private Entry with(Phase newPhase, boolean consumed, boolean wasPushed, String newReason) {
            return new Entry(operationId, digest, machineKey, productKey, productAmount,
                    baselineResult, deadline, consumed, wasPushed, newPhase, newReason);
        }

        private CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("operation", operationId);
            tag.putString("digest", digest);
            tag.putString("machine", machineKey);
            tag.putString("product", productKey);
            tag.putLong("amount", productAmount);
            tag.putInt("baseline", baselineResult);
            tag.putLong("deadline", deadline);
            tag.putBoolean("escrow", escrowConsumed);
            tag.putBoolean("pushed", pushed);
            tag.putString("phase", phase.key());
            tag.putString("reason", reason);
            return tag;
        }

        private static Entry read(CompoundTag tag) {
            try {
                Phase phase = Phase.from(tag.getString("phase"));
                if (phase == null) return null;
                return new Entry(tag.getString("operation"), tag.getString("digest"),
                        tag.getString("machine"), tag.getString("product"),
                        tag.getLong("amount"), tag.getInt("baseline"), tag.getLong("deadline"),
                        tag.getBoolean("escrow"), tag.getBoolean("pushed"), phase, tag.getString("reason"));
            } catch (RuntimeException invalid) {
                return null;
            }
        }
    }

    public synchronized List<Entry> entries() {
        return List.copyOf(new ArrayList<>(entries.values()));
    }
}
