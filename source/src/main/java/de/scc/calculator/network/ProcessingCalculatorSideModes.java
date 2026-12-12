package de.scc.calculator.network;

import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;

/**
 * Per-side routing table shared by the Processing and Transfer Calculator
 * families (the original {@code SideModes} helper).
 *
 * <p>Three resources are tracked independently: items, fluids and chemicals.
 * A resource with no manual entry is automatic: only the machine-facing side is
 * used for input and output. Cycling a side turns the whole resource manual, so
 * an explicit choice is never silently overridden by the automatic default.</p>
 */
public final class ProcessingCalculatorSideModes {
    public static final int RESOURCE_ITEM = 0;
    public static final int RESOURCE_FLUID = 1;
    public static final int RESOURCE_CHEMICAL = 2;
    public static final int RESOURCES = 3;

    public static final int MODE_AUTO = 0;
    public static final int MODE_OFF = 1;
    public static final int MODE_IN = 2;
    public static final int MODE_OUT = 3;
    public static final int MODE_BOTH = 4;
    public static final int MODE_FUEL = 5;

    private final int[][] modes = new int[RESOURCES][6];
    private final boolean[] manual = new boolean[RESOURCES];

    public int get(int resource, Direction side) {
        if (!valid(resource) || side == null) return MODE_AUTO;
        return modes[resource][side.ordinal()];
    }

    public boolean manual(int resource) {
        return valid(resource) && manual[resource];
    }

    public void set(int resource, Direction side, int mode) {
        if (!valid(resource) || side == null) return;
        int bounded = Math.max(MODE_AUTO, Math.min(MODE_FUEL, mode));
        modes[resource][side.ordinal()] = bounded;
        if (bounded != MODE_AUTO) manual[resource] = true;
    }

    /** Cycles one side: auto -> in -> out -> both -> fuel (optional) -> off -> auto. */
    public void cycle(int resource, Direction side, boolean fuelAllowed, boolean backwards) {
        if (!valid(resource) || side == null) return;
        int current = modes[resource][side.ordinal()];
        int next = current;
        for (int attempt = 0; attempt < 6; attempt++) {
            next = backwards ? previous(next) : following(next);
            if (next != MODE_FUEL || fuelAllowed) break;
        }
        modes[resource][side.ordinal()] = next;
        manual[resource] = anyManual(resource);
    }

    public void cycleAll(int resource, boolean fuelAllowed) {
        if (!valid(resource)) return;
        for (Direction side : Direction.values()) {
            int current = modes[resource][side.ordinal()];
            int next = following(current);
            if (next == MODE_FUEL && !fuelAllowed) next = following(next);
            modes[resource][side.ordinal()] = next;
        }
        manual[resource] = anyManual(resource);
    }

    public void allOff(int resource) {
        if (!valid(resource)) return;
        for (Direction side : Direction.values()) modes[resource][side.ordinal()] = MODE_OFF;
        manual[resource] = true;
    }

    public void reset(int resource) {
        if (!valid(resource)) return;
        for (Direction side : Direction.values()) modes[resource][side.ordinal()] = MODE_AUTO;
        manual[resource] = false;
    }

    /**
     * Whether items of the resource may enter from this side.
     * Automatic mode only feeds the machine-facing side.
     */
    public boolean input(int resource, Direction side, Direction machineSide) {
        if (!valid(resource) || side == null) return false;
        if (!manual[resource]) return side == machineSide;
        int mode = modes[resource][side.ordinal()];
        return mode == MODE_IN || mode == MODE_BOTH || mode == MODE_FUEL;
    }

    /** Whether items of the resource may leave through this side. */
    public boolean output(int resource, Direction side, Direction machineSide) {
        if (!valid(resource) || side == null) return false;
        if (!manual[resource]) return side == machineSide;
        int mode = modes[resource][side.ordinal()];
        return mode == MODE_OUT || mode == MODE_BOTH;
    }

    public boolean fuel(int resource, Direction side) {
        return valid(resource) && side != null && modes[resource][side.ordinal()] == MODE_FUEL;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        for (int resource = 0; resource < RESOURCES; resource++) {
            if (!manual[resource]) continue;
            StringBuilder encoded = new StringBuilder(12);
            for (Direction side : Direction.values()) {
                encoded.append((char) ('0' + modes[resource][side.ordinal()]));
            }
            tag.putString("r" + resource, encoded.toString());
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        for (int resource = 0; resource < RESOURCES; resource++) {
            manual[resource] = false;
            for (Direction side : Direction.values()) modes[resource][side.ordinal()] = MODE_AUTO;
            String encoded = tag.getString("r" + resource);
            if (encoded.length() != 6) continue;
            boolean any = false;
            for (Direction side : Direction.values()) {
                char value = encoded.charAt(side.ordinal());
                int mode = value < '0' || value > '9' ? MODE_AUTO : value - '0';
                mode = Math.min(MODE_FUEL, mode);
                modes[resource][side.ordinal()] = mode;
                any |= mode != MODE_AUTO;
            }
            manual[resource] = any;
        }
    }

    public static String modeName(int mode) {
        return switch (mode) {
            case MODE_OFF -> "off";
            case MODE_IN -> "in";
            case MODE_OUT -> "out";
            case MODE_BOTH -> "both";
            case MODE_FUEL -> "fuel";
            default -> "auto";
        };
    }

    public static int following(int mode) {
        return switch (mode) {
            case MODE_AUTO -> MODE_IN;
            case MODE_IN -> MODE_OUT;
            case MODE_OUT -> MODE_BOTH;
            case MODE_BOTH -> MODE_FUEL;
            case MODE_FUEL -> MODE_OFF;
            default -> MODE_AUTO;
        };
    }

    public static int previous(int mode) {
        return switch (mode) {
            case MODE_AUTO -> MODE_OFF;
            case MODE_OFF -> MODE_FUEL;
            case MODE_FUEL -> MODE_BOTH;
            case MODE_BOTH -> MODE_OUT;
            case MODE_OUT -> MODE_IN;
            default -> MODE_AUTO;
        };
    }

    private boolean anyManual(int resource) {
        for (Direction side : Direction.values()) {
            if (modes[resource][side.ordinal()] != MODE_AUTO) return true;
        }
        return false;
    }

    private static boolean valid(int resource) {
        return resource >= 0 && resource < RESOURCES;
    }
}
