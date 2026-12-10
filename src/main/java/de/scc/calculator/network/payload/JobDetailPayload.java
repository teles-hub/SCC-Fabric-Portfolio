package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.JobDetails;
import de.scc.calculator.network.SccWire;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Job panel request/answer, matching the SCC 1.6.5 {@code JobDetailPayload}
 * contract.
 *
 * <p>{@code via} selects the view (terminal, crafting monitor or finished-job
 * toast), {@code op} the row action and {@code hash} the hash of the last
 * overview/detail text so unchanged data is not resent. The original registered
 * this payload with {@code playBidirectional}; in Fabric the serverbound
 * receiver lives in {@code PlatformNetwork} and the clientbound one in
 * {@code PlatformNetworkClient}. The answer can be large, so it travels through
 * {@code SccBig} on the clientbound flow.</p>
 */
public record JobDetailPayload(BlockPos pos, int via, long job, int op, int hash,
                               String overview, String detail) implements CustomPacketPayload {
   public static final int VIA_TERMINAL = 0;
   public static final int VIA_MONITOR = 1;
   public static final int VIA_TOAST = 2;
   public static final int OP_ASK = 0;
   public static final int OP_CANCEL = 1;
   public static final int OP_PAUSE = 2;
   public static final int OP_UP = 3;
   public static final int OP_DOWN = 4;
   public static final int OP_OPEN = 9;
   public static final Type<JobDetailPayload> TYPE =
           new Type<>(SuperCoolCalculator.id("job_detail"));
   public static final StreamCodec<RegistryFriendlyByteBuf, JobDetailPayload> STREAM_CODEC =
           StreamCodec.of(JobDetailPayload::encode, JobDetailPayload::decode);

   public JobDetailPayload {
      if (pos == null) {
         throw new IllegalArgumentException("Job detail needs a position");
      }
      pos = pos.immutable();
      overview = overview == null ? "" : overview;
      detail = detail == null ? "" : detail;
   }

   public static JobDetailPayload ask(BlockPos pos, int via, long job, int op, int hash) {
      return new JobDetailPayload(pos, via, job, op, hash, "", "");
   }

   private static void encode(RegistryFriendlyByteBuf buffer, JobDetailPayload payload) {
      buffer.writeBlockPos(payload.pos());
      buffer.writeVarInt(payload.via());
      buffer.writeLong(payload.job());
      buffer.writeVarInt(payload.op());
      buffer.writeInt(payload.hash());
      SccWire.write(buffer, payload.overview());
      SccWire.write(buffer, payload.detail());
   }

   private static JobDetailPayload decode(RegistryFriendlyByteBuf buffer) {
      BlockPos pos = buffer.readBlockPos();
      int via = buffer.readVarInt();
      long job = buffer.readLong();
      int op = buffer.readVarInt();
      int hash = buffer.readInt();
      String overview = SccWire.read(buffer);
      String detail = SccWire.read(buffer);
      if (via < VIA_TERMINAL || via > VIA_TOAST || !validOp(op) || job < 0L) {
         throw new IllegalArgumentException("Invalid SCC job detail");
      }
      return new JobDetailPayload(pos, via, job, op, hash, overview, detail);
   }

   private static boolean validOp(int op) {
      return op == OP_ASK || op == OP_CANCEL || op == OP_PAUSE || op == OP_UP
              || op == OP_DOWN || op == OP_OPEN;
   }

   /** Server branch of the original {@code handle}; the client branch is registered in PlatformNetworkClient. */
   public static void handle(JobDetailPayload payload, ServerPlayer player) {
      JobDetails.answer(player, payload);
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
