package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;

/**
 * Original {@code PortableScannerItem}: right-click a block to see its items
 * and tanks, read-only. The server resolves the block part and replies with
 * {@link de.scc.calculator.network.payload.ScannerViewPayload}.
 */
public class PortableScannerItem extends Item {
    public PortableScannerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(context.getPlayer() instanceof ServerPlayer player) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        BlockPos pos = context.getClickedPos();
        if (!serverLevel.isLoaded(pos) || !serverLevel.mayInteract(player, pos)) {
            return InteractionResult.PASS;
        }
        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(),
                pos, context.isInside());
        BlockEntity part = SccParts.at(serverLevel, pos, hit);
        if (part instanceof SccNetworkBlockEntity
                && !SccSecurity.check(player, SccNetworkCache.view(serverLevel, pos), SccSecurity.Right.TAKE)) {
            return InteractionResult.CONSUME;
        }
        int side = SccParts.sideOf(part);
        int face = context.getClickedFace().get3DDataValue();
        if (!ScannerContents.send(player, serverLevel, pos, side, face, true)) {
            player.displayClientMessage(Component.translatable("scc.msg.scanner.nothing"), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.tip.portable_scanner").withStyle(ChatFormatting.GRAY));
    }
}
