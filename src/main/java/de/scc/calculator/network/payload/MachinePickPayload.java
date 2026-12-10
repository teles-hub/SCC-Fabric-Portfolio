package de.scc.calculator.network.payload;

import de.scc.calculator.SccLog;
import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ProcessingCalculatorMenu;
import de.scc.calculator.network.SccParts;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

/**
 * Manual machine choice for a Processing Calculator, matching the SCC 1.6.5
 * {@code MachinePickPayload} contract.
 *
 * <p>The original {@code handle} accepted the pick only from the player whose
 * {@code ProcessorConfigMenu} is open on the same position and side. The
 * Fabric {@link ProcessingCalculatorMenu} carries the position but not the
 * clicked cable side, so the side resolves the calculator part and the menu
 * position binds the request to the open window.</p>
 */
public record MachinePickPayload(BlockPos pos, int side, String machine, String category)
        implements CustomPacketPayload {
   public static final int MAX_TEXT = 256;
   public static final Type<MachinePickPayload> TYPE =
           new Type<>(SuperCoolCalculator.id("machine_pick"));
   public static final StreamCodec<RegistryFriendlyByteBuf, MachinePickPayload> STREAM_CODEC =
           StreamCodec.of(MachinePickPayload::encode, MachinePickPayload::decode);

   public MachinePickPayload {
      if (pos == null) {
         throw new IllegalArgumentException("Machine pick needs a position");
      }

      pos = pos.immutable();
      machine = machine == null ? "" : machine;
      category = category == null ? "" : category;
   }

   private static void encode(RegistryFriendlyByteBuf buffer, MachinePickPayload payload) {
      buffer.writeBlockPos(payload.pos());
      buffer.writeVarInt(payload.side() + 1);
      buffer.writeUtf(payload.machine(), MAX_TEXT);
      buffer.writeUtf(payload.category(), MAX_TEXT);
   }

   private static MachinePickPayload decode(RegistryFriendlyByteBuf buffer) {
      BlockPos pos = buffer.readBlockPos();
      int side = buffer.readVarInt() - 1;
      String machine = buffer.readUtf(MAX_TEXT);
      String category = buffer.readUtf(MAX_TEXT);
      if (side < -1) {
         throw new IllegalArgumentException("Invalid SCC machine pick side");
      }
      return new MachinePickPayload(pos, side, machine, category);
   }

   public static void handle(MachinePickPayload payload, ServerPlayer player) {
      if (!(player.containerMenu instanceof ProcessingCalculatorMenu menu)
              || !menu.pos().equals(payload.pos()) || !menu.stillValid(player)) {
         return;
      }

      ProcessingCalculatorBlockEntity calculator = payload.side() >= 0
              ? SccParts.at(player.level(), payload.pos(), payload.side()) instanceof ProcessingCalculatorBlockEntity part
                      ? part : null
              : ProcessingCalculatorBlockEntity.findAt(player.level(), payload.pos());
      if (calculator == null) {
         return;
      }

      calculator.setManualPick(payload.machine(), payload.category());
      SccLog.info("machine", "manual machine at " + payload.pos().getX() + " " + payload.pos().getY()
              + " " + payload.pos().getZ() + ": "
              + (calculator.manualPick() ? calculator.manualMachine() + " / " + calculator.manualCategory() : "auto"));
   }

   @Override
   public Type<? extends CustomPacketPayload> type() {
      return TYPE;
   }
}
