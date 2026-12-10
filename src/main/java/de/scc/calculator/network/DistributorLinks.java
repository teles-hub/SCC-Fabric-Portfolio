package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Binds a Stellar Distributor (or a Processing Calculator port) to an item and
 * applies that link to blocks in the world.
 *
 * <p>Fabric port of SCC 1.6.5 {@code DistributorLinks}. The original was only
 * reached through the Network Tool item; the port keeps accepting any item
 * carrying the link data, and {@code SccParts} is replaced by direct host-part
 * resolution.</p>
 */
public final class DistributorLinks {
    private static final String KEY = "SccDistributor";

    private DistributorLinks() {
    }

    @Nullable
    public static GlobalPos boundTo(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        if (!tag.contains(KEY)) {
            return null;
        }
        CompoundTag link = tag.getCompound(KEY);
        ResourceLocation dimension = ResourceLocation.tryParse(link.getString("dim"));
        return dimension == null ? null
                : GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(link.getLong("pos")));
    }

    public static int boundSide(ItemStack stack) {
        CustomData data = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return -1;
        }
        CompoundTag link = data.copyTag().getCompound(KEY);
        return link.contains("side") ? link.getInt("side") : -1;
    }

    public static boolean boundToPorts(ItemStack stack) {
        CustomData data = stack == null ? null : stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getCompound(KEY).getBoolean("ports");
    }

    private static void bind(ItemStack stack, @Nullable GlobalPos pos) {
        bind(stack, pos, -1, false);
    }

    private static void bind(ItemStack stack, @Nullable GlobalPos pos, int side, boolean ports) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag tag = data == null ? new CompoundTag() : data.copyTag();
        if (pos == null) {
            tag.remove(KEY);
        } else {
            CompoundTag link = new CompoundTag();
            link.putString("dim", pos.dimension().location().toString());
            link.putLong("pos", pos.pos().asLong());
            if (side != -1) {
                link.putInt("side", side);
            }
            if (ports) {
                link.putBoolean("ports", true);
            }
            tag.put(KEY, link);
        }

        if (tag.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    @Nullable
    public static InteractionResult use(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isSecondaryUseActive()) {
            return null;
        }

        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        ItemStack stack = context.getItemInHand();
        if (level.getBlockEntity(pos) instanceof StellarDistributorBlockEntity distributor) {
            if (level.isClientSide) {
                return InteractionResult.SUCCESS;
            }
            if (!SccSecurity.check(player, distributor.network(), SccSecurity.Right.BUILD)) {
                return InteractionResult.FAIL;
            }
            bind(stack, GlobalPos.of(level.dimension(), pos.immutable()));
            say(player, Component.translatable(distributor.linked()
                    ? "scc.msg.distributor.bound" : "scc.msg.distributor.bound.area"), true);
            return InteractionResult.CONSUME;
        }

        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(), pos, context.isInside());
        if (partAt(level, pos, hit) instanceof AdvancedProcessingCalculatorBlockEntity calculator) {
            if (level.isClientSide) {
                return InteractionResult.SUCCESS;
            }
            if (!(calculator.routingModule() || calculator.patternModule())) {
                say(player, Component.translatable("scc.msg.ports.basic"), false);
                return InteractionResult.CONSUME;
            }
            if (!SccSecurity.check(player, calculator.network(), SccSecurity.Right.BUILD)) {
                return InteractionResult.FAIL;
            }
            bind(stack, GlobalPos.of(level.dimension(), pos.immutable()), sideOf(calculator), true);
            say(player, Component.translatable("scc.msg.ports.bound"), true);
            return InteractionResult.CONSUME;
        }

        GlobalPos bound = boundTo(stack);
        if (bound == null || DistributorScan.isOwn(level.getBlockEntity(pos))) {
            return null;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (boundToPorts(stack)) {
            return usePort(context, player, stack, bound);
        }

        ServerLevel target = level.getServer() == null ? null : level.getServer().getLevel(bound.dimension());
        if (!(target != null && target.isLoaded(bound.pos())
                && target.getBlockEntity(bound.pos()) instanceof StellarDistributorBlockEntity distributor)) {
            say(player, Component.translatable("scc.msg.distributor.gone"), false);
            return InteractionResult.FAIL;
        }
        if (!SccSecurity.check(player, distributor.network(), SccSecurity.Right.BUILD)) {
            return InteractionResult.FAIL;
        }

        MutableComponent name = level.getBlockState(pos).getBlock().getName();
        StellarDistributorBlockEntity.LinkResult result = distributor.toggleLink(level, pos);
        switch (result) {
            case ADDED -> say(player, Component.translatable("scc.msg.distributor.linked", name, distributor.links().size()), true);
            case REMOVED -> say(player, Component.translatable("scc.msg.distributor.unlinked", name, distributor.links().size()), true);
            case RANGE -> say(player, Component.translatable("scc.msg.distributor.range"), false);
            case FULL -> say(player, Component.translatable("scc.msg.distributor.full", 1024), false);
            case OWN -> say(player, Component.translatable("scc.msg.distributor.own"), false);
            case EXCLUDED -> say(player, Component.translatable("scc.msg.distributor.excluded", name, distributor.excluded().size()), true);
            case INCLUDED -> say(player, Component.translatable("scc.msg.distributor.included", name), true);
            case NEVER -> say(player, Component.translatable("scc.msg.distributor.never", name), false);
        }
        return InteractionResult.CONSUME;
    }

    private static InteractionResult usePort(UseOnContext context, Player player, ItemStack stack, GlobalPos bound) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        ServerLevel target = level.getServer() == null ? null : level.getServer().getLevel(bound.dimension());
        if (target == null
                || target != level
                || !target.isLoaded(bound.pos())
                || !(partAt(target, bound.pos(), boundSide(stack)) instanceof AdvancedProcessingCalculatorBlockEntity calculator)
                || !(calculator.routingModule() || calculator.patternModule())) {
            say(player, Component.translatable("scc.msg.ports.gone"), false);
            return InteractionResult.FAIL;
        }

        if (!SccSecurity.check(player, calculator.network(), SccSecurity.Right.BUILD)) {
            return InteractionResult.FAIL;
        }

        Direction face = context.getClickedFace();
        MutableComponent blockName = level.getBlockState(pos).getBlock().getName();
        MutableComponent sideName = Component.translatable("scc.side." + face.getSerializedName());
        switch (calculator.cyclePort(pos, face)) {
            case ADDED -> say(player, Component.translatable("scc.msg.ports.added", blockName, sideName, calculator.ports().size()), true);
            case INPUT -> say(player, Component.translatable("scc.msg.ports.input", blockName, sideName), true);
            case OUTPUT -> say(player, Component.translatable("scc.msg.ports.output", blockName, sideName), true);
            case FUEL -> say(player, Component.translatable("scc.msg.ports.fuel", blockName, sideName), true);
            case REMOVED -> say(player, Component.translatable("scc.msg.ports.removed", blockName, sideName, calculator.ports().size()), true);
            case FULL -> say(player, Component.translatable("scc.msg.ports.full", 16), false);
            case RANGE -> say(player, Component.translatable("scc.msg.ports.range", 16), false);
            case OWN -> say(player, Component.translatable("scc.msg.ports.own"), false);
            case NOACCESS -> say(player, Component.translatable("scc.msg.ports.noaccess", blockName, sideName), false);
        }

        return InteractionResult.CONSUME;
    }

    public static boolean unbind(Player player, ItemStack stack) {
        if (player.isSecondaryUseActive() && boundTo(stack) != null) {
            boolean ports = boundToPorts(stack);
            bind(stack, null);
            if (!player.level().isClientSide) {
                say(player, Component.translatable(ports ? "scc.msg.ports.unbound" : "scc.msg.distributor.unbound"), true);
            }
            return true;
        }
        return false;
    }

    @Nullable
    public static Component tooltip(ItemStack stack) {
        GlobalPos bound = boundTo(stack);
        if (bound == null) {
            return null;
        }
        BlockPos pos = bound.pos();
        return Component.translatable(
                        boundToPorts(stack) ? "scc.tip.network_tool.ports" : "scc.tip.network_tool.bound",
                        pos.getX() + " / " + pos.getY() + " / " + pos.getZ())
                .withStyle(ChatFormatting.GOLD);
    }

    /** Resolves a part at a position, descending into a Cable Bus when present. */
    @Nullable
    private static BlockEntity partAt(Level level, BlockPos pos, BlockHitResult hit) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccCableBusBlockEntity bus) {
            return bus.part(hit.getDirection());
        }
        return entity;
    }

    @Nullable
    private static BlockEntity partAt(Level level, BlockPos pos, int side) {
        BlockEntity entity = level.getBlockEntity(pos);
        if (entity instanceof SccCableBusBlockEntity bus) {
            return side < 0 || side >= Direction.values().length
                    ? null : bus.part(Direction.from3DDataValue(side));
        }
        return entity;
    }

    private static int sideOf(BlockEntity entity) {
        return entity instanceof SccHostedNetworkPart part && part.sccHostSide() != null
                ? part.sccHostSide().get3DDataValue() : -1;
    }

    private static void say(Player player, Component message, boolean good) {
        player.displayClientMessage(message.copy().withStyle(good ? ChatFormatting.GOLD : ChatFormatting.RED), true);
    }
}
