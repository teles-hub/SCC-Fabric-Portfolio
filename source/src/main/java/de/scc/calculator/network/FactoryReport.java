package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;

/**
 * Aggregates the factory log into the observatory summary and report payloads.
 *
 * <p>Line-for-line port of SCC 1.7.1 {@code FactoryReport}. The 1.7.1
 * {@code NetworkView} is {@link SccNetworkView} here. That view is single-level
 * and exposes node positions instead of {@code NetworkView.Site}, so
 * {@code sites()} becomes {@link SccNetworkView#nodes()} and the level check
 * compares against {@link SccNetworkView#level()}. {@code NetworkView.controllers()}
 * is {@link ControllerRegistry#controllers}.</p>
 *
 * <p>{@code FactoryLog} is not a class in this port: the 1.7.1 fidelity ledger
 * maps it to the no-op
 * {@link ControllerRegistry.ControllerHooks#tickFactoryLog} hook, so the record
 * model it exposed lives in {@link FactoryReportLog} and reports read it
 * through {@link FactoryReportLog#netOf}. Until a factory-log implementation
 * installs a source, that lookup is null and the payloads describe an
 * unsampled network, exactly like the original's empty SavedData.</p>
 *
 * <p>{@code ObservatoryBlockEntity} and {@code StarForgeBlockEntity} are not
 * ported (the star/observatory subsystem is out of scope), so {@link #typeOf}
 * has no branch for them; {@link #T_OBSERVATORY} is kept so the map payload
 * stays compatible with the original type ids. {@code CableBusBlockEntity.parts()}
 * returns plain {@link BlockEntity}s here, so the hosted-machine check tests
 * their types directly.</p>
 */
public final class FactoryReport {
    public static final int WIN_HOUR = 0;
    public static final int WIN_DAY = 1;
    public static final int WIN_MONTH = 2;
    static final int BUSY = 850;
    static final int MIN_JOB_TICKS = 600;
    public static final char ITEM = '\u0001';
    public static final char BLOCK = '\u0002';
    public static final byte T_CABLE = 0;
    public static final byte T_STORAGE = 1;
    public static final byte T_CONTROLLER = 2;
    public static final byte T_TERMINAL = 3;
    public static final byte T_MACHINE = 4;
    public static final byte T_OTHER = 5;
    public static final byte T_OBSERVATORY = 6;
    static final int MAP_MAX = 6000;

    private FactoryReport() {
    }

    private static int ring(int window) {
        return Math.max(0, Math.min(2, window));
    }

    private static int slots(int window) {
        return window == 1 ? 24 : FactoryReportLog.SLOTS[ring(window)];
    }

    private static int[] slotIndex(FactoryReportLog.Net net, int window) {
        int ring = ring(window);
        int count = slots(window);
        int ringLength = FactoryReportLog.SLOTS[ring];
        long cursor = net.slot[ring];
        int[] indexes = new int[count];
        for (int index = 0; index < count; index++) {
            indexes[index] = (int) Math.floorMod(cursor - (count - 1 - index), (long) ringLength);
        }
        return indexes;
    }

    private static long[] sumMachine(FactoryReportLog.Machine machine, int window, int[] indexes) {
        int ring = ring(window);
        long[] sum = new long[10];
        for (int index : indexes) {
            int base = index * 10;
            for (int value = 0; value < 10; value++) {
                sum[value] += machine.rings[ring][base + value];
            }
        }
        return sum;
    }

    private static long[] sumNet(FactoryReportLog.Net net, int window, int[] indexes) {
        int ring = ring(window);
        long[] sum = new long[21];
        for (int index : indexes) {
            int base = index * 21;
            for (int value = 0; value < 21; value++) {
                // Job peak (N_JOB_MAX) is a maximum over slots, everything else accumulates.
                if (value == 4) {
                    sum[value] = Math.max(sum[value], net.net[ring][base + value]);
                } else {
                    sum[value] += net.net[ring][base + value];
                }
            }
        }
        return sum;
    }

    private static long[] sumItem(int[][] item, int window, int[] indexes) {
        int ring = ring(window);
        long[] sum = new long[3];
        for (int index : indexes) {
            int base = index * 3;
            for (int value = 0; value < 3; value++) {
                sum[value] += item[ring][base + value];
            }
        }
        return sum;
    }

    private static long states(long[] sum) {
        return sum[0] + sum[1] + sum[2] + sum[3];
    }

    private static int permille(long value, long total) {
        return total <= 0L ? 0 : (int) Math.min(1000L, Math.round(value * 1000.0 / total));
    }

    public static CompoundTag summary(@Nullable SccNetworkView view) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("on", -1);
        if (view == null || view.level() == null) {
            return tag;
        }
        FactoryReportLog.Net net = FactoryReportLog.netOf(view);
        tag.putInt("on", view.online() ? 1 : 0);
        if (net == null || net.slot[0] == Long.MIN_VALUE) {
            tag.putInt("m", 0);
            return tag;
        }
        int[] indexes = slotIndex(net, 0);
        Map<String, Group> groups = groups(net, 0, indexes);
        long working = 0L;
        long total = 0L;
        int busy = 0;
        for (FactoryReportLog.Ref ref : net.refs) {
            long[] machine = sumMachine(ref.machine(), 0, indexes);
            working += machine[0];
            total += states(machine);
            if (ref.machine().liveState == 2) {
                busy++;
            }
        }
        tag.putInt("m", net.refs.size());
        tag.putInt("u", permille(working, total));
        Group hottest = null;
        for (Group group : groups.values()) {
            if (group.count != 0 && states(group.sum) >= 200L
                    && (hottest == null || group.util() > hottest.util())) {
                hottest = group;
            }
        }
        if (hottest != null) {
            tag.putString("tg", hottest.icon.isEmpty() ? hottest.id : hottest.icon);
            tag.putInt("tu", hottest.util());
        }
        tag.putInt("w", busy);
        long[] netSum = sumNet(net, 0, indexes);
        long ticks = Math.max(1L, netSum[0]);
        tag.putLong("j", Math.round(netSum[2] * 72000.0 / Math.max(ticks, 1200L)));
        tag.putLong("fi", netSum[5] * 100L / ticks);
        tag.putLong("fo", netSum[6] * 100L / ticks);
        tag.put("h", new IntArrayTag(utilSeries(net, 0, indexes)));
        tag.putInt("s", suggestions(net, 0, indexes, groups).size());
        return tag;
    }

    public static CompoundTag report(@Nullable SccNetworkView view, int window, Level level) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("win", window);
        if (view == null || view.level() == null) {
            tag.putInt("ok", -1);
            return tag;
        }
        tag.putInt("online", view.online() ? 1 : 0);
        tag.putInt("nodes", view.nodeCount());
        FactoryReportLog.Net net = FactoryReportLog.netOf(view);
        if (net == null || net.slot[0] == Long.MIN_VALUE) {
            tag.putInt("ok", ControllerRegistry.controllers(view).isEmpty() ? -2 : 0);
            tag.put("map", map(view, null, level));
            return tag;
        }
        tag.putInt("ok", 1);
        int[] indexes = slotIndex(net, window);
        tag.putLong("slotTicks", FactoryReportLog.slotTicks(ring(window)));
        long[] netSum = sumNet(net, window, indexes);
        long ticks = Math.max(1L, netSum[0]);
        tag.putLong("covered", netSum[0]);
        tag.putLong("since", net.firstSeen);
        tag.putLong("now", view.level().getGameTime());
        Map<String, Group> groups = groups(net, window, indexes);
        ListTag machines = new ListTag();
        long[] totals = new long[10];
        List<MachineRow> rows = new ArrayList<>();
        for (FactoryReportLog.Ref ref : net.refs) {
            long[] sum = sumMachine(ref.machine(), window, indexes);
            for (int value = 0; value < 10; value++) {
                totals[value] += sum[value];
            }
            rows.add(new MachineRow(ref.machine(), sum));
        }
        rows.sort(Comparator.comparingLong(
                row -> -row.sum()[0] * 1000L / Math.max(1L, states(row.sum()))));
        for (MachineRow row : rows) {
            if (machines.size() >= 512) {
                break;
            }
            FactoryReportLog.Machine machine = row.machine();
            CompoundTag machineTag = new CompoundTag();
            machineTag.putString("k", machine.key);
            machineTag.putString("g", machine.group);
            machineTag.putString("i", machine.icon);
            if (!machine.label.isEmpty()) {
                machineTag.putString("l", machine.label);
            }
            machineTag.putByte("t", machine.kind);
            machineTag.putLong("p", machine.pos.asLong());
            machineTag.put("s", new LongArrayTag(row.sum()));
            machineTag.putString("lk", machine.liveKey);
            machineTag.putInt("ls", machine.liveState);
            if (!machine.liveItem.isEmpty()) {
                machineTag.putString("li", machine.liveItem);
            }
            machines.add(machineTag);
        }
        tag.put("m", machines);
        tag.putInt("util", permille(totals[0], states(totals)));
        tag.put("tot", new LongArrayTag(totals));
        ListTag groupList = new ListTag();
        ArrayList<Group> sortedGroups = new ArrayList<>(groups.values());
        sortedGroups.removeIf(group -> group.count == 0);
        sortedGroups.sort(Comparator.comparingInt(group -> -group.util()));
        for (Group group : sortedGroups) {
            CompoundTag groupTag = new CompoundTag();
            groupTag.putString("g", group.id);
            groupTag.putString("i", group.icon);
            groupTag.putInt("n", group.count);
            groupTag.put("s", new LongArrayTag(group.sum));
            groupTag.putLong("behind", group.behind);
            groupTag.putLong("at", group.at);
            groupList.add(groupTag);
        }
        tag.put("g", groupList);
        tag.putLong("jobs", netSum[2]);
        tag.putLong("lead", netSum[2] == 0L ? 0L : netSum[3] / netSum[2]);
        tag.putLong("leadMax", netSum[4]);
        tag.putLong("active10", netSum[7] * 10L / ticks);
        tag.putLong("offline", netSum[1]);
        ListTag blockers = new ListTag();
        long jobTicks = 0L;
        for (int index = 0; index < FactoryReportLog.BLOCKERS.length; index++) {
            jobTicks += netSum[9 + index];
        }
        ArrayList<Blocker> blockerRows = new ArrayList<>();
        for (int index = 0; index < FactoryReportLog.BLOCKERS.length; index++) {
            blockerRows.add(new Blocker(index, netSum[9 + index]));
        }
        blockerRows.sort(Comparator.comparingLong(row -> -row.ticks()));
        for (Blocker row : blockerRows) {
            if (row.ticks() > 0L) {
                CompoundTag blockerTag = new CompoundTag();
                blockerTag.putString("k", FactoryReportLog.BLOCKERS[row.index()]);
                blockerTag.putLong("t", row.ticks());
                blockers.add(blockerTag);
            }
        }
        tag.put("blk", blockers);
        tag.putLong("jobTicks", jobTicks);
        tag.putLong("feIn", netSum[5] * 100L / ticks);
        tag.putLong("feOut", netSum[6] * 100L / ticks);
        tag.putLong("fill", netSum[8] / ticks);
        ListTag groupFeList = new ListTag();
        ArrayList<GroupFe> groupFeRows = new ArrayList<>();
        int ring = ring(window);
        for (Entry<String, long[][]> entry : net.groupFe.entrySet()) {
            long sum = 0L;
            for (int index : indexes) {
                sum += entry.getValue()[ring][index];
            }
            if (sum > 0L) {
                groupFeRows.add(new GroupFe(entry.getKey(), sum));
            }
        }
        groupFeRows.sort(Comparator.comparingLong(row -> -row.fe()));
        for (GroupFe row : groupFeRows) {
            CompoundTag feTag = new CompoundTag();
            feTag.putString("g", row.group());
            feTag.putLong("fe", row.fe() * 100L / ticks);
            groupFeList.add(feTag);
        }
        tag.put("fg", groupFeList);
        tag.put("hu", new IntArrayTag(utilSeries(net, window, indexes)));
        int[] hj = new int[indexes.length];
        int[] hi = new int[indexes.length];
        int[] ho = new int[indexes.length];
        int[] hb = new int[indexes.length];
        int[] hf = new int[indexes.length];
        int[] hl = new int[indexes.length];
        for (int index = 0; index < indexes.length; index++) {
            int base = indexes[index] * 21;
            long[] ringNet = net.net[ring];
            long covered = ringNet[base];
            hj[index] = (int) Math.min(Integer.MAX_VALUE, ringNet[base + 2]);
            hi[index] = covered <= 0L ? -1 : (int) Math.min(Integer.MAX_VALUE, ringNet[base + 5] / covered);
            ho[index] = covered <= 0L ? -1 : (int) Math.min(Integer.MAX_VALUE, ringNet[base + 6] / covered);
            hf[index] = covered <= 0L ? -1 : (int) (ringNet[base + 8] / covered);
            long jobs = ringNet[base + 2];
            hl[index] = jobs <= 0L ? -1 : (int) Math.min(Integer.MAX_VALUE, ringNet[base + 3] / jobs / 20L);
            long working = 0L;
            long total = 0L;
            for (FactoryReportLog.Ref ref : net.refs) {
                int machineBase = indexes[index] * 10;
                int[] machineRings = ref.machine().rings[ring];
                working += machineRings[machineBase + 2];
                total += (long) machineRings[machineBase] + machineRings[machineBase + 1]
                        + machineRings[machineBase + 2] + machineRings[machineBase + 3];
            }
            hb[index] = total <= 0L ? -1 : permille(working, total);
        }
        tag.put("hj", new IntArrayTag(hj));
        tag.put("hi", new IntArrayTag(hi));
        tag.put("ho", new IntArrayTag(ho));
        tag.put("hb", new IntArrayTag(hb));
        tag.put("hf", new IntArrayTag(hf));
        tag.put("hl", new IntArrayTag(hl));
        ListTag suggestionList = new ListTag();
        for (CompoundTag suggestion : suggestions(net, window, indexes, groups)) {
            suggestionList.add(suggestion);
        }
        tag.put("sg", suggestionList);
        tag.put("map", map(view, net, level));
        return tag;
    }

    private static int[] utilSeries(FactoryReportLog.Net net, int window, int[] indexes) {
        int ring = ring(window);
        int[] series = new int[indexes.length];
        for (int index = 0; index < indexes.length; index++) {
            long working = 0L;
            long total = 0L;
            for (FactoryReportLog.Ref ref : net.refs) {
                int base = indexes[index] * 10;
                int[] machineRings = ref.machine().rings[ring];
                working += machineRings[base];
                total += (long) machineRings[base] + machineRings[base + 1]
                        + machineRings[base + 2] + machineRings[base + 3];
            }
            series[index] = total <= 0L ? -1 : permille(working, total);
        }
        return series;
    }

    private static Map<String, Group> groups(FactoryReportLog.Net net, int window, int[] indexes) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (FactoryReportLog.Ref ref : net.refs) {
            FactoryReportLog.Machine machine = ref.machine();
            Group group = groups.computeIfAbsent(machine.group, Group::new);
            if (group.icon.isEmpty()) {
                group.icon = machine.icon;
            }
            group.count++;
            long[] sum = sumMachine(machine, window, indexes);
            for (int value = 0; value < 10; value++) {
                group.sum[value] = group.sum[value] + sum[value];
            }
        }
        for (FactoryReportLog.ItemStat stat : net.items.values()) {
            for (Entry<String, int[][]> entry : stat.byGroup.entrySet()) {
                if (entry.getKey().isEmpty()) {
                    continue;
                }
                Group group = groups.get(entry.getKey());
                if (group != null) {
                    long[] sum = sumItem(entry.getValue(), window, indexes);
                    group.behind = group.behind + sum[2];
                    group.at = group.at + sum[0];
                }
            }
        }
        return groups;
    }

    static List<CompoundTag> suggestions(FactoryReportLog.Net net, int window, int[] indexes,
                                        Map<String, Group> groups) {
        List<CompoundTag> suggestions = new ArrayList<>();
        long[] netSum = sumNet(net, window, indexes);
        Map<String, CompoundTag> best = new HashMap<>();
        for (FactoryReportLog.ItemStat stat : net.items.values()) {
            int[][] all = stat.byGroup.get("");
            if (all == null) {
                continue;
            }
            long at = sumItem(all, window, indexes)[0];
            if (at < 600L) {
                continue;
            }
            for (Entry<String, int[][]> entry : stat.byGroup.entrySet()) {
                if (entry.getKey().isEmpty()) {
                    continue;
                }
                Group group = groups.get(entry.getKey());
                if (group == null || group.count == 0) {
                    continue;
                }
                long[] sum = sumItem(entry.getValue(), window, indexes);
                long here = sum[0];
                if (here <= 0L) {
                    continue;
                }
                double share = Math.min(1.0, (double) here / at);
                double parallel = Math.min(1.0, (double) sum[1] / here);
                double behind = Math.min(1.0, (double) sum[2] / here);
                int util = group.util();
                if (util < 600 && behind < 0.2) {
                    continue;
                }
                double gain = share * parallel / (group.count + 1);
                if (gain < 0.08) {
                    continue;
                }
                int score = (int) Math.round(gain * 1000.0);
                CompoundTag existing = best.get(group.id);
                if (existing != null && existing.getInt("gain") >= score) {
                    continue;
                }
                CompoundTag suggestion = entry(
                        gain >= 0.25 ? 2 : 1,
                        "add",
                        group.icon,
                        score,
                        List.of(group.icon + "", stat.item + "", pct(gain)),
                        List.of(stat.item + "", pct(share), group.icon + "", String.valueOf(group.count),
                                pct(util / 1000.0), pct(parallel), String.valueOf(group.count + 1)));
                suggestion.putString("item", stat.item);
                best.put(group.id, suggestion);
            }
        }
        suggestions.addAll(best.values());
        long blockerTicks = 0L;
        for (int index = 0; index < FactoryReportLog.BLOCKERS.length; index++) {
            blockerTicks += netSum[9 + index];
        }
        for (Group group : groups.values()) {
            if (group.count == 0 || states(group.sum) < 1200L) {
                continue;
            }
            int util = group.util();
            if (util >= BUSY && !best.containsKey(group.id)) {
                int behind = permille(group.behind, Math.max(1L, blockerTicks));
                suggestions.add(entry(
                        util >= 950 && behind > 0 ? 2 : 1,
                        behind > 0 ? "busy" : "busy.free",
                        group.icon,
                        util,
                        List.of(group.icon + "", pct(util / 1000.0)),
                        behind > 0
                                ? List.of(String.valueOf(group.count), pct(behind / 1000.0))
                                : List.of(String.valueOf(group.count))));
            }
            long total = states(group.sum);
            int blockedShare = permille(group.sum[2], total);
            if (blockedShare >= 200) {
                String reason = reason(group.sum);
                suggestions.add(entry(
                        blockedShare >= 500 ? 2 : 1,
                        "blocked." + reason,
                        group.icon,
                        blockedShare,
                        List.of(group.icon + "", pct(blockedShare / 1000.0)),
                        List.of(String.valueOf(group.count))));
            }
            int missing = permille(group.sum[4], total);
            if (missing >= 300) {
                suggestions.add(entry(1, "missing", group.icon, missing,
                        List.of(group.icon + "", pct(missing / 1000.0)), List.of()));
            }
            if (util <= 30 && total >= FactoryReportLog.slotTicks(0) * 6L && group.at == 0L) {
                suggestions.add(entry(0, "idle", group.icon, 1000 - util,
                        List.of(group.icon + "", pct((1000 - util) / 1000.0)),
                        List.of(String.valueOf(group.count))));
            }
        }
        long ticks = Math.max(1L, netSum[0]);
        int offline = permille(netSum[1], ticks);
        if (offline >= 20) {
            suggestions.add(entry(2, "offline", "scc:calculator_controller", offline,
                    List.of(pct(offline / 1000.0)), List.of()));
        }
        if (blockerTicks > 0L) {
            int storageFull = permille(netSum[14], blockerTicks);
            if (storageFull >= 50) {
                suggestions.add(entry(2, "storagefull", "scc:item_storage", storageFull,
                        List.of(pct(storageFull / 1000.0)), List.of()));
            }
            int jobsMissing = permille(netSum[10], blockerTicks);
            if (jobsMissing >= 250) {
                suggestions.add(entry(1, "jobsmissing", "minecraft:chest", jobsMissing,
                        List.of(pct(jobsMissing / 1000.0)), List.of()));
            }
            int noMachine = permille(netSum[11], blockerTicks);
            if (noMachine >= 50) {
                suggestions.add(entry(2, "nomachine", "scc:processing_calculator", noMachine,
                        List.of(pct(noMachine / 1000.0)), List.of()));
            }
            int noFuel = permille(netSum[15], blockerTicks);
            if (noFuel >= 50) {
                suggestions.add(entry(1, "nofuel", "minecraft:coal", noFuel,
                        List.of(pct(noFuel / 1000.0)), List.of()));
            }
            int queue = permille(netSum[19], blockerTicks + netSum[19]);
            if (queue >= 300) {
                suggestions.add(entry(0, "queue", "scc:terminal", queue,
                        List.of(pct(queue / 1000.0)), List.of()));
            }
        }
        long feIn = netSum[5] * 100L / ticks;
        long feOut = netSum[6] * 100L / ticks;
        long fill = netSum[8] / ticks;
        if (feOut > feIn && fill < 250L && feOut > 0L && netSum[0] >= 1200L) {
            suggestions.add(entry(
                    1,
                    "deficit",
                    "scc:energy_storage",
                    (int) Math.min(1000L, (feOut - feIn) * 1000L / Math.max(1L, feOut)),
                    List.of(fe(feOut - feIn)),
                    List.of(fe(feIn), fe(feOut), pct(fill / 1000.0))));
        }
        suggestions.sort(Comparator.<CompoundTag>comparingInt(tag -> -tag.getInt("sev"))
                .thenComparingInt(tag -> -tag.getInt("gain")));
        return suggestions.size() > 24 ? suggestions.subList(0, 24) : suggestions;
    }

    private static String reason(long[] sum) {
        long full = sum[6];
        long output = sum[7];
        long power = sum[5];
        long other = sum[8];
        long worst = Math.max(Math.max(full, output), Math.max(power, other));
        if (worst == power) {
            return "power";
        } else if (worst == output) {
            return "output";
        } else {
            return worst == full ? "full" : "other";
        }
    }

    private static String pct(double value) {
        return String.valueOf(Math.round(value * 100.0));
    }

    private static String fe(long value) {
        return String.valueOf(Math.round(value / 100.0));
    }

    private static CompoundTag entry(int severity, String key, String icon, int gain,
                                     List<String> action, List<String> why) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("sev", severity);
        tag.putString("k", key);
        tag.putString("i", icon == null ? "" : icon);
        tag.putInt("gain", gain);
        ListTag actionTag = new ListTag();
        for (String line : action) {
            actionTag.add(StringTag.valueOf(line));
        }
        tag.put("a", actionTag);
        ListTag whyTag = new ListTag();
        for (String line : why) {
            whyTag.add(StringTag.valueOf(line));
        }
        tag.put("w", whyTag);
        return tag;
    }

    private static CompoundTag map(SccNetworkView view, @Nullable FactoryReportLog.Net net, Level level) {
        CompoundTag tag = new CompoundTag();
        List<Long> positions = new ArrayList<>();
        List<Byte> types = new ArrayList<>();
        int skipped = 0;
        Level siteLevel = view.level();
        for (BlockPos pos : view.nodes()) {
            if (siteLevel != null && siteLevel == level) {
                if (positions.size() >= MAP_MAX) {
                    skipped++;
                } else if (level.isLoaded(pos)) {
                    BlockEntity entity = level.getBlockEntity(pos);
                    positions.add(pos.asLong());
                    types.add(typeOf(entity));
                }
            } else {
                skipped++;
            }
        }
        long[] packedPositions = new long[positions.size()];
        byte[] packedTypes = new byte[types.size()];
        for (int index = 0; index < packedPositions.length; index++) {
            packedPositions[index] = positions.get(index);
            packedTypes[index] = types.get(index);
        }
        tag.put("p", new LongArrayTag(packedPositions));
        tag.putByteArray("t", packedTypes);
        tag.putInt("skip", skipped);
        return tag;
    }

    private static byte typeOf(@Nullable BlockEntity entity) {
        // T_OBSERVATORY has no ported block entity; the id stays reserved for payload compatibility.
        if (entity instanceof SccCableBlockEntity) {
            return T_CABLE;
        }
        if (entity instanceof SccCableBusBlockEntity bus) {
            for (BlockEntity part : bus.parts()) {
                if (part instanceof ProcessingCalculatorBlockEntity
                        || part instanceof TransferCalculatorBlockEntity) {
                    return T_MACHINE;
                }
            }
            return T_CABLE;
        }
        if (entity instanceof SccStorageConnectorBlockEntity || entity instanceof SccStorageBlockEntity) {
            return T_STORAGE;
        } else if (entity instanceof CalculatorControllerBlockEntity) {
            return T_CONTROLLER;
        } else if (entity instanceof SccTerminalBlockEntity) {
            return T_TERMINAL;
        } else {
            // StarForgeBlockEntity is not ported; the remaining machine kinds map to T_MACHINE.
            return entity instanceof ProcessingCalculatorBlockEntity
                    || entity instanceof SccCalculationCrafterBlockEntity
                    || entity instanceof TransferCalculatorBlockEntity
                    ? T_MACHINE
                    : T_OTHER;
        }
    }

    private record MachineRow(FactoryReportLog.Machine machine, long[] sum) {
    }

    private record Blocker(int index, long ticks) {
    }

    private record GroupFe(String group, long fe) {
    }

    private static final class Group {
        final String id;
        String icon = "";
        int count;
        final long[] sum = new long[10];
        long behind;
        long at;

        Group(String id) {
            this.id = id;
        }

        int util() {
            return FactoryReport.permille(this.sum[0], FactoryReport.states(this.sum));
        }
    }
}
