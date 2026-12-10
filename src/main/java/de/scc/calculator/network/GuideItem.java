package de.scc.calculator.network;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * SCC Manual item, ported from SCC 1.6.5 {@code GuideItem}.
 *
 * <p>Right-clicking opens the guide on the client. The original called
 * {@code GuideOpener.open()} directly; here the client-only opener is injected
 * from the client entrypoint (same pattern as {@link DesignBrushItem}) so this
 * common item never references a client class.</p>
 */
public class GuideItem extends Item {

    public static float flip;

    private static volatile Runnable opener = () -> { };

    public GuideItem(Properties properties) {
        super(properties);
    }

    /** Registers the client opener; the client entrypoint passes {@code GuideOpener::open}. */
    public static void setOpener(@Nullable Runnable open) {
        opener = open == null ? () -> { } : open;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            opener.run();
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.guide.item.tip").withStyle(ChatFormatting.GRAY));
    }
}
