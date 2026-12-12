package de.scc.calculator.compat.jade;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.ConstructorBlockEntity;
import de.scc.calculator.network.CraftingMonitorBlockEntity;
import de.scc.calculator.network.DestructorBlockEntity;
import de.scc.calculator.network.EnergizingSocketBlockEntity;
import de.scc.calculator.network.FluidBuckets;
import de.scc.calculator.network.InterfaceBlockEntity;
import de.scc.calculator.network.JobAcceleratorBlockEntity;
import de.scc.calculator.network.SccNetworkBlockEntity;
import de.scc.calculator.network.StellarDistributorBlockEntity;
import de.scc.calculator.network.StorageMonitorBlockEntity;
import de.scc.calculator.network.ToggleBusBlockEntity;
import de.scc.calculator.network.ConstructorBlock;
import de.scc.calculator.network.DestructorBlock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class NewBlocksProvider extends SccJadeProvider {
    NewBlocksProvider() {
        super("newblocks");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (entity instanceof SccNetworkBlockEntity) writeNetwork(data, network(entity));

        if (entity instanceof StorageMonitorBlockEntity monitor) {
            data.putString("kind", "watch");
            data.putBoolean("fe", monitor.energyMode());
            data.putBoolean("source", monitor.sourceMode());
            data.putBoolean("souls", monitor.soulMode());
            if (monitor.energyMode()) {
                data.putLong("count", monitor.energy());
                data.putLong("rate", monitor.energyRate());
            } else {
                data.putString("watch", monitor.watched());
                if (monitor.fluidMode()) data.putString("fluid", monitor.watchedFluid());
                data.putLong("count", monitor.count());
                data.putLong("rate", monitor.rateReady() ? monitor.ratePerMinute() : 0L);
            }
        } else if (entity instanceof CraftingMonitorBlockEntity monitor) {
            data.putString("kind", "jobs");
            String lines = monitor.lines();
            data.putInt("n", lines.isEmpty() ? 0 : lines.split("\n").length);
        } else if (entity instanceof InterfaceBlockEntity iface) {
            data.putString("kind", "interface");
            int entries = 0;
            for (int slot = 0; slot < 9; slot++) if (!iface.filter().entry(slot).isEmpty()) entries++;
            data.putInt("n", entries);
            data.putInt("souls", iface.soulMode());
        } else if (entity instanceof ConstructorBlockEntity constructor) {
            data.putString("kind", "constructor");
            data.putString("mode", constructor.mode().id());
            data.putString("order", constructor.order().id());
            data.putLong("count", constructor.placed());
            data.putString("facing", facing(constructor.getBlockState()));
        } else if (entity instanceof DestructorBlockEntity destructor) {
            data.putString("kind", "destructor");
            data.putBoolean("black", destructor.filter().blacklist());
            data.putBoolean("listed", !destructor.filter().isEmpty());
            data.putString("state", destructor.status());
            data.putLong("count", destructor.broken());
            data.putString("facing", facing(destructor.getBlockState()));
        } else if (entity instanceof ToggleBusBlockEntity toggle) {
            data.putString("kind", "toggle");
            data.putBoolean("open", !toggle.conducts());
        } else if (entity instanceof StellarDistributorBlockEntity distributor) {
            data.putString("kind", "distributor");
            data.putInt("state", distributor.state());
            data.putInt("n", distributor.feTargets());
            data.putInt("src", distributor.sourceCount());
            data.putInt("players", distributor.playersCharged());
            data.putLong("rate", distributor.deliveredPerTick());
            data.putBoolean("linked", distributor.linked());
        } else if (entity instanceof EnergizingSocketBlockEntity socket) {
            data.putString("kind", "socket");
            data.putInt("n", socket.rodCount());
            data.putLong("rate", socket.rate());
            data.putLong("count", socket.energy());
            data.putLong("cap", socket.capacity());
            data.putInt("state", socket.state());
        } else if (entity instanceof JobAcceleratorBlockEntity accelerator) {
            data.putString("kind", "accel");
            int speed = JobAcceleratorBlockEntity.speedPercent(accelerator.getLevel(), accelerator.getBlockPos());
            data.putInt("n", speed / JobAcceleratorBlockEntity.PERCENT);
            data.putInt("speed", speed);
        }
    }

    /** The original FrontTurn helper is not part of the port; the stored FACING is the same axis. */
    private static String facing(BlockState state) {
        if (state.hasProperty(ConstructorBlock.FACING)) {
            return state.getValue(ConstructorBlock.FACING).getSerializedName();
        }
        if (state.hasProperty(DestructorBlock.FACING)) {
            return state.getValue(DestructorBlock.FACING).getSerializedName();
        }
        return "north";
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        switch (data.getString("kind")) {
            case "watch" -> {
                if (data.getBoolean("fe")) {
                    line(tooltip,
                            data.getBoolean("souls") ? "scc.jade.watch.souls"
                                    : (data.getBoolean("source") ? "scc.jade.watch.source" : "scc.jade.watch.power"),
                            JadeText.shortNumber(data.getLong("count")));
                    long rate = data.getLong("rate");
                    if (rate != 0L) {
                        line(tooltip, rate > 0L ? "scc.monitor.power.rate.up" : "scc.monitor.power.rate.down",
                                JadeText.shortNumber(Math.abs(rate)));
                    }
                    return;
                }
                String watched = data.getString("watch");
                if (data.contains("fluid")) {
                    Fluid fluid = FluidBuckets.parse(data.getString("fluid"));
                    line(tooltip, "scc.jade.watch",
                            fluid == null ? "?" : fluid.defaultFluidState().createLegacyBlock().getBlock().getName(),
                            StorageMonitorBlockEntity.fluidAmount(data.getLong("count")));
                    long rate = data.getLong("rate");
                    if (rate != 0L) {
                        line(tooltip, rate > 0L ? "scc.monitor.rate.up" : "scc.monitor.rate.down",
                                StorageMonitorBlockEntity.fluidAmount(Math.abs(rate)));
                    }
                    return;
                }
                if (watched.isEmpty()) {
                    line(tooltip, "scc.jade.watch.none");
                } else {
                    StackKey key = StackKey.decode(watched);
                    line(tooltip, "scc.jade.watch",
                            key == null ? "?" : key.display().getHoverName(),
                            JadeText.shortNumber(data.getLong("count")));
                    long rate = data.getLong("rate");
                    if (rate != 0L) {
                        line(tooltip, rate > 0L ? "scc.monitor.rate.up" : "scc.monitor.rate.down",
                                JadeText.shortNumber(Math.abs(rate)));
                    }
                }
            }
            case "jobs" -> line(tooltip, "scc.jade.jobs", data.getInt("n"));
            case "interface" -> {
                line(tooltip, "scc.jade.interface", data.getInt("n"));
                if (data.contains("souls")) {
                    String mode = switch (data.getInt("souls")) {
                        case 1 -> "accept";
                        case 2 -> "off";
                        default -> "supply";
                    };
                    line(tooltip, "scc.jade.interface.souls",
                            Component.translatable("scc.gui.interface.souls." + mode));
                }
            }
            case "constructor" -> {
                line(tooltip, "scc.jade.constructor",
                        Component.translatable("scc.gui.constructor.mode." + data.getString("mode")),
                        Component.translatable("scc.gui.constructor.order." + data.getString("order")));
                line(tooltip, "scc.jade.constructor.count", JadeText.shortNumber(data.getLong("count")));
                facingLine(tooltip, data);
            }
            case "destructor" -> {
                MutableComponent list = !data.getBoolean("listed")
                        ? Component.translatable("scc.gui.destructor.list.all")
                        : Component.translatable(data.getBoolean("black")
                                ? "scc.gui.transfer.blacklist" : "scc.gui.transfer.whitelist");
                String status = data.getString("state");
                MutableComponent state = !status.isEmpty() && !status.equals("idle")
                        ? Component.translatable("scc.gui.destructor.status." + status)
                        : Component.translatable("scc.gui.destructor.status.idle.facing",
                                Component.translatable("scc.side." + facingOf(data)));
                line(tooltip, "scc.jade.destructor", list, state);
                line(tooltip, "scc.jade.destructor.count", JadeText.shortNumber(data.getLong("count")));
                if (!status.isEmpty() && !status.equals("idle")) facingLine(tooltip, data);
            }
            case "toggle" -> line(tooltip, data.getBoolean("open") ? "scc.jade.toggle.open" : "scc.jade.toggle.closed");
            case "distributor" -> {
                line(tooltip, data.getBoolean("linked") ? "scc.jade.distributor.linked" : "scc.jade.distributor.area",
                        data.getInt("n"), data.getInt("src"));
                if (data.getLong("rate") <= 0L && data.getInt("players") <= 0) {
                    if (data.getInt("state") != 1 && data.getInt("state") != 0) {
                        line(tooltip, "scc.jade.distributor.state." + data.getInt("state"));
                    }
                } else {
                    line(tooltip, "scc.jade.distributor.rate",
                            JadeText.shortNumber(data.getLong("rate")), data.getInt("players"));
                }
            }
            case "socket" -> {
                line(tooltip, "scc.jade.socket", data.getInt("n"), 8, JadeText.shortNumber(data.getLong("rate")));
                line(tooltip, "scc.jade.socket.buffer",
                        JadeText.shortNumber(data.getLong("count")),
                        JadeText.shortNumber(data.getLong("cap")));
                line(tooltip, "scc.gui.socket.state." + data.getInt("state"));
            }
            case "accel" -> {
                line(tooltip, "scc.jade.accel", data.getInt("n"), 8);
                line(tooltip, "scc.jade.accel.speed", data.getInt("speed"));
            }
            default -> { }
        }
        showNetwork(tooltip, data);
    }

    private static String facingOf(CompoundTag data) {
        String facing = data.getString("facing");
        return facing.isEmpty() ? "north" : facing;
    }

    private static void facingLine(ITooltip tooltip, CompoundTag data) {
        line(tooltip, "scc.jade.facing", Component.translatable("scc.side." + facingOf(data)));
    }
}
