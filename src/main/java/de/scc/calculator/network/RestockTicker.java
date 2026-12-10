package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.compat.accessories.SccAccessoriesCompat;
import de.scc.calculator.platform.PlatformUtils;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.transfer.v1.context.ContainerItemContext;
import net.fabricmc.fabric.api.transfer.v1.item.PlayerInventoryStorage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;
import team.reborn.energy.api.EnergyStorage;

/**
 * Per-player restock pass of the wireless terminal, ported from SCC 1.6.5.
 *
 * <p>The original ran on NeoForge's {@code PlayerTickEvent.Post}; the Fabric port
 * is driven from {@code PlatformEvents} on {@code ServerTickEvents.END_SERVER_TICK}.
 * SccProfiler timings are dropped (the profiler is not part of this port), the
 * Curios iteration uses the Accessories bridge, and the gear package's
 * per-item charge rate is replaced by the base rate.</p>
 */
public final class RestockTicker {
   private static final int EVERY = 20;
   private static final int KINDS_PER_PASS = 3;
   private static final int FLUID_PER_PASS = 1000;
   private static final long CHEMICAL_PER_PASS = 1000L;
   private static final int ENERGY_EVERY = 5;
   private static final int ENERGY_PER_PASS = 200000;
   private static final int BATTERIES_PER_PASS = 18;
   private static final int CONTAINERS_PER_PASS = 6;
   private static final int QUESTS_EVERY = 40;
   private static final int FEED_EVERY = 40;
   private static final int XP_PER_ITEM = 50;
   private static final int REPAIRS_PER_PASS = 4;

   private RestockTicker() {
   }

   /** One original {@code PlayerTickEvent.Post} for a server player. */
   public static void tick(ServerPlayer player) {
      int phase = player.tickCount + player.getId();
      boolean every20 = phase % 20 == 0;
      boolean every5 = phase % 5 == 0;
      boolean every40 = phase % 40 == 0;
      if (!every20 && !every5) {
         return;
      }

      ItemStack terminal = WirelessAccess.findAny(player);
      if (terminal.isEmpty()) {
         return;
      }

      RestockConfig config = RestockConfig.of(terminal);
      if (!config.restocks()) {
         return;
      }

      SccNetworkAntennaBlockEntity antenna = WirelessAccess.antenna(player, terminal);
      if (antenna == null) {
         return;
      }
      if (!WirelessAccess.inRange(player, antenna, WirelessAccess.linkedDim(terminal))) {
         return;
      }

      SccNetworkView network = antenna.network();
      if (network == null || !network.online()) {
         return;
      }
      if (!SccSecurity.may(player, network, SccSecurity.Right.TAKE)) {
         return;
      }

      try {
         if (every20) {
            fillItems(player, network, config);
         }
         if (every20 && config.fluids()) {
            fillFluids(player, network);
         }
         if (every5 && config.energy()) {
            charge(player, network);
         }
         if (every20 && config.repair()) {
            repair(player, network);
         }
         if (every40 && config.feed()) {
            AutoFeed.feed(player, network, config);
         }
         if (every40 && config.quests()) {
            FtbQuestsCompat.scan(player, network, player.level().getGameTime(), QUESTS_EVERY);
         }
      } catch (Throwable error) {
         SccLog.warn("restock", "restock failed: " + error);
      }
   }

   private static void fillItems(ServerPlayer player, SccNetworkView network, RestockConfig config) {
      int filled = 0;
      for (RestockConfig.Entry entry : config.items()) {
         if (filled >= KINDS_PER_PASS) {
            return;
         }
         if (entry.key() == null || entry.want() <= 0) {
            continue;
         }

         int missing = entry.want() - countIn(player, entry.key());
         if (missing <= 0) {
            continue;
         }

         int amount = Math.min(missing, entry.key().display().getMaxStackSize());
         ItemStack taken = network.extractFree(entry.key(), entry.key().display(), amount, false);
         if (taken.isEmpty() && loose(entry.key())) {
            StackKey variant = bestVariant(network, entry.key(), player.level().getGameTime());
            if (variant != null) {
               taken = network.extractFree(variant, variant.display(), amount, false);
            }
         }

         if (!taken.isEmpty()) {
            filled++;
            if (!player.getInventory().add(taken)) {
               ItemStack leftover = network.insert(taken, false);
               if (!leftover.isEmpty()) {
                  player.drop(leftover, false);
               }
            }
         }
      }
   }

   private static boolean loose(StackKey key) {
      return key.plain() && key.display().getMaxStackSize() == 1;
   }

   @Nullable
   private static StackKey bestVariant(SccNetworkView network, StackKey key, long gameTime) {
      StackKey best = null;
      int bestEnergy = -1;

      for (Map.Entry<StackKey, Long> entry : network.stockLookup(gameTime, 0).entrySet()) {
         StackKey candidate = entry.getKey();
         if (candidate.item() != key.item() || entry.getValue() <= 0L) {
            continue;
         }

         EnergyStorage storage = EnergyStorage.ITEM.find(
                 candidate.display(), ContainerItemContext.withConstant(candidate.display()));
         int energy = storage == null ? 0 : (int) Math.min(Integer.MAX_VALUE, storage.getAmount());
         if (energy > bestEnergy) {
            best = candidate;
            bestEnergy = energy;
         }
      }

      return best;
   }

   private static int countIn(ServerPlayer player, StackKey key) {
      boolean loose = loose(key);
      int total = 0;
      Inventory inventory = player.getInventory();
      for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
         ItemStack stack = inventory.getItem(slot);
         if (!stack.isEmpty() && (loose ? stack.getItem() == key.item() : key.matches(stack))) {
            total += stack.getCount();
            if (total > 9999) {
               break;
            }
         }
      }
      return total;
   }

   private static void fillFluids(ServerPlayer player, SccNetworkView network) {
      int[] filled = new int[]{0};
      Inventory inventory = player.getInventory();
      PlayerInventoryStorage storage = PlayerInventoryStorage.of(player);

      for (int slot = 0; slot < inventory.getContainerSize() && filled[0] < BATTERIES_PER_PASS; slot++) {
         ContainerItemContext context = ContainerItemContext.ofPlayerSlot(player, storage.getSlot(slot));
         if (ItemRefill.refill(context, network)) {
            filled[0]++;
         }
      }

      if (filled[0] < BATTERIES_PER_PASS) {
         forEachEquipped(player, stack -> {
            if (ItemRefill.refill(ContainerItemContext.withConstant(stack), network)) {
               filled[0]++;
            }
            return filled[0] < BATTERIES_PER_PASS;
         });
      }
   }

   private static void repair(ServerPlayer player, SccNetworkView network) {
      if (!(player.level() instanceof ServerLevel level)) {
         return;
      }

      int[] repaired = new int[]{0};
      AtomicReference<List<Fluid>> fluids = new AtomicReference<>();
      Predicate<ItemStack> wants = stack -> {
         if (repaired[0] >= REPAIRS_PER_PASS) {
            return false;
         }
         if (!XpRepair.wants(level, stack)) {
            return true;
         }
         if (fluids.get() == null) {
            fluids.set(XpRepair.fluids(network));
         }
         if (XpRepair.repair(level, network, stack, XP_PER_ITEM, fluids.get()) <= 0) {
            return false;
         }
         repaired[0]++;
         return true;
      };

      Inventory inventory = player.getInventory();
      for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
         if (!wants.test(inventory.getItem(slot))) {
            return;
         }
      }

      forEachEquipped(player, wants);
   }

   private static void charge(ServerPlayer player, SccNetworkView network) {
      int[] charged = new int[]{0};
      Inventory inventory = player.getInventory();
      PlayerInventoryStorage storage = PlayerInventoryStorage.of(player);
      int size = inventory.getContainerSize();
      int offset = Math.max(0, size - 36);

      for (int index = 0; index < size && charged[0] < CONTAINERS_PER_PASS; index++) {
         int slot = index < offset ? 36 + index : index - offset;
         chargeOne(ContainerItemContext.ofPlayerSlot(player, storage.getSlot(slot)), network, charged);
      }

      if (charged[0] < CONTAINERS_PER_PASS) {
         forEachEquipped(player, stack -> {
            chargeOne(ContainerItemContext.withConstant(stack), network, charged);
            return charged[0] < CONTAINERS_PER_PASS;
         });
      }
   }

   /** Accessories is optional: the bridge class is only touched when the mod is present. */
   private static void forEachEquipped(ServerPlayer player, Predicate<ItemStack> action) {
      if (PlatformUtils.isModLoaded("accessories")) {
         SccAccessoriesCompat.forEachEquipped(player, action);
      }
   }

   private static void chargeOne(ContainerItemContext context, SccNetworkView network, int[] charged) {
      if (ItemCharging.battery(context) == null) {
         return;
      }
      charged[0]++;
      // The gear package is not part of this port, so the original's gear-specific
      // per-pass rate cannot be told apart; the base rate applies to every battery.
      long amount = ENERGY_PER_PASS;
      ItemCharging.charge(context, amount, 0,
              (value, simulate) -> SccPowerGrid.draw(network, SccPowerGrid.CHARGING, value, simulate));
   }
}
