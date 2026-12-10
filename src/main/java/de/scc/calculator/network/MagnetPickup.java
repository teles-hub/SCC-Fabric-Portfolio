package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * Magnet pickup of the wireless terminal, ported from SCC 1.6.5.
 *
 * <p>The original listened to NeoForge's {@code ItemEntityPickupEvent.Pre}. Fabric
 * has no pickup event, so {@link #tryPickup(Player, ItemEntity)} is called from
 * {@code ItemEntityPickupMixin} at the head of {@code ItemEntity.playerTouch}.</p>
 */
public final class MagnetPickup {
   private static final int CACHE_TICKS = 10;
   private static final Map<UUID, MagnetPickup.State> STATE = new HashMap<>();

   private MagnetPickup() {
   }

   /**
    * Runs the original pickup hook.
    *
    * @return true when the magnet consumed the whole stack, so vanilla pickup
    *         must be cancelled; false lets vanilla continue with what is left.
    */
   public static boolean tryPickup(Player player, ItemEntity itemEntity) {
      if (!(player instanceof ServerPlayer serverPlayer)) {
         return false;
      }
      if (itemEntity.isRemoved() || itemEntity.hasPickUpDelay()) {
         return false;
      }
      // The target UUID has no public getter; ItemEntityPickupMixin checks it.
      Entity owner = itemEntity.getOwner();
      if (owner != null && owner.getUUID().equals(player.getUUID())) {
         return false;
      }

      try {
         MagnetPickup.State state = state(serverPlayer);
         SccNetworkAntennaBlockEntity antenna = state.antenna();
         if (antenna == null || antenna.isRemoved()) {
            return false;
         }

         SccNetworkView network = antenna.network();
         if (network == null || !network.online() || network.storages().isEmpty()) {
            return false;
         }

         ItemStack stack = itemEntity.getItem();
         if (stack.isEmpty()) {
            return false;
         }

         if (state.filter() != null && !state.filter().accepts(stack)) {
            return false;
         }

         ItemStack remainder = network.insert(stack.copy(), false);
         int taken = stack.getCount() - remainder.getCount();
         if (taken <= 0) {
            return false;
         }

         Item item = stack.getItem();
         if (remainder.isEmpty()) {
            serverPlayer.take(itemEntity, taken);
            itemEntity.discard();
            serverPlayer.awardStat(Stats.ITEM_PICKED_UP.get(item), taken);
            return true;
         }

         stack.setCount(remainder.getCount());
         serverPlayer.take(itemEntity, taken);
         serverPlayer.awardStat(Stats.ITEM_PICKED_UP.get(item), taken);
      } catch (Throwable error) {
         SccLog.warn("magnet", "magnet pickup failed: " + error);
      }
      return false;
   }

   private static MagnetPickup.State state(ServerPlayer player) {
      long gameTime = player.level().getGameTime();
      MagnetPickup.State cached = STATE.get(player.getUUID());
      if (cached != null && gameTime - cached.tick() >= 0L && gameTime - cached.tick() < CACHE_TICKS) {
         return cached;
      }

      MagnetPickup.State fresh = lookup(player, gameTime);
      STATE.put(player.getUUID(), fresh);
      return fresh;
   }

   private static MagnetPickup.State lookup(ServerPlayer player, long gameTime) {
      ItemStack terminal = WirelessAccess.find(player, stack -> RestockConfig.of(stack).magnet());
      if (terminal.isEmpty()) {
         return new MagnetPickup.State(gameTime, null, null);
      }

      RestockConfig config = RestockConfig.of(terminal);
      SccNetworkAntennaBlockEntity antenna = WirelessAccess.antenna(player, terminal, false);
      if (antenna == null || !WirelessAccess.inRange(player, antenna, WirelessAccess.linkedDim(terminal))) {
         return new MagnetPickup.State(gameTime, null, null);
      }

      SccNetworkView network = antenna.network();
      if (network == null || !network.online() || network.storages().isEmpty()) {
         return new MagnetPickup.State(gameTime, null, null);
      }

      if (!SccSecurity.may(player, network, SccSecurity.Right.PUT)) {
         return new MagnetPickup.State(gameTime, null, null);
      }

      ItemFilter filter = null;
      if (!config.magnetFilter().isEmpty() || config.magnetBlacklist()) {
         filter = new ItemFilter();
         for (int slot = 0; slot < config.magnetFilter().size() && slot < 9; slot++) {
            filter.set(slot, config.magnetFilter().get(slot));
         }
         filter.setBlacklist(config.magnetBlacklist());
      }

      return new MagnetPickup.State(gameTime, antenna, filter);
   }

   public static void forget(ServerPlayer player) {
      STATE.remove(player.getUUID());
   }

   private record State(long tick, @Nullable SccNetworkAntennaBlockEntity antenna,
                        @Nullable ItemFilter filter) {
   }
}
