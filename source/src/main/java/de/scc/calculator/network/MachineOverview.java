package de.scc.calculator.network;

import de.scc.calculator.compat.custommachinery.CmMachines;
import de.scc.calculator.network.payload.MachineStatusPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Server side of the machine overview: builds the compact machine lines the
 * client parses and answers status requests with the original throttling.
 *
 * <p>Port adaptations, all caused by the simplified Fabric job model:</p>
 * <ul>
 *   <li>{@code CraftJob} became {@link SccCraftJobQueue.Job}. Its status is a
 *       persisted key instead of the original live status string, and it has no
 *       pause flag or share counters; the paused / sharing branches therefore
 *       have no data to read.</li>
 *   <li>{@code displayStatus} maps the port status keys to the original names
 *       and keeps the "locked but awaiting at a processor" promotion.</li>
 *   <li>{@code queuedAtMachine()} is approximated by an active escrow, which
 *       only exists after the job was dispatched to a machine.</li>
 *   <li>{@code doneAt(stepIndex)} is not tracked by the port job; the
 *       "inserting" line reports the first batch.</li>
 *   <li>{@code HandOnlyBlocks} is inlined here (same tag lookup) because the
 *       class is not part of the port.</li>
 *   <li>{@code ProcessorConfigMenu} is {@link ProcessingCalculatorMenu}; it
 *       carries the position but not the clicked cable side, so the side is
 *       used only to resolve the calculator and the menu position binds it.</li>
 * </ul>
 */
public final class MachineOverview {
   public static final int FREE = 0;
   public static final int WORKING = 1;
   public static final int BLOCKED = 2;
   public static final int UNLOADED = 3;
   public static final char F = '\u001e';
   public static final char A = '\u001f';
   public static final char ITEM = '\u0001';
   public static final char BLOCK = '\u0002';
   private static final int MIN_GAP = 10;
   private static final int MAX_LINES = 2000;
   private static final TagKey<Block> HAND_ONLY =
           TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "hand_only"));
   private static final Map<UUID, long[]> LAST = new HashMap<>();
   private static final Map<String, Map<String, String[]>> SEEN = new LinkedHashMap<>();

   private MachineOverview() {
   }

   static Status status(ProcessingCalculatorBlockEntity calculator, SccNetworkView view,
                        @Nullable SccCraftJobQueue.Job job) {
      Level level = calculator.getLevel();
      if (!view.online()) {
         return Status.of(BLOCKED, "nopower");
      }

      if (!calculator.hasMachine()) {
         return Status.of(BLOCKED, "nomachine");
      }

      if (!calculator.hasInventory() && !calculator.isStation()) {
         return Status.of(BLOCKED, handOnly(calculator.machineId()) ? "handonly" : "noaccess");
      }

      ProcessingCalculatorBlockEntity.LockMode lock = calculator.lockMode();
      if (lock == ProcessingCalculatorBlockEntity.LockMode.REDSTONE
              && level != null && level.hasNeighborSignal(calculator.getBlockPos())) {
         return Status.of(BLOCKED, "signal");
      }

      String wait = calculator.machineWait();
      if (job != null && wait != null && !wait.isEmpty()) {
         return Status.of(BLOCKED, "machinewait", wait);
      }

      if (calculator.unfueledFurnace()) {
         return Status.of(BLOCKED, "nofuel");
      }

      boolean working = calculator.stillWorking();
      if (lock == ProcessingCalculatorBlockEntity.LockMode.EMPTY && working) {
         return Status.of(job != null ? WORKING : BLOCKED, "notempty", machineBlock(calculator) + "");
      }

      if (calculator.awaitingResult()) {
         long[] progress = calculator.resultProgress();
         return progress[1] > 0L
                 ? Status.of(WORKING, "result.count", Math.min(progress[0], progress[1]), progress[1])
                 : Status.of(WORKING, "result");
      }

      if (job != null) {
         String display = displayStatus(job, view);
         switch (display) {
            case "missing":
               return Status.of(BLOCKED, "missing");
            case "machinefull":
               return Status.of(BLOCKED, "full");
            case "processing":
               if (job.escrow() != null && working && !calculator.machineRunning()
                       && level != null && level.getGameTime() - calculator.lastFlow() > 1200L) {
                  return Status.of(BLOCKED, "full");
               }
               break;
            case "waiting":
               if (!working) {
                  return Status.of(WORKING, "result");
               }
         }

         if (!working && !calculator.machineRunning()) {
            SccCraftJobQueue.PlannedStep step = currentStep(job);
            if (step != null && step.crafts() > 0L) {
               long batch = Math.max(1, calculator.batchMultiplier());
               long total = (step.crafts() + batch - 1L) / batch;
               // shortcut: the port job keeps no per-step done counter, so the first batch is shown.
               long done = Math.min(total, 1L);
               return Status.of(WORKING, "inserting", done, total);
            } else {
               return Status.of(WORKING, "working");
            }
         } else {
            return Status.of(WORKING, "working");
         }
      } else {
         return !working && !calculator.machineRunning()
                 ? Status.of(FREE, "idle") : Status.of(WORKING, "busy");
      }
   }

   /**
    * Original {@code CraftJob.displayStatus} over the port job: the persisted
    * status key is translated back to the original names, and "locked" is
    * promoted to "processing" while a processor holds the job awaiting output.
    */
   private static String displayStatus(SccCraftJobQueue.Job job, SccNetworkView view) {
      SccCraftJobQueue.Status status = SccCraftJobQueue.Status.from(job.status());
      String display = status == null ? "start" : switch (status) {
         case WAITING_FOR_MATERIALS -> "missing";
         case WAITING_FOR_MACHINE -> "locked";
         case RUNNING -> "processing";
         case READY, PLANNED -> "waiting";
         case COMPLETED, CANCELLED, FAILED -> status.key();
      };
      if ("locked".equals(display)) {
         for (ProcessingCalculatorBlockEntity processor : view.processors()) {
            if (processor.heldJob() == job.id() && processor.awaitingResult()) {
               return "processing";
            }
         }
      }
      return display;
   }

   @Nullable
   private static SccCraftJobQueue.PlannedStep currentStep(SccCraftJobQueue.Job job) {
      int index = job.completedSteps();
      return index >= 0 && index < job.plannedSteps().size() ? job.plannedSteps().get(index) : null;
   }

   /** Original {@code HandOnlyBlocks.is}; the class itself is not part of the port. */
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

   private static String machineBlock(ProcessingCalculatorBlockEntity calculator) {
      Level level = calculator.getLevel();
      if (level == null) {
         return "";
      }

      BlockPos pos = calculator.machinePos();
      if (!level.isLoaded(pos)) {
         return "";
      }

      BlockState state = level.getBlockState(pos);
      return state.isAir() ? "" : String.valueOf(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
   }

   static String icon(ProcessingCalculatorBlockEntity calculator) {
      if (calculator.manualPick() && calculator.manualMachine() != null) {
         return calculator.manualMachine();
      }

      String machine = machineBlock(calculator);
      return machine.isEmpty()
              ? String.valueOf(BuiltInRegistries.BLOCK.getKey(calculator.getBlockState().getBlock()))
              : machine;
   }

   static String overviewName(ProcessingCalculatorBlockEntity calculator) {
      if (!calculator.manualPick() && CmMachines.loaded()) {
         String id = CmMachines.idAt(calculator.getLevel(), calculator.machinePos());
         if (id != null) {
            return id;
         }
      }

      return calculator.machineName();
   }

   private static String clean(@Nullable String value) {
      return value == null ? "" : value.replace('\u001e', ' ').replace('\u001f', ' ').replace('\n', ' ');
   }

   static String line(ProcessingCalculatorBlockEntity calculator, SccNetworkView view) {
      SccCraftJobQueue.Job job = null;
      long held = calculator.heldJob();
      if (held != 0L) {
         job = view.jobById(held);
      }

      Status status = status(calculator, view, job);
      Level level = calculator.getLevel();
      BlockPos pos = calculator.getBlockPos();
      BlockPos machine = calculator.machinePos();
      StringBuilder line = new StringBuilder(160);
      line.append('m')
              .append('\u001e')
              .append(level == null ? "" : level.dimension().location().toString())
              .append('\u001e')
              .append(pos.getX())
              .append('\u001e')
              .append(pos.getY())
              .append('\u001e')
              .append(pos.getZ())
              .append('\u001e')
              .append(machine.getX())
              .append('\u001e')
              .append(machine.getY())
              .append('\u001e')
              .append(machine.getZ())
              .append('\u001e')
              .append(clean(icon(calculator)))
              .append('\u001e')
              .append(clean(overviewName(calculator)))
              .append('\u001e')
              .append(clean(calculator.label()))
              .append('\u001e')
              .append(status.state())
              .append('\u001e')
              .append(status.key())
              .append('\u001e');

      for (int index = 0; index < status.args().size(); index++) {
         if (index > 0) {
            line.append('\u001f');
         }

         line.append(clean(status.args().get(index)).replace("\u001f", " "));
      }

      line.append('\u001e');
      if (job != null) {
         line.append(job.id()).append('\u001e').append(clean(job.targetKey())).append('\u001e').append(job.amount());
      } else {
         line.append('0').append('\u001e').append('\u001e').append('0');
      }

      return line.toString();
   }

   private static boolean throttled(ServerPlayer player, int mode) {
      long now = player.level().getGameTime();
      long[] last = LAST.computeIfAbsent(player.getUUID(), ignored -> new long[]{-1000L, -1000L});
      int index = mode == 1 ? 1 : 0;
      if (now >= last[index] && now - last[index] < MIN_GAP) {
         return true;
      }

      last[index] = now;
      if (LAST.size() > 256) {
         MinecraftServer server = player.getServer();
         if (server != null) {
            LAST.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
         }
      }

      return false;
   }

   public static void answer(ServerPlayer player, MachineStatusPayload payload) {
      if (throttled(player, payload.mode())) {
         return;
      }

      String data;
      if (payload.mode() == MachineStatusPayload.MODE_ONE) {
         if (!(player.containerMenu instanceof ProcessingCalculatorMenu menu)
                 || !menu.pos().equals(payload.pos())) {
            return;
         }

         ProcessingCalculatorBlockEntity calculator = calculatorAt(player, payload.pos(), payload.side());
         if (calculator == null) {
            return;
         }

         SccNetworkView view = calculator.network();
         data = line(calculator, view == null ? SccNetworkView.empty(player.level(), payload.pos()) : view);
      } else {
         SccNetworkView view = terminalView(player, payload.pos());
         if (view == null) {
            return;
         }

         data = list(player.getServer(), view, payload.pos(), player.level());
      }

      int hash = data.hashCode();
      if (hash != payload.hash()) {
         SccBig.toPlayer(player, new MachineStatusPayload(payload.pos(), payload.side(), payload.mode(), hash, data));
      }
   }

   @Nullable
   private static ProcessingCalculatorBlockEntity calculatorAt(ServerPlayer player, BlockPos pos, int side) {
      if (side >= 0) {
         return SccParts.at(player.level(), pos, side) instanceof ProcessingCalculatorBlockEntity calculator
                 ? calculator : null;
      }
      return ProcessingCalculatorBlockEntity.findAt(player.level(), pos);
   }

   @Nullable
   private static SccNetworkView terminalView(ServerPlayer player, BlockPos pos) {
      boolean open;
      if (player.containerMenu instanceof SccTerminalMenu menu) {
         open = menu.pos().equals(pos);
      } else if (player.containerMenu instanceof SccCraftingTerminalMenu menu) {
         open = menu.pos().equals(pos);
      } else {
         open = false;
      }

      if (!open) {
         return null;
      }

      ServerLevel level = WirelessAccess.networkLevel(player, pos);
      if (level == null || !level.hasChunkAt(pos)) {
         return null;
      }

      SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
      return terminal == null ? null : terminal.network();
   }

   private static String siteKey(String dim, String x, String y, String z, String machine) {
      return dim + "/" + x + "/" + y + "/" + z + "/" + machine;
   }

   static String list(@Nullable MinecraftServer server, SccNetworkView view, BlockPos pos, Level level) {
      StringBuilder out = new StringBuilder(4096);
      out.append('h').append('\u001e').append(view.online() ? 1 : 0).append('\u001e')
              .append(view.truncated() ? 1 : 0).append('\n');
      String terminalKey = level.dimension().location() + "/" + pos.toShortString();
      Map<String, String[]> seen = SEEN.computeIfAbsent(terminalKey, ignored -> new LinkedHashMap<>());
      if (SEEN.size() > 64) {
         SEEN.remove(SEEN.keySet().iterator().next());
      }

      Set<String> present = new HashSet<>();
      int count = 0;

      for (ProcessingCalculatorBlockEntity calculator : view.processors()) {
         if (++count > MAX_LINES) {
            break;
         }

         String line = line(calculator, view);
         out.append(line).append('\n');
         String[] fields = line.split(String.valueOf('\u001e'), -1);
         String key = siteKey(fields[1], fields[2], fields[3], fields[4], fields[5] + "," + fields[6] + "," + fields[7]);
         present.add(key);
         if (seen.size() < 1024 || seen.containsKey(key)) {
            seen.put(key, fields);
         }
      }

      if (!view.online()) {
         return out.toString();
      }

      Iterator<Entry<String, String[]>> iterator = seen.entrySet().iterator();

      while (iterator.hasNext()) {
         Entry<String, String[]> entry = iterator.next();
         if (!present.contains(entry.getKey())) {
            String[] fields = entry.getValue();
            if (loaded(server, fields[1], fields[2], fields[3], fields[4])) {
               iterator.remove();
            } else {
               out.append('m');

               for (int index = 1; index <= 11; index++) {
                  out.append('\u001e').append(fields[index]);
               }

               out.append('\u001e')
                       .append(UNLOADED)
                       .append('\u001e')
                       .append("unloaded")
                       .append('\u001e')
                       .append('\u001e')
                       .append('0')
                       .append('\u001e')
                       .append('\u001e')
                       .append('0')
                       .append('\n');
            }
         }
      }

      return out.toString();
   }

   private static boolean loaded(@Nullable MinecraftServer server, String dim, String x, String y, String z) {
      try {
         ResourceLocation id = ResourceLocation.tryParse(dim);
         if (id == null || server == null) {
            return true;
         }

         ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
         return level == null ? false
                 : level.isLoaded(new BlockPos(Integer.parseInt(x), Integer.parseInt(y), Integer.parseInt(z)));
      } catch (RuntimeException invalid) {
         return true;
      }
   }

   record Status(int state, String key, List<String> args) {
      static Status of(int state, String key, Object... args) {
         ArrayList<String> values = new ArrayList<>(args.length);

         for (Object arg : args) {
            values.add(String.valueOf(arg));
         }

         return new Status(state, key, values);
      }
   }
}
