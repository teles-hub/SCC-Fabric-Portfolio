package de.scc.calculator.compat.jade;

import de.scc.calculator.compat.custommachinery.CmMachines;
import de.scc.calculator.network.AdvancedProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ChiselCalculatorBlockEntity;
import de.scc.calculator.network.CustomProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ProcessingCalculatorBlockEntity;
import de.scc.calculator.network.ProcessorModules;
import de.scc.calculator.network.SccCraftJobQueue;
import de.scc.calculator.network.SccNetworkView;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.ITooltip;

final class ProcessingCalculatorProvider extends SccJadeProvider {
    private static final TagKey<Block> HAND_ONLY =
            TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("scc", "hand_only"));

    ProcessingCalculatorProvider() {
        super("processor");
    }

    @Override
    void collect(CompoundTag data, BlockEntity entity, BlockAccessor accessor) {
        if (!(entity instanceof ProcessingCalculatorBlockEntity processor)) return;
        SccNetworkView view = processor.network();
        String machine = machineOf(processor);
        if (machine != null) data.putString("machine", machine);

        if (CmMachines.loaded()) {
            String cm = CmMachines.idAt(processor.getLevel(), processor.machinePos());
            if (cm != null) data.putString("cm", cm);
        }

        if (processor instanceof ChiselCalculatorBlockEntity chisel) {
            data.putInt("chiselState", chisel.chiselState());
            if (!chisel.target().isEmpty()) {
                data.putString("chiselOut", BuiltInRegistries.ITEM.getKey(chisel.target().getItem()).toString());
            }
            data.putLong("chiselMade", chisel.made());
        }

        boolean working = processor.stillWorking() && !processor.unfueledFurnace();
        data.putBoolean("working", working);
        if (!working) data.putString("why", reason(processor, view));

        long held = processor.heldJob();
        if (held != 0L && view != null) {
            SccCraftJobQueue.Job job = view.jobById(held);
            if (job != null) data.putString("job", job.targetKey());
        }

        if (processor instanceof AdvancedProcessingCalculatorBlockEntity advanced
                && advanced.routingModule() && !advanced.ports().isEmpty()) {
            data.putInt("ports", advanced.ports().size());
        }

        if (processor instanceof CustomProcessingCalculatorBlockEntity custom
                && custom.patternModule() && custom.ownBook()) {
            data.putBoolean("ownbook", true);
        }

        if (processor.takesModules()) {
            data.putInt("modules", processor.modules());
            if (processor.pendingModules() != 0) data.putInt("modPending", processor.pendingModules());
        }
    }

    @Nullable
    private static String machineOf(ProcessingCalculatorBlockEntity processor) {
        String id = processor.machineId();
        return id != null && !id.isBlank() && !"minecraft:air".equals(id) ? id : processor.category();
    }

    private static String reason(ProcessingCalculatorBlockEntity processor, @Nullable SccNetworkView view) {
        if (view == null || !view.online()) return "offline";
        if (processor.category() == null) return "nomachine";
        if (!processor.hasInventory() && !processor.isStation()) {
            return handOnly(processor.machineId()) ? "handonly" : "noinventory";
        }
        if (processor.unfueledFurnace()) return "nofuel";
        if (processor.awaitingResult()) return "waiting";
        return "free";
    }

    /** The original HandOnlyBlocks helper is not part of the port; same tag lookup, inlined. */
    private static boolean handOnly(@Nullable String machineId) {
        if (machineId == null || machineId.isBlank()) return false;
        ResourceLocation id = ResourceLocation.tryParse(machineId);
        if (id == null) return false;
        Block block = BuiltInRegistries.BLOCK.get(id);
        return block != null && block.builtInRegistryHolder().is(HAND_ONLY);
    }

    @Override
    void show(ITooltip tooltip, CompoundTag data, BlockAccessor accessor) {
        line(tooltip, "scc.jade.proc.machine",
                data.contains("cm") && CmMachines.machineName(data.getString("cm")) != null
                        ? CmMachines.machineName(data.getString("cm"))
                        : (data.contains("machine")
                                ? JadeText.machine(data.getString("machine"))
                                : Component.translatable("scc.jade.proc.nomachine")));

        if (data.contains("chiselState")) {
            String[] states = ChiselCalculatorBlockEntity.STATE_KEYS;
            int state = Math.max(0, Math.min(states.length - 1, data.getInt("chiselState")));
            tooltip.add(Component.translatable("scc.gui.chisel.state." + states[state]));
            if (data.contains("chiselOut")) {
                ResourceLocation id = ResourceLocation.tryParse(data.getString("chiselOut"));
                if (id != null && BuiltInRegistries.ITEM.containsKey(id)) {
                    Item item = BuiltInRegistries.ITEM.get(id);
                    line(tooltip, "scc.jade.chisel.target", item.getDefaultInstance().getHoverName());
                }
            }
            line(tooltip, "scc.jade.chisel.made", String.format(Locale.ROOT, "%,d", data.getLong("chiselMade")));
        }

        if (data.getBoolean("working")) {
            line(tooltip, "scc.jade.proc.working");
        } else {
            line(tooltip, "scc.jade.proc.idle",
                    Component.translatable("scc.jade.proc.reason." + data.getString("why")));
        }

        Component job = JadeText.item(data.getString("job"));
        if (job != null) line(tooltip, "scc.jade.proc.reserved", job);

        if (data.contains("modules")) {
            int mask = data.getInt("modules");
            StringBuilder text = new StringBuilder();
            for (int bit : ProcessorModules.BITS) {
                if ((mask & bit) == 0) continue;
                if (text.length() > 0) text.append(", ");
                text.append(Component.translatable("scc.module.short." + ProcessorModules.key(bit)).getString());
            }
            if (text.length() > 0) {
                line(tooltip, "scc.jade.proc.modules", text.toString());
            } else {
                line(tooltip, "scc.jade.proc.modules.none");
            }
            if (data.getInt("modPending") != 0) line(tooltip, "scc.jade.proc.modules.ordered");
        }

        if (data.getInt("ports") > 0) line(tooltip, "scc.jade.proc.ports", data.getInt("ports"));
        if (data.getBoolean("ownbook")) line(tooltip, "scc.jade.proc.ownbook");
    }
}
