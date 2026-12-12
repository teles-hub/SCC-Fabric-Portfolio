package de.scc.calculator.network;

import de.scc.calculator.registry.SccDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Design Brush: stores a block design in the {@code brush_design} data
 * component, paints SCC blocks and copies an existing design while sneaking.
 *
 * <p>Port notes: the NeoForge {@code onItemUseFirst} hook becomes
 * {@link #useOn(UseOnContext)}. The original also painted combat gear
 * ({@code GearDesign}); that package belongs to the combat scope and is not
 * ported here. The design screen is client-only, so it is opened through
 * {@link #setScreenOpener(ScreenOpener)} instead of referencing a client class
 * from this common item.</p>
 */
public class DesignBrushItem extends Item {

    @FunctionalInterface
    public interface ScreenOpener {
        void open(InteractionHand hand);
    }

    private static volatile ScreenOpener screenOpener = hand -> { };

    public DesignBrushItem(Item.Properties properties) {
        super(properties);
    }

    /** Registers the client screen opener (G2-8: {@code DesignBrushScreen::open}). */
    public static void setScreenOpener(@Nullable ScreenOpener opener) {
        screenOpener = opener == null ? hand -> { } : opener;
    }

    @Nullable
    public static String design(ItemStack stack) {
        String design = stack.get(SccDataComponents.BRUSH_DESIGN.get());
        return design != null && !design.isEmpty() ? design : null;
    }

    public static void setDesign(ItemStack stack, @Nullable String design) {
        if (design != null && !design.isEmpty()) {
            stack.set(SccDataComponents.BRUSH_DESIGN.get(), design);
        } else {
            stack.remove(SccDataComponents.BRUSH_DESIGN.get());
        }
    }

    public static boolean validId(@Nullable String design) {
        return design != null && (design.isEmpty() || design.matches("[a-z_]{1,32}"));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (player == null || !BlockDesigns.paintable(level.getBlockState(pos))) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();
        if (player.isSecondaryUseActive()) {
            String existing = BlockDesigns.get(serverLevel, pos);
            setDesign(stack, existing);
            serverPlayer.displayClientMessage(
                    Component.translatable("scc.brush.picked", name(existing)), true);
            level.playSound(null, pos, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.6F);
            return InteractionResult.CONSUME;
        }
        if (!serverLevel.mayInteract(player, pos)
                || !player.mayUseItemAt(pos, context.getClickedFace(), stack)) {
            return InteractionResult.FAIL;
        }
        String design = design(stack);
        if (Objects.equals(BlockDesigns.get(serverLevel, pos), design)) {
            return InteractionResult.CONSUME;
        }
        BlockDesigns.set(serverLevel, pos, design);
        serverPlayer.displayClientMessage(
                Component.translatable("scc.brush.painted", name(design)), true);
        level.playSound(null, pos, SoundEvents.BRUSH_GENERIC, SoundSource.BLOCKS, 0.8F, 1.2F);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // GearDesign (de.scc.calculator.gear) is combat scope and intentionally
        // not ported; the brush always opens the design screen in the air.
        if (level.isClientSide) {
            screenOpener.open(hand);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    public static Component name(@Nullable String design) {
        return design == null
                ? Component.translatable("scc.brush.standard")
                : Component.translatable("scc.design." + design);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("scc.brush.tip.design",
                name(design(stack)).copy().withStyle(ChatFormatting.GOLD)).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("scc.brush.tip.paint").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.brush.tip.pick").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.brush.tip.choose").withStyle(ChatFormatting.DARK_GRAY));
        // "scc.brush.tip.gear" is omitted: gear painting is not part of this port.
    }
}
