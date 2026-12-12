package de.scc.calculator.network;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

/** Immutable, dimension-bound survey selection reconstructed from the original SccSurvey record. */
public record QuarrySurvey(ResourceKey<Level> dimension, BlockPos core, Direction back, int tier,
                           int maxSide, int maxSize, int maxDepth, int minY, int maxY,
                           int[] fields, BlockPos a, BlockPos b, boolean custom) {
    public QuarrySurvey {
        if (dimension == null || core == null || back == null || !back.getAxis().isHorizontal()) {
            throw new IllegalArgumentException("Survey requires a dimension, core and horizontal orientation");
        }
        if (fields == null || fields.length != 6) throw new IllegalArgumentException("Survey needs six fields");
        if (maxSide < 1 || maxSize < 1 || maxDepth < 1 || minY > maxY) {
            throw new IllegalArgumentException("Invalid survey limits");
        }
        core = core.immutable();
        a = a == null ? null : a.immutable();
        b = b == null ? null : b.immutable();
        fields = fields.clone();
    }

    @Override public int[] fields() { return fields.clone(); }

    public SccTier sccTier() {
        SccTier[] tiers = SccTier.values();
        return tiers[Math.max(0, Math.min(tiers.length - 1, tier))];
    }

    public Direction right() { return back.getClockWise(); }

    public int along(BlockPos pos) {
        return (pos.getX() - core.getX()) * back.getStepX()
                + (pos.getZ() - core.getZ()) * back.getStepZ();
    }

    public int across(BlockPos pos) {
        Direction right = right();
        return (pos.getX() - core.getX()) * right.getStepX()
                + (pos.getZ() - core.getZ()) * right.getStepZ();
    }

    public int maxHeight() { return Math.max(0, maxY - core.getY()); }
    public int reachMin() { return -maxSide; }
    public int reachMax() { return maxSide + maxSize - 1; }
    public int lowestTop() { return Math.max(minY, core.getY() - maxDepth); }

    public boolean reaches(BlockPos pos) {
        int along = along(pos);
        int across = across(pos);
        return along >= reachMin() && along <= reachMax()
                && across >= reachMin() && across <= reachMax()
                && pos.getY() >= lowestTop() && pos.getY() <= maxY;
    }

    public boolean fitsB(BlockPos first, BlockPos second) {
        return reaches(second)
                && Math.abs(along(second) - along(first)) < maxSize
                && Math.abs(across(second) - across(first)) < maxSize;
    }

    public int clamp(int field, int value, int[] current) {
        if (current == null || current.length != 6) throw new IllegalArgumentException("Survey needs six fields");
        int width = current[0];
        int length = current[1];
        return clampField(field, value, maxSide, maxSize, maxDepth, maxHeight(), length, width);
    }

    public int[] clampAll(int[] values) {
        if (values == null || values.length != 6) throw new IllegalArgumentException("Survey needs six fields");
        int[] result = values.clone();
        for (int field : new int[]{0, 1, 2, 5, 3, 4}) result[field] = clamp(field, result[field], result);
        return result;
    }

    public QuarryArea area() {
        return QuarryArea.from(core, back, clampAll(fields), minY, maxY, 1);
    }

    public AABB box(int alongMin, int alongMax, int acrossMin, int acrossMax, int yMin, int yMax) {
        Direction right = right();
        int x1 = core.getX() + alongMin * back.getStepX() + acrossMin * right.getStepX();
        int z1 = core.getZ() + alongMin * back.getStepZ() + acrossMin * right.getStepZ();
        int x2 = core.getX() + alongMax * back.getStepX() + acrossMax * right.getStepX();
        int z2 = core.getZ() + alongMax * back.getStepZ() + acrossMax * right.getStepZ();
        return new AABB(Math.min(x1, x2), Math.min(yMin, yMax), Math.min(z1, z2),
                Math.max(x1, x2) + 1, Math.max(yMin, yMax) + 1, Math.max(z1, z2) + 1);
    }

    public AABB reachBox(int buildMaxY) {
        return box(reachMin(), reachMax(), reachMin(), reachMax(), lowestTop(), Math.min(maxY, buildMaxY));
    }

    public AABB boxForB(BlockPos first, int buildMaxY) {
        int along = along(first);
        int across = across(first);
        return box(Math.max(reachMin(), along - maxSize + 1),
                Math.min(reachMax(), along + maxSize - 1),
                Math.max(reachMin(), across - maxSize + 1),
                Math.min(reachMax(), across + maxSize - 1),
                lowestTop(), Math.min(maxY, buildMaxY));
    }

    public int[] fieldsFor(BlockPos first, BlockPos second) {
        int firstAlong = along(first);
        int secondAlong = along(second);
        int firstAcross = across(first);
        int secondAcross = across(second);
        int[] result = new int[6];
        result[3] = Math.min(firstAlong, secondAlong);
        result[1] = Math.abs(firstAlong - secondAlong) + 1;
        result[4] = Math.min(firstAcross, secondAcross);
        result[0] = Math.abs(firstAcross - secondAcross) + 1;
        result[5] = Math.max(first.getY(), second.getY()) - core.getY();
        result[2] = maxDepth;
        return clampAll(result);
    }

    public static int clampField(int field, int value, int maxSide, int maxSize,
                                 int maxDepth, int maxHeight, int length, int width) {
        return switch (field) {
            case 0, 1 -> Math.max(1, Math.min(maxSize, value));
            case 2 -> Math.max(1, Math.min(maxDepth, value));
            case 3 -> Math.max(-maxSide, Math.min(maxSide + maxSize - Math.max(1, length), value));
            case 4 -> Math.max(-maxSide, Math.min(maxSide + maxSize - Math.max(1, width), value));
            case 5 -> Math.max(-maxDepth, Math.min(maxHeight, value));
            default -> value;
        };
    }
}
