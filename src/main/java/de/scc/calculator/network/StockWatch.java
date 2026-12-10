package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Watched item stacks with fine/coarse history and low-stock or stall alarms,
 * ported from SCC 1.6.5 {@code StockWatch}.
 *
 * <p>{@code NetworkView.snapshot(gameTime).contents()} is replaced by
 * {@link SccNetworkView#itemContents()}; every limit, sample window and NBT
 * field is unchanged.</p>
 */
public final class StockWatch {
    public static final int MAX = 32;
    public static final int FINE = 60;
    public static final int COARSE = 96;
    public static final int COARSE_EVERY = 15;
    public static final long UNKNOWN = Long.MIN_VALUE;
    public static final int[] STALL_STEPS = {5, 10, 20, 30, 60};
    public static int TICKS_PER_MINUTE = 1200;

    private final List<Entry> entries = new ArrayList<>();
    private long lastCheck = Long.MIN_VALUE;

    public List<Entry> entries() { return entries; }

    @Nullable
    public Entry byKey(String key) {
        for (Entry entry : entries) if (entry.key.equals(key)) return entry;
        return null;
    }

    private static long[] filled(int length) {
        long[] values = new long[length];
        Arrays.fill(values, Long.MIN_VALUE);
        return values;
    }

    private static void push(long[] values, long value) {
        System.arraycopy(values, 1, values, 0, values.length - 1);
        values[values.length - 1] = value;
    }

    @Nullable
    public String watch(String key, boolean watching, @Nullable UUID watcher, long gameTime, long count) {
        Entry entry = byKey(key);
        if (!watching) {
            if (entry != null) entries.remove(entry);
            return null;
        }
        if (entry != null) {
            entry.watcher = watcher;
            return null;
        }
        if (entries.size() >= MAX) return "scc.msg.watch.full";
        if (StackKey.decode(key) == null) return "scc.msg.watch.bad";
        Entry created = new Entry(key);
        created.watcher = watcher;
        created.lastInflow = gameTime;
        created.lastCount = Math.max(0L, count);
        created.lastSample = gameTime;
        created.minutes = 1;
        push(created.fine, created.lastCount);
        push(created.inflow, 0L);
        created.coarse[COARSE - 1] = created.lastCount;
        entries.add(created);
        return null;
    }

    public boolean configure(String key, boolean alarm, long threshold, int stallMinutes, @Nullable UUID watcher) {
        Entry entry = byKey(key);
        if (entry == null) return false;
        entry.alarm = alarm;
        entry.threshold = Math.max(0L, Math.min(1_000_000_000L, threshold));
        entry.stallMinutes = Math.max(1, Math.min(1440, stallMinutes));
        if (watcher != null) entry.watcher = watcher;
        if (entry.threshold <= 0L) entry.lowSent = false;
        return true;
    }

    /** Samples every watched entry; returns true when persisted state changed. */
    public boolean tick(Level level, SccNetworkView view) {
        if (entries.isEmpty() || level == null || view == null) return false;
        long now = level.getGameTime();
        int ticksPerMinute = Math.max(1, TICKS_PER_MINUTE);
        long checkEvery = Math.max(1, ticksPerMinute / 12);
        if (lastCheck != Long.MIN_VALUE && now - lastCheck < checkEvery && now >= lastCheck) return false;
        lastCheck = now;
        Map<StackKey, Long> contents = view.itemContents();
        boolean changed = false;

        for (Entry entry : entries) {
            StackKey key = entry.stack();
            if (key == null) continue;
            long count = contents.getOrDefault(key, 0L);
            if (entry.lastCount >= 0L && count > entry.lastCount) {
                entry.pendingInflow += count - entry.lastCount;
                entry.lastInflow = now;
                if (entry.stalledSent) {
                    entry.stalledSent = false;
                    tell(level, entry, Component.translatable("scc.msg.watch.resumed", name(entry)), true);
                }
                entry.flowing = true;
            }
            entry.lastCount = count;

            if (entry.lastSample < 0L || now - entry.lastSample >= ticksPerMinute || now < entry.lastSample) {
                if (entry.lastSample >= 0L && now > entry.lastSample) {
                    long missing = Math.min(FINE, (now - entry.lastSample) / ticksPerMinute - 1L);
                    for (long index = 0L; index < missing; index++) {
                        push(entry.fine, Long.MIN_VALUE);
                        push(entry.inflow, Long.MIN_VALUE);
                    }
                }
                push(entry.fine, count);
                push(entry.inflow, entry.pendingInflow);
                entry.pendingInflow = 0L;
                entry.lastSample = now;
                if (++entry.minutes % COARSE_EVERY == 0 || entry.minutes == 1) {
                    if (entry.minutes == 1) entry.coarse[COARSE - 1] = count;
                    else push(entry.coarse, count);
                }
                changed = true;
            }

            if (entry.alarm && entry.flowing && !entry.stalledSent
                    && now - entry.lastInflow >= (long) entry.stallMinutes * ticksPerMinute) {
                entry.stalledSent = true;
                entry.flowing = false;
                tell(level, entry, Component.translatable("scc.msg.watch.stopped", name(entry), entry.stallMinutes), false);
                changed = true;
            }

            if (entry.threshold > 0L) {
                if (count < entry.threshold && !entry.lowSent) {
                    entry.lowSent = true;
                    if (entry.alarm) {
                        tell(level, entry, Component.translatable("scc.msg.watch.low",
                                name(entry), num(entry.threshold), num(count)), false);
                    }
                    changed = true;
                } else if (count >= entry.threshold && entry.lowSent) {
                    entry.lowSent = false;
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static String num(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static Component name(Entry entry) {
        StackKey key = entry.stack();
        return key == null ? Component.literal(entry.key) : key.display().getHoverName();
    }

    private static void tell(Level level, Entry entry, Component message, boolean good) {
        if (entry.watcher == null || level.getServer() == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(entry.watcher);
        if (player == null) return;
        StackKey key = entry.stack();
        SccNotices.say(player, key == null ? ItemStack.EMPTY : key.display(), message, good);
        player.sendSystemMessage(Component.translatable("scc.msg.watch.prefix")
                .withStyle(ChatFormatting.DARK_AQUA)
                .append(Component.literal(" "))
                .append(message.copy().withStyle(good ? ChatFormatting.GREEN : ChatFormatting.GOLD)));
        SccLog.info("watch", message.getString());
    }

    private CompoundTag write(Entry entry, boolean forClient, long now) {
        CompoundTag tag = new CompoundTag();
        tag.putString("k", entry.key);
        if (entry.watcher != null && !forClient) tag.putUUID("who", entry.watcher);
        tag.putBoolean("alarm", entry.alarm);
        tag.putLong("min", entry.threshold);
        tag.putInt("stall", entry.stallMinutes);
        tag.put("fine", new LongArrayTag(entry.fine.clone()));
        tag.put("in", new LongArrayTag(entry.inflow.clone()));
        tag.put("coarse", new LongArrayTag(entry.coarse.clone()));
        tag.putInt("minutes", entry.minutes);
        tag.putBoolean("flowing", entry.flowing);
        tag.putBoolean("stalled", entry.stalledSent);
        tag.putBoolean("low", entry.lowSent);
        if (forClient) {
            tag.putLong("sinceIn", entry.lastSample < 0L ? -1L : Math.max(0L, now - entry.lastInflow));
            tag.putLong("count", Math.max(0L, entry.lastCount));
        } else {
            tag.putLong("lastSample", entry.lastSample);
            tag.putLong("lastIn", entry.lastInflow);
            tag.putLong("lastCount", entry.lastCount);
        }
        tag.putLong("pending", entry.pendingInflow);
        return tag;
    }

    private static Entry read(CompoundTag tag) {
        Entry entry = new Entry(tag.getString("k"));
        entry.watcher = tag.hasUUID("who") ? tag.getUUID("who") : null;
        entry.alarm = !tag.contains("alarm") || tag.getBoolean("alarm");
        entry.threshold = tag.getLong("min");
        entry.stallMinutes = tag.contains("stall") ? Math.max(1, tag.getInt("stall")) : 10;
        copyInto(tag.getLongArray("fine"), entry.fine);
        copyInto(tag.getLongArray("in"), entry.inflow);
        copyInto(tag.getLongArray("coarse"), entry.coarse);
        entry.minutes = tag.getInt("minutes");
        entry.flowing = tag.getBoolean("flowing");
        entry.stalledSent = tag.getBoolean("stalled");
        entry.lowSent = tag.getBoolean("low");
        entry.lastSample = tag.contains("lastSample") ? tag.getLong("lastSample") : -1L;
        entry.lastInflow = tag.getLong("lastIn");
        entry.lastCount = tag.contains("lastCount") ? tag.getLong("lastCount") : -1L;
        entry.pendingInflow = tag.getLong("pending");
        return entry;
    }

    private static void copyInto(long[] source, long[] target) {
        if (source == null || source.length == 0) return;
        int length = Math.min(source.length, target.length);
        System.arraycopy(source, source.length - length, target, target.length - length, length);
    }

    public void save(CompoundTag target) {
        if (entries.isEmpty()) return;
        ListTag list = new ListTag();
        for (Entry entry : entries) list.add(write(entry, false, 0L));
        target.put("stockwatch", list);
    }

    public void load(CompoundTag source) {
        if (!source.contains("stockwatch")) return;
        entries.clear();
        ListTag list = source.getList("stockwatch", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size() && entries.size() < MAX; index++) {
            Entry entry = read(list.getCompound(index));
            if (!entry.key.isEmpty()) entries.add(entry);
        }
    }

    public ListTag writeForClient(long now) {
        ListTag list = new ListTag();
        for (Entry entry : entries) list.add(write(entry, true, now));
        return list;
    }

    public static final class Entry {
        final String key;
        @Nullable StackKey stack;
        @Nullable UUID watcher;
        boolean alarm = true;
        long threshold;
        int stallMinutes = 10;
        final long[] fine = filled(FINE);
        final long[] inflow = filled(FINE);
        final long[] coarse = filled(COARSE);
        long lastSample = -1L;
        long lastInflow;
        long lastCount = -1L;
        long pendingInflow;
        int minutes;
        boolean flowing;
        boolean stalledSent;
        boolean lowSent;

        Entry(String key) { this.key = key; }

        public String key() { return key; }

        @Nullable
        public StackKey stack() {
            if (stack == null) stack = StackKey.decode(key);
            return stack;
        }
    }
}
