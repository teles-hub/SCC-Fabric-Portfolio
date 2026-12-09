package de.scc.calculator.network;

import de.scc.calculator.platform.registry.PlatformRegistry;
import de.scc.calculator.platform.registry.SccHolder;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Registration and shared geometry/plumbing for the three SCC monitor families.
 *
 * <p>Monitors are hosted cable parts: the world BlockEntity is the Cable Bus and
 * the monitor is one of its face parts. The same blocks can also stand alone on
 * a sturdy face, in which case the BlockEntity lives in the world directly.</p>
 */
public final class MonitorBlocks {
    public static final SccHolder<CalculatorMonitorBlock> CALCULATOR_MONITOR =
            PlatformRegistry.registerBlockWithItem("calculator_monitor",
                    () -> new CalculatorMonitorBlock(properties()), new Item.Properties());
    public static final SccHolder<StorageMonitorBlock> STORAGE_MONITOR =
            PlatformRegistry.registerBlockWithItem("storage_monitor",
                    () -> new StorageMonitorBlock(properties()), new Item.Properties());
    public static final SccHolder<CraftingMonitorBlock> CRAFTING_MONITOR =
            PlatformRegistry.registerBlockWithItem("crafting_monitor",
                    () -> new CraftingMonitorBlock(properties()), new Item.Properties());

    public static final SccHolder<BlockEntityType<CalculatorMonitorBlockEntity>> CALCULATOR_MONITOR_BE =
            PlatformRegistry.registerBlockEntity("calculator_monitor",
                    CalculatorMonitorBlockEntity::new, CALCULATOR_MONITOR.get());
    public static final SccHolder<BlockEntityType<StorageMonitorBlockEntity>> STORAGE_MONITOR_BE =
            PlatformRegistry.registerBlockEntity("storage_monitor",
                    StorageMonitorBlockEntity::new, STORAGE_MONITOR.get());
    public static final SccHolder<BlockEntityType<CraftingMonitorBlockEntity>> CRAFTING_MONITOR_BE =
            PlatformRegistry.registerBlockEntity("crafting_monitor",
                    CraftingMonitorBlockEntity::new, CRAFTING_MONITOR.get());

    public static final SccHolder<ExtendedScreenHandlerType<CalculatorMonitorMenu, BlockPos>>
            CALCULATOR_MONITOR_MENU =
            PlatformRegistry.registerBlockMenu("calculator_monitor", CalculatorMonitorMenu::new);

    private static final VoxelShape[] BODY = new VoxelShape[6];
    private static boolean initialized;

    static {
        // Indexed by Direction#get3DDataValue: DOWN, UP, NORTH, SOUTH, WEST, EAST.
        BODY[Direction.DOWN.get3DDataValue()] =
                Shapes.or(Block.box(0, 0, 0, 16, 3, 16), Block.box(5, 3, 5, 11, 11, 11));
        BODY[Direction.UP.get3DDataValue()] =
                Shapes.or(Block.box(0, 13, 0, 16, 16, 16), Block.box(5, 5, 5, 11, 13, 11));
        BODY[Direction.NORTH.get3DDataValue()] =
                Shapes.or(Block.box(0, 0, 0, 16, 16, 3), Block.box(5, 5, 3, 11, 11, 11));
        BODY[Direction.SOUTH.get3DDataValue()] =
                Shapes.or(Block.box(0, 0, 13, 16, 16, 16), Block.box(5, 5, 5, 11, 11, 13));
        BODY[Direction.WEST.get3DDataValue()] =
                Shapes.or(Block.box(0, 0, 0, 3, 16, 16), Block.box(3, 5, 5, 11, 11, 11));
        BODY[Direction.EAST.get3DDataValue()] =
                Shapes.or(Block.box(13, 0, 0, 16, 16, 16), Block.box(5, 5, 5, 13, 11, 11));
    }

    private MonitorBlocks() { }

    /** Registers the monitor families. Call once during mod initialization. */
    public static void init() {
        if (initialized) return;
        initialized = true;
        MonitorRegistry.register(CALCULATOR_MONITOR.get(), STORAGE_MONITOR.get(), CRAFTING_MONITOR.get());
    }

    public static BlockBehaviour.Properties properties() {
        return BlockBehaviour.Properties.of().strength(2.0F, 6.0F)
                .sound(SoundType.METAL).noOcclusion();
    }

    public static VoxelShape shape(BlockState state) {
        return BODY[state.getValue(BlockStateProperties.FACING).get3DDataValue()];
    }

    @Nullable
    public static BlockState place(Block block, BlockPlaceContext context) {
        Direction facing = context.getClickedFace();
        BlockPos pos = context.getClickedPos();
        Level level = context.getLevel();
        BlockPos supportPos = pos.relative(facing.getOpposite());
        BlockState support = level.getBlockState(supportPos);
        if (!support.isFaceSturdy(level, supportPos, facing)
                && !(support.getBlock() instanceof SccCableBlock)
                && !(level.getBlockEntity(supportPos) instanceof NetworkNode)) {
            return null;
        }
        FluidState fluid = level.getFluidState(pos);
        return block.defaultBlockState()
                .setValue(BlockStateProperties.FACING, facing)
                .setValue(SccPanelProps.NECK, support.getBlock() instanceof SccCableBlock)
                .setValue(BlockStateProperties.WATERLOGGED, fluid.getType() == Fluids.WATER);
    }

    public static boolean canSurvive(LevelReader level, BlockPos pos, BlockState state) {
        Direction facing = state.getValue(BlockStateProperties.FACING);
        BlockPos supportPos = pos.relative(facing.getOpposite());
        BlockState support = level.getBlockState(supportPos);
        return support.isFaceSturdy(level, supportPos, facing)
                || support.getBlock() instanceof SccCableBlock
                || level.getBlockEntity(supportPos) instanceof NetworkNode;
    }

    public static BlockState update(BlockState state, Direction direction, BlockState neighborState,
                                    LevelAccessor level, BlockPos pos) {
        if (state.getValue(BlockStateProperties.WATERLOGGED)) {
            level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        }
        if (direction == state.getValue(BlockStateProperties.FACING).getOpposite()) {
            if (!canSurvive(level, pos, state)) return Blocks.AIR.defaultBlockState();
            boolean neck = neighborState.getBlock() instanceof SccCableBlock;
            if (state.getValue(SccPanelProps.NECK) != neck) {
                state = state.setValue(SccPanelProps.NECK, neck);
            }
        }
        return state;
    }

    /** Resolves the monitor (or any hosted network part) at a position and clicked face. */
    @Nullable
    public static SccNetworkBlockEntity partAt(Level level, BlockPos pos, @Nullable Direction side) {
        if (level == null || pos == null) return null;
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccCableBusBlockEntity bus) {
            if (side != null && bus.part(side) instanceof SccNetworkBlockEntity part) {
                bus.setLastMenuSide(side);
                return part;
            }
            if (bus.part(bus.lastMenuSide()) instanceof SccNetworkBlockEntity part) return part;
            for (BlockEntity candidate : bus.parts()) {
                if (candidate instanceof SccNetworkBlockEntity part) return part;
            }
            return null;
        }
        return entity instanceof SccNetworkBlockEntity part ? part : null;
    }

    /** Live network view rooted at the host bus (or at the standalone monitor). */
    public static SccNetworkView network(SccNetworkBlockEntity entity) {
        Level level = entity.getLevel();
        if (level == null) return SccNetworkView.empty(null, entity.getBlockPos());
        SccCableBusBlockEntity host = entity.sccHost();
        BlockPos pos = host != null ? host.getBlockPos() : entity.getBlockPos();
        return SccNetworkCache.view(level, pos);
    }

    /** Per-tick wall bookkeeping shared by the monitor BlockEntities. */
    public static void wallTick(SccNetworkBlockEntity entity) {
        SccCableBusBlockEntity host = entity.sccHost();
        if (host != null) MonitorWalls.track(host);
        MonitorWalls.reconcile(entity);
        Level level = entity.getLevel();
        if (level != null && !level.isClientSide) MonitorWalls.refreshLinks();
    }

    /** Detaches the monitor from the tracked wall set when it is removed. */
    public static void wallRemoved(SccNetworkBlockEntity entity) {
        SccCableBusBlockEntity host = entity.sccHost();
        if (host != null) MonitorWalls.untrack(host);
        MonitorWalls.changed();
    }

    /**
     * Every network part matching the filter, resolving hosted bus parts at
     * nodes/devices/terminals. Bus positions repeat across those lists, so the
     * positions are deduplicated first.
     */
    public static List<BlockEntity> parts(SccNetworkView view, Predicate<BlockEntity> filter) {
        List<BlockEntity> found = new ArrayList<>();
        if (view == null || view.level() == null) return found;
        Set<BlockPos> positions = new LinkedHashSet<>();
        positions.addAll(view.nodes());
        positions.addAll(view.devices());
        positions.addAll(view.terminals());
        for (BlockPos pos : positions) {
            BlockEntity entity = view.level().getBlockEntity(pos);
            if (entity instanceof SccCableBusBlockEntity bus) {
                for (BlockEntity part : bus.parts()) {
                    if (filter.test(part)) found.add(part);
                }
            } else if (entity != null && filter.test(entity)) {
                found.add(entity);
            }
        }
        return found;
    }

    /** Copies the BlockEntity payload into matching block-item drops. */
    public static List<ItemStack> withBlockEntityData(List<ItemStack> drops, LootParams.Builder params) {
        BlockEntity entity = params.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (entity == null) return drops;
        Level level = entity.getLevel();
        if (level == null) return drops;
        CompoundTag data = entity.saveWithoutMetadata(level.registryAccess());
        for (ItemStack stack : drops) {
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) continue;
            if (blockItem.getBlock() != entity.getBlockState().getBlock()) continue;
            BlockItem.setBlockEntityData(stack, entity.getType(), data);
        }
        return drops;
    }
}
