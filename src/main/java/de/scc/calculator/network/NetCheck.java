package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.SccServerConfig;
import de.scc.calculator.network.payload.NetCheckPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * Network self-check, ported from SCC 1.6.5 {@code NetCheck}.
 *
 * <p>Answers a {@link NetCheckPayload} request with the original findings,
 * severities and 120-entry cap; the 20-tick per-player throttle and the
 * 12-block reach or open terminal-menu authority are unchanged.</p>
 *
 * <p>Adaptations: controllers come from {@code ControllerRegistry}, the
 * offline reason comes from {@link SccNetworkView#offlineReason()} (the
 * original scanner's {@code checkPower} rules),
 * unloaded spots come from {@code ControllerRegistry.asleepSource}, wireless
 * sites from {@link SccNetworkView#devices()}, and storage usage from the
 * internal {@code SccStorageBlockEntity} list plus the external connector
 * endpoints (no {@code counted()} memo). {@code StellarGear.fe} and
 * {@code HandOnlyBlocks} are reproduced as helpers below.</p>
 */
public final class NetCheck {
   public static final int OK = 0;
   public static final int INFO = 1;
   public static final int WARN = 2;
   public static final int ERROR = 3;
   public static final byte MARK_NONE = 0;
   public static final byte MARK_BOX = 1;
   public static final byte MARK_BEAM = 2;
   private static final int MAX_ENTRIES = 120;
   private static final int MAX_PER_KIND = 24;
   private static final int MIN_GAP = 20;
   private static final Map<UUID, Long> LAST = new HashMap<>();
   private static final TagKey<Block> HAND_ONLY =
         TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "hand_only"));

   private NetCheck() { }

   public static void answer(ServerPlayer player, NetCheckPayload payload) {
      long gameTime = player.level().getGameTime();
      Long last = LAST.get(player.getUUID());
      if (last != null && gameTime >= last && gameTime - last < MIN_GAP) {
         return;
      }

      LAST.put(player.getUUID(), gameTime);
      if (LAST.size() > 256) {
         LAST.keySet().removeIf(id -> player.server.getPlayerList().getPlayer(id) == null);
      }

      SccNetworkView view = viewFor(player, payload.via(), payload.pos());
      if (view == null) {
         NetCheckPayload.reply(player, payload, List.of(), -1);
      } else if (SccSecurity.check(player, view, SccSecurity.Right.TAKE)) {
         List<Entry> entries;
         try {
            entries = collect(view);
         } catch (Throwable error) {
            SccLog.caught("netcheck", "collecting the findings", error);
            entries = new ArrayList<>();
         }

         NetCheckPayload.reply(player, payload, entries, view.nodeCount());
      }
   }

   @Nullable
   private static SccNetworkView viewFor(ServerPlayer player, int via, BlockPos pos) {
      if (pos == null) {
         return null;
      }

      if (via == NetCheckPayload.VIA_BLOCK) {
         Level level = player.level();
         return SccSecurity.inReach(player, pos) && level.getBlockEntity(pos) instanceof NetworkNode
               ? SccNetworkCache.view(level, pos) : null;
      }

      // The port's storage and crafting terminal menus share SccTerminalView; the
      // menu carries the remote dimension used by wireless terminals.
      if (player.containerMenu instanceof SccTerminalView menu && menu.pos().equals(pos)) {
         ServerLevel level = player.server.getLevel(
               menu.remoteDimension() == null ? player.level().dimension() : menu.remoteDimension());
         SccTerminalBlockEntity terminal = level == null ? null : SccTerminalBlockEntity.findAt(level, pos);
         return terminal == null ? null : terminal.network();
      }

      return null;
   }

   private static Component tr(String key, Object... args) {
      return Component.translatable(key, args);
   }

   private static String dimOf(@Nullable Level level) {
      return level == null ? "" : level.dimension().location().toString();
   }

   private static Entry at(int severity, String icon, Component head, Component detail, Component fix,
                          BlockEntity entity) {
      return new Entry(severity, icon, head, detail, fix, dimOf(entity.getLevel()), entity.getBlockPos(), MARK_BOX);
   }

   private static Entry plain(int severity, String icon, Component head, Component detail, Component fix) {
      return new Entry(severity, icon, head, detail, fix, "", null, MARK_NONE);
   }

   public static List<Entry> collect(SccNetworkView view) {
      ArrayList<Entry> entries = new ArrayList<>();
      SccServerConfig config = SccServerConfig.get();
      List<CalculatorControllerBlockEntity> controllers = ControllerRegistry.controllers(view);
      CalculatorControllerBlockEntity lead = controllers.isEmpty() ? null : controllers.get(0);
      String offline = view.offlineReason();
      if (!offline.isEmpty()) {
         entries.add(new Entry(ERROR, "scc:calculator_controller",
               tr("scc.diag.offline.head"),
               tr("scc.diag.offline.why", tr("scc.jade.reason." + offline)),
               tr("scc.diag.offline.fix"),
               lead == null ? "" : dimOf(lead.getLevel()), lead == null ? null : lead.getBlockPos(),
               (byte)(lead == null ? 0 : 1)));
      }

      if (config.power && lead != null) {
         power(entries, lead);
      }

      if (controllers.size() > 1) {
         for (int index = 1; index < controllers.size() && index <= MAX_PER_KIND; index++) {
            entries.add(at(WARN, "scc:calculator_controller",
                  tr("scc.netcheck.controllers.head", controllers.size()),
                  tr("scc.netcheck.controllers.why", AsleepAreas.at(lead.getBlockPos())),
                  tr("scc.netcheck.controllers.fix"), controllers.get(index)));
         }
      }

      storage(entries, view, config);
      int asleepShown = 0;
      List<AsleepAreas.Spot> asleepSpots = ControllerRegistry.asleepSource.apply(view);

      for (AsleepAreas.Spot spot : asleepSpots) {
         if (asleepShown++ >= MAX_PER_KIND) {
            break;
         }

         AsleepAreas.Lines lines = AsleepAreas.lines(spot, null, 0.0, 0.0);
         entries.add(new Entry(WARN,
               spot.kind().equals(AsleepAreas.RECEIVER) ? "scc:wireless_receiver"
                     : (spot.kind().equals(AsleepAreas.TRANSMITTER) ? "scc:wireless_transmitter" : "scc:cable"),
               tr("scc.netcheck.asleep.head"),
               Component.literal(lines.where() + " - " + lines.via()),
               tr("scc.diag.asleep.fix"), spot.dim(), spot.pos(), MARK_BEAM));
      }

      if (asleepSpots.size() > MAX_PER_KIND) {
         entries.add(plain(WARN, "scc:cable",
               tr("scc.diag.asleep.head", asleepSpots.size()),
               tr("scc.asleep.more", asleepSpots.size() - MAX_PER_KIND),
               tr("scc.diag.asleep.fix")));
      }

      int blind = 0;
      int noInventory = 0;

      for (ProcessingCalculatorBlockEntity calculator : view.processors()) {
         String machine = calculator.machineId() == null ? calculator.category() : calculator.machineId();
         if (machine == null || machine.isBlank() || !calculator.hasMachine() && !calculator.isStation()) {
            if (blind++ < MAX_PER_KIND) {
               entries.add(at(WARN, "scc:processing_calculator",
                     tr("scc.netcheck.blind.head"),
                     tr("scc.diag.blind.why"),
                     tr("scc.diag.blind.fix"),
                     calculator));
            }
         } else if (!calculator.hasInventory() && !calculator.isStation() && noInventory++ < MAX_PER_KIND) {
            boolean handOnly = handOnly(calculator.machineId());
            entries.add(at(ERROR, "scc:processing_calculator",
                  tr("scc.netcheck.noinv.head", machine),
                  tr(handOnly ? "scc.diag.handonly.why" : "scc.diag.noinv.why"),
                  tr(handOnly ? "scc.diag.handonly.fix" : "scc.diag.noinv.fix"),
                  calculator));
         }
      }

      if (blind > MAX_PER_KIND) {
         entries.add(plain(WARN, "scc:processing_calculator",
               tr("scc.diag.blind.head", blind),
               tr("scc.asleep.more", blind - MAX_PER_KIND),
               tr("scc.diag.blind.fix")));
      }

      if (noInventory > MAX_PER_KIND) {
         entries.add(plain(ERROR, "scc:processing_calculator",
               tr("scc.diag.noinv.head", noInventory),
               tr("scc.asleep.more", noInventory - MAX_PER_KIND),
               tr("scc.diag.noinv.fix")));
      }

      wireless(entries, view);
      if (view.truncated()) {
         entries.add(plain(WARN, "scc:cable",
               tr("scc.diag.truncated.head"),
               tr("scc.diag.truncated.why"),
               tr("scc.diag.truncated.fix")));
      }

      if (online(view) && view.terminals().isEmpty()) {
         entries.add(plain(WARN, "scc:terminal",
               tr("scc.diag.noterminal.head"),
               tr("scc.diag.noterminal.why"),
               tr("scc.diag.noterminal.fix")));
      }

      if (view.crafters().isEmpty() && !view.processors().isEmpty()) {
         entries.add(plain(INFO, "scc:calculation_crafter",
               tr("scc.diag.nocrafter.head"),
               tr("scc.diag.nocrafter.why"),
               tr("scc.diag.nocrafter.fix")));
      }

      return entries.size() > MAX_ENTRIES ? new ArrayList<>(entries.subList(0, MAX_ENTRIES)) : entries;
   }

   private static boolean online(SccNetworkView view) {
      return view.offlineReason().isEmpty();
   }

   private static void power(List<Entry> entries, CalculatorControllerBlockEntity controller) {
      Set<String> shed = controller.ledger().shed();
      if (!shed.isEmpty()) {
         ArrayList<Component> groups = new ArrayList<>();

         for (String group : shed) {
            groups.add(tr("scc.power.group." + group));
         }

         MutableComponent names = groups.isEmpty() ? Component.empty() : groups.get(0).copy();

         for (int index = 1; index < groups.size(); index++) {
            names = names.append(", ").append(groups.get(index));
         }

         entries.add(at(ERROR, "scc:calculator_controller",
               tr("scc.netcheck.shed.head", shed.size()),
               tr("scc.netcheck.shed.why", names),
               tr("scc.netcheck.power.fix"),
               controller));
      }

      long capacity = controller.totalCapacity();
      long stored = controller.totalStored();
      long rate = controller.ratePerTick();
      if (capacity > 0L && controller.online()) {
         String rateText = fe(Math.round(rate / 100.0));
         if (stored <= 0L) {
            entries.add(at(ERROR, "scc:energy_storage",
                  tr("scc.netcheck.empty.head"),
                  tr("scc.netcheck.empty.why", rateText),
                  tr("scc.netcheck.power.fix"),
                  controller));
         } else {
            long percent = stored * 100L / capacity;
            boolean lowForUse = rate > 0L && stored < rate * 20L * 60L / 100L;
            if (percent < 10L || lowForUse) {
               entries.add(at(WARN, "scc:energy_storage",
                     tr("scc.netcheck.low.head", percent),
                     tr("scc.netcheck.low.why", fe(stored), fe(capacity), rateText),
                     tr("scc.netcheck.power.fix"),
                     controller));
            }
         }
      }
   }

   private static void storage(List<Entry> entries, SccNetworkView view, SccServerConfig config) {
      if (!online(view)) {
         return;
      }

      if (view.storages().isEmpty() && view.connectors().isEmpty()) {
         entries.add(plain(ERROR, "scc:storage_connector",
               tr("scc.diag.nostorage.head"),
               tr("scc.diag.nostorage.why"),
               tr("scc.diag.nostorage.fix")));
         return;
      }

      int warnPercent = Math.max(50, Math.min(100, config.storageWarnPercent));
      long used = 0L;
      long total = 0L;
      boolean unlimited = false;
      int boxes = 0;
      int loose = 0;

      for (SccStorageConnectorBlockEntity connector : view.connectors()) {
         if (!connector.hasItemEndpoint() && !connector.hasFluidEndpoint() && !connector.hasEnergyEndpoint()) {
            if (loose++ < MAX_PER_KIND) {
               entries.add(at(WARN, "scc:storage_connector",
                     tr("scc.netcheck.loose.head"),
                     tr("scc.netcheck.loose.why"),
                     tr("scc.netcheck.loose.fix"),
                     connector));
            }
         } else {
            long voided = connector.voidedItems();
            if (voided > 0L) {
               entries.add(at(WARN, "scc:storage_connector",
                     tr("scc.diag.void.head", voided),
                     tr("scc.diag.void.why"),
                     tr("scc.diag.void.fix"),
                     connector));
            }
         }
      }

      for (SccStorageBlockEntity storage : view.storages()) {
         if (storage.unlimitedStore()) {
            unlimited = true;
         } else {
            long[] usage = storage.slotUsage();
            used += usage[0];
            total += usage[1];
            if (usage[1] > 0L && usage[0] * 100L >= usage[1] * warnPercent && boxes < 8) {
               boxes++;
               entries.add(at(INFO, "scc:storage_connector",
                     tr("scc.netcheck.boxfull.head", usage[0] * 100L / usage[1]),
                     tr("scc.netcheck.boxfull.why", targetName(storage), usage[0], usage[1]),
                     tr("scc.diag.full.fix"),
                     storage));
            }
         }
      }

      if (!unlimited && total > 0L && used * 100L >= total * warnPercent) {
         long percent = used * 100L / total;
         entries.add(plain(percent >= 100L ? ERROR : WARN, "scc:storage_connector",
               tr("scc.netcheck.full.head", percent),
               tr("scc.diag.full.why", used, total),
               tr("scc.diag.full.fix")));
      }
   }

   private static void wireless(List<Entry> entries, SccNetworkView view) {
      Level level = view.level();
      if (level == null) {
         return;
      }

      int shown = 0;
      Set<BlockEntity> seen = new HashSet<>();
      for (BlockPos site : view.devices()) {
         if (shown >= MAX_PER_KIND) {
            break;
         }

         if (!level.isLoaded(site)) {
            continue;
         }

         BlockEntity entity = level.getBlockEntity(site);
         shown = wirelessAt(entries, entity, shown, seen);
         if (entity instanceof SccCableBusBlockEntity bus) {
            for (BlockEntity part : bus.parts()) {
               if (shown >= MAX_PER_KIND) {
                  break;
               }

               shown = wirelessAt(entries, part, shown, seen);
            }
         }
      }
   }

   private static int wirelessAt(List<Entry> entries, @Nullable BlockEntity entity, int shown,
                                 Set<BlockEntity> seen) {
      if (entity == null || !seen.add(entity)) {
         return shown;
      }

      if (entity instanceof SccWirelessReceiverBlockEntity receiver) {
         SccWirelessReceiverBlockEntity.State state = receiver.state();
         if (state != SccWirelessReceiverBlockEntity.State.LINKED
               && state != SccWirelessReceiverBlockEntity.State.ASLEEP) {
            String id = state.name().toLowerCase(Locale.ROOT);
            entries.add(at(state == SccWirelessReceiverBlockEntity.State.UNLINKED ? WARN : ERROR,
                  "scc:wireless_receiver",
                  tr("scc.netcheck.receiver.head"),
                  tr("scc.msg.receiver.state." + id),
                  tr("scc.netcheck.receiver.fix." + id),
                  receiver));
            return shown + 1;
         }
      } else if (entity instanceof SccWirelessTransmitterBlockEntity transmitter && transmitter.receiverCount() == 0) {
         entries.add(at(INFO, "scc:wireless_transmitter",
               tr("scc.netcheck.transmitter.head"),
               tr("scc.netcheck.transmitter.why"),
               tr("scc.netcheck.transmitter.fix"),
               transmitter));
         return shown + 1;
      }

      return shown;
   }

   /** Original {@code StorageConnectorBlockEntity.targetName}. */
   private static String targetName(BlockEntity entity) {
      try {
         return entity.getLevel() == null ? "?"
               : String.valueOf(BuiltInRegistries.BLOCK.getKey(
                     entity.getLevel().getBlockState(entity.getBlockPos()).getBlock()));
      } catch (Throwable error) {
         return "?";
      }
   }

   /** Original {@code HandOnlyBlocks.is}; the class is not part of this port. */
   private static boolean handOnly(@Nullable String machineId) {
      if (machineId == null || machineId.isBlank()) {
         return false;
      }

      ResourceLocation id = ResourceLocation.tryParse(machineId);
      if (id == null) {
         return false;
      }

      Block block = BuiltInRegistries.BLOCK.get(id);
      return block != null && block.builtInRegistryHolder().is(HAND_ONLY);
   }

   /** Original {@code StellarGear.fe}; the gear package is not part of this port. */
   private static String fe(long value) {
      if (value >= 1000000L) {
         return trim(value / 1000000.0) + "M";
      }

      return value >= 1000L ? trim(value / 1000.0) + "k" : Long.toString(value);
   }

   private static String trim(double value) {
      String text = String.format(Locale.ROOT, "%.2f", value);

      while (text.endsWith("0")) {
         text = text.substring(0, text.length() - 1);
      }

      return text.endsWith(".") ? text.substring(0, text.length() - 1) : text;
   }

   public record Entry(int sev, String icon, Component head, Component detail, Component fix, String dim,
                       @Nullable BlockPos pos, byte mark) {
   }
}
