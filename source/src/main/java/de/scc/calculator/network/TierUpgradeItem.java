package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * One tier upgrade stone. Right-clicking a tiered SCC block of the matching
 * origin tier replaces it with the same family at the target tier, keeping the
 * block state and every BlockEntity setting, filter, pattern and stored item.
 *
 * <p>Ported from the original {@code TierUpgradeItem}; the nine registered
 * stones are the five sequential upgrades plus the four direct Basic jumps.</p>
 */
public final class TierUpgradeItem extends Item {
    private final SccTier from;
    private final SccTier to;

    public TierUpgradeItem(SccTier from, SccTier to, Properties properties) {
        super(properties);
        this.from = from;
        this.to = to;
    }

    public SccTier from() { return from; }
    public SccTier to() { return to; }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        Player player = context.getPlayer();
        Direction side = null;
        if (level.getBlockEntity(pos) instanceof SccCableBusBlockEntity bus) {
            side = context.getClickedFace();
            if (bus.part(side) == null) side = bus.lastMenuSide();
            BlockState partState = side == null ? null : bus.partState(side);
            if (partState == null) {
                say(player, "scc.msg.upgrade.wrongblock");
                return InteractionResult.PASS;
            }
            state = partState;
        }

        Block currentBlock = state.getBlock();
        Block target = SccTierFamilies.sameFamily(currentBlock, to);
        if (target == null) {
            say(player, "scc.msg.upgrade.wrongblock");
            return InteractionResult.PASS;
        }
        SccTier current = SccTierFamilies.tierOf(currentBlock);
        if (current == null) {
            say(player, "scc.msg.upgrade.above");
            return InteractionResult.FAIL;
        }
        if (current == to) {
            say(player, "scc.msg.upgrade.already");
            return InteractionResult.FAIL;
        }
        if (current != from) {
            say(player, "scc.msg.upgrade.wrongtier",
                    Component.translatable("scc.tier." + from.id()),
                    Component.translatable("scc.tier." + current.id()));
            return InteractionResult.FAIL;
        }
        if (level.isClientSide) return InteractionResult.SUCCESS;

        boolean swapped = side != null
                ? TierUpgrades.swapPart(level, pos, side, target)
                : TierUpgrades.swap(level, pos, target);
        if (!swapped) {
            say(player, "scc.msg.upgrade.failed");
            return InteractionResult.FAIL;
        }
        if (player == null || !player.getAbilities().instabuild) context.getItemInHand().shrink(1);
        SccAdvancements.tierUpgraded(player);
        UpgradeEffect.play(level, pos, from.color(), to.color(), to.step());
        say(player, "scc.msg.upgrade.done", Component.translatable("scc.tier." + to.id()));
        return InteractionResult.SUCCESS;
    }

    /** Keeps every block state property the new block also has. */
    static BlockState carryOver(BlockState oldState, BlockState fresh) {
        BlockState result = fresh;
        for (Property<?> property : oldState.getProperties()) {
            if (!fresh.hasProperty(property)) continue;
            result = copy(oldState, result, property);
        }
        return result;
    }

    private static <T extends Comparable<T>> BlockState copy(
            BlockState oldState, BlockState fresh, Property<T> property) {
        return fresh.setValue(property, oldState.getValue(property));
    }

    static void say(@Nullable Player player, String key, Object... arguments) {
        if (player == null) return;
        Component[] components = new Component[arguments.length];
        for (int index = 0; index < arguments.length; index++) {
            Object value = arguments[index];
            components[index] = value instanceof Component component
                    ? component : Component.literal(String.valueOf(value));
        }
        SccNotices.say(player, Component.translatable(key, (Object[]) components));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip.upgrade",
                        Component.translatable("scc.tier." + from.id()),
                        Component.translatable("scc.tier." + to.id()))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("scc.tip.upgrade.keeps").withStyle(ChatFormatting.DARK_GRAY));
    }
}
