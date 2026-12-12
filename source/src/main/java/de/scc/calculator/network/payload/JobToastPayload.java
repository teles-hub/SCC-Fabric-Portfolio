package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.JobDetails;
import de.scc.calculator.network.SccBig;
import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccNetworkView;
import de.scc.calculator.network.SccTerminalBlockEntity;
import de.scc.calculator.network.SccWire;
import de.scc.calculator.platform.PlatformNetwork;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * S2C finished-job summary consumed by {@code JobToast}.
 *
 * <p>{@link #send} and {@link #answer} are ported from the original
 * ({@code JobToastPayload.java:60-102}). {@code CraftJob} became
 * {@link SccCraftJobQueue.Job}: the toast reads the persisted target, amount,
 * step count and status, and the detail text comes from
 * {@link JobDetails#detail(SccNetworkView, SccCraftJobQueue.Job)}. The original
 * wall-clock {@code born()} is not persisted by the port; the elapsed time is
 * derived from the job's game-time stamps at 50 ms per tick. The last details
 * are kept per job id (bounded, 30 minutes) so the toast can still open the job
 * after it left the live queue.</p>
 */
public record JobToastPayload(long job, String item, long count, int steps, long millis,
                              boolean failed, String status, BlockPos pos) implements CustomPacketPayload {
   public static final Type<JobToastPayload> TYPE = new Type<>(SuperCoolCalculator.id("job_toast"));
   public static final StreamCodec<RegistryFriendlyByteBuf, JobToastPayload> STREAM_CODEC =
           StreamCodec.of(JobToastPayload::encode, JobToastPayload::decode);
   private static final int KEEP = 64;
   private static final long KEEP_MILLIS = 1800000L;

   private static void encode(RegistryFriendlyByteBuf buffer, JobToastPayload payload) {
      buffer.writeLong(payload.job());
      SccWire.write(buffer, payload.item());
      buffer.writeVarLong(payload.count());
      buffer.writeVarInt(payload.steps());
      buffer.writeVarLong(payload.millis());
      buffer.writeBoolean(payload.failed());
      SccWire.write(buffer, payload.status());
      BlockPos.STREAM_CODEC.encode(buffer, payload.pos());
   }

   private static JobToastPayload decode(RegistryFriendlyByteBuf buffer) {
      long job = buffer.readLong();
      String item = SccWire.read(buffer);
      long count = buffer.readVarLong();
      int steps = buffer.readVarInt();
      long millis = buffer.readVarLong();
      boolean failed = buffer.readBoolean();
      String status = SccWire.read(buffer);
      BlockPos pos = BlockPos.STREAM_CODEC.decode(buffer);
      if (job < 0L || count < 0L || steps < 0 || millis < 0L || pos == null) {
         throw new IllegalArgumentException("Invalid SCC job toast");
      }
      return new JobToastPayload(job, item, count, steps, millis, failed, status, pos);
   }

   private static final Map<Long, Snapshot> FINISHED = new LinkedHashMap<>(16, 0.75F, false) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<Long, Snapshot> eldest) {
         return size() > KEEP;
      }
   };

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }

   /** Original {@code send}: snapshots the finished job's detail and toasts its owner. */
   public static void send(ServerPlayer player, SccTerminalBlockEntity terminal, SccCraftJobQueue.Job job) {
      try {
         SccNetworkView view = terminal.network();
         String detail = view == null ? "" : JobDetails.detail(view, job);
         synchronized (FINISHED) {
            FINISHED.put(job.id(), new Snapshot(player.getUUID(), detail, System.currentTimeMillis()));
         }
         long ticks = Math.max(0L, job.updatedAt() - job.createdAt());
         long millis = ticks > Long.MAX_VALUE / 50L ? Long.MAX_VALUE : ticks * 50L;
         PlatformNetwork.sendToPlayer(player, new JobToastPayload(
            job.id(),
            job.targetKey(),
            job.amount(),
            job.stepCount(),
            millis,
            SccCraftJobQueue.Status.FAILED.key().equals(job.status()),
            job.status() == null ? "" : job.status(),
            terminal.getBlockPos()
         ));
      } catch (Throwable ignored) {
         // Original send(): a toast is best effort and must never break the job tick.
      }
   }

   /**
    * Original {@code answer}: serves the stored detail to its owner, or a
    * {@code gone} marker when it expired or belongs to someone else.
    */
   public static void answer(ServerPlayer player, JobDetailPayload request) {
      Snapshot snapshot;
      synchronized (FINISHED) {
         snapshot = FINISHED.get(request.job());
         long now = System.currentTimeMillis();
         FINISHED.values().removeIf(value -> now - value.at() > KEEP_MILLIS);
      }
      String detail = snapshot != null && snapshot.owner().equals(player.getUUID()) && !snapshot.detail().isEmpty()
            ? snapshot.detail() : "gone|" + request.job() + "\n";
      int hash = detail.hashCode();
      if (request.op() != JobDetailPayload.OP_ASK || hash != request.hash()) {
         SccBig.toPlayer(player, new JobDetailPayload(request.pos(), JobDetailPayload.VIA_TOAST,
               request.job(), JobDetailPayload.OP_ASK, hash, "", detail));
      }
   }

   private record Snapshot(UUID owner, String detail, long at) {
   }
}
