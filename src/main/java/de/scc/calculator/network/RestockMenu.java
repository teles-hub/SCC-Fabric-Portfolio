package de.scc.calculator.network;

import de.scc.calculator.registry.SccMenus;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Portable terminal restock editor, ported from SCC 1.6.5 {@code RestockMenu}. */
public class RestockMenu extends AbstractContainerMenu {
   public static int invY() {
      return 132;
   }

   public RestockMenu(int containerId, Inventory inventory) {
      super(SccMenus.RESTOCK.get(), containerId);
      int invY = invY();

      for (int row = 0; row < 3; row++) {
         for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, invY + row * 18));
         }
      }

      for (int col = 0; col < 9; col++) {
         this.addSlot(new Slot(inventory, col, 8 + col * 18, invY + 58));
      }
   }

   @Override
   public ItemStack quickMoveStack(Player player, int index) {
      Slot slot = this.slots.get(index);
      if (!slot.hasItem()) {
         return ItemStack.EMPTY;
      }

      ItemStack stack = slot.getItem();
      ItemStack copy = stack.copy();
      boolean moved = index < 27
              ? this.moveItemStackTo(stack, 27, 36, false)
              : this.moveItemStackTo(stack, 0, 27, false);
      if (!moved) {
         return ItemStack.EMPTY;
      }

      if (stack.isEmpty()) {
         slot.setByPlayer(ItemStack.EMPTY);
      } else {
         slot.setChanged();
      }

      return copy;
   }

   @Override
   public boolean stillValid(Player player) {
      return !WirelessAccess.findAny(player).isEmpty();
   }
}
