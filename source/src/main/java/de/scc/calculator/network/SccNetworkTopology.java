package de.scc.calculator.network;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Deterministic, bounded six-direction graph traversal for the SCC network. */
public final class SccNetworkTopology {
    public static final int DEFAULT_MAX_NODES = 4096;
    public static final int ALL_PORTS = 0x3F;

    private SccNetworkTopology() { }

    public enum Kind { CABLE, STORAGE, TERMINAL, MACHINE, DEVICE }

    public record Cell(int x, int y, int z) {
        public Cell offset(int dx, int dy, int dz) { return new Cell(x + dx, y + dy, z + dz); }
    }

    /**
     * connectionMask bits follow Minecraft Direction.get3DDataValue():
     * DOWN=0, UP=1, NORTH=2, SOUTH=3, WEST=4, EAST=5.
     */
    public record Node(Cell position, Kind kind, String machineAlias, int connectionMask,
                       boolean conducts) {
        public Node(Cell position, Kind kind) { this(position, kind, "", ALL_PORTS, true); }
        public Node(Cell position, Kind kind, String machineAlias) {
            this(position, kind, machineAlias, ALL_PORTS, true);
        }
        public Node(Cell position, Kind kind, String machineAlias, int connectionMask) {
            this(position, kind, machineAlias, connectionMask, true);
        }
        public Node {
            Objects.requireNonNull(position, "position");
            Objects.requireNonNull(kind, "kind");
            machineAlias = machineAlias == null ? "" : machineAlias.strip();
            connectionMask &= ALL_PORTS;
            if (kind != Kind.MACHINE) machineAlias = "";
        }
        public boolean connects(int directionBit) { return (connectionMask & (1 << directionBit)) != 0; }
    }

    public record Result(List<Node> nodes, boolean truncated) {
        public Result { nodes = nodes == null ? List.of() : List.copyOf(nodes); }
        public int nodeCount() { return nodes.size(); }
        public int cableCount() { return count(Kind.CABLE); }
        public int storageCount() { return count(Kind.STORAGE); }
        public int terminalCount() { return count(Kind.TERMINAL); }
        public int machineCount() { return count(Kind.MACHINE); }
        public int deviceCount() { return count(Kind.DEVICE); }
        private int count(Kind kind) {
            int count = 0;
            for (Node node : nodes) if (node.kind() == kind) count++;
            return count;
        }
        public List<Cell> storagePositions() {
            List<Cell> result = new ArrayList<>();
            for (Node node : nodes) if (node.kind() == Kind.STORAGE) result.add(node.position());
            return Collections.unmodifiableList(result);
        }
    }

    /** Rejects one graph step; used for subnet edges that must not be crossed. */
    @FunctionalInterface
    public interface Edge {
        boolean blocks(Cell from, Cell to);
    }

    /**
     * Scans like the original NetworkScanner: two adjacent network nodes join
     * when both conduct (NetworkBlockEntity.joins), not when both faces happen
     * to expose a reciprocal port. Unloaded cells are rejected by the caller's
     * lookup and are never force-loaded here.
     */
    public static Result scan(Cell start, Function<Cell, Node> lookup, int maxNodes) {
        return scan(start, lookup, maxNodes, (from, to) -> false);
    }

    /** Same scan with an edge rule (the original SubnetPort isolation). */
    public static Result scan(Cell start, Function<Cell, Node> lookup, int maxNodes, Edge edge) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(edge, "edge");
        int limit = Math.max(1, Math.min(DEFAULT_MAX_NODES, maxNodes));
        Node first = lookup.apply(start);
        if (first == null) return new Result(List.of(), false);
        if (!start.equals(first.position())) {
            throw new IllegalArgumentException("Node lookup returned a different position for the requested cell");
        }

        ArrayDeque<Node> pending = new ArrayDeque<>();
        Set<Cell> visited = new HashSet<>();
        List<Node> result = new ArrayList<>();
        pending.add(first);
        visited.add(start);
        result.add(first);
        boolean truncated = false;

        // Each tuple: dx, dy, dz, outgoing face bit.
        final int[][] directions = {
                {0, -1, 0, 0}, {0, 1, 0, 1},
                {0, 0, -1, 2}, {0, 0, 1, 3},
                {-1, 0, 0, 4}, {1, 0, 0, 5}
        };

        while (!pending.isEmpty() && !truncated) {
            Node current = pending.removeFirst();
            // Non-conducting endpoints (for example adapter-recognized machines)
            // are valid leaves, but they must not bridge two independent cable
            // networks through a shared block position. The rule also applies
            // when such a node is the scan origin.
            if (!current.conducts()) continue;
            for (int[] direction : directions) {
                Cell next = current.position().offset(direction[0], direction[1], direction[2]);
                if (visited.contains(next)) continue;
                Node candidate = lookup.apply(next);
                if (candidate == null) continue;
                if (!next.equals(candidate.position())) {
                    throw new IllegalArgumentException("Node lookup returned a different position for " + next);
                }
                if (!joins(current, candidate, direction[3])) continue;
                if (edge.blocks(current.position(), next)) continue;
                if (result.size() >= limit) {
                    truncated = true;
                    break;
                }
                visited.add(next);
                result.add(candidate);
                if (candidate.conducts()) pending.addLast(candidate);
            }
        }
        return new Result(result, truncated);
    }

    /**
     * Original NetworkBlockEntity.joins: adjacent network parts connect when
     * both conduct. Machine endpoints are a port-only adaptation (the original
     * never puts an external machine in the graph), so they attach through a
     * face the neighbouring network part actually exposes.
     */
    private static boolean joins(Node current, Node candidate, int outgoingBit) {
        if (candidate.kind() == Kind.MACHINE && !candidate.conducts()) {
            return current.connects(outgoingBit);
        }
        return current.conducts() && candidate.conducts();
    }
}
