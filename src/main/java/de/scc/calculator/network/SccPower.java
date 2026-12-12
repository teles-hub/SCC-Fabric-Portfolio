package de.scc.calculator.network;

import de.scc.calculator.SccServerConfig;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Energy cost of one SCC network device, reconstructed from the original
 * {@code SccPower} bytecode.
 *
 * <p>Every cost is multiplied by the server config
 * {@code powerFactor} ({@link SccServerConfig#powerFactor}, default 100); the
 * reach costs (the part that matters for the antenna/transmitter upgrades) are
 * the exact original values.</p>
 */
public final class SccPower {
    public static final int REACH_PER_RANGE = 400;
    public static final int REACH_INFINITE = 4000;
    public static final int REACH_DIMENSIONAL = 9600;

    private SccPower() {
    }

    public static int rawCost(BlockEntity entity) {
        if (entity == null) return 0;
        if (entity instanceof SccCableBlockEntity || entity instanceof SccCableBusBlockEntity) return 10;
        if (entity instanceof SccStorageConnectorBlockEntity) return 50;
        if (entity instanceof CalculatorMonitorBlockEntity) return 50;
        if (entity instanceof SccRedstoneEmitterBlockEntity) return 50;
        if (entity instanceof ItemCollectorBlockEntity) return 100;
        if (entity instanceof SccRequesterBlockEntity) return 100;
        // The antenna extends the terminal, so it must be classified first.
        if (entity instanceof SccNetworkAntennaBlockEntity antenna) {
            return 200 + reachCost(antenna.rangeUpgrades(), antenna.infinite(), antenna.dimensional());
        }
        if (entity instanceof SccCraftingTerminalBlockEntity) return 150;
        if (entity instanceof SccTerminalBlockEntity) return 100;
        if (entity instanceof SccWirelessTransmitterBlockEntity transmitter) {
            return 200 + reachCost(transmitter.rangeUpgrades(), transmitter.infinite(), transmitter.dimensional());
        }
        if (entity instanceof SccWirelessReceiverBlockEntity) return 200;
        // Chisel is a Processing Calculator subclass; classify it before the generic processor.
        if (entity instanceof ChiselCalculatorBlockEntity) return 150;
        if (entity instanceof ProcessingCalculatorBlockEntity calculator) {
            return scale(calculator.takesModules() && calculator.modules() != 0 ? 150 : 100,
                    calculator.tierFromBlock());
        }
        if (entity instanceof SccCalculationCrafterBlockEntity crafter) return scale(200, crafter.tier());
        if (entity instanceof BreakingCalculatorBlockEntity breaking) {
            SccTier tier = breaking.getBlockState().getBlock() instanceof BreakingCalculatorBlock block
                    ? block.grade().tier() : null;
            return scale(200, tier);
        }
        if (entity instanceof TransferCalculatorBlockEntity transfer) return scale(100, transfer.tierFromBlock());
        if (entity instanceof JobAcceleratorBlockEntity) return 500;
        if (entity instanceof StarQuarryBlockEntity quarry) return scale(200, quarry.tier());
        if (entity instanceof StellarDistributorBlockEntity distributor) return distributor.powerCost();
        if (entity instanceof CalculatorControllerBlockEntity) return 0;
        if (entity instanceof LogicCalculatorBlockEntity) return 100;
        if (entity instanceof SccNetworkBlockEntity) return 50;
        return 0;
    }

    public static int reachCost(int rangeUpgrades, boolean infinite, boolean dimensional) {
        if (dimensional) return REACH_DIMENSIONAL;
        if (infinite) return REACH_INFINITE;
        return Math.max(0, rangeUpgrades) * REACH_PER_RANGE;
    }

    /** Cost in hundredths of an FE/t, so a menu can carry it in two vanilla data slots. */
    public static int costOf(BlockEntity entity) {
        int raw = rawCost(entity);
        if (raw <= 0) return 0;
        long scaled = (long) raw * (long) SccServerConfig.get().powerFactor / 100L;
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, scaled));
    }

    private static int scale(int base, SccTier tier) {
        if (tier == null) return base;
        return switch (tier) {
            case BASIC -> base;
            case RED_DWARF -> base * 3 / 2;
            case YELLOW_STAR -> base * 2;
            case BLUE_GIANT -> base * 3;
            case NEUTRON_STAR -> base * 4;
            case SINGULARITY -> base * 6;
        };
    }

    /** The original stores hundredths and rounds up when converting to whole FE. */
    public static int toFe(long hundredths) {
        return hundredths <= 0L ? 0 : (int) Math.min(Integer.MAX_VALUE, (hundredths + 99L) / 100L);
    }

    /** Original {@code SccPower.warnIfOffline}: tell the player why the network is offline. */
    public static void warnIfOffline(Player player, SccNetworkView view) {
        if (player == null || view == null) return;
        String reason = view.offlineReason();
        if (!reason.isEmpty()) {
            SccNotices.warn(player, Component.translatable("scc.msg.network." + reason));
        }
    }

    public static String format(long hundredths) {
        long whole = hundredths / 100L;
        long fraction = Math.abs(hundredths % 100L);
        return fraction == 0L ? whole + " FE/t"
                : whole + "." + (fraction < 10L ? "0" + fraction : String.valueOf(fraction)) + " FE/t";
    }
}
