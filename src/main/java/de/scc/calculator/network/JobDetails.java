package de.scc.calculator.network;

import com.mojang.authlib.GameProfile;
import de.scc.calculator.calc.SccExtraRecipes;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.JobDetailPayload;
import de.scc.calculator.network.payload.JobToastPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Server side of the SCC job detail view: builds the overview/detail lines the
 * {@code JobsPanel} parses and answers {@link JobDetailPayload} requests.
 *
 * <p>Ported from the original {@code JobDetails}. {@code CraftJob} is
 * {@link SccCraftJobQueue.Job}, {@code CraftStep} is
 * {@link SccCraftJobQueue.PlannedStep}, and {@link SccNetworkView} exposes
 * terminal positions instead of live terminal objects. The persisted per-step
 * counters are exposed by {@link SccCraftJobQueue.Job#doneAt(int)} and
 * {@link SccCraftJobQueue.Job#perRun(int)}; the remaining live fields
 * ({@code inFlightView}, {@code stockNeeds}, {@code branchOf},
 * {@code shareOthers}, {@code resultMade}, {@code releasesResult}) have no
 * port equivalent, so the affected lines are derived from the persisted plan
 * or omitted where marked. The original
 * {@code jobSpeedPercent()} lives on
 * {@link JobAcceleratorBlockEntity#speedPercent(Level, BlockPos)}.</p>
 */
public final class JobDetails {
   private static final int MAX_STEPS = 200;
   private static final int MAX_STOCK = 64;
   private static final int MIN_GAP = 10;
   private static final Map<UUID, long[]> LAST = new HashMap<>();
   private static final Map<UUID, String> NAMES = new HashMap<>();

   private JobDetails() {
   }

   public static String ownerName(@Nullable MinecraftServer server, @Nullable UUID owner) {
      if (owner == null) return "";
      String cached = NAMES.get(owner);
      if (cached != null) return cached;
      String name = "";
      if (server != null) {
         ServerPlayer online = server.getPlayerList().getPlayer(owner);
         if (online != null) name = online.getGameProfile().getName();
         else if (server.getProfileCache() != null) {
            name = server.getProfileCache().get(owner).map(GameProfile::getName).orElse("");
         }
      }
      if (!name.isEmpty()) {
         if (NAMES.size() > 512) NAMES.clear();
         NAMES.put(owner, name);
      }
      return name;
   }

   /**
    * Original {@code answer}: validates the open view, applies an action and
    * sends back the overview/detail pair when its hash changed. The per-player
    * {@code MIN_GAP} throttle is the original one ({@code JobDetails.java:83-97}).
    */
   public static void answer(ServerPlayer player, JobDetailPayload payload) {
      if (payload.via() == JobDetailPayload.VIA_TOAST) {
         JobToastPayload.answer(player, payload);
         return;
      }
      SccNetworkView view = viewFor(player, payload.via(), payload.pos());
      if (view == null) return;
      boolean acting = payload.op() != JobDetailPayload.OP_ASK;
      if (acting && payload.job() != 0L) {
         if (!SccSecurity.check(player, view, SccSecurity.Right.ORDER)) return;
         act(player, view, payload.job(), payload.op());
      }
      long now = player.level().getGameTime();
      long[] last = LAST.get(player.getUUID());
      if (acting || last == null || last[1] != payload.job() || now < last[0] || now - last[0] >= MIN_GAP) {
         LAST.put(player.getUUID(), new long[]{now, payload.job()});
         if (LAST.size() > 256) {
            MinecraftServer server = player.getServer();
            LAST.keySet().removeIf(id -> server == null || server.getPlayerList().getPlayer(id) == null);
         }
         String overview = overview(view);
         String detail = payload.job() == 0L ? "" : detail(view, payload.job());
         int hash = overview.hashCode() * 31 + detail.hashCode();
         if (acting || hash != payload.hash()) {
            SccBig.toPlayer(player, new JobDetailPayload(payload.pos(), payload.via(), payload.job(),
                  JobDetailPayload.OP_ASK, hash, overview, detail));
         }
      }
   }

   /**
    * Original {@code jobAction} reduced to what the queue persists:
    * {@link SccCraftJobQueue#cancel(long, UUID, long)}. The queue has no pause
    * flag or ordering operation ({@code SccCraftJobQueue.java:123-133}), so
    * pause/up/down are ignored. The original terminal let an ORDER actor cancel
    * any job ({@code TerminalBlockEntity.java:1281-1327}); the queue only
    * accepts the owner ({@code SccCraftJobQueue.java:128}).
    */
   private static void act(ServerPlayer player, SccNetworkView view, long jobId, int op) {
      if (op != JobDetailPayload.OP_CANCEL) return;
      Level level = view.level();
      if (level == null) return;
      for (BlockPos pos : view.terminals()) {
         SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
         if (terminal == null || terminal.craftJobs().byId(jobId) == null) continue;
         if (terminal.craftJobs().cancel(jobId, player.getUUID(), level.getGameTime())) terminal.setChanged();
         return;
      }
   }

   /** Original {@code openMonitor}: sends the monitor overview as an OP_OPEN message. */
   public static void openMonitor(ServerPlayer player, CraftingMonitorBlockEntity monitor) {
      SccNetworkView view = MonitorBlocks.network(monitor);
      String overview = overview(view);
      LAST.put(player.getUUID(), new long[]{player.level().getGameTime(), 0L});
      SccBig.toPlayer(player, new JobDetailPayload(monitor.getBlockPos(),
            JobDetailPayload.VIA_MONITOR, 0L, JobDetailPayload.OP_OPEN,
            overview.hashCode() * 31, overview, ""));
   }

   /**
    * Original {@code viewFor}. The terminal branch used {@code TerminalAccess}
    * with the menu's dimension and cable side; the Fabric menus expose only the
    * position, and {@link WirelessAccess#networkLevel} resolves the wireless
    * dimension, so the side is not needed.
    */
   @Nullable
   private static SccNetworkView viewFor(ServerPlayer player, int via, BlockPos pos) {
      if (via == JobDetailPayload.VIA_MONITOR) {
         Level level = player.level();
         if (!level.isLoaded(pos) || player.distanceToSqr(pos.getCenter()) > 1024.0D) return null;
         for (int side = -1; side < 6; side++) {
            if (SccParts.at(level, pos, side) instanceof CraftingMonitorBlockEntity monitor) {
               return MonitorBlocks.network(monitor);
            }
         }
         return null;
      }
      SccTerminalBlockEntity terminal = null;
      if (player.containerMenu instanceof SccTerminalMenu terminalMenu && terminalMenu.pos().equals(pos)) {
         terminal = terminalFor(player, pos);
      } else if (player.containerMenu instanceof SccCraftingTerminalMenu craftingMenu && craftingMenu.pos().equals(pos)) {
         terminal = terminalFor(player, pos);
      }
      return terminal == null ? null : terminal.network();
   }

   @Nullable
   private static SccTerminalBlockEntity terminalFor(ServerPlayer player, BlockPos pos) {
      var level = WirelessAccess.networkLevel(player, pos);
      return level == null || !level.hasChunkAt(pos) ? null : SccTerminalBlockEntity.findAt(level, pos);
   }

   /** Original {@code overview}: concatenates the job report of every distinct terminal. */
   public static String overview(SccNetworkView view) {
      StringBuilder out = new StringBuilder(512);
      Set<SccTerminalBlockEntity> seen = new HashSet<>();
      Level level = view.level();
      if (level == null) return "";
      for (BlockPos pos : view.terminals()) {
         SccTerminalBlockEntity terminal = SccTerminalBlockEntity.findAt(level, pos);
         if (terminal != null && seen.add(terminal)) report(out, terminal, view);
      }
      return out.toString();
   }

   /**
    * Rebuilds the original {@code CraftJob.report} grammar
    * ({@code CraftJob.java:5398-5488}) from the port queue, matching what
    * {@code PinRow}/{@code SccNetworkTerminalScreen} already parse.
    *
    * <p>{@code born} is game time ({@link SccCraftJobQueue.Job#createdAt()}),
    * not the original wall clock; {@code eta}, {@code share}, branch fields and
    * the quiet flag have no port equivalent. The step line carries the
    * queue's per-step crafts/done counters ({@code doneAt}/{@code perRun}).</p>
    */
   private static void report(StringBuilder out, SccTerminalBlockEntity terminal, SccNetworkView view) {
      MinecraftServer server = terminal.getLevel() == null ? null : terminal.getLevel().getServer();
      List<SccCraftJobQueue.Job> jobs = terminal.craftJobs().jobs();
      for (SccCraftJobQueue.Job job : jobs) {
         SccCraftJobQueue.Status status = status(job);
         if (status == SccCraftJobQueue.Status.COMPLETED || status == SccCraftJobQueue.Status.CANCELLED
               || status == SccCraftJobQueue.Status.FAILED) {
            out.append("end|").append(job.targetKey()).append('|').append(job.amount()).append('|')
                  .append(status == SccCraftJobQueue.Status.COMPLETED ? 1 : 0).append('|')
                  .append(status.key()).append('\n');
         }
      }
      for (SccCraftJobQueue.Job job : jobs) {
         SccCraftJobQueue.Status status = status(job);
         if (status != SccCraftJobQueue.Status.WAITING_FOR_MATERIALS
               && status != SccCraftJobQueue.Status.WAITING_FOR_MACHINE
               && status != SccCraftJobQueue.Status.RUNNING) continue;
         out.append("job|").append(job.targetKey()).append('|').append(job.amount()).append('|')
               .append(Math.min(job.completedSteps() + 1, job.stepCount())).append('|')
               .append(job.stepCount()).append('|').append(reason(status)).append('|')
               .append(job.id()).append('|')
               .append(ownerName(server, owner(job)).replace('|', '/')).append('|')
               .append(job.createdAt()).append('|').append(0).append('\n');
         int index = job.completedSteps();
         if (index >= 0 && index < job.plannedSteps().size()) {
            SccCraftJobQueue.PlannedStep step = job.plannedSteps().get(index);
            out.append("step|").append(step.outputKey()).append('|').append(job.perRun(index)).append('|')
                  .append(step.crafts()).append('|').append(job.doneAt(index)).append('|')
                  .append(step.recipeType()).append('\n');
         }
         if (!job.reason().isEmpty()) {
            out.append("why|").append(job.reason().replace('|', '/').replace('\n', ' ')).append('\n');
         }
         for (SccCraftJobQueue.Requirement missing : job.missing()) {
            StackKey key = StackKey.decode(missing.key());
            out.append("miss|").append(missing.key()).append('|').append(missing.amount()).append('|')
                  .append(key == null ? 0L : view.countFor(key, EnchantedUse.allows(owner(job)))).append('\n');
         }
      }
      for (SccCraftJobQueue.Job job : jobs) {
         SccCraftJobQueue.Status status = status(job);
         if (status == SccCraftJobQueue.Status.PLANNED || status == SccCraftJobQueue.Status.READY) {
            out.append("q|").append(job.targetKey()).append('|').append(job.amount()).append('|')
                  .append(job.id()).append('|')
                  .append(ownerName(server, owner(job)).replace('|', '/')).append('|')
                  .append(job.createdAt()).append('|').append(0).append('\n');
         }
      }
   }

   @Nullable
   private static UUID owner(SccCraftJobQueue.Job job) {
      try {
         return UUID.fromString(job.owner());
      } catch (RuntimeException invalid) {
         return null;
      }
   }

   private static SccCraftJobQueue.Status status(SccCraftJobQueue.Job job) {
      SccCraftJobQueue.Status status = SccCraftJobQueue.Status.from(job.status());
      return status == null ? SccCraftJobQueue.Status.FAILED : status;
   }

   private static String reason(SccCraftJobQueue.Status status) {
      return switch (status) {
         case WAITING_FOR_MATERIALS -> "missing";
         case WAITING_FOR_MACHINE -> "locked";
         case RUNNING -> "processing";
         case READY, PLANNED -> "waiting";
         case COMPLETED -> "done";
         case CANCELLED -> "cancelled";
         case FAILED -> "stalled";
      };
   }

   /** Output per craft from the plan totals; the recipe's own count is not persisted. */
   private static int perRun(SccCraftJobQueue.PlannedStep step) {
      long per = step.produced() / Math.max(1L, step.crafts());
      return (int) Math.max(1L, Math.min(Integer.MAX_VALUE, per));
   }

   /** Original {@code detail}: one job encoded for the panel parser. */
   public static String detail(SccNetworkView view, long id) {
      return detail(view, view.jobById(id), id);
   }

   /**
    * Detail for a concrete queue job. The toast keeps the job record after it
    * becomes terminal, when {@link SccNetworkView#jobById} no longer returns it.
    */
   public static String detail(SccNetworkView view, SccCraftJobQueue.Job job) {
      return detail(view, job, job.id());
   }

   private static String detail(SccNetworkView view, @Nullable SccCraftJobQueue.Job job, long id) {
      if (job == null) return "gone|" + id + "\n";
      SccCraftJobQueue.Status status = status(job);
      boolean queued = status == SccCraftJobQueue.Status.PLANNED || status == SccCraftJobQueue.Status.READY;
      String state = queued ? "queued" : reason(status);
      boolean enchantedAllowed = EnchantedUse.allows(owner(job));
      List<SccCraftJobQueue.PlannedStep> steps = job.plannedSteps();
      int current = queued ? -1 : job.completedSteps();

      StringBuilder out = new StringBuilder(1024);
      out.append("d|").append(job.id()).append('|').append(job.targetKey()).append('|')
            .append(job.amount()).append('|').append(state).append('|')
            .append(Math.min(current + 1, steps.size())).append('|').append(steps.size()).append('|')
            .append(view.online() ? 1 : 0).append('|').append(speedOf(view)).append('\n');
      // why: original waitText()/stuckHint(); the queue persists one reason string.
      if (!job.reason().isEmpty()) {
         out.append("why|").append(job.reason().replace('|', '/').replace('\n', ' ')).append('\n');
      }
      // fr: original resultMade()/releasesResult() (JobDetails.java:234-237); the port Job has no such counters.

      Set<StackKey> outputs = new HashSet<>();
      for (SccCraftJobQueue.PlannedStep step : steps) {
         StackKey key = StackKey.decode(step.outputKey());
         if (key != null) outputs.add(key);
      }
      // Branches: original branchOf()/branchOfItem() (JobDetails.java:245-251); the port has no branch jobs.

      int shownSteps = Math.min(steps.size(), MAX_STEPS);
      for (int index = 0; index < shownSteps; index++) {
         SccCraftJobQueue.PlannedStep step = steps.get(index);
         if (StackKey.decode(step.outputKey()) == null) continue;
         long done = job.doneAt(index);
         String mark;
         if (index == current) mark = stuckState(state) ? "w" : "r";
         else if (index < job.completedSteps()) mark = "d";
         else mark = "p";

         List<String> missing = List.of();
         boolean atCraft = index == current && done >= step.crafts();
         if (!"d".equals(mark) && !atCraft) missing = missingFor(view, step, index == current, outputs, enchantedAllowed);
         if ("p".equals(mark) && !missing.isEmpty()) mark = "x";
         if ("w".equals(mark) && "missing".equals(state) && !missing.isEmpty()) mark = "x";

         out.append("s|").append(index).append('|').append(step.outputKey()).append('|')
               .append(perRun(step)).append('|').append(step.crafts()).append('|').append(done)
               .append('|').append(step.recipeType()).append('|').append(mark).append('\n');
         if (!"d".equals(mark)) machines(out, view, job, step, index, index == current);
         for (String line : missing) out.append("sn|").append(index).append('|').append(line).append('\n');
      }

      // sf: original inFlightView() (JobDetails.java:305-316); the escrow lots are the real in-machine materials.
      if (current >= 0 && current < steps.size() && job.escrow() != null) {
         int shown = 0;
         for (SccCraftJobQueue.EscrowLot lot : job.escrow().materials()) {
            out.append("sf|").append(lot.itemKey()).append('|').append(lot.amount()).append('\n');
            if (++shown >= 8) break;
         }
      }
      // r: original stockNeeds() (JobDetails.java:318-333); the persisted missing requirements are the same demand.
      int shownNeeds = 0;
      for (SccCraftJobQueue.Requirement need : job.missing()) {
         StackKey key = StackKey.decode(need.key());
         if (key == null || need.amount() <= 0L) continue;
         out.append("r|").append(need.key()).append('|').append(need.amount()).append('|')
               .append(view.countFor(key, EnchantedUse.allows(owner(job)))).append('\n');
         if (++shownNeeds >= MAX_STOCK) break;
      }
      return out.toString();
   }

   private static boolean stuckState(String state) {
      return switch (state) {
         case "crafting", "processing", "start", "trading", "machinefull", "waiting", "redstonewait", "flowwait" -> false;
         default -> true;
      };
   }

   /**
    * Original {@code missingFor}. The current step checks one batch against the
    * escrow-aware free stock; later steps check the whole plan against total
    * stock, skipping items the plan itself produces.
    */
   private static List<String> missingFor(SccNetworkView view, SccCraftJobQueue.PlannedStep step,
                                          boolean current, Set<StackKey> outputs,
                                          boolean enchantedAllowed) {
      List<String> result = new ArrayList<>();
      if (CraftStep.isExternal(ResourceLocation.tryParse(step.recipeType()))) return result;
      for (SccCraftJobQueue.PlannedInput input : step.inputs()) {
         if (result.size() >= 6) break;
         StackKey key = StackKey.decode(input.itemKey());
         if (key == null) continue;
         long need;
         long have;
         if (current) {
            need = input.consumed() ? input.count() : 1L;
            have = input.consumed() ? view.freeFor(key, enchantedAllowed) : view.countFor(key, enchantedAllowed);
         } else {
            if (outputs.contains(key)) continue;
            need = input.consumed() ? input.count() * Math.max(1L, step.crafts()) : 1L;
            have = view.countFor(key, enchantedAllowed);
         }
         if (have < need) result.add(key.encode() + "|" + need + "|" + have);
      }
      return result;
   }

   /**
    * Original {@code machines}, using the port's machine lists. The original
    * selected a processor through {@code CraftJob.canRun}; the port has no such
    * per-job predicate, so a processor holding this job is preferred, otherwise
    * the first attached processor is shown.
    */
   private static void machines(StringBuilder out, SccNetworkView view, SccCraftJobQueue.Job job,
                                SccCraftJobQueue.PlannedStep step, int index, boolean current) {
      ResourceLocation type = ResourceLocation.tryParse(step.recipeType());
      if (CraftStep.isExternal(type)) {
         out.append("sm|").append(index).append(CraftStep.AE2.equals(type) ? "|a||||||0\n" : "|r||||||0\n");
         return;
      }
      if (type != null && "minecraft".equals(type.getNamespace()) && "crafting".equals(type.getPath())) {
         int shown = 0;
         for (SccCalculationCrafterBlockEntity crafter : view.crafters()) {
            boolean busy = current && crafter.remainingTicks() > 0L;
            spot(out, index, "c", crafterId(crafter), crafter.getLevel(), crafter.getBlockPos(), busy ? 1 : 0);
            if (++shown >= 4) break;
         }
         if (shown == 0) out.append("sm|").append(index).append("|n||||||0\n");
         return;
      }
      if (SccExtraRecipes.isDirect(type)) return;

      int shown = 0;
      for (ProcessingCalculatorBlockEntity processor : view.processors()) {
         if (!processor.hasMachine()) continue;
         boolean held = processor.heldJob() == job.id();
         if (current && !held) continue;
         int lage = held
               ? (!processor.stillWorking() && !processor.awaitingResult() ? idleLage(job) : 1)
               : (current ? 0 : 3);
         machineSpot(out, index, processor, lage);
         if (++shown >= 4) break;
      }
      if (shown == 0) {
         for (ProcessingCalculatorBlockEntity processor : view.processors()) {
            if (!processor.hasMachine()) continue;
            machineSpot(out, index, processor, current ? (processor.awaitingResult() ? 6 : 0) : 3);
            shown++;
            break;
         }
      }
      if (shown == 0) {
         out.append("sm|").append(index).append("|n|")
               .append(step.recipeType().replace('|', '/')).append("|||||0\n");
      }
   }

   /** Original {@code idleLage}; paused/machinefull/share states have no port status. */
   private static int idleLage(SccCraftJobQueue.Job job) {
      return switch (status(job)) {
         case WAITING_FOR_MATERIALS -> 5;
         case WAITING_FOR_MACHINE -> 0;
         case READY, PLANNED -> 6;
         case RUNNING -> 9;
         default -> 0;
      };
   }

   private static String crafterId(SccCalculationCrafterBlockEntity crafter) {
      ResourceLocation id = BuiltInRegistries.BLOCK.getKey(crafter.getBlockState().getBlock());
      return id == null ? "scc:calculation_crafter" : id.toString();
   }

   private static void machineSpot(StringBuilder out, int index, ProcessingCalculatorBlockEntity processor, int lage) {
      String machine = processor.machineId();
      if (machine == null || machine.isBlank()) machine = processor.machineName();
      Level level = processor.getLevel();
      BlockPos pos = processor.machinePos();
      if (pos == null) pos = processor.getBlockPos();
      spot(out, index, "m", machine, level, pos, lage);
   }

   private static void spot(StringBuilder out, int index, String kind, String block,
                            @Nullable Level level, BlockPos pos, int lage) {
      out.append("sm|").append(index).append('|').append(kind).append('|')
            .append(block.replace('|', '/')).append('|')
            .append(level == null ? "" : level.dimension().location().toString()).append('|')
            .append(pos.getX()).append('|').append(pos.getY()).append('|').append(pos.getZ()).append('|')
            .append(lage).append('\n');
   }

   /** Original {@code speedOf}; the accelerator is network-wide in the port. */
   private static int speedOf(SccNetworkView view) {
      return view.level() == null || view.origin() == null
            ? 0 : JobAcceleratorBlockEntity.speedPercent(view.level(), view.origin());
   }
}
