package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.registry.SccNetworkBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Fabric port of SCC 1.7.1 {@code PanelPlacement}: mounts wall panels onto a
 * cable, a Cable Bus face or a fresh carrier when the clicked position cannot
 * host them directly.
 *
 * <p>NeoForge-specific pieces were replaced by their existing Fabric
 * equivalents:</p>
 * <ul>
 *   <li>{@code SccRegistry.CABLE} -&gt; {@link SccNetworkBlocks#CABLE};</li>
 *   <li>{@code FacadeItem.say} -&gt; {@link SccNotices#say};</li>
 *   <li>{@code PanelProps} -&gt; {@link SccPanelProps};</li>
 *   <li>{@code PanelMigration.migrate} -&gt;
 *       {@link SccCableBusBlock#convertPartToBus};</li>
 *   <li>{@code CableBusBlock.setQuietly} -&gt; plain {@link Level#setBlock}:
 *       the port keeps its MOVING guard private to {@code SccCableBusBlock}
 *       (see the shortcut note in {@link #fromCable});</li>
 *   <li>{@code Waterlog}/{@code CableWiring} -&gt; the vanilla
 *       {@code WATERLOGGED} property and {@link SccCableBlock}'s arm
 *       properties;</li>
 *   <li>{@code ProcessingCalculatorBlockEntity.detect()} -&gt;
 *       {@link ProcessingCalculatorMachineBlockEntity#detect()}, because the
 *       port split live machine detection into the machine subclass;</li>
 *   <li>{@code applyComponentsFromItemStack} -&gt; reading
 *       {@code BLOCK_ENTITY_DATA} with {@code loadWithComponents}, the same
 *       path {@link SccCableBusBlock#useItemOn} already uses.</li>
 * </ul>
 *
 * <p>Callers wire {@link #onUse} into Fabric's {@code UseBlockCallback} at the
 * same point the original used {@code RightClickBlock} priority LOW: a
 * {@code true} result means the interaction was handled and must be cancelled
 * with a sided success result.</p>
 */
public final class PanelPlacement {
    private PanelPlacement() { }

    /**
     * Handles a right-click with an item.
     *
     * @return {@code true} when the interaction was handled (or deliberately
     *         consumed without a change), matching the original contract.
     */
    public static boolean onUse(Level level, BlockPos pos, @Nullable Player player, ItemStack stack,
                                BlockHitResult hit) {
        if (player == null || hit == null || !(stack.getItem() instanceof BlockItem blockItem)) return false;
        Block block = blockItem.getBlock();
        if (block == SccNetworkBlocks.CABLE.get()) {
            return insertCable(level, pos, player, stack, hit);
        }
        if (!isPanel(block)) return false;

        Direction clicked = hit.getDirection();
        BlockState existing = level.getBlockState(pos);
        boolean hostLike = existing.getBlock() instanceof SccCableBlock
                || existing.getBlock() instanceof SccCableBusBlock
                || isPanel(existing.getBlock());
        BlockPos target;
        Direction side;
        if (hostLike && !player.isShiftKeyDown()) {
            target = pos;
            side = clicked;
            if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus && bus.part(clicked) != null) {
                target = pos.relative(clicked);
                side = clicked.getOpposite();
            }
        } else {
            target = pos.relative(clicked);
            side = clicked.getOpposite();
        }
        return place(level, target, side, player, stack, block);
    }

    /**
     * Original {@code place}: mounts the item on a free face of the resolved
     * carrier and creates that carrier when the target is a cable, a standalone
     * panel or a replaceable block.
     */
    private static boolean place(Level level, BlockPos pos, Direction side, Player player, ItemStack stack,
                                 Block block) {
        BlockState state = block.defaultBlockState();
        DirectionProperty facing = facingOf(state);
        if (!state.hasProperty(facing)) return false;
        if (!facing.getPossibleValues().contains(side)) {
            if (!level.isClientSide) {
                SccNotices.say(player, Component.translatable("scc.msg.cable.partside"));
            }
            return true;
        }
        if (!player.mayUseItemAt(pos, side.getOpposite(), stack)) return true;

        BlockState existing = level.getBlockState(pos);
        boolean busBlock = existing.getBlock() instanceof SccCableBusBlock;
        boolean cableBlock = existing.getBlock() instanceof SccCableBlock;
        boolean partBlock = isPanel(existing.getBlock());
        boolean replaceable = existing.canBeReplaced() || existing.isAir();
        if (!busBlock && !cableBlock && !partBlock && !replaceable) return true;
        if (busBlock && level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus
                && bus.part(side) != null) {
            return true;
        }
        if (level.isClientSide) return true;
        if (level.getBlockEntity(pos) instanceof SccNetworkBlockEntity network
                && network.conducts()
                && !SccSecurity.check(player, SccNetworkCache.view(level, pos), SccSecurity.Right.BUILD)) {
            return true;
        }

        SccCableBusBlockEntity host;
        if (busBlock) {
            host = level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus ? bus : null;
        } else if (partBlock) {
            // Original PanelMigration.migrate moved a standalone panel into a bus.
            SccCableBusBlock.convertPartToBus(level, pos, side);
            host = level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus ? bus : null;
        } else if (cableBlock) {
            host = fromCable(level, pos, existing);
        } else {
            host = emptyHost(level, pos, existing);
        }
        if (host == null || host.part(side) != null) return true;

        BlockState placed = SccPanelProps.defaults(state).setValue(facing, side);
        // Original PanelProps.isScreen: only screens carry FLIPPED, and a screen
        // with no central cable is flipped so its face stays visible.
        if (placed.hasProperty(SccPanelProps.FLIPPED) && !host.hasCable()) {
            placed = placed.setValue(SccPanelProps.FLIPPED, true);
        }
        if (((EntityBlock) block).newBlockEntity(pos, placed) instanceof SccNetworkBlockEntity part) {
            CustomData data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
            if (data != null) part.loadWithComponents(data.copyTag(), level.registryAccess());
            if (part instanceof SccStorageConnectorBlockEntity connector) {
                connector.setPlacedBy(player.getUUID());
            }
            if (!host.addPart(side, placed, part)) return true;
            // shortcut: detect() lives on the machine subclass in this port, not
            // on ProcessingCalculatorBlockEntity, upgrade if the base gains it.
            if (part instanceof ProcessingCalculatorMachineBlockEntity machine) machine.detect();

            level.playSound(null, pos, placed.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.0F, 1.0F);
            if (!player.getAbilities().instabuild) stack.shrink(1);
            SccLog.info("cable", "panel " + BuiltInRegistries.BLOCK.getKey(block)
                    + " placed at " + pos.toShortString() + " on side " + side
                    + (host.hasCable() ? "" : " (no cable yet)"));
        }
        return true;
    }

    /**
     * Original {@code fromCable}: turns a plain cable into a Cable Bus that
     * keeps the same arm connections, waterlogging and facade.
     */
    @Nullable
    private static SccCableBusBlockEntity fromCable(Level level, BlockPos pos, BlockState old) {
        Block facade = level.getBlockEntity(pos) instanceof SccNetworkBlockEntity network
                ? network.facade() : null;
        BlockState busState = SccNetworkBlocks.CABLE_BUS.get().defaultBlockState()
                .setValue(SccCableBusBlock.CABLE, true);
        for (Direction direction : Direction.values()) {
            busState = busState.setValue(SccCableBlock.propertyFor(direction),
                    old.getValue(SccCableBlock.propertyFor(direction)));
        }
        busState = busState.setValue(BlockStateProperties.WATERLOGGED, wet(old))
                .setValue(SccCableBusBlock.COVERED, facade != null);
        // shortcut: no MOVING guard; safe because the replaced block is a cable
        // (no hosted parts), upgrade if a bus is ever converted in place here.
        level.setBlock(pos, busState, 3);
        if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
            bus.setOnCable(true);
            if (facade != null) bus.setFacade(facade);
            return bus;
        }
        return null;
    }

    /**
     * Original {@code emptyHost}: creates a cable-less carrier so a panel can
     * float where no cable exists yet.
     */
    @Nullable
    private static SccCableBusBlockEntity emptyHost(Level level, BlockPos pos, BlockState replaced) {
        BlockState busState = SccNetworkBlocks.CABLE_BUS.get().defaultBlockState()
                .setValue(SccCableBusBlock.CABLE, false)
                .setValue(BlockStateProperties.WATERLOGGED,
                        replaced.getFluidState().getType() == Fluids.WATER);
        for (Direction direction : Direction.values()) {
            busState = busState.setValue(SccCableBlock.propertyFor(direction), false);
        }
        level.setBlock(pos, busState, 3);
        if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
            bus.setOnCable(false);
            return bus;
        }
        return null;
    }

    /**
     * Original {@code insertCable}: fills an empty Cable Bus with a central
     * cable, targeting the adjacent bus when the clicked block is not one.
     */
    private static boolean insertCable(Level level, BlockPos pos, Player player, ItemStack stack,
                                       BlockHitResult hit) {
        if (player.isShiftKeyDown()) return false;
        BlockPos target = pos;
        if (!(level.getBlockEntity(target) instanceof SccCableBusBlockEntity)) {
            target = pos.relative(hit.getDirection());
        }
        if (!(level.getBlockEntity(target) instanceof SccCableBusBlockEntity bus) || bus.hasCable()) {
            return false;
        }
        if (!player.mayUseItemAt(target, hit.getDirection(), stack)) return true;
        if (level.isClientSide) return true;

        SccCableBusBlock.setCablePresent(level, target, bus, true);
        level.playSound(null, target, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 1.0F, 1.0F);
        if (!player.getAbilities().instabuild) stack.shrink(1);
        return true;
    }

    /** Original {@code WallPanel.facingOf}: full-facing panels first, then horizontal ones. */
    private static DirectionProperty facingOf(BlockState state) {
        return state.hasProperty(BlockStateProperties.FACING)
                ? BlockStateProperties.FACING : BlockStateProperties.HORIZONTAL_FACING;
    }

    private static boolean wet(BlockState state) {
        return state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED);
    }

    /**
     * Original {@code block instanceof CablePart && block instanceof EntityBlock}.
     *
     * <p>shortcut: the port currently marks only the storage connector as
     * {@link CablePart}, so the wall-panel families are recognised by their
     * shared panel contract instead, upgrade when every wall panel implements
     * {@code CablePart}.</p>
     */
    private static boolean isPanel(Block block) {
        if (!(block instanceof EntityBlock)) return false;
        if (block instanceof CablePart || block instanceof SccWallPanelBlock) return true;
        if (block.defaultBlockState().hasProperty(SccPanelProps.NECK)) return true;
        return block instanceof WallProcessingCalculatorBlock
                || block instanceof WallTransferCalculatorBlock;
    }
}
