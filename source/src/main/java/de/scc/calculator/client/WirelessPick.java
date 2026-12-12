package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.network.SccCableBusBlock;
import de.scc.calculator.network.WirelessAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Original {@code SccClientEvents.wirelessPick}: the vanilla pick-block key
 * asks the wireless network for the targeted block instead of the hotbar.
 */
public final class WirelessPick {
    private WirelessPick() { }

    /** Returns true when the vanilla pick should be cancelled. */
    public static boolean tryPick(Minecraft minecraft) {
        SccConfig config = SccConfig.get();
        if (!config.wirelessPick || minecraft.player == null || minecraft.level == null) return false;
        if (minecraft.player.getAbilities().instabuild) return false;
        if (!(minecraft.hitResult instanceof BlockHitResult hit)
                || minecraft.hitResult.getType() != HitResult.Type.BLOCK) {
            return false;
        }
        BlockState state = minecraft.level.getBlockState(hit.getBlockPos());
        ItemStack picked = new ItemStack(state.getBlock().asItem());
        if (state.getBlock() instanceof SccCableBusBlock) {
            ItemStack clone = state.getBlock().getCloneItemStack(minecraft.level, hit.getBlockPos(), state);
            if (!clone.isEmpty()) picked = new ItemStack(clone.getItem());
        }
        if (picked.isEmpty()) return false;
        if (minecraft.player.getInventory().findSlotMatchingItem(picked) >= 0) return false;
        PlatformNetworkClient.sendToServer(new WirelessAccess.PickPayload(
                BuiltInRegistries.ITEM.getId(picked.getItem()), true, config.wirelessPickOrder,
                config.pickLockedSlots & 511, config.pickKeepTools));
        return true;
    }
}
