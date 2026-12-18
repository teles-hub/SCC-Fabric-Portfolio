package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.api.SccNetwork;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.registry.SccBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative keep-stock rules for the SCC Requester.
 *
 * <p>The six rows mirror the SCC 1.7.1 contract (interval presets, batch size,
 * enabled flag and state labels). Unlike the original client-assisted planner,
 * this port plans on the server against the first online terminal of the same
 * {@link SccNetworkView}, reusing {@link SccServerRecipePlanner#planReserve}
 * with an in-memory top-up list. No parallel crafting engine is introduced.</p>
 *
 * <p>The ticker never loads chunks. At most one row is planned per second, in
 * round-robin order, because one plan performs a bounded recipe-book scan.</p>
 */
public final class SccRequesterBlockEntity extends SccNetworkBlockEntity {
    public static final int ROWS = 6;
    public static final int[] INTERVALS = {5, 10, 30, 60, 120, 300, 600, 1800};
    public static final int[] BATCHES = {0, 8, 16, 32, 64, 128, 256, 512};
    /** The port's job queue caps a single target at one million units. */
    public static final long MAX_AMOUNT = SccCraftJobQueue.MAX_AMOUNT;
    public static final int MAX_BATCH = 9999;
    private static final long TICK_INTERVAL = 20L;
    private static final long RETRY_TICKS = 100L;
    private static final long ACTIVE_POLL_TICKS = 40L;
    private static final int MAX_BACKOFF_POWER = 6;
    private static final int MAX_PLAN_FAILS = 7;
    private static final int MAX_JOB_FAILS = 30;

    private final Row[] rows = new Row[ROWS];
    @Nullable private UUID owner;
    private boolean quiet;
    private int planCursor;

    public SccRequesterBlockEntity(BlockPos pos, BlockState state) {
        super(SccBlockEntities.SCC_REQUESTER.get(), pos, state);
        for (int i = 0; i < ROWS; i++) rows[i] = new Row();
    }

    public Row row(int index) {
        return rows[Math.max(0, Math.min(ROWS - 1, index))];
    }

    public List<Row> activeRows() {
        List<Row> active = new ArrayList<>(ROWS);
        for (Row row : rows) if (row.item != null) active.add(row);
        return List.copyOf(active);
    }

    @Nullable public UUID owner() { return owner; }
    public boolean quiet() { return quiet; }

    /** Original {@code RequesterBlockEntity.network}. */
    @Nullable
    public SccNetworkView network() {
        return level == null ? null : SccNetworkCache.view(level, worldPosition);
    }

    public void setOwner(@Nullable UUID value) {
        owner = value;
        sync();
    }

    public void setItem(int index, @Nullable StackKey value) {
        Row row = row(index);
        boolean wasSubstance = row.substance();
        row.item = value;
        // 1.7.1: a fluid row cannot survive an item that has no fluid form.
        if (row.fluid && (value == null || !row.canBeFluid())) row.fluid = false;
        if (value != null && wasSubstance != row.substance()) {
            row.amount = row.substance() ? 16000L : 64L;
        }
        row.have = value == null ? 0L : stockOf(row);
        row.state = value == null ? "off" : row.state;
        if (value == null) row.enabled = false;
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void setAmount(int index, long value) {
        Row row = row(index);
        row.amount = Math.max(1L, Math.min(row.maxAmount(), value));
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void setInterval(int index, int value) {
        Row row = row(index);
        row.interval = Math.max(0, Math.min(INTERVALS.length - 1, value));
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void setBatch(int index, int value) {
        Row row = row(index);
        row.batch = Math.max(0, Math.min(MAX_BATCH, value));
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void toggle(int index) {
        Row row = row(index);
        row.enabled = !row.enabled;
        if (!row.enabled) row.state = "off";
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void setEnabled(int index, boolean enabled) {
        Row row = row(index);
        if (row.enabled == enabled) return;
        row.enabled = enabled;
        if (!enabled) row.state = "off";
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    /** Original {@code RequesterBlockEntity.toggleFluid}. */
    public void toggleFluid(int index) {
        Row row = row(index);
        if (!row.fluid && !row.canBeFluid()) return;
        row.fluid = !row.fluid;
        row.resetSchedule();
        row.clearFailures();
        row.have = 0L;
        if (row.fluid && row.amount > 64L) row.amount = 16L;
        sync();
    }

    public void toggleQuiet() {
        quiet = !quiet;
        sync();
    }

    public void clearRow(int index) {
        Row row = row(index);
        row.item = null;
        row.amount = 64L;
        row.interval = 3;
        row.batch = 0;
        row.enabled = false;
        row.fluid = false;
        row.state = "off";
        row.have = 0L;
        row.clearFailures();
        row.resetSchedule();
        sync();
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  SccRequesterBlockEntity requester) {
        if (!(level instanceof ServerLevel server)) return;
        if (Math.floorMod(server.getGameTime() + Math.floorMod(pos.asLong(), TICK_INTERVAL),
                TICK_INTERVAL) != 0L) return;
        requester.tickRules(server, pos);
    }

    private void tickRules(ServerLevel level, BlockPos pos) {
        if (isRemoved() || !level.hasChunkAt(pos)) return;
        SccNetworkView view;
        try {
            view = SccNetworkCache.view(level, pos);
        } catch (RuntimeException exception) {
            SccLog.caught("requester", "network view failed at " + pos, exception);
            return;
        }

        SccTerminalBlockEntity terminal = firstTerminal(level, view);
        long now = level.getGameTime();
        boolean changed = false;

        Set<StackKey> wanted = new LinkedHashSet<>();
        for (Row row : rows) {
            if (row.item != null && !row.fluid) wanted.add(row.item);
        }
        Map<StackKey, Long> counts = view.countAll(wanted);

        for (Row row : rows) {
            long stock = stockOf(view, row, counts);
            if (stock != row.have) {
                row.have = stock;
                changed = true;
            }
        }

        // At most one row is planned per pass (a plan scans recipes). Rotate the
        // starting row so every due rule gets a turn on consecutive passes.
        int planIndex = -1;
        int start = Math.floorMod(planCursor, ROWS);
        for (int step = 0; step < ROWS; step++) {
            int i = (start + step) % ROWS;
            Row row = rows[i];
            if (row.item == null || !row.enabled || row.nextAt > now) continue;
            if (row.have >= row.amount || terminal == null) continue;
            if (row.have + terminal.onOrder(row.item) >= row.amount) continue;
            if (terminal.building(row.item)) continue;
            planIndex = i;
            planCursor = (i + 1) % ROWS;
            break;
        }

        for (int i = 0; i < ROWS; i++) {
            Row row = rows[i];
            if (row.item == null || !row.enabled) {
                if (!"off".equals(row.state)) { row.state = "off"; changed = true; }
                row.nextAt = 0L;
                row.period = 0;
                continue;
            }
            if (row.nextAt > now) {
                if (!row.gap.isEmpty() && gapClosed(view, row)) {
                    row.nextAt = 0L;
                    row.period = 0;
                    changed = true;
                } else {
                    continue;
                }
            }

            if (row.fluid && row.have < row.amount) {
                int want = (int) Math.min(64L, row.amount - row.have);
                if (FluidBuckets.emptyFromStorage(view, row.item, want, level, worldPosition) > 0) {
                    long stock = bucketsInTanks(view, row);
                    if (stock != row.have) { row.have = stock; changed = true; }
                }
            }

            if (row.have >= row.amount) {
                changed |= setState(row, "ok");
                row.clearFailures();
                schedule(row, intervalTicks(row) + now);
                continue;
            }
            if (terminal == null) {
                changed |= setState(row, "noterminal");
                schedule(row, RETRY_TICKS + now);
                continue;
            }
            // 1.7.1: stock + already ordered is enough, so no second job is opened.
            if (row.have + terminal.onOrder(row.item) >= row.amount) {
                changed |= setState(row, "order");
                schedule(row, intervalTicks(row) + now);
                continue;
            }
            // Once a job builds the item it is watched instead of duplicated.
            if (terminal.building(row.item)) {
                changed |= setState(row, "order");
                schedule(row, ACTIVE_POLL_TICKS + now);
                continue;
            }
            // 1.7.1: a finished order left the row short - retry after 200 ticks.
            if ("order".equals(row.state)) {
                changed |= setState(row, "low");
                schedule(row, 200L + now);
                continue;
            }
            if (i != planIndex) {
                changed |= setState(row, "wait");
                continue;
            }
            changed |= planRow(level, terminal, row, now);
        }

        if (changed) sync();
    }

    private boolean planRow(ServerLevel level, SccTerminalBlockEntity terminal, Row row, long now) {
        if (row.item == null) return false;
        long onOrder = terminal.onOrder(row.item);
        long deficit = row.amount - row.have - onOrder;
        if (deficit <= 0L) {
            return setState(row, "order");
        }
        long batch = row.batchUnits();
        if (batch > 0) deficit = ((deficit + batch - 1L) / batch) * batch;
        long target = Math.min(MAX_AMOUNT, row.have + deficit);
        if (target <= row.have) {
            return setState(row, "ok");
        }

        OrderBook.Line line = new OrderBook.Line(row.item.encode(), target);
        OrderBook.OrderList list = new OrderBook.OrderList("", "requester", true,
                ownerString(), List.of(line));
        SccServerRecipePlanner.BatchOutcome outcome;
        try {
            outcome = SccServerRecipePlanner.planReserve(level, terminal.getBlockPos(), list, ownerUuid(level));
        } catch (RuntimeException exception) {
            SccLog.caught("requester", "plan failed at " + worldPosition, exception);
            row.state = "jobfailed";
            row.lastFail = "exception";
            jobBackoff(row, now);
            return true;
        }

        boolean changed = false;
        String status = outcome.status();
        switch (status) {
            case "reserve_created", "reserve_partial" -> {
                changed |= setState(row, "order");
                row.clearFailures();
                schedule(row, intervalTicks(row) + level.getGameTime());
            }
            case "reserve_already_stock" -> {
                changed |= setState(row, "ok");
                row.clearFailures();
                schedule(row, intervalTicks(row) + level.getGameTime());
            }
            case "reserve_unavailable", "job_unavailable", "job_network_unavailable" -> {
                changed |= setState(row, "noterminal");
                schedule(row, RETRY_TICKS + level.getGameTime());
            }
            case "job_providers_busy" -> {
                changed |= setState(row, "wait");
                schedule(row, RETRY_TICKS + level.getGameTime());
            }
            case "job_no_recipes", "reserve_limit", "job_recipe_limit", "job_invalid" -> {
                changed |= setState(row, "norecipe");
                planBackoff(row, now);
            }
            case "reserve_failed" -> {
                changed |= setState(row, outcome.failed() > 0 ? "norecipe" : "jobfailed");
                row.lastFail = status;
                if (outcome.failed() > 0) planBackoff(row, now); else jobBackoff(row, now);
            }
            default -> {
                changed |= setState(row, "jobfailed");
                row.lastFail = status;
                jobBackoff(row, now);
            }
        }
        return changed;
    }

    private static boolean setState(Row row, String state) {
        if (state.equals(row.state)) return false;
        row.state = state;
        return true;
    }

    private void planBackoff(Row row, long now) {
        row.fails = Math.min(MAX_PLAN_FAILS, row.fails + 1);
        int shift = Math.max(0, Math.min(row.fails - 1, MAX_BACKOFF_POWER));
        long seconds = Math.max(row.intervalSeconds(), Math.min(600, 15L << shift));
        schedule(row, now + seconds * 20L);
    }

    private void jobBackoff(Row row, long now) {
        row.jobFails = Math.min(MAX_JOB_FAILS, row.jobFails + 1);
        int shift = Math.max(0, Math.min(row.jobFails - 1, 5));
        long seconds = Math.max(row.intervalSeconds(), Math.min(600, 30L << shift));
        schedule(row, now + seconds * 20L);
    }

    private void schedule(Row row, long nextAt) {
        row.nextAt = nextAt;
        row.period = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, nextAt - gameTime()));
    }

    private long gameTime() {
        return level == null ? 0L : level.getGameTime();
    }

    private long stockOf(Row row) {
        if (level == null || row.item == null) return 0L;
        try {
            return stockOf(SccNetworkCache.view(level, worldPosition), row);
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private static long stockOf(SccNetworkView view, Row row) {
        if (row.item == null || view == null) return 0L;
        return row.fluid ? bucketsInTanks(view, row) : SccNetwork.count(view, row.item);
    }

    /** Same rule as {@link #stockOf(SccNetworkView, Row)}, reusing the pass counts. */
    private static long stockOf(SccNetworkView view, Row row, Map<StackKey, Long> counts) {
        if (row.item == null || view == null) return 0L;
        if (row.fluid) return bucketsInTanks(view, row);
        Long counted = counts.get(row.item);
        return counted != null ? counted : SccNetwork.count(view, row.item);
    }

    private static long bucketsInTanks(SccNetworkView view, Row row) {
        Fluid fluid = row.fluidOf();
        return fluid == null ? 0L : view.fluidContents().getOrDefault(fluid, 0L) / FluidBuckets.BUCKET;
    }

    /** Original {@code gapClosed}: the missing ingredients arrived, plan again now. */
    private static boolean gapClosed(SccNetworkView view, Row row) {
        List<Row.Gap> gaps = row.gaps();
        if (gaps.isEmpty()) return false;
        for (Row.Gap gap : gaps) {
            if (SccNetwork.count(view, gap.key()) < gap.base() + gap.missing()) return false;
        }
        return true;
    }

    @Nullable
    private static SccTerminalBlockEntity firstTerminal(ServerLevel level, SccNetworkView view) {
        for (BlockPos pos : view.terminals()) {
            if (!level.hasChunkAt(pos)) continue;
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SccTerminalBlockEntity terminal) return terminal;
            // A terminal hosted on a Cable Bus shares the bus position; the
            // world lookup returns the host, not the hosted part.
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (part instanceof SccTerminalBlockEntity terminal) return terminal;
                }
            }
        }
        return null;
    }

    private static long intervalTicks(Row row) {
        return (long) row.intervalSeconds() * 20L;
    }

    private String ownerString() {
        return owner == null ? "" : owner.toString();
    }

    private UUID ownerUuid(ServerLevel level) {
        if (owner != null) return owner;
        String seed = "scc-requester:" + level.dimension().location() + ":" + worldPosition.asLong();
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        ListTag encodedRows = new ListTag();
        for (Row row : rows) encodedRows.add(row.write());
        tag.put("rows", encodedRows);
        if (quiet) tag.putBoolean("quiet", true);
        if (owner != null) tag.putUUID("owner", owner);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        quiet = tag.getBoolean("quiet");
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        ListTag encodedRows = tag.getList("rows", 10);
        for (int i = 0; i < ROWS; i++) {
            Row row = rows[i];
            row.reset();
            if (i < encodedRows.size()) row.read(encodedRows.getCompound(i));
        }
        planCursor = 0;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** Mutable persisted rule row matching the original SCC NBT field names. */
    public static final class Row {
        @Nullable public StackKey item;
        public long amount = 64L;
        public int interval = 3;
        public int batch;
        public boolean enabled;
        public boolean fluid;
        public String state = "off";
        public long have;
        public long nextAt;
        public int period;
        public int fails;
        public int jobFails;
        public String gap = "";
        public String lastFail = "";

        public int intervalSeconds() {
            return INTERVALS[Math.max(0, Math.min(INTERVALS.length - 1, interval))];
        }

        public boolean substance() {
            return SubstanceItem.is(item);
        }

        public boolean liquid() {
            return fluid || substance();
        }

        public long maxAmount() {
            return substance() ? 999999999000L : MAX_AMOUNT;
        }

        public long batchUnits() {
            return substance() ? batchSize() * 1000L : batchSize();
        }

        @Nullable
        public Fluid fluidOf() {
            if (item == null) return null;
            Fluid substance = SubstanceItem.fluidOf(item);
            return substance != null ? substance : FluidBuckets.fluidOf(item.display());
        }

        public boolean canBeFluid() {
            return fluidOf() != null;
        }

        public int batchSize() {
            return Math.max(0, Math.min(MAX_BATCH, batch));
        }

        public int nextBatch(int direction) {
            int current = batchSize();
            if (direction > 0) {
                for (int option : BATCHES) if (option > current) return option;
                return 0;
            }
            int previous = 0;
            for (int option : BATCHES) {
                if (option < current) previous = option;
            }
            return current <= 0 ? BATCHES[BATCHES.length - 1] : previous;
        }

        void clearFailures() {
            fails = 0;
            jobFails = 0;
            gap = "";
            lastFail = "";
        }

        public record Gap(StackKey key, long missing, long base) { }

        /** Original {@code Row.gaps}: parses "key=missing=base" lines of the gap field. */
        public List<Gap> gaps() {
            if (gap == null || gap.isEmpty()) return List.of();
            List<Gap> result = new ArrayList<>(4);
            for (String line : gap.split("\n")) {
                int last = line.lastIndexOf('=');
                if (last <= 0) continue;
                int first = line.lastIndexOf('=', last - 1);
                if (first <= 0) continue;
                StackKey key = StackKey.decode(line.substring(0, first));
                if (key == null) continue;
                try {
                    result.add(new Gap(key, Long.parseLong(line.substring(first + 1, last)),
                            Long.parseLong(line.substring(last + 1))));
                } catch (NumberFormatException ignored) {
                    // Skip malformed lines like the original.
                }
            }
            return result;
        }

        void resetSchedule() {
            nextAt = 0L;
            period = 0;
        }

        void reset() {
            item = null;
            amount = 64L;
            interval = 3;
            batch = 0;
            enabled = false;
            fluid = false;
            state = "off";
            have = 0L;
            nextAt = 0L;
            period = 0;
            fails = 0;
            jobFails = 0;
            gap = "";
            lastFail = "";
        }

        CompoundTag write() {
            CompoundTag tag = new CompoundTag();
            tag.putString("item", item == null ? "" : item.encode());
            tag.putLong("amount", amount);
            tag.putInt("interval", interval);
            tag.putInt("batch", batch);
            tag.putBoolean("on", enabled);
            tag.putBoolean("fluid", fluid);
            tag.putString("state", state);
            tag.putLong("have", have);
            tag.putLong("next", nextAt);
            tag.putInt("period", period);
            tag.putInt("fails", fails);
            tag.putInt("jobFails", jobFails);
            tag.putString("gap", gap);
            tag.putString("lastFail", lastFail);
            return tag;
        }

        void read(CompoundTag tag) {
            String encoded = tag.getString("item");
            item = encoded.isBlank() ? null : StackKey.decode(encoded);
            amount = Math.max(1L, Math.min(maxAmount(), tag.contains("amount") ? tag.getLong("amount") : 64L));
            interval = Math.max(0, Math.min(INTERVALS.length - 1, tag.getInt("interval")));
            batch = Math.max(0, Math.min(MAX_BATCH, tag.getInt("batch")));
            enabled = !tag.contains("on") || tag.getBoolean("on");
            fluid = tag.getBoolean("fluid");
            String loadedState = tag.getString("state");
            state = loadedState.isBlank() ? "off" : loadedState;
            have = Math.max(0L, tag.getLong("have"));
            nextAt = Math.max(0L, tag.getLong("next"));
            period = Math.max(0, tag.getInt("period"));
            fails = Math.max(0, Math.min(MAX_PLAN_FAILS, tag.getInt("fails")));
            jobFails = Math.max(0, Math.min(MAX_JOB_FAILS, tag.getInt("jobFails")));
            gap = tag.getString("gap");
            lastFail = tag.getString("lastFail");
        }
    }
}
