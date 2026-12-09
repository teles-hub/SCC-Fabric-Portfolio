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
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Server-authoritative keep-stock rules for the SCC Requester.
 *
 * <p>The six rows mirror the SCC 1.6.5 contract (interval presets, batch size,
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
    private static final long MAX_BACKOFF_TICKS = 600L * 20L;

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

    public void setOwner(@Nullable UUID value) {
        owner = value;
        sync();
    }

    public void setItem(int index, @Nullable StackKey value) {
        Row row = row(index);
        row.item = value;
        row.have = value == null ? 0L : stockOf(value);
        row.state = value == null ? "off" : row.state;
        if (value == null) row.enabled = false;
        row.resetSchedule();
        row.clearFailures();
        sync();
    }

    public void setAmount(int index, long value) {
        Row row = row(index);
        row.amount = Math.max(1L, Math.min(MAX_AMOUNT, value));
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

        for (Row row : rows) {
            long stock = row.item == null ? 0L : SccNetwork.count(view, row.item);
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
            if (terminal.craftJobs().hasActiveTarget(row.item.encode())) continue;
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
            if (row.nextAt > now) continue;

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
            if (terminal.craftJobs().hasActiveTarget(row.item.encode())) {
                changed |= setState(row, "order");
                schedule(row, ACTIVE_POLL_TICKS + now);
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
        long deficit = row.amount - row.have;
        int batch = row.batchSize();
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
            backoff(row, now);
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
                backoff(row, now);
            }
            case "reserve_failed" -> {
                changed |= setState(row, outcome.failed() > 0 ? "norecipe" : "jobfailed");
                row.lastFail = status;
                backoff(row, now);
            }
            default -> {
                changed |= setState(row, "jobfailed");
                row.lastFail = status;
                backoff(row, now);
            }
        }
        return changed;
    }

    private static boolean setState(Row row, String state) {
        if (state.equals(row.state)) return false;
        row.state = state;
        return true;
    }

    private void backoff(Row row, long now) {
        row.fails = Math.min(MAX_BACKOFF_POWER, row.fails + 1);
        long seconds = Math.max(5L, row.intervalSeconds());
        long ticks = Math.min(MAX_BACKOFF_TICKS, seconds * (1L << row.fails) * 20L);
        schedule(row, now + ticks);
    }

    private void schedule(Row row, long nextAt) {
        row.nextAt = nextAt;
        row.period = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, nextAt - gameTime()));
    }

    private long gameTime() {
        return level == null ? 0L : level.getGameTime();
    }

    private long stockOf(StackKey key) {
        if (level == null || key == null) return 0L;
        try {
            return SccNetworkCache.view(level, worldPosition).count(key);
        } catch (RuntimeException ignored) {
            return 0L;
        }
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
        public String lastFail = "";

        public int intervalSeconds() {
            return INTERVALS[Math.max(0, Math.min(INTERVALS.length - 1, interval))];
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
            lastFail = "";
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
            tag.putString("lastFail", lastFail);
            return tag;
        }

        void read(CompoundTag tag) {
            String encoded = tag.getString("item");
            item = encoded.isBlank() ? null : StackKey.decode(encoded);
            amount = Math.max(1L, Math.min(MAX_AMOUNT, tag.contains("amount") ? tag.getLong("amount") : 64L));
            interval = Math.max(0, Math.min(INTERVALS.length - 1, tag.getInt("interval")));
            batch = Math.max(0, Math.min(MAX_BATCH, tag.getInt("batch")));
            enabled = !tag.contains("on") || tag.getBoolean("on");
            fluid = tag.getBoolean("fluid");
            String loadedState = tag.getString("state");
            state = loadedState.isBlank() ? "off" : loadedState;
            have = Math.max(0L, tag.getLong("have"));
            nextAt = Math.max(0L, tag.getLong("next"));
            period = Math.max(0, tag.getInt("period"));
            fails = Math.max(0, Math.min(MAX_BACKOFF_POWER, tag.getInt("fails")));
            lastFail = tag.getString("lastFail");
        }
    }
}
