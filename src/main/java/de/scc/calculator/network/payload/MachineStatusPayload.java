package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.MachineOverview;
import de.scc.calculator.network.SccWire;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Machine status request/reply, matching the SCC 1.6.5
 * {@code MachineStatusPayload} contract.
 *
 * <p>{@link #MODE_ONE} asks for one Processing Calculator (identified by
 * position and cable side), {@link #MODE_LIST} for the whole machine list of a
 * terminal. The reply carries a hash of the rendered text so unchanged data is
 * not resent. The original registered this payload with
 * {@code playBidirectional} and allowed it in {@code SccBig} on the clientbound
 * flow because the list can be megabytes large. In Fabric the serverbound
 * receiver lives in {@code PlatformNetwork} and the clientbound one in
 * {@code PlatformNetworkClient}; {@link #handle} keeps the server branch and
 * the client branch is {@code MachineStatusClient.receive}.</p>
 */
public record MachineStatusPayload(BlockPos pos, int side, int mode, int hash, String data)
        implements CustomPacketPayload {
   public static final int MODE_ONE = 0;
   public static final int MODE_LIST = 1;
   public static final Type<MachineStatusPayload> TYPE =
           new Type<>(SuperCoolCalculator.id("machine_status"));
   public static final StreamCodec<RegistryFriendlyByteBuf, MachineStatusPayload> STREAM_CODEC =
           StreamCodec.of(MachineStatusPayload::encode, MachineStatusPayload::decode);

   public MachineStatusPayload {
      if (pos == null) {
         throw new IllegalArgumentException("Machine status needs a position");
      }

      pos = pos.immutable();
      data = data == null ? "" : data;
   }

   private static void encode(RegistryFriendlyByteBuf buffer, MachineStatusPayload payload) {
      buffer.writeBlockPos(payload.pos());
      buffer.writeVarInt(payload.side() + 1);
      buffer.writeVarInt(payload.mode());
      buffer.writeInt(payload.hash());
      SccWire.write(buffer, payload.data());
   }

   private static MachineStatusPayload decode(RegistryFriendlyByteBuf buffer) {
      BlockPos pos = buffer.readBlockPos();
      int side = buffer.readVarInt() - 1;
      int mode = buffer.readVarInt();
      int hash = buffer.readInt();
      String data = SccWire.read(buffer);
      if (side < -1 || mode < 0 || mode > MODE_LIST) {
         throw new IllegalArgumentException("Invalid SCC machine status");
      }
      return new MachineStatusPayload(pos, side, mode, hash, data);
   }

   public static MachineStatusPayload ask(BlockPos pos, int side, int mode, int hash) {
      return new MachineStatusPayload(pos, side, mode, hash, "");
   }

   /** Server branch of the original {@code handle}: the overview validates and answers. */
   public static void handle(MachineStatusPayload payload, ServerPlayer player) {
      MachineOverview.answer(player, payload);
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
