package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/** Handheld terminal linked to an SCC network antenna. */
public final class WirelessTerminalItem extends Item {
    private final boolean crafting;

    public WirelessTerminalItem(Properties properties) { this(properties, false); }

    public WirelessTerminalItem(Properties properties, boolean crafting) {
        super(properties.stacksTo(1));
        this.crafting = crafting;
    }

    public boolean crafting() { return crafting; }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
                serverPlayer.openMenu(new SimpleMenuProvider(
                        (containerId, inventory, user) -> new RestockMenu(containerId, inventory),
                        Component.translatable("scc.gui.restock.title")));
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            WirelessAccess.open(serverPlayer, stack, crafting);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        BlockPos pos = WirelessAccess.linkedPos(stack);
        if (pos == null) {
            tooltip.add(Component.translatable("scc.tip.wireless.unlinked").withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatable("scc.tip.wireless.linked", pos.getX(), pos.getY(), pos.getZ())
                .withStyle(ChatFormatting.GRAY));
        var dimension = WirelessAccess.linkedDim(stack);
        if (dimension != null) {
            tooltip.add(Component.literal(dimension.location().toString()).withStyle(ChatFormatting.DARK_GRAY));
        }

        RestockConfig restock = RestockConfig.of(stack);
        if (restock.active()) {
            StringBuilder summary = new StringBuilder();
            if (!restock.items().isEmpty()) {
                summary.append(restock.items().size()).append("x ")
                        .append(Component.translatable("scc.gui.restock.kinds").getString());
            }
            if (restock.fluids()) {
                if (summary.length() > 0) summary.append(", ");
                summary.append(Component.translatable("scc.gui.restock.fluids").getString());
            }
            if (restock.energy()) {
                if (summary.length() > 0) summary.append(", ");
                summary.append(Component.translatable("scc.gui.restock.energy").getString());
            }
            if (restock.repair()) {
                if (summary.length() > 0) summary.append(", ");
                summary.append(Component.translatable("scc.gui.restock.repair").getString());
            }
            if (restock.quests()) {
                if (summary.length() > 0) summary.append(", ");
                summary.append(Component.translatable("scc.gui.restock.quests").getString());
            }
            tooltip.add(Component.translatable("scc.tip.restock.on", summary.toString())
                    .withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.add(Component.translatable("scc.tip.restock.off").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
