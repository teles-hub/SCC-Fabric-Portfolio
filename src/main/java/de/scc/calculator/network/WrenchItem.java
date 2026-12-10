package de.scc.calculator.network;

import de.scc.calculator.registry.SccItems;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * The SCC wrench, ported from SCC 1.6.5.
 *
 * <p>Right-click turns a block, or toggles a monitor between its flat and 3D
 * display. Shift-right-click peels a facade first, then a device hosted on a
 * cable bus, then the block itself. The wrench can also lend its click to a
 * chosen item stored in the {@code wrench_mode} component.</p>
 *
 * <p>Fabric adaptations: NeoForge's {@code onItemUseFirst} hook does not exist,
 * so the lending forward and the wrench action share {@link #useOn}; capability
 * invalidation after a turn is not needed because Fabric transfer lookups are
 * resolved from the live world. Wall panels are standalone blocks supported by
 * a cable, so the original "peel the device, keep the cable" branch collapses
 * into the generic block removal.</p>
 */
public class WrenchItem extends Item {
    public static long spinTick = Long.MIN_VALUE;

    public WrenchItem(Properties properties) {
        super(properties);
    }

    @Override
    public Component getName(ItemStack stack) {
        Item chosen = WrenchModes.selected(stack);
        return chosen != null && chosen != SccItems.WRENCH.get()
                ? super.getName(stack).copy().append(Component.literal(" » ")).append(new ItemStack(chosen).getHoverName())
                : super.getName(stack);
    }

    /** Merged original {@code onItemUseFirst} + {@code useOn}. */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().isClientSide) {
            spinTick = context.getLevel().getGameTime();
        }

        InteractionResult forwarded = WrenchModes.forward(context.getItemInHand(), context);
        if (forwarded != null) {
            return forwarded;
        }

        if (WrenchModes.lending(context.getItemInHand()) && !ours(context.getLevel(), context.getClickedPos())) {
            return InteractionResult.PASS;
        }

        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (level.isClientSide) {
            spinTick = level.getGameTime();
            return InteractionResult.SUCCESS;
        }

        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        boolean secondary = player != null && player.isSecondaryUseActive();
        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(), pos, context.isInside());

        if (!secondary) {
            BlockEntity part = partAt(level, pos, hit);
            if (part instanceof MonitorLook look) {
                MonitorLook target = MonitorWalls.master(part) instanceof MonitorLook master ? master : look;
                boolean display3d = !target.display3d();
                target.setDisplay3d(display3d);
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS,
                        0.8F, display3d ? 1.2F : 0.9F);
                if (player != null) {
                    player.displayClientMessage(Component.translatable(
                            display3d ? "scc.msg.monitor.display.3d" : "scc.msg.monitor.display.2d"), true);
                }

                return InteractionResult.SUCCESS;
            }
        } else if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus && bus.facade() == null) {
            Direction side = sideAt(bus, pos, hit);
            if (side != null && bus.part(side) != null) {
                if (!SccSecurity.checkBreak(player, bus)) {
                    return InteractionResult.FAIL;
                }

                takePart(level, pos, bus, side, player);
                return InteractionResult.SUCCESS;
            }
        }

        return secondary
                ? dismantle(level, pos, state, player, context.getItemInHand(), context.getClickedFace())
                : turn(level, pos, state, player);
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !player.isCreative();
    }

    private static boolean ours(Level level, BlockPos pos) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock());
        return id != null && "scc".equals(id.getNamespace());
    }

    @Nullable
    private static BlockEntity partAt(Level level, BlockPos pos, BlockHitResult hit) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccCableBusBlockEntity bus) {
            Direction side = sideAt(bus, pos, hit);
            return side == null ? null : bus.part(side);
        }
        return entity;
    }

    /** Port of the original {@code SccParts.sideAt}: shape hit first, face second. */
    @Nullable
    private static Direction sideAt(SccCableBusBlockEntity bus, BlockPos pos, BlockHitResult hit) {
        Vec3 local = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        Level level = bus.getLevel();
        if (level != null) {
            for (Direction direction : Direction.values()) {
                BlockState part = bus.partState(direction);
                if (part == null) {
                    continue;
                }
                for (AABB box : part.getShape(level, pos).toAabbs()) {
                    if (box.inflate(0.02D).contains(local)) {
                        return direction;
                    }
                }
            }
        }
        return bus.part(hit.getDirection()) != null ? hit.getDirection() : null;
    }

    /** Port of {@code CableBusBlock.takePart(..., drop=true, toInventory=true)}. */
    private static void takePart(Level level, BlockPos pos, SccCableBusBlockEntity bus,
                                 Direction side, @Nullable Player player) {
        BlockState partState = bus.partState(side);
        BlockEntity part = bus.part(side);
        if (partState == null || part == null) {
            return;
        }

        if (level instanceof ServerLevel server) {
            List<ItemStack> drops = new ArrayList<>(Block.getDrops(partState, server, pos, part, player,
                    player == null ? ItemStack.EMPTY : player.getMainHandItem()));
            for (ItemStack drop : drops) {
                if (player == null || !player.getInventory().add(drop)) {
                    Block.popResource(level, pos, drop);
                }
            }
        }

        bus.removePart(side);
        // shortcut: the port has no drain hooks for hosted processing benches;
        // the crafting grid is dropped by removePart itself.
        level.playSound(null, pos, partState.getSoundType().getBreakSound(), SoundSource.BLOCKS, 1.0F, 1.0F);
        if (bus.partCount() == 0) {
            SccCableBusBlock.collapseEmptyBus(level, pos, bus.getBlockState(), bus);
        }
    }

    private static InteractionResult turn(Level level, BlockPos pos, BlockState state, @Nullable Player player) {
        BlockState rotated = rotated(level, pos, state);
        if (rotated != null && rotated != state) {
            level.setBlock(pos, rotated, 3);
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ROTATE_ITEM, SoundSource.BLOCKS, 0.8F, 1.0F);
            if (player != null) {
                player.displayClientMessage(Component.translatable("scc.msg.wrench.turned", facingName(rotated)), true);
            }

            return InteractionResult.SUCCESS;
        }

        say(player, "scc.msg.wrench.noturn");
        return InteractionResult.FAIL;
    }

    @Nullable
    private static BlockState rotated(Level level, BlockPos pos, BlockState state) {
        if (frontApplies(state)) {
            // No CableLinks in the Fabric port; only the facing property changes.
            return state.setValue(DirectionalBlock.FACING, frontNext(state.getValue(DirectionalBlock.FACING)));
        }

        DirectionProperty full = full(state);
        if (full != null) {
            List<Direction> values = List.copyOf(full.getPossibleValues());
            Direction current = state.getValue(full);
            int index = values.indexOf(current);
            return index < 0 ? null : state.setValue(full, values.get((index + 1) % values.size()));
        }

        BlockState rotated = state.rotate(Rotation.CLOCKWISE_90);
        return rotated == state ? null : rotated;
    }

    private static boolean frontApplies(BlockState state) {
        return (state.getBlock() instanceof ConstructorBlock || state.getBlock() instanceof DestructorBlock)
                && state.hasProperty(DirectionalBlock.FACING);
    }

    private static Direction frontNext(Direction direction) {
        Direction[] values = Direction.values();
        return values[(direction.ordinal() + 1) % values.length];
    }

    @Nullable
    private static DirectionProperty full(BlockState state) {
        if (state.hasProperty(BlockStateProperties.FACING)) {
            return BlockStateProperties.FACING;
        }
        return state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
                ? BlockStateProperties.HORIZONTAL_FACING : null;
    }

    private static Component facingName(BlockState state) {
        DirectionProperty full = full(state);
        Direction direction = full == null ? Direction.NORTH : state.getValue(full);
        return Component.translatable("scc.side." + direction.getSerializedName());
    }

    private static InteractionResult dismantle(Level level, BlockPos pos, BlockState state,
                                               @Nullable Player player, ItemStack wrench, Direction face) {
        if (level.getBlockEntity(pos) instanceof SccNetworkBlockEntity network
                && !SccSecurity.checkBreak(player, network)) {
            return InteractionResult.FAIL;
        }

        if (level.getBlockEntity(pos) instanceof SccNetworkBlockEntity network) {
            Block facade = network.facade();
            if (facade != null) {
                network.setFacade(null);
                give(player, SccFacadeItem.of(facade));
                level.playSound(null, pos, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.BLOCKS, 0.9F, 1.0F);
                say(player, "scc.msg.wrench.facade");
                return InteractionResult.SUCCESS;
            }
        }

        // The original peeled a wall-panel device off its cable here. In the port
        // wall panels are standalone blocks supported by the cable, so removing
        // the block below already leaves the cable untouched.
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (id != null && "scc".equals(id.getNamespace()) && level instanceof ServerLevel server) {
            BlockEntity entity = level.getBlockEntity(pos);
            List<ItemStack> drops = Block.getDrops(state, server, pos, entity, player, wrench);
            level.removeBlock(pos, false);
            level.playSound(null, pos, state.getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.9F, 1.0F);
            for (ItemStack drop : drops) {
                give(player, drop);
            }

            return InteractionResult.SUCCESS;
        }

        say(player, "scc.msg.wrench.nothing");
        return InteractionResult.PASS;
    }

    private static void give(@Nullable Player player, ItemStack stack) {
        if (stack.isEmpty() || player == null) {
            return;
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    private static void say(@Nullable Player player, String key) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
        }
    }
}
