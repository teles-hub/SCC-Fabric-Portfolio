package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.screen.SccIcons;
import de.scc.calculator.mixin.client.AbstractContainerScreenAccessor;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Hotbar slot locks, ported from SCC 1.6.5 {@code HotbarLocks}.
 *
 * <p>The port's pick handling does not read the locked-slot mask yet (original
 * {@code SccClientEvents.wirelessPick}), so locks are persisted and drawn on the
 * hotbar and container screens, but do not change pick behaviour.</p>
 *
 * <p>Fabric adaptations:</p>
 * <ul>
 *   <li>{@code KeyConflictContext.UNIVERSAL} and {@code KeyModifier.ALT} do not
 *       exist; K is registered and {@link Screen#hasAltDown()} is checked when
 *       the click is consumed.</li>
 *   <li>{@code VanillaGuiLayers.HOTBAR} and {@code ContainerScreenEvent.Render.Foreground}
 *       have no Fabric equivalent; marks are drawn from the HUD callback and
 *       {@code ScreenEvents.afterRender}.</li>
 * </ul>
 */
@Environment(EnvType.CLIENT)
public final class HotbarLocks {
   private HotbarLocks() {
   }

   public static boolean locked(int slot) {
      return slot >= 0 && slot < 9 && (SccConfig.get().pickLockedSlots & 1 << slot) != 0;
   }

   public static void toggle(int slot) {
      if (slot < 0 || slot >= 9) {
         return;
      }
      SccConfig config = SccConfig.get();
      config.pickLockedSlots ^= 1 << slot;
      SccConfig.save();
      boolean locked = locked(slot);
      SccNotice.show(ItemStack.EMPTY,
            Component.translatable(locked ? "scc.msg.hotbar.locked" : "scc.msg.hotbar.unlocked", slot + 1),
            locked);
   }

   /** Original {@code HotbarLocks.tick}: ALT+K toggles the selected slot while in game. */
   public static void tick(Minecraft client) {
      while (SccClientRegistry.LOCK_SLOT_KEY != null && SccClientRegistry.LOCK_SLOT_KEY.consumeClick()) {
         if (client.player != null
               && (client.screen == null || UiHooks.isPlaceholder(client.screen))
               && Screen.hasAltDown()) {
            toggle(client.player.getInventory().selected);
         }
      }
   }

   /** Original {@code HotbarLocks.key}: ALT+K toggles the hovered inventory slot in a container screen. */
   public static boolean key(AbstractContainerScreen<?> screen, int keyCode, int scanCode) {
      if (SccClientRegistry.LOCK_SLOT_KEY == null
            || !SccClientRegistry.LOCK_SLOT_KEY.matches(keyCode, scanCode)
            || !Screen.hasAltDown()) {
         return false;
      }
      Slot slot = ((AbstractContainerScreenAccessor) screen).scc_getHoveredSlot();
      if (slot != null && slot.container instanceof Inventory) {
         int index = slot.getContainerSlot();
         if (index >= 0 && index < 9) {
            toggle(index);
            return true;
         }
      }
      return false;
   }

   /** Original {@code HotbarLocks.hud}: lock marks over the vanilla hotbar. */
   public static void renderHud(GuiGraphics graphics) {
      int locked = SccConfig.get().pickLockedSlots & 511;
      Minecraft client = Minecraft.getInstance();
      if (locked == 0 || client.player == null || client.options.hideGui || client.player.isSpectator()) {
         return;
      }
      int left = graphics.guiWidth() / 2 - 91;
      int top = graphics.guiHeight() - 22;
      for (int slot = 0; slot < 9; slot++) {
         if ((locked & 1 << slot) != 0) {
            mark(graphics, left + 3 + slot * 20 + 8, top + 2);
         }
      }
   }

   /** Original {@code HotbarLocks.screen}: lock marks over inventory slots of a container screen. */
   public static void renderSlots(AbstractContainerScreen<?> screen, GuiGraphics graphics) {
      int locked = SccConfig.get().pickLockedSlots & 511;
      if (locked == 0) {
         return;
      }
      for (Slot slot : screen.getMenu().slots) {
         if (slot.container instanceof Inventory && slot.isActive()) {
            int index = slot.getContainerSlot();
            if (index >= 0 && index < 9 && (locked & 1 << index) != 0) {
               mark(graphics, slot.x + 8, slot.y - 1);
            }
         }
      }
   }

   private static void mark(GuiGraphics graphics, int x, int y) {
      graphics.pose().pushPose();
      graphics.pose().translate(x, y, 300.0F);
      graphics.pose().scale(0.75F, 0.75F, 1.0F);
      SccIcons.draw(graphics, "lock", 0, 0, 12, 12, SccIcons.Look.NORMAL);
      graphics.pose().popPose();
   }
}
