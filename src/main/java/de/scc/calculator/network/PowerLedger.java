package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.platform.storage.SccTransactions;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.nbt.CompoundTag;
import team.reborn.energy.api.EnergyStorage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Per-network power ledger of the Calculator Controller.
 *
 * <p>Ported from SCC 1.6.5 {@code PowerLedger}. It keeps the instantaneous
 * fed/drawn counters, a 96-sample history, the shedding order and the
 * hysteresis that prevents a group from bouncing on and off. The only changes
 * are the source of the default order ({@link ControllerRegistry} because
 * {@code SccPowerGrid} is not part of this slice) and the NBT text helper
 * ({@link ControllerRegistry#putText} instead of {@code SccNbt}).</p>
 */
public final class PowerLedger {
    public static final int HISTORY = 96;
    public static final int SAMPLE_TICKS = 250;
    private static final long LOW_TICKS = 1200L;
    private static final long RESTORE_TICKS = 6000L;
    private static final int SHED_WAIT = 5;
    private static final int RESTORE_WAIT = 10;
    private static final long BOUNCE_SECONDS = 120L;
    private static final long HOLD_FIRST = 30L;
    private static final long HOLD_MAX = 600L;

    private final Map<String, Long> fedNow = new HashMap<>();
    private final Map<String, Long> drawnNow = new HashMap<>();
    private Map<String, Long> fedRate = new LinkedHashMap<>();
    private Map<String, Long> drawnRate = new LinkedHashMap<>();
    private long storedBefore = -1L;
    private final long[] histGen = new long[HISTORY];
    private final long[] histUse = new long[HISTORY];
    private final int[] histFill = new int[HISTORY];
    private int histAt;
    private int histCount;
    private long sumGen;
    private long sumUse;
    private long sumFill;
    private int sumN;
    private long sampleStart = -1L;
    private boolean enabled = true;
    private final List<String> order = new ArrayList<>(ControllerRegistry.defaultPowerOrder());
    private final LinkedHashSet<String> shed = new LinkedHashSet<>();
    private int shedWait;
    private int restoreWait;
    private final Map<String, Long> shedDraw = new HashMap<>();
    private long seconds;
    private String lastOn;
    private long lastOnAt;
    private final Map<String, Long> holdUntil = new HashMap<>();
    private final Map<String, Integer> bounces = new HashMap<>();

    void fed(String source, long amount) {
        fedNow.merge(source, amount, Long::sum);
    }

    void drew(String group, long amount) {
        drawnNow.merge(group, amount, Long::sum);
    }

    public Map<String, Long> fedRate() {
        return fedRate;
    }

    public Map<String, Long> drawnRate() {
        return drawnRate;
    }

    public boolean enabled() {
        return enabled;
    }

    public List<String> order() {
        return order;
    }

    public Set<String> shed() {
        return shed;
    }

    public boolean isShed(String group) {
        return shed.contains(group);
    }

    public void setEnabled(boolean value) {
        enabled = value;
        if (!value) shed.clear();
    }

    public boolean move(String group, int delta) {
        int from = order.indexOf(group);
        int to = from + delta;
        if (from < 0 || to < 0 || to >= order.size()) return false;
        order.add(to, order.remove(from));
        return true;
    }

    public void resetOrder() {
        order.clear();
        order.addAll(ControllerRegistry.defaultPowerOrder());
    }

    // ---- Network energy aggregate -------------------------------------------
    // SccNetworkView.energyTransferStorage() is the machine-facing sandbox
    // supply (always full, never consumed), so the controller bills against the
    // real energy stores behind it.

    static List<EnergyStorage> energyParts(SccNetworkView view) {
        List<EnergyStorage> parts = new ArrayList<>();
        if (view == null) return parts;
        for (SccStorageBlockEntity storage : view.storages()) {
            EnergyStorage part = storage.energyTransferStorage();
            if (part != null) parts.add(part);
        }
        for (SccStorageConnectorBlockEntity connector : view.connectors()) {
            if (connector.hasEnergyEndpoint()) parts.add(connector.energyTransferStorage());
        }
        return parts;
    }

    static long networkStored(SccNetworkView view) {
        long total = 0L;
        for (EnergyStorage part : energyParts(view)) total = saturatedAdd(total, part.getAmount());
        return total;
    }

    static long networkCapacity(SccNetworkView view) {
        long total = 0L;
        for (EnergyStorage part : energyParts(view)) total = saturatedAdd(total, part.getCapacity());
        return total;
    }

    static long draw(SccNetworkView view, long amount, boolean simulate) {
        if (amount <= 0L) return 0L;
        long moved = 0L;
        try (Transaction transaction = SccTransactions.open()) {
            for (EnergyStorage part : energyParts(view)) {
                if (moved >= amount) break;
                moved += part.extract(amount - moved, transaction);
            }
            if (!simulate && moved > 0L) transaction.commit();
        }
        return moved;
    }

    static long insert(SccNetworkView view, long amount, boolean simulate) {
        if (amount <= 0L) return 0L;
        long moved = 0L;
        try (Transaction transaction = SccTransactions.open()) {
            for (EnergyStorage part : energyParts(view)) {
                if (moved >= amount) break;
                moved += part.insert(amount - moved, transaction);
            }
            if (!simulate && moved > 0L) transaction.commit();
        }
        return moved;
    }

    private static long saturatedAdd(long left, long right) {
        return right > 0L && left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    /**
     * Closes one second. {@code baseCostsUnpaid} is true when the network could
     * not pay the base (non-sheddable) cost; {@code powered} is false while the
     * power system is disabled.
     */
    void second(Map<String, Long> groupCost, long drawnThisTick, long stored, long capacity,
                boolean baseCostsUnpaid, long gameTime, boolean powered) {
        long fed = 0L;
        for (long amount : fedNow.values()) fed += amount;
        long drawn = 0L;
        for (long amount : drawnNow.values()) drawn += amount;

        boolean capacityUsable = capacity > 0L && capacity < Long.MAX_VALUE / 4L && stored < Long.MAX_VALUE / 4L;
        boolean storedUsable = capacity > 0L && stored >= 0L && stored < Long.MAX_VALUE / 4L;
        if (storedUsable && storedBefore >= 0L) {
            // Reconstruct energy that entered outside a tracked source (e.g. a
            // cable pushing straight into the controller buffer).
            long unaccounted = stored - storedBefore + drawnThisTick + drawn - fed;
            if (unaccounted > 0L) fedNow.merge("other", unaccounted, Long::sum);
        }
        storedBefore = storedUsable ? stored : -1L;

        LinkedHashMap<String, Long> fedRates = new LinkedHashMap<>();
        fedNow.forEach((source, amount) -> {
            if (amount > 0L) fedRates.put(source, amount * 5L);
        });
        LinkedHashMap<String, Long> drawnRates = new LinkedHashMap<>();
        drawnNow.forEach((group, amount) -> {
            if (amount > 0L) drawnRates.put(group, amount * 5L);
        });
        fedRate = fedRates;
        drawnRate = drawnRates;
        fedNow.clear();
        drawnNow.clear();

        long generation = 0L;
        for (long amount : fedRates.values()) generation += amount;

        long consumption = 0L;
        for (Map.Entry<String, Long> entry : groupCost.entrySet()) {
            if (!shed.contains(entry.getKey())) consumption += entry.getValue();
        }
        for (long amount : drawnRates.values()) consumption += amount;

        int fill = capacity <= 0L ? 0
                : !capacityUsable ? (stored > 0L ? 1000 : 0)
                : (int) Math.min(1000L, 1000.0 * stored / capacity);
        sample(gameTime, generation, consumption, fill);

        if (powered && enabled) {
            decide(groupCost, drawnRates, fill, stored, generation, consumption, baseCostsUnpaid);
        } else {
            shed.clear();
        }
    }

    /** Seconds the stored energy lasts at the current net drain. */
    private static long lasts(long stored, long generation, long consumption) {
        long netDrain = consumption - generation;
        if (netDrain <= 0L) return Long.MAX_VALUE;
        if (stored >= 46_116_860_184_273_879L) return Long.MAX_VALUE;
        return Math.max(0L, stored) * 100L / netDrain;
    }

    private void decide(Map<String, Long> groupCost, Map<String, Long> drawnRates, int fill,
                        long stored, long generation, long consumption, boolean baseCostsUnpaid) {
        seconds++;
        if (shedWait > 0) shedWait--;

        if (lastOn != null && seconds - lastOnAt > BOUNCE_SECONDS) {
            bounces.remove(lastOn);
            lastOn = null;
        }

        boolean shortage = baseCostsUnpaid || (fill < 900 && lasts(stored, generation, consumption) < LOW_TICKS);
        if (shortage) {
            restoreWait = RESTORE_WAIT;
            if (shedWait > 0 && !baseCostsUnpaid) return;

            long lastDraw = lastOn == null ? 0L
                    : groupCost.getOrDefault(lastOn, 0L) + drawnRates.getOrDefault(lastOn, 0L);
            if (lastOn != null && !shed.contains(lastOn) && lastDraw > 0L
                    && consumption - generation <= lastDraw) {
                String bounced = lastOn;
                int count = bounces.merge(bounced, 1, Integer::sum);
                long hold = Math.min(HOLD_MAX, HOLD_FIRST << Math.min(5, count - 1));
                holdUntil.put(bounced, seconds + hold);
                lastOn = null;
                switchOff(bounced, lastDraw, stored, baseCostsUnpaid,
                        " (the shortage came right after it was switched back on - kept off for " + hold + " s)");
                return;
            }
            for (String group : order) {
                if (shed.contains(group)) continue;
                long draw = groupCost.getOrDefault(group, 0L) + drawnRates.getOrDefault(group, 0L);
                if (draw > 0L) {
                    switchOff(group, draw, stored, baseCostsUnpaid, "");
                    return;
                }
            }
        } else if (!shed.isEmpty()) {
            List<String> reversed = new ArrayList<>(shed);
            Collections.reverse(reversed);
            String candidate = null;
            for (String group : reversed) {
                if (holdUntil.getOrDefault(group, 0L) > seconds) continue;
                long draw = Math.max(groupCost.getOrDefault(group, 0L), shedDraw.getOrDefault(group, 0L));
                if (fill >= 900 || lasts(stored, generation, consumption + draw) >= RESTORE_TICKS) {
                    candidate = group;
                    break;
                }
            }
            if (candidate == null) {
                restoreWait = RESTORE_WAIT;
            } else if (--restoreWait <= 0) {
                restoreWait = RESTORE_WAIT;
                shed.remove(candidate);
                shedDraw.remove(candidate);
                lastOn = candidate;
                lastOnAt = seconds;
                SccLog.info("power", "enough power again - switched on: " + candidate);
            }
        }
    }

    private void switchOff(String group, long draw, long stored, boolean baseCostsUnpaid, String suffix) {
        shed.add(group);
        shedDraw.put(group, draw);
        shedWait = SHED_WAIT;
        SccLog.info("power", "shortage (" + stored + " FE stored"
                + (baseCostsUnpaid ? ", base costs unpaid" : "") + ") - switched off: " + group + suffix);
    }

    private void sample(long gameTime, long generation, long consumption, int fill) {
        if (sampleStart < 0L || gameTime < sampleStart) sampleStart = gameTime;
        sumGen += generation;
        sumUse += consumption;
        sumFill += fill;
        sumN++;
        if (gameTime - sampleStart >= SAMPLE_TICKS) {
            histGen[histAt] = sumGen / Math.max(1, sumN);
            histUse[histAt] = sumUse / Math.max(1, sumN);
            histFill[histAt] = (int) (sumFill / Math.max(1, sumN));
            histAt = (histAt + 1) % HISTORY;
            histCount = Math.min(HISTORY, histCount + 1);
            sumGen = sumUse = sumFill = 0L;
            sumN = 0;
            sampleStart = gameTime;
        }
    }

    /** Writes the client-facing view used by the controller screen. */
    void writeView(CompoundTag tag, Map<String, Long> groupCost, Map<String, Integer> groupCount) {
        StringBuilder sources = new StringBuilder();
        fedRate.forEach((source, amount) -> sources.append(source).append('=').append(amount).append(';'));
        ControllerRegistry.putText(tag, "pw_src", sources.toString());

        StringBuilder use = new StringBuilder();
        LinkedHashSet<String> groups = new LinkedHashSet<>(groupCost.keySet());
        groups.addAll(drawnRate.keySet());
        for (String group : groups) {
            use.append(group)
                    .append('=')
                    .append(groupCost.getOrDefault(group, 0L))
                    .append(',')
                    .append(drawnRate.getOrDefault(group, 0L))
                    .append(',')
                    .append(groupCount.getOrDefault(group, 0))
                    .append(';');
        }
        ControllerRegistry.putText(tag, "pw_use", use.toString());
        tag.putString("pw_order", String.join(",", order));
        tag.putString("pw_shed", String.join(",", shed));
        tag.putBoolean("pw_on", enabled);

        long[] generation = new long[histCount];
        long[] consumption = new long[histCount];
        int[] fill = new int[histCount];
        int start = (histAt - histCount + HISTORY) % HISTORY;
        for (int index = 0; index < histCount; index++) {
            int at = (start + index) % HISTORY;
            generation[index] = histGen[at];
            consumption[index] = histUse[at];
            fill[index] = histFill[at];
        }
        tag.putLongArray("pw_hg", generation);
        tag.putLongArray("pw_hu", consumption);
        tag.putIntArray("pw_hf", fill);
    }

    String signature() {
        return fedRate + "|" + drawnRate + "|" + order + "|" + shed + "|" + enabled + "|"
                + histAt + "/" + histCount;
    }

    void save(CompoundTag tag) {
        CompoundTag book = new CompoundTag();
        book.putBoolean("on", enabled);
        book.putString("order", String.join(",", order));
        book.putString("shed", String.join(",", shed));
        book.putLongArray("hg", histGen.clone());
        book.putLongArray("hu", histUse.clone());
        book.putIntArray("hf", histFill.clone());
        book.putInt("hat", histAt);
        book.putInt("hn", histCount);
        tag.put("powerbook", book);
    }

    void load(CompoundTag tag) {
        if (!tag.contains("powerbook")) return;
        CompoundTag book = tag.getCompound("powerbook");
        enabled = !book.contains("on") || book.getBoolean("on");

        Set<String> known = new HashSet<>(ControllerRegistry.defaultPowerOrder());
        List<String> restored = new ArrayList<>();
        for (String group : book.getString("order").split(",")) {
            if (known.contains(group) && !restored.contains(group)) restored.add(group);
        }
        for (String group : ControllerRegistry.defaultPowerOrder()) {
            if (!restored.contains(group)) restored.add(group);
        }
        order.clear();
        order.addAll(restored);
        shed.clear();
        for (String group : book.getString("shed").split(",")) {
            if (known.contains(group)) shed.add(group);
        }

        long[] generation = book.getLongArray("hg");
        long[] consumption = book.getLongArray("hu");
        int[] fill = book.getIntArray("hf");
        for (int index = 0; index < HISTORY; index++) {
            histGen[index] = index < generation.length ? generation[index] : 0L;
            histUse[index] = index < consumption.length ? consumption[index] : 0L;
            histFill[index] = index < fill.length ? fill[index] : 0;
        }
        histAt = Math.floorMod(book.getInt("hat"), HISTORY);
        histCount = Math.max(0, Math.min(HISTORY, book.getInt("hn")));
    }

    /** Immutable client view decoded from the block update tag. */
    public record View(
            Map<String, Long> sources,
            Map<String, long[]> groups,
            List<String> order,
            Set<String> shed,
            boolean enabled,
            long[] histGen,
            long[] histUse,
            int[] histFill) {
        public static final View EMPTY = new View(Map.of(), Map.of(), List.of(), Set.of(),
                true, new long[0], new long[0], new int[0]);

        public static View read(CompoundTag tag) {
            if (!tag.contains("pw_use")) return EMPTY;
            LinkedHashMap<String, Long> sources = new LinkedHashMap<>();
            for (String part : ControllerRegistry.getText(tag, "pw_src").split(";")) {
                int separator = part.indexOf('=');
                if (separator <= 0) continue;
                try {
                    sources.put(part.substring(0, separator), Long.parseLong(part.substring(separator + 1)));
                } catch (NumberFormatException ignored) {
                    // A truncated tag only loses the malformed entry.
                }
            }

            LinkedHashMap<String, long[]> groups = new LinkedHashMap<>();
            for (String part : ControllerRegistry.getText(tag, "pw_use").split(";")) {
                int separator = part.indexOf('=');
                if (separator <= 0) continue;
                String[] values = part.substring(separator + 1).split(",");
                if (values.length < 3) continue;
                try {
                    groups.put(part.substring(0, separator), new long[]{
                            Long.parseLong(values[0]), Long.parseLong(values[1]), Long.parseLong(values[2])});
                } catch (NumberFormatException ignored) {
                    // Same policy as the original: skip one broken row.
                }
            }

            List<String> order = new ArrayList<>();
            for (String group : tag.getString("pw_order").split(",")) {
                if (!group.isBlank()) order.add(group);
            }

            LinkedHashSet<String> shed = new LinkedHashSet<>();
            for (String group : tag.getString("pw_shed").split(",")) {
                if (!group.isBlank()) shed.add(group);
            }

            return new View(sources, groups, order, shed,
                    !tag.contains("pw_on") || tag.getBoolean("pw_on"),
                    tag.getLongArray("pw_hg"), tag.getLongArray("pw_hu"), tag.getIntArray("pw_hf"));
        }

        public long generation() {
            long total = 0L;
            for (long amount : sources.values()) total += amount;
            return total;
        }

        public long consumption() {
            long total = 0L;
            for (Map.Entry<String, long[]> entry : groups.entrySet()) {
                if (!shed.contains(entry.getKey())) total += entry.getValue()[0];
                total += entry.getValue()[1];
            }
            return total;
        }
    }
}
