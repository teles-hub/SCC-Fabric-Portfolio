package de.scc.calculator.network;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/** Original SCC helper for resolving and shaping the part mounted on one cable face. */
public final class SccParts {
    public static final int NONE = -1;

    private SccParts() { }

    @Nullable
    public static BlockEntity at(@Nullable BlockGetter level, BlockPos pos, int side) {
        if (level != null && pos != null) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (!(entity instanceof SccCableBusBlockEntity bus)) {
                return entity;
            }
            return side >= 0 && side < 6 ? bus.part(Direction.from3DDataValue(side)) : null;
        }
        return null;
    }

    @Nullable
    public static BlockEntity at(@Nullable BlockGetter level, BlockPos pos, @Nullable HitResult hit) {
        if (level != null && pos != null) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (entity instanceof SccCableBusBlockEntity bus) {
                Direction side = sideAt(bus, pos, hit);
                return side == null ? null : bus.part(side);
            }
            return entity;
        }
        return null;
    }

    @Nullable
    public static <T> T first(@Nullable BlockGetter level, BlockPos pos, Class<T> type) {
        if (level != null && pos != null) {
            BlockEntity entity = level.getBlockEntity(pos);
            if (type.isInstance(entity)) {
                return type.cast(entity);
            }
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (type.isInstance(part)) {
                        return type.cast(part);
                    }
                }
            }
            return null;
        }
        return null;
    }

    public static int sideOf(@Nullable BlockEntity entity) {
        return entity instanceof SccHostedNetworkPart hosted && hosted.sccHostSide() != null
                ? hosted.sccHostSide().get3DDataValue() : -1;
    }

    @Nullable
    public static Direction sideAt(SccCableBusBlockEntity bus, BlockPos pos, @Nullable HitResult hit) {
        if (hit == null) {
            return null;
        }
        Vec3 local = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        for (Direction side : Direction.values()) {
            if (bus.part(side) != null) {
                for (AABB box : partBoxes(bus.part(side), side)) {
                    if (box.inflate(0.02).contains(local)) {
                        return side;
                    }
                }
            }
        }
        return hit instanceof BlockHitResult blockHit && bus.part(blockHit.getDirection()) != null
                ? blockHit.getDirection() : null;
    }

    public static List<AABB> partBoxes(Direction side) {
        return Shapes.or(SccWallPanel.plate(side), SccWallPanel.neck(side)).toAabbs();
    }

    public static List<AABB> partBoxes(@Nullable BlockEntity entity, Direction side) {
        return partShape(entity, side).toAabbs();
    }

    public static VoxelShape partShape(@Nullable BlockEntity entity, Direction side) {
        VoxelShape plate;
        if (entity instanceof SccStorageConnectorBlockEntity) {
            plate = SccStorageConnectorBlock.plate(side);
        } else if (entity != null && entity.getBlockState().getBlock() instanceof CablePart
                && SccPanelProps.thickness(entity.getBlockState()) == 3) {
            plate = monitorPlate(side);
        } else {
            plate = SccWallPanel.plate(side);
        }
        boolean neck = entity instanceof SccHostedNetworkPart hosted
                && hosted.sccHost() != null && hosted.sccHost().hasCable()
                && !SccPanelProps.flipped(entity.getBlockState());
        return neck ? Shapes.or(plate, SccWallPanel.neck(side)) : plate;
    }

    private static VoxelShape monitorPlate(Direction side) {
        return switch (side) {
            case SOUTH -> Block.box(0.0, 0.0, 13.0, 16.0, 16.0, 16.0);
            case WEST -> Block.box(0.0, 0.0, 0.0, 3.0, 16.0, 16.0);
            case EAST -> Block.box(13.0, 0.0, 0.0, 16.0, 16.0, 16.0);
            case UP -> Block.box(0.0, 13.0, 0.0, 16.0, 16.0, 16.0);
            case DOWN -> Block.box(0.0, 0.0, 0.0, 16.0, 3.0, 16.0);
            default -> Block.box(0.0, 0.0, 0.0, 16.0, 16.0, 3.0);
        };
    }
}
