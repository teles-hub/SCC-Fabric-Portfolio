package de.scc.calculator.compat.vanilla;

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
 * Durable, dimension-scoped receipt ledger for vanilla furnace operations.
 *
 * <p>Unlike the instant Campfire Pot, a furnace keeps cooking across world
 * saves. A PREPARING receipt is therefore kept across reloads and is resolved
 * from the live result slot, not failed eagerly. The ledger only records the
 * operation identity, the expected product, the result-slot baseline and a
 * bounded deadline; it never substitutes for the machine's own inventory.</p>
 */
public final class SccVanillaFurnaceLedger extends SavedData {
    public static final String DATA_ID = "scc_vanilla_furnace_operations";
    public static final Factory<SccVanillaFurnaceLedger> FACTORY = new Factory<>(
            SccVanillaFurnaceLedger::new,
            SccVanillaFurnaceLedger::load,
            DataFixTypes.LEVEL);

    public static final int MAX_ENTRIES = 256;
    public static final int MAX_TEXT = 4_000;
    public static final long MAX_AMOUNT = 1_000_000_000_000L;
    public static final int MAX_RESULT_SLOT = 64;

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public SccVanillaFurnaceLedger() { }

    /** Returns the ledger for the dimension that owns the furnace, or null off-server. */
    public static SccVanillaFurnaceLedger get(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    /** Read-only lookup for paths polled every five ticks; never creates SavedData. */
    public static SccVanillaFurnaceLedger peek(Level level) {
        if (!(level instanceof ServerLevel server) || server.getDataStorage() == null) return null;
        return server.getDataStorage().get(FACTORY, DATA_ID);
    }

    /** Test/inspection helper that decodes a previously saved ledger tag. */
    public static SccVanillaFurnaceLedger fromNbt(CompoundTag tag) {
        SccVanillaFurnaceLedger ledger = new SccVanillaFurnaceLedger();
        ledger.loadInternal(tag);
        return ledger;
    }

    public synchronized Entry byOperationId(String operationId) {
        return operationId == null ? null : entries.get(operationId);
    }

    /** Creates a write-ahead intent; an existing ID is accepted only with an identical digest. */
    public synchronized boolean begin(String operationId, String digest, String machineKey,
                                      String productKey, long productAmount,
                                      int baselineResult, long deadline) {
        if (!validToken(operationId) || digest == null || !digest.matches("[0-9a-f]{64}")
                || !validText(machineKey) || !validText(productKey)
                || productAmount < 1L || productAmount > MAX_AMOUNT
                || baselineResult < 0 || baselineResult > MAX_RESULT_SLOT
                || deadline < 0L) return false;
        Entry existing = entries.get(operationId);
        if (existing != null) {
            return existing.digest().equals(digest) && existing.machineKey().equals(machineKey);
        }
        if (entries.size() >= MAX_ENTRIES) pruneTerminal();
        if (entries.size() >= MAX_ENTRIES) return false;
        entries.put(operationId, new Entry(operationId, digest, machineKey, productKey,
                productAmount, baselineResult, deadline, false, Phase.PREPARING, ""));
        setDirty();
        return true;
    }

    public synchronized boolean markEscrowConsumed(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() != Phase.PREPARING || current.escrowConsumed()) return false;
        entries.put(operationId, current.with(current.phase(), true, current.reason()));
        setDirty();
        return true;
    }

    public synchronized boolean markAcknowledged(String operationId) {
        Entry current = entries.get(operationId);
        if (current == null) return false;
        if (current.phase() == Phase.ACKNOWLEDGED) return true;
        if (current.phase() != Phase.PREPARING) return false;
        entries.put(operationId, current.with(Phase.ACKNOWLEDGED, current.escrowConsumed(), ""));
        setDirty();
        return true;
    }

    public synchronized boolean markFailed(String operationId, String reason) {
        Entry current = entries.get(operationId);
        if (current == null || current.phase() == Phase.ACKNOWLEDGED
                || current.phase() == Phase.FAILED) return false;
        entries.put(operationId, current.with(Phase.FAILED, current.escrowConsumed(),
                safeText(reason)));
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        synchronized (this) {
            for (Entry entry : entries.values()) list.add(entry.write());
        }
        tag.put(DATA_ID, list);
        return tag;
    }

    private static SccVanillaFurnaceLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        SccVanillaFurnaceLedger ledger = new SccVanillaFurnaceLedger();
        ledger.loadInternal(tag);
        return ledger;
    }

    private void loadInternal(CompoundTag tag) {
        entries.clear();
        if (tag == null || !tag.contains(DATA_ID)) return;
        ListTag list = tag.getList(DATA_ID, 10);
        if (list.size() > MAX_ENTRIES) return;
        for (int i = 0; i < list.size(); i++) {
            Entry decoded = Entry.read(list.getCompound(i));
            if (decoded == null || entries.containsKey(decoded.operationId())) {
                entries.clear();
                return;
            }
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

    public record Entry(String operationId, String digest, String machineKey,
                        String productKey, long productAmount, int baselineResult,
                        long deadline, boolean escrowConsumed, Phase phase, String reason) {
        public Entry {
            if (!validToken(operationId) || digest == null || !digest.matches("[0-9a-f]{64}")
                    || !validText(machineKey) || !validText(productKey)
                    || productAmount < 1L || productAmount > MAX_AMOUNT
                    || baselineResult < 0 || baselineResult > MAX_RESULT_SLOT
                    || deadline < 0L || phase == null) {
                throw new IllegalArgumentException("Invalid furnace ledger entry");
            }
            reason = safeText(reason);
        }

        private Entry with(Phase newPhase, boolean consumed, String newReason) {
            return new Entry(operationId, digest, machineKey, productKey, productAmount,
                    baselineResult, deadline, consumed, newPhase, newReason);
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
                        tag.getLong("amount"), tag.getInt("baseline"),
                        tag.getLong("deadline"), tag.getBoolean("escrow"),
                        phase, tag.getString("reason"));
            } catch (RuntimeException invalid) {
                return null;
            }
        }
    }

    /** Snapshot helper used by tests and diagnostics without exposing mutable state. */
    public synchronized List<Entry> entries() {
        return List.copyOf(new ArrayList<>(entries.values()));
    }
}
