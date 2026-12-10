package de.scc.calculator.client;

import de.scc.calculator.network.WirelessAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/** Client-side access to the wireless terminal the local player carries. */
public final class WirelessClient {
   private WirelessClient() {
   }

   public static ItemStack heldTerminal() {
      LocalPlayer player = Minecraft.getInstance().player;
      return player == null ? ItemStack.EMPTY : WirelessAccess.findAny(player);
   }
}
