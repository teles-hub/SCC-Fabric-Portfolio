package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import de.scc.calculator.platform.SccMachineAdapters;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Minecraft world adapter for the bounded, dimension-local SCC topology scan. */
public final class SccNetworkScanner {
    public static final int MAX_NODES = SccNetworkTopology.DEFAULT_MAX_NODES;
    private SccNetworkScanner() { }

    public static SccNetworkView scan(Level level, BlockPos origin) {
        if (level == null || origin == null || !level.hasChunkAt(origin)) return SccNetworkView.empty(level, origin);
        return SccNetworkView.from(level, origin, topology(level, origin));
    }

    /**
     * Bounded graph walk only. The result is origin-independent and can be
     * shared between every node of the same component. A walk that reaches an
     * unloaded chunk is reported as truncated (fail-closed): the component may
     * continue there, so consumers must not trust the view as complete.
     */
    public static SccNetworkTopology.Result topology(Level level, BlockPos origin) {
        if (level == null || origin == null || !level.hasChunkAt(origin)) {
            return new SccNetworkTopology.Result(List.of(), false);
        }
        SccNetworkTopology.Cell start = cell(origin);
        boolean[] cutByUnloaded = { false };
        SccNetworkTopology.Result result = SccNetworkTopology.scan(start, cell -> {
            BlockPos pos = new BlockPos(cell.x(), cell.y(), cell.z());
            // Unloaded chunks are simply outside this snapshot, like the original
            // asleep sites: they never force a load. Remember the cut so the
            // result is flagged truncated instead of silently partial.
            if (!level.hasChunkAt(pos)) {
                cutByUnloaded[0] = true;
                return null;
            }
            BlockEntity blockEntity = level.getBlockEntity(pos);
            if (blockEntity instanceof SccCableBusBlockEntity bus) {
                // A bus without a cable (or gated by a hosted toggle bus) still
                // owns its hosted parts; it is a node but does not conduct.
                boolean conducts = bus.conducts();
                return new SccNetworkTopology.Node(cell, SccNetworkTopology.Kind.CABLE, "",
                        portMask(bus, conducts), conducts);
            }
            if (blockEntity instanceof SccCableBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.CABLE, blockEntity, "");
            }
            if (blockEntity instanceof SccRedstoneEmitterBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.DEVICE, blockEntity, "");
            }
            if (blockEntity instanceof SccRequesterBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.DEVICE, blockEntity, "");
            }
            // Specific endpoint categories must be classified before the
            // generic SccNetworkBlockEntity fallback; every storage and
            // terminal type extends that base class in production.
            if (blockEntity instanceof SccStorageBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.STORAGE, blockEntity, "");
            }
            if (blockEntity instanceof SccStorageConnectorBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.STORAGE, blockEntity, "");
            }
            if (blockEntity instanceof StarQuarryBlockEntity) {
                return new SccNetworkTopology.Node(cell, SccNetworkTopology.Kind.MACHINE,
                        "scc:star_quarry", SccNetworkTopology.ALL_PORTS);
            }
            if (blockEntity instanceof SccTerminalBlockEntity
                    || blockEntity instanceof SccWirelessTransmitterBlockEntity
                    || blockEntity instanceof SccWirelessReceiverBlockEntity) {
                return node(cell, SccNetworkTopology.Kind.TERMINAL, blockEntity, "");
            }
            // Any remaining SCC network block entity is a device endpoint
            // (interface, matter link, toggle bus, security terminal,
            // constructors, collectors, sockets, lifts, accelerators).
            if (blockEntity instanceof SccNetworkBlockEntity network) {
                // Toggle buses stop conducting while powered, like a closed gate.
                boolean conducts = network.conducts();
                return new SccNetworkTopology.Node(cell, SccNetworkTopology.Kind.DEVICE, "",
                        portMask(network, conducts), conducts);
            }
            if (blockEntity != null) {
                ResourceLocation alias = SccMachineAdapters.machineAlias(level, pos);
                if (alias != null) return new SccNetworkTopology.Node(cell,
                        SccNetworkTopology.Kind.MACHINE, alias.toString(),
                        SccNetworkTopology.ALL_PORTS, false);
            }
            if (level.getBlockState(pos).getBlock() instanceof SccNetworkMember) {
                // Great Crafter parts are network members without a block entity,
                // like the original NetworkProxy members.
                return new SccNetworkTopology.Node(cell, SccNetworkTopology.Kind.DEVICE, "",
                        SccNetworkTopology.ALL_PORTS);
            }
            return null;
        }, MAX_NODES, (from, to) -> subnetEdge(level, from, to));
        return cutByUnloaded[0] ? new SccNetworkTopology.Result(result.nodes(), true) : result;
    }

    private static SccNetworkTopology.Node node(SccNetworkTopology.Cell cell,
            SccNetworkTopology.Kind kind, BlockEntity entity, String alias) {
        return new SccNetworkTopology.Node(cell, kind, alias, portMask(entity, true));
    }

    /** Non-conducting nodes keep zero ports so they cannot join a neighbour's network. */
    private static int portMask(BlockEntity entity, boolean conducts) {
        if (!conducts) return 0;
        return entity instanceof NetworkNode networkNode
                ? networkNode.connectionMask() : SccNetworkTopology.ALL_PORTS;
    }

    /** Original SubnetPort.edge: never cross an interface through a facing connector/transfer port. */
    private static boolean subnetEdge(Level level, SccNetworkTopology.Cell from, SccNetworkTopology.Cell to) {
        Direction direction = Direction.fromDelta(to.x() - from.x(), to.y() - from.y(), to.z() - from.z());
        if (direction == null) return false;
        return SubnetPort.edge(level.getBlockEntity(new BlockPos(from.x(), from.y(), from.z())),
                direction, level.getBlockEntity(new BlockPos(to.x(), to.y(), to.z())));
    }

    public static boolean isNode(Level level, BlockPos pos) {
        if (level == null || pos == null || !level.hasChunkAt(pos)) return false;
        BlockEntity entity = level.getBlockEntity(pos);
        return entity instanceof NetworkNode
                || (entity != null && SccMachineAdapters.machineAlias(level, pos) != null)
                || level.getBlockState(pos).getBlock() instanceof SccNetworkMember;
    }

    public static boolean adjacentNode(Level level, BlockPos pos, Direction direction) {
        if (level == null || pos == null || direction == null) return false;
        BlockPos adjacent = pos.relative(direction);
        if (!level.hasChunkAt(pos) || !level.hasChunkAt(adjacent) || !isNode(level, adjacent)) return false;
        return joins(level.getBlockEntity(pos), level.getBlockEntity(adjacent));
    }

    /** Original NetworkBlockEntity.joins: network parts join only when both conduct. */
    private static boolean joins(BlockEntity from, BlockEntity to) {
        if (from instanceof SccNetworkBlockEntity a && to instanceof SccNetworkBlockEntity b) {
            return a.conducts() && b.conducts();
        }
        return true;
    }

    private static SccNetworkTopology.Cell cell(BlockPos pos) {
        return new SccNetworkTopology.Cell(pos.getX(), pos.getY(), pos.getZ());
    }
}
