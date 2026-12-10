package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeUtil;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformNetwork;
import de.scc.calculator.platform.storage.SccTransactions;
import de.scc.calculator.network.payload.LogicPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage;
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant;
import net.fabricmc.fabric.api.transfer.v1.storage.Storage;
import net.fabricmc.fabric.api.transfer.v1.storage.StorageView;
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of the SCC 1.6.5 {@code LogicCalculatorBlockEntity}.
 *
 * <p>The logic graph evaluation, node limits, editor round-trip, redstone output,
 * live view and radio nodes follow the original. Only platform or
 * not-yet-ported neighbours differ:</p>
 * <ul>
 *   <li>{@code NetworkBlockEntity} is {@link SccNetworkBlockEntity}; its
 *       {@code NetworkView} is {@link SccNetworkView}. The port view exposes
 *       terminals as positions, reads fluid counts from
 *       {@link SccNetworkView#fluidContents()} and power from the aggregate
 *       energy storage. {@code markStale()} has no state to flag because the
 *       port reads live stores, and {@code giveBack} is reimplemented with
 *       {@link SccNetworkView#insert} plus {@link Block#popResource}.</li>
 *   <li>{@code TerminalBlockEntity} is {@link SccTerminalBlockEntity}. Its
 *       trades text (TerminalBlockEntity.java:537) has no port source, and
 *       {@code onOrder} is derived from the port's craft job queue.</li>
 *   <li>The original {@code CraftJob} is not part of this port. Order nodes use
 *       {@link SccServerRecipePlanner} and watch {@link SccCraftJobQueue.Job}
 *       entries (CraftJob.java:681-787).</li>
 *   <li>The global {@code JobEndLog} is not part of this port; the job-end node
 *       polls finished jobs of the connected terminals instead
 *       (JobEndLog.java).</li>
 *   <li>NeoForge item capabilities are the Fabric Transfer API, the
 *       {@code PacketDistributor} is {@link PlatformNetwork}, {@code SccNbt} is
 *       {@link ControllerRegistry#putText}/{@link ControllerRegistry#getText},
 *       and the dropped {@code SccProfiler} timing is not measured.</li>
 * </ul>
 */
public class LogicCalculatorBlockEntity extends SccNetworkBlockEntity {
    public static final int PERIOD = 10;
    private static final int ANSWER_TIMEOUT = 600;
    private static final int MAX_ORDER = 100000;
    private static final int MAX_BACKOFF = 600;
    private static final int VIEWER_TTL = 80;
    private LogicPlan plan = new LogicPlan();
    private String planText = "SCCLOGIC1\n";
    private List<LogicPlan.Node> order = List.of();
    private final Map<Long, LogicPlan.Link> inbound = new HashMap<>();
    @Nullable private UUID owner;
    private int tick;
    private final Map<Integer, long[]> values = new HashMap<>();
    private final Map<Integer, long[]> state = new HashMap<>();
    private final Map<Integer, String> errors = new HashMap<>();
    /** Node id to craft job id; the original kept live {@code CraftJob} objects. */
    private final Map<Integer, Long> jobs = new HashMap<>();
    private final int[] signal = new int[6];
    private final Map<UUID, Long> viewers = new LinkedHashMap<>();
    private int activeActions;
    private boolean everyTick;
    @Nullable private String radioScope;
    private final Map<Integer, Map<String, Long>> gapBase = new HashMap<>();

    public LogicCalculatorBlockEntity(BlockPos pos, BlockState state) {
        super(LogicCalculatorRegistry.LOGIC_CALCULATOR_BE.get(), pos, state);
    }

    public void setOwner(@Nullable UUID owner) {
        this.owner = owner;
        this.setChanged();
    }

    @Nullable public UUID owner() {
        return owner;
    }

    public String planText() {
        return planText;
    }

    public LogicPlan plan() {
        return plan;
    }

    public int nodeCount() {
        return plan.nodes.size();
    }

    public int activeActions() {
        return activeActions;
    }

    public int signal(Direction side) {
        return signal[side.get3DDataValue()];
    }

    /** The live network around this part; an empty view when it is not in a level. */
    public SccNetworkView network() {
        return level == null
                ? SccNetworkView.empty(null, worldPosition)
                : SccNetworkCache.view(level, worldPosition);
    }

    private void setPlan(LogicPlan next, String text) {
        Map<Integer, String> types = new HashMap<>();
        for (LogicPlan.Node node : plan.nodes) {
            types.put(node.id, node.type);
        }
        plan = next;
        planText = text;
        everyTick = next.needsTicks();
        List<LogicPlan.Node> ordered = next.order();
        order = ordered == null ? List.of() : ordered;
        inbound.clear();
        for (LogicPlan.Link link : next.links) {
            inbound.put((long) link.to() << 8 | link.in(), link);
        }
        HashSet<Integer> kept = new HashSet<>();
        for (LogicPlan.Node node : next.nodes) {
            if (node.type.equals(types.get(node.id))) {
                kept.add(node.id);
            }
        }
        state.keySet().retainAll(kept);
        values.keySet().retainAll(kept);
        errors.keySet().retainAll(kept);
        jobs.keySet().retainAll(kept);
    }

    @Nullable
    public String applyFromEditor(ServerPlayer player, String text) {
        if (level == null || level.isClientSide) {
            return "format";
        }
        if (text == null || text.length() > LogicPlan.MAX_TEXT) {
            return "size";
        }
        LogicPlan decoded = LogicPlan.decode(text);
        if (decoded == null) {
            return "format";
        }
        String invalid = decoded.validate();
        if (invalid != null) {
            return invalid;
        }
        for (LogicPlan.Node node : decoded.nodes) {
            if ("surplus".equals(node.type)
                    && !SccSecurity.may(player, network(), SccSecurity.Right.TAKE)) {
                return "rightstake";
            }
        }
        setPlan(decoded, decoded.encode());
        if (owner == null) {
            owner = player.getUUID();
        }
        setChanged();
        SccLog.info("logic", "plan at " + worldPosition.toShortString() + " saved by "
                + player.getGameProfile().getName() + ": " + decoded.nodes.size() + " nodes, "
                + decoded.links.size() + " links");
        return null;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state,
                                  LogicCalculatorBlockEntity calculator) {
        if (level instanceof ServerLevel serverLevel) {
            boolean refresh = (++calculator.tick + (int) (pos.asLong() & 7L)) % PERIOD == 0;
            if (refresh || calculator.everyTick) {
                calculator.evaluate(serverLevel, refresh);
            }
        }
    }

    public boolean everyTick() {
        return everyTick;
    }

    public long[] memoryOf(int nodeId) {
        long[] memory = state.get(nodeId);
        return memory == null ? new long[0] : memory.clone();
    }

    public long valueOf(int nodeId) {
        long[] value = values.get(nodeId);
        return value != null && value.length != 0 ? value[0] : 0L;
    }

    @Nullable
    public String errorOf(int nodeId) {
        return errors.get(nodeId);
    }

    private long[] memory(int nodeId, int size) {
        long[] memory = state.get(nodeId);
        if (memory == null || memory.length < size) {
            long[] grown = new long[size];
            if (memory != null) {
                System.arraycopy(memory, 0, grown, 0, memory.length);
            }
            memory = grown;
            state.put(nodeId, memory);
        }
        return memory;
    }

    private void evaluate(ServerLevel level, boolean refresh) {
        long gameTime = level.getGameTime();
        SccNetworkView network = order.isEmpty() ? null : network();
        if (refresh || radioScope == null) {
            radioScope = LogicRadio.scope(owner);
        }
        int[] outputs = new int[6];
        int actions = 0;
        for (LogicPlan.Node node : order) {
            LogicPlan.Type type = node.kind();
            if (type == null) {
                continue;
            }
            long[] inputs = new long[type.ins().length];
            for (int port = 0; port < inputs.length; port++) {
                LogicPlan.Link link = inbound.get((long) node.id << 8 | port);
                if (link != null) {
                    long[] source = values.get(link.from());
                    inputs[port] = source != null && link.out() < source.length ? source[link.out()] : 0L;
                } else {
                    inputs[port] = node.num(type.ins()[port]);
                }
            }
            long value;
            try {
                value = compute(level, network, node, inputs, gameTime, outputs, refresh);
            } catch (RuntimeException failure) {
                errors.put(node.id, "internal");
                value = 0L;
            }
            values.put(node.id, new long[]{value});
            if (type.kind() == LogicPlan.Kind.ACTION && isActive(node, inputs, value)) {
                actions++;
            }
        }
        activeActions = actions;
        boolean changed = false;
        for (int side = 0; side < 6; side++) {
            if (signal[side] != outputs[side]) {
                signal[side] = outputs[side];
                changed = true;
            }
        }
        if (changed) {
            setChanged();
            BlockState state = getBlockState();
            level.updateNeighborsAt(worldPosition, state.getBlock());
            for (Direction side : Direction.values()) {
                level.updateNeighborsAt(worldPosition.relative(side), state.getBlock());
            }
        }
        if (refresh) {
            sendLive(level, gameTime);
        }
    }

    private static boolean isActive(LogicPlan.Node node, long[] inputs, long value) {
        return switch (node.type) {
            case "order" -> value != 0L;
            case "redstone_out" -> value > 0L;
            case "message", "radio_tx" -> inputs.length > 0 && inputs[0] != 0L;
            case "calc" -> value == 0L && inputs.length > 0;
            case "surplus" -> value > 0L;
            default -> false;
        };
    }

    private long previous(LogicPlan.Node node) {
        long[] value = values.get(node.id);
        return value != null && value.length != 0 ? value[0] : 0L;
    }

    private long compute(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node,
                         long[] inputs, long gameTime, int[] outputs, boolean refresh) {
        if (!refresh && values.containsKey(node.id)) {
            switch (node.type) {
                case "stock", "onorder", "power", "jobs", "machine", "player":
                    return previous(node);
                case "surplus":
                    return 0L;
                default:
                    break;
            }
        }
        switch (node.type) {
            case "stock": {
                StackKey key = itemOf(node);
                if (key != null && network != null) {
                    errors.remove(node.id);
                    return stockOf(network, key);
                }
                return noItem(node);
            }
            case "onorder": {
                StackKey key = itemOf(node);
                if (key != null && network != null) {
                    errors.remove(node.id);
                    return onOrder(network, key);
                }
                return noItem(node);
            }
            case "power": {
                if (network == null) {
                    return 0L;
                }
                long capacity = network.energyTransferStorage().getCapacity();
                return capacity <= 0L ? 0L
                        : Math.round(Math.min(1.0, (double) network.energyTransferStorage().getAmount() / capacity) * 100.0);
            }
            case "redstone": {
                int power = 0;
                for (Direction side : Direction.values()) {
                    if (signal[side.get3DDataValue()] <= 0) {
                        power = Math.max(power, level.getSignal(worldPosition.relative(side), side));
                    }
                }
                return power;
            }
            case "clock": {
                long seconds = Math.max(1L, Math.min(86400L, node.num("secs")));
                return gameTime % (seconds * 20L) < (everyTick ? 1 : PERIOD) ? 1L : 0L;
            }
            case "daytime":
                return node.num("night") != 0L != level.isDay() ? 1L : 0L;
            case "const":
                return node.num("value");
            case "jobs": {
                if (network == null) {
                    return 0L;
                }
                long count = 0L;
                for (BlockPos pos : network.terminals()) {
                    SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
                    if (terminal == null) {
                        continue;
                    }
                    for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                        if (!job.terminal()) {
                            count++;
                        }
                    }
                }
                return count;
            }
            case "compare": {
                long a = inputs[0];
                long b = inputs[1];
                return switch (node.param("op")) {
                    case "<=" -> a <= b ? 1L : 0L;
                    case "=" -> a == b ? 1L : 0L;
                    case ">=" -> a >= b ? 1L : 0L;
                    case ">" -> a > b ? 1L : 0L;
                    case "!=" -> a != b ? 1L : 0L;
                    default -> a < b ? 1L : 0L;
                };
            }
            case "and":
                return inputs[0] != 0L && inputs[1] != 0L ? 1L : 0L;
            case "or":
                return inputs[0] == 0L && inputs[1] == 0L ? 0L : 1L;
            case "xor":
                return inputs[0] != 0L != (inputs[1] != 0L) ? 1L : 0L;
            case "not":
                return inputs[0] != 0L ? 0L : 1L;
            case "math": {
                long a = inputs[0];
                long b = inputs[1];
                return switch (node.param("op")) {
                    case "-" -> a - b;
                    case "*" -> a * b;
                    case "/" -> b == 0L ? 0L : a / b;
                    case "min" -> Math.min(a, b);
                    case "max" -> Math.max(a, b);
                    default -> a + b;
                };
            }
            case "delay": {
                long[] memory = memory(node.id, 3);
                long seconds = Math.max(0L, Math.min(86400L, node.num("secs")));
                if (inputs[0] != memory[0]) {
                    memory[0] = inputs[0];
                    memory[1] = gameTime;
                }
                if (gameTime - memory[1] >= seconds * 20L) {
                    memory[2] = memory[0];
                }
                return memory[2];
            }
            case "edge": {
                long[] memory = memory(node.id, 1);
                boolean rising = inputs[0] != 0L && memory[0] == 0L;
                memory[0] = inputs[0] != 0L ? 1L : 0L;
                return rising ? 1L : 0L;
            }
            case "latch": {
                long[] memory = memory(node.id, 1);
                if (inputs[1] != 0L) {
                    memory[0] = 0L;
                } else if (inputs[0] != 0L) {
                    memory[0] = 1L;
                }
                return memory[0];
            }
            case "counter": {
                long[] memory = memory(node.id, 2);
                if (inputs[1] != 0L) {
                    memory[0] = 0L;
                } else if (inputs[0] != 0L && memory[1] == 0L) {
                    memory[0]++;
                }
                memory[1] = inputs[0] != 0L ? 1L : 0L;
                return memory[0];
            }
            case "blink": {
                long[] memory = memory(node.id, 1);
                if (inputs[0] == 0L) {
                    memory[0] = 0L;
                    return 0L;
                }
                if (memory[0] == 0L) {
                    memory[0] = gameTime + 1L;
                }
                long high = Math.max(0L, Math.min(LogicPlan.MAX_BLINK, node.num("high")));
                long low = Math.max(0L, Math.min(LogicPlan.MAX_BLINK, node.num("low")));
                if (high == 0L) {
                    return 0L;
                }
                if (low == 0L) {
                    return 1L;
                }
                return Math.floorMod(gameTime - (memory[0] - 1L), high + low) < high ? 1L : 0L;
            }
            case "machine":
                return machine(level, network, node);
            case "jobend":
                return jobEnd(level, network, node);
            case "radio_rx":
                if (radioScope != null && !node.param("channel").isBlank()) {
                    errors.remove(node.id);
                    return LogicRadio.read(level.getServer(), radioScope, node.param("channel"), gameTime);
                }
                errors.put(node.id, "nochannel");
                return 0L;
            case "player":
                return players(level, node);
            case "radio_tx":
                if (radioScope != null && !node.param("channel").isBlank()) {
                    errors.remove(node.id);
                    LogicRadio.send(level.getServer(), radioScope, node.param("channel"),
                            level.dimension().location() + "@" + worldPosition.asLong() + "#" + node.id,
                            inputs[0], gameTime);
                    return inputs[0];
                }
                errors.put(node.id, "nochannel");
                return inputs[0];
            case "calc":
                return calcSwitch(level, network, node, inputs[0], gameTime);
            case "surplus":
                return surplus(level, network, node, inputs[0]);
            case "note":
                return 0L;
            case "order":
                return order(level, network, node, inputs[0], inputs[1], gameTime);
            case "redstone_out": {
                int strength = (int) Math.max(0L, Math.min(15L, inputs[0]));
                if (!"level".equals(node.param("mode")) && inputs[0] != 0L) {
                    strength = 15;
                }
                String side = node.param("side");
                for (Direction direction : Direction.values()) {
                    if (side.equals("all") || side.equals(direction.getSerializedName())) {
                        outputs[direction.get3DDataValue()] =
                                Math.max(outputs[direction.get3DDataValue()], strength);
                    }
                }
                return strength;
            }
            case "message":
                message(level, network, node, inputs[0], gameTime);
                return inputs[0];
            case "display":
                return inputs[0];
            default:
                return 0L;
        }
    }

    @Nullable
    private static StackKey itemOf(LogicPlan.Node node) {
        String item = node.param("item");
        return item.isEmpty() ? null : StackKey.decode(item);
    }

    private long noItem(LogicPlan.Node node) {
        errors.put(node.id, "noitem");
        return 0L;
    }

    private static long stockOf(SccNetworkView network, StackKey key) {
        if (SubstanceItem.is(key)) {
            Fluid fluid = SubstanceItem.fluidOf(key);
            if (fluid != null) {
                return network.fluidContents().getOrDefault(fluid, 0L);
            }
        }
        return network.count(key);
    }

    /**
     * Outstanding amount of {@code key} across active terminal jobs. The
     * original asked each {@code CraftJob.outstanding} (TerminalBlockEntity.java:495);
     * the port job only knows its target and ordered amount, so a matching target
     * counts its full remaining order.
     */
    private static long onOrder(SccNetworkView network, StackKey key) {
        long total = 0L;
        for (BlockPos pos : network.terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(network.level(), pos);
            if (terminal == null) {
                continue;
            }
            for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                if (job.terminal() || job.targetKey().isEmpty()) {
                    continue;
                }
                StackKey target = StackKey.decode(job.targetKey());
                if (target != null && (target.equals(key) || target.item() == key.item())) {
                    total += Math.max(0L, job.amount());
                }
            }
        }
        return total;
    }

    @Nullable
    private SccTerminalBlockEntity terminalNear(@Nullable SccNetworkView network, Level level) {
        if (network == null || level == null) {
            return null;
        }
        for (BlockPos pos : network.terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
            if (terminal != null) {
                return terminal;
            }
        }
        return null;
    }

    @Nullable
    private ProcessingCalculatorBlockEntity processorOf(@Nullable SccNetworkView network, LogicPlan.Node node) {
        BlockPos pos = LogicPlan.parsePos(node.param("pos"));
        if (pos == null) {
            errors.put(node.id, "nocalc");
            return null;
        }
        if (network != null) {
            for (ProcessingCalculatorBlockEntity processor : network.processors()) {
                if (processor.getBlockPos().equals(pos) && !processor.isRemoved()) {
                    errors.remove(node.id);
                    return processor;
                }
            }
        }
        errors.put(node.id, "calcgone");
        return null;
    }

    private long machine(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node) {
        ProcessingCalculatorBlockEntity processor = processorOf(network, node);
        if (processor == null) {
            return 0L;
        }
        String what = node.param("what");
        if (!"idle".equals(what)) {
            int fill = machineFill(processor.getLevel() instanceof ServerLevel own ? own : level, processor);
            if (fill < 0) {
                errors.put(node.id, "noinventory");
                return 0L;
            }
            return "full".equals(what) ? (fill >= 100 ? 1 : 0) : fill;
        }
        boolean busy = processor.heldJob() != 0L || processor.stillWorking() || processor.machineRunning();
        return busy ? 0L : 1L;
    }

    /** Fabric replacement for the original {@code IItemHandler} occupancy probe. */
    private static int machineFill(ServerLevel level, ProcessingCalculatorBlockEntity processor) {
        BlockPos pos = processor.machinePos();
        if (pos == null || !level.isLoaded(pos)) {
            return -1;
        }
        Storage<ItemVariant> storage = ItemStorage.SIDED.find(level, pos, null);
        if (storage == null) {
            storage = ItemStorage.SIDED.find(level, pos, processor.facing().getOpposite());
        }
        if (storage == null) {
            return -1;
        }
        long used = 0L;
        long total = 0L;
        int slots = 0;
        for (StorageView<ItemVariant> slot : storage) {
            slots++;
            long capacity = Math.max(1L, Math.min(65536L, slot.getCapacity()));
            if (!slot.isResourceBlank()) {
                capacity = Math.min(capacity, Math.max(1, slot.getResource().toStack(1).getMaxStackSize()));
            }
            total += capacity;
            used += Math.min(capacity, slot.getAmount());
        }
        if (slots == 0 || total <= 0L) {
            return -1;
        }
        return (int) Math.min(100L, used * 100L / total);
    }

    /**
     * Job-end pulse adapted from the original {@code JobEndLog} query
     * (LogicCalculatorBlockEntity.java:626-662): the port scans the finished
     * jobs of the network's terminals by their last update time.
     */
    private long jobEnd(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node) {
        long[] memory = memory(node.id, 2);
        long latest = latestJobEnd(network);
        if (memory[1] != 0L && memory[0] <= latest) {
            if (memory[0] != latest && network != null) {
                StackKey item = itemOf(node);
                String what = node.param("what");
                boolean matched = false;
                for (BlockPos pos : network.terminals()) {
                    SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(network.level(), pos);
                    if (terminal == null) {
                        continue;
                    }
                    for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                        if (!job.terminal() || job.updatedAt() <= memory[0] || job.updatedAt() > latest) {
                            continue;
                        }
                        StackKey target = job.targetKey().isEmpty() ? null : StackKey.decode(job.targetKey());
                        boolean itemMatch = item == null
                                || (target != null && (target.equals(item) || target.item() == item.item()));
                        boolean cancelled = SccCraftJobQueue.Status.CANCELLED.key().equals(job.status());
                        boolean ok = SccCraftJobQueue.Status.COMPLETED.key().equals(job.status());
                        if (itemMatch && !cancelled
                                && (!"done".equals(what) || ok)
                                && (!"failed".equals(what) || !ok)) {
                            matched = true;
                        }
                    }
                }
                memory[0] = latest;
                return matched ? 1L : 0L;
            }
            return 0L;
        }
        memory[0] = latest;
        memory[1] = 1L;
        return 0L;
    }

    private static long latestJobEnd(@Nullable SccNetworkView network) {
        long latest = 0L;
        if (network == null) {
            return latest;
        }
        for (BlockPos pos : network.terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(network.level(), pos);
            if (terminal == null) {
                continue;
            }
            for (SccCraftJobQueue.Job job : terminal.craftJobs().jobs()) {
                if (job.terminal()) {
                    latest = Math.max(latest, job.updatedAt());
                }
            }
        }
        return latest;
    }

    private long players(ServerLevel level, LogicPlan.Node node) {
        String name = node.param("name").trim();
        if (!"near".equals(node.param("what"))) {
            if (name.isEmpty()) {
                return level.getServer().getPlayerList().getPlayerCount();
            }
            return level.getServer().getPlayerList().getPlayerByName(name) != null ? 1L : 0L;
        }
        double range = Math.max(1L, Math.min(LogicPlan.MAX_RANGE, node.num("range")));
        Vec3 center = Vec3.atCenterOf(worldPosition);
        long count = 0L;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator()
                    && !(player.distanceToSqr(center) > range * range)
                    && (name.isEmpty() || player.getGameProfile().getName().equalsIgnoreCase(name))) {
                count++;
            }
        }
        return count;
    }

    private long calcSwitch(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node,
                            long input, long gameTime) {
        ProcessingCalculatorBlockEntity processor = processorOf(network, node);
        if (processor == null) {
            return 0L;
        }
        long[] memory = memory(node.id, 1);
        if (input == 0L) {
            processor.holdByLogic(gameTime + 20L + 5L);
            memory[0] = 1L;
            return 0L;
        }
        if (memory[0] != 0L) {
            processor.holdByLogic(0L);
        }
        memory[0] = 0L;
        return processor.logicPaused() ? 0L : 1L;
    }

    private long surplus(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node, long input) {
        if (input == 0L) {
            return 0L;
        }
        StackKey key = itemOf(node);
        if (key == null || network == null) {
            return noItem(node);
        }
        if (SubstanceItem.is(key)) {
            errors.put(node.id, "nofluid");
            return 0L;
        }
        long keep = Math.max(0L, node.num("keep"));
        long excess = network.count(key) - keep;
        if (excess <= 0L) {
            errors.remove(node.id);
            return 0L;
        }
        int limit = (int) Math.min(excess, Math.max(1L, Math.min(LogicPlan.MAX_RATE, node.num("rate"))));
        int maxStack = Math.max(1, key.display().getMaxStackSize());
        if (node.num("destroy") == 1L) {
            int destroyed = 0;
            while (destroyed < limit) {
                ItemStack taken = network.extractFree(key, key.stack(Math.min(maxStack, limit - destroyed)), Math.min(maxStack, limit - destroyed), false);
                if (taken.isEmpty()) {
                    break;
                }
                destroyed += taken.getCount();
            }
            if (destroyed > 0) {
                markStale();
                errors.remove(node.id);
                long[] memory = memory(node.id, 1);
                if (level.getGameTime() - memory[0] > 1200L) {
                    memory[0] = level.getGameTime();
                    SccLog.info("logic", "surplus node " + node.id + " at " + worldPosition.toShortString()
                            + " destroyed " + destroyed + "x " + RecipeUtil.nameOf(key) + " (destroy setting on)");
                }
            }
            return destroyed;
        }
        Direction side = sideOf(node.param("side"));
        BlockPos targetPos = worldPosition.relative(side);
        if (level.getBlockEntity(targetPos) instanceof SccNetworkBlockEntity) {
            errors.put(node.id, "loop");
            return 0L;
        }
        for (SccStorageConnectorBlockEntity connector : network.connectors()) {
            if (targetPos.equals(connector.storagePos())) {
                errors.put(node.id, "loop");
                return 0L;
            }
        }
        Storage<ItemVariant> target = ItemStorage.SIDED.find(level, targetPos, side.getOpposite());
        if (target == null) {
            errors.put(node.id, "notarget");
            return 0L;
        }
        int moved = 0;
        while (moved < limit) {
            int want = Math.min(maxStack, limit - moved);
            ItemStack stack = key.stack(want);
            long fits;
            try (Transaction transaction = Transaction.openOuter()) {
                fits = target.insert(ItemVariant.of(stack), want, transaction);
                transaction.abort();
            }
            if (fits <= 0L) {
                break;
            }
            ItemStack extracted = network.extractFree(key, key.stack((int) fits), (int) fits, false);
            if (extracted.isEmpty()) {
                break;
            }
            long inserted;
            try (Transaction transaction = SccTransactions.open()) {
                inserted = target.insert(ItemVariant.of(extracted), extracted.getCount(), transaction);
                if (inserted > 0L) {
                    transaction.commit();
                }
            }
            moved += (int) inserted;
            if (inserted < extracted.getCount()) {
                ItemStack leftover = extracted.copyWithCount((int) (extracted.getCount() - inserted));
                ItemStack rest = network.insert(leftover, false);
                if (!rest.isEmpty()) {
                    Block.popResource(level, worldPosition, rest);
                }
                break;
            }
        }
        if (moved > 0) {
            markStale();
        }
        if (moved == 0) {
            errors.put(node.id, "targetfull");
        } else {
            errors.remove(node.id);
        }
        return moved;
    }

    private static Direction sideOf(String name) {
        for (Direction side : Direction.values()) {
            if (side.getSerializedName().equals(name)) {
                return side;
            }
        }
        return Direction.DOWN;
    }

    /**
     * The port's view reads live stores, so the original {@code markStale()}
     * flag (NetworkView.java:960) has no cached state to invalidate here.
     */
    private void markStale() {
    }

    private long order(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node,
                       long input, long target, long gameTime) {
        long[] memory = memory(node.id, 5);
        boolean rising = input != 0L && memory[0] == 0L;
        memory[0] = input != 0L ? 1L : 0L;
        StackKey key = itemOf(node);
        if (key == null || network == null) {
            return noItem(node);
        }
        watchJob(network, node, memory, gameTime);
        Long jobId = jobs.get(node.id);
        if (memory[2] > gameTime || jobId != null) {
            return 1L;
        }
        memory[2] = 0L;
        boolean edge = "edge".equals(node.param("mode"));
        if (!edge && (input == 0L || target - stockOf(network, key) - onOrder(network, key) <= 0L)) {
            if (errors.remove(node.id) != null && (memory[3] > 0L || memory[4] > 0L)) {
                memory[1] = Math.min(memory[1], gameTime);
            }
            gapBase.remove(node.id);
            memory[3] = 0L;
            memory[4] = 0L;
            return 0L;
        }
        if (gameTime < memory[1] && memory[3] > 0L && gameTime % 100L < 10L
                && gapFilled(network, node.id, errors.get(node.id))) {
            memory[1] = gameTime;
        }
        if (gameTime < memory[1]) {
            return 0L;
        }
        long amount;
        if (edge) {
            if (!rising) {
                return 0L;
            }
            amount = Math.max(1L, node.num("amount"));
        } else {
            long missing = target - stockOf(network, key) - onOrder(network, key);
            if (missing <= 0L) {
                errors.remove(node.id);
                memory[3] = 0L;
                return 0L;
            }
            missing = Math.min(missing, MAX_ORDER);
            long batch = Math.max(0L, Math.min(99999L, node.num("batch")));
            if (batch > 0L) {
                missing = (missing + batch - 1L) / batch * batch;
            }
            amount = missing;
        }
        amount = Math.max(1L, Math.min(amount, MAX_ORDER));
        SccTerminalBlockEntity terminal = terminalNear(network, level);
        if (terminal == null) {
            errors.put(node.id, "noterminal");
            memory[1] = gameTime + 100L;
            return 0L;
        }
        ServerPlayer owner = this.owner == null ? null : level.getServer().getPlayerList().getPlayer(this.owner);
        // The port's FuelOrders.request has no routes argument (FuelOrders.java:86);
        // the original passed this.routesOf(node) through to the planner.
        if (!FuelOrders.request(level, worldPosition, network, key, (int) amount,
                FuelOrders.logicRow(node.id), owner)) {
            errors.put(node.id, "noplanner");
            memory[1] = gameTime + 100L;
            return 0L;
        }
        memory[2] = gameTime + ANSWER_TIMEOUT;
        memory[1] = gameTime + Math.max(1L, Math.min(86400L, node.num("cooldown"))) * 20L;
        return 1L;
    }

    /** Watches a started order job and mirrors its failure backoff into the node memory. */
    private void watchJob(SccNetworkView network, LogicPlan.Node node, long[] memory, long gameTime) {
        Long jobId = jobs.get(node.id);
        if (jobId == null) {
            return;
        }
        // SccNetworkView.jobById only returns active jobs, so a finished job is
        // resolved directly on the terminals to observe its final status.
        SccCraftJobQueue.Job job = findJob(network, jobId);
        if (job == null) {
            jobs.remove(node.id);
            return;
        }
        if (!job.terminal()) {
            return;
        }
        jobs.remove(node.id);
        String status = job.status() == null ? "" : job.status();
        if (!SccCraftJobQueue.Status.CANCELLED.key().equals(status)
                && SccCraftJobQueue.Status.FAILED.key().equals(status)) {
            memory[4] = Math.min(memory[4] + 1L, 30L);
            int backoff = (int) Math.min(MAX_BACKOFF, 30L << (int) Math.min(memory[4] - 1L, 5L));
            memory[1] = Math.max(memory[1], gameTime + backoff * 20L);
            errors.put(node.id, status);
        } else {
            memory[4] = 0L;
            errors.remove(node.id);
        }
    }

    @Nullable
    private static SccCraftJobQueue.Job findJob(@Nullable SccNetworkView network, long id) {
        if (network == null) {
            return null;
        }
        for (BlockPos pos : network.terminals()) {
            SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(network.level(), pos);
            if (terminal == null) {
                continue;
            }
            SccCraftJobQueue.Job job = terminal.craftJobs().byId(id);
            if (job != null) {
                return job;
            }
        }
        return null;
    }

    /**
     * Starts an order from a requester plan text.
     *
     * <p>The original parsed and verified the client {@code CraftJob}
     * (LogicCalculatorBlockEntity.java:964-1039, CraftJob.java:5026). This port
     * has no {@code CraftJob}; the plan is reduced to its trailing target and
     * promised amount and re-planned server-side by
     * {@link SccServerRecipePlanner}, exactly like the port's craft plan handler
     * (PlatformNetwork.java:900). The requester plan payload itself is not
     * ported, so this method has no caller yet.</p>
     */
    public void acceptPlan(int nodeId, String planText, ServerPlayer player) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        LogicPlan.Node node = plan.node(nodeId);
        if (node == null || !"order".equals(node.type)) {
            return;
        }
        long gameTime = serverLevel.getGameTime();
        long[] memory = memory(node.id, 5);
        if (memory[2] <= gameTime) {
            return;
        }
        memory[2] = 0L;
        if (planText == null || planText.isBlank()) {
            refused(node, memory, gameTime, "norecipe");
            return;
        }
        if (planText.startsWith("#route:")) {
            StringBuilder text = new StringBuilder();
            for (String line : planText.substring("#route:".length()).split("\n")) {
                if (!line.isBlank()) {
                    if (text.length() > 0) {
                        text.append(", ");
                    }
                    text.append(line.trim());
                }
            }
            refused(node, memory, gameTime, text.toString());
            return;
        }
        if (planText.startsWith("#gap:")) {
            refused(node, memory, gameTime, gapText(planText.substring("#gap:".length())));
            return;
        }
        StackKey target = null;
        long amount = 0L;
        for (String line : planText.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            CraftStep step = CraftStep.decode(line.trim());
            if (step == null || step.output() == null) {
                target = null;
                break;
            }
            if (target != null && !target.equals(step.output())) {
                amount = 0L;
            }
            target = step.output();
            long promised = Math.max(1L, step.promised());
            amount = amount > Long.MAX_VALUE - promised ? Long.MAX_VALUE : amount + promised;
        }
        if (target == null) {
            refused(node, memory, gameTime, "norecipe");
            return;
        }
        SccNetworkView network = network();
        SccTerminalBlockEntity terminal = terminalNear(network, serverLevel);
        if (terminal == null) {
            errors.put(node.id, "noterminal");
            return;
        }
        long capped = Math.max(1L, Math.min(SccCraftJobQueue.MAX_AMOUNT, amount));
        SccServerRecipePlanner.Outcome outcome = SccServerRecipePlanner.plan(
                serverLevel, terminal.getBlockPos(), target.encode(), capped, player.getUUID());
        if (!outcome.successful()) {
            refused(node, memory, gameTime, outcome.status());
            return;
        }
        SccCraftJobQueue.Job job = outcome.job();
        if (!job.missing().isEmpty()) {
            StringBuilder missing = new StringBuilder();
            for (SccCraftJobQueue.Requirement requirement : job.missing()) {
                if (missing.length() > 0) {
                    missing.append('\n');
                }
                missing.append(requirement.key()).append('=').append(requirement.amount());
            }
            refused(node, memory, gameTime, gapText(missing.toString()));
            return;
        }
        jobs.put(node.id, job.id());
        memory[3] = 0L;
        errors.remove(node.id);
        StackKey planned = StackKey.decode(job.targetKey());
        SccLog.info("logic", "order node " + node.id + " at " + worldPosition.toShortString()
                + ": " + job.amount() + "x " + (planned == null ? job.targetKey() : RecipeUtil.nameOf(planned))
                + " - planned by " + player.getGameProfile().getName());
    }

    private void refused(LogicPlan.Node node, long[] memory, long gameTime, String reason) {
        memory[3] = Math.min(memory[3] + 1L, 30L);
        int backoff = (int) Math.min(MAX_BACKOFF, 30L << (int) Math.min(memory[3] - 1L, 4L));
        backoff = (int) Math.max(backoff, Math.min(86400L, node.num("cooldown")));
        memory[1] = Math.max(memory[1], gameTime + backoff * 20L);
        errors.put(node.id, reason);
        SccLog.info("logic", "order node " + node.id + " at " + worldPosition.toShortString()
                + ": no plan (" + reason.replace('\u0001', ' ').replace('\n', ' ')
                + ") - next try in " + backoff + " s");
    }

    private boolean gapFilled(SccNetworkView network, int nodeId, @Nullable String error) {
        if (error == null || !error.startsWith("missing\u0001")) {
            return false;
        }
        String text = error.substring("missing\u0001".length());
        if (text.isEmpty()) {
            return false;
        }
        Map<String, Long> base = gapBase.get(nodeId);
        if (base != null && Long.valueOf(error.hashCode()).equals(base.get("\u0000err"))) {
            for (String entry : text.split("\u0002")) {
                int at = entry.indexOf("x i:");
                if (at <= 0) {
                    return false;
                }
                StackKey key = StackKey.decode(entry.substring(at + 4));
                if (key == null) {
                    return false;
                }
                long needed;
                try {
                    needed = Long.parseLong(entry.substring(0, at).trim());
                } catch (NumberFormatException failure) {
                    return false;
                }
                Long recorded = base.get(entry.substring(at + 4));
                if (recorded == null || stockOf(network, key) < recorded + needed) {
                    return false;
                }
            }
            gapBase.remove(nodeId);
            return true;
        }
        base = new HashMap<>();
        base.put("\u0000err", (long) error.hashCode());
        for (String entry : text.split("\u0002")) {
            int at = entry.indexOf("x i:");
            if (at <= 0) {
                return false;
            }
            StackKey key = StackKey.decode(entry.substring(at + 4));
            if (key == null) {
                return false;
            }
            base.put(entry.substring(at + 4), stockOf(network, key));
        }
        gapBase.put(nodeId, base);
        return false;
    }

    private static String gapText(String text) {
        StringBuilder builder = new StringBuilder();
        int count = 0;
        for (String line : text.split("\n")) {
            int at = line.lastIndexOf('=');
            if (at > 0) {
                if (count++ >= 4) {
                    break;
                }
                if (builder.length() > 0) {
                    builder.append('\u0002');
                }
                builder.append(line, at + 1, line.length()).append("x ").append("i:").append(line, 0, at);
            }
        }
        return builder.toString();
    }

    private void message(ServerLevel level, @Nullable SccNetworkView network, LogicPlan.Node node,
                         long input, long gameTime) {
        long[] memory = memory(node.id, 2);
        boolean rising = input != 0L && memory[0] == 0L;
        memory[0] = input != 0L ? 1L : 0L;
        if (rising && gameTime >= memory[1]) {
            memory[1] = gameTime + Math.max(1L, Math.min(86400L, node.num("cooldown"))) * 20L;
            String text = node.param("text");
            if (text.length() > LogicPlan.MAX_MESSAGE) {
                text = text.substring(0, LogicPlan.MAX_MESSAGE);
            }
            MutableComponent message = Component.translatable("scc.msg.logic.message",
                    SccLabels.title(level, worldPosition, "block.scc.logic_calculator"), Component.literal(text));
            boolean bar = "bar".equals(node.param("style"));
            ArrayList<ServerPlayer> receivers = new ArrayList<>();
            if ("all".equals(node.param("to"))) {
                for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
                    if (SccSecurity.may(player, network, SccSecurity.Right.TAKE)) {
                        receivers.add(player);
                    }
                }
            } else if (owner != null) {
                ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
                if (player != null) {
                    receivers.add(player);
                }
            }
            for (ServerPlayer player : receivers) {
                player.displayClientMessage(message, bar);
            }
        }
    }

    public void watch(ServerPlayer player) {
        if (level != null) {
            viewers.put(player.getUUID(), level.getGameTime() + VIEWER_TTL);
        }
    }

    public void unwatch(ServerPlayer player) {
        viewers.remove(player.getUUID());
    }

    private void sendLive(ServerLevel level, long gameTime) {
        if (viewers.isEmpty()) {
            return;
        }
        String text = null;
        Iterator<Entry<UUID, Long>> iterator = viewers.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry<UUID, Long> entry = iterator.next();
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player != null && entry.getValue() >= gameTime && player.level() == level) {
                if (text == null) {
                    text = liveText();
                }
                PlatformNetwork.sendToPlayer(player, new LogicPayload(worldPosition, LogicPayload.LIVE, text, ""));
            } else {
                iterator.remove();
            }
        }
    }

    public String liveText() {
        StringBuilder text = new StringBuilder(64 + values.size() * 12);
        text.append("S\t").append(activeActions).append('\t').append(errors.size()).append('\n');
        for (Entry<Integer, long[]> entry : values.entrySet()) {
            if (entry.getValue().length != 0) {
                text.append("V\t").append(entry.getKey()).append('\t').append(entry.getValue()[0]).append('\n');
            }
        }
        for (Entry<Integer, String> entry : errors.entrySet()) {
            text.append("E\t").append(entry.getKey()).append('\t')
                    .append(entry.getValue().replace('\n', ' ')).append('\n');
        }
        for (LogicPlan.Node node : plan.nodes) {
            if ("blink".equals(node.type)) {
                long[] memory = state.get(node.id);
                if (memory != null && memory.length > 0 && memory[0] != 0L) {
                    text.append("B\t").append(node.id).append("\t1\n");
                }
            }
        }
        return text.toString();
    }

    public String processorsText() {
        if (level == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        int count = 0;
        for (ProcessingCalculatorBlockEntity processor : network().processors()) {
            if (!processor.isRemoved() && count++ < 256) {
                if (text.length() > 0) {
                    text.append('\u0002');
                }
                String machine = processor.machineId();
                text.append(LogicPlan.posText(processor.getBlockPos()))
                        .append('\u0001')
                        .append(processor.label().replace('\u0001', ' ').replace('\u0002', ' ').replace('\n', ' '))
                        .append('\u0001')
                        .append(machine == null ? "" : machine.toString());
            }
        }
        return text.toString();
    }

    public String machinesText() {
        if (level == null) {
            return "";
        }
        SccNetworkView network = network();
        StringBuilder machines = new StringBuilder();
        for (SccNetworkView.MachineEndpoint machine : network.machines()) {
            if (machines.length() > 0) {
                machines.append(' ');
            }
            machines.append(machine.alias());
        }
        // The original read the nearest terminal's machines and trades
        // (TerminalBlockEntity.java:529-539); this port lists the network's
        // machine endpoints and has no trades source.
        return machines.toString();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, Provider registries) {
        super.saveAdditional(tag, registries);
        ControllerRegistry.putText(tag, "plan", planText);
        CompoundTag memory = new CompoundTag();
        for (Entry<Integer, long[]> entry : state.entrySet()) {
            memory.putLongArray(Integer.toString(entry.getKey()), entry.getValue());
        }
        tag.put("memory", memory);
        tag.putIntArray("signal", signal.clone());
        if (owner != null) {
            tag.putUUID("owner", owner);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, Provider registries) {
        super.loadAdditional(tag, registries);
        String text = tag.contains("plan") ? ControllerRegistry.getText(tag, "plan") : "";
        LogicPlan decoded = LogicPlan.decode(text);
        if (decoded == null || decoded.validate() != null) {
            decoded = new LogicPlan();
            text = "SCCLOGIC1\n";
        }
        plan = new LogicPlan();
        setPlan(decoded, text);
        state.clear();
        CompoundTag memory = tag.getCompound("memory");
        for (String key : memory.getAllKeys()) {
            try {
                state.put(Integer.parseInt(key), memory.getLongArray(key));
            } catch (NumberFormatException ignored) {
            }
        }
        int[] saved = tag.getIntArray("signal");
        for (int side = 0; side < 6; side++) {
            signal[side] = side < saved.length ? Math.max(0, Math.min(15, saved[side])) : 0;
        }
        owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
    }

    @Override
    public CompoundTag getUpdateTag(Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        tag.remove("plan");
        tag.remove("memory");
        tag.putInt("nodes", plan.nodes.size());
        return tag;
    }
}
