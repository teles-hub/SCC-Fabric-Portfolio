package de.scc.calculator.network;

import de.scc.calculator.registry.SccSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Cycles a monitor through automatic mode and the nine fixed job slots. */
public final class MonitorSlotGesture {
    private MonitorSlotGesture() { }

    public static void cycle(MonitorSlots.Slotted monitor, Level level, BlockPos pos, Player player) {
        int slot = (monitor.slot() + 1) % 10;
        monitor.setSlot(slot);
        if (level != null && !level.isClientSide) {
            level.playSound(null, pos, SccSounds.UI_CLICK.get(), SoundSource.BLOCKS,
                    0.45F, slot == 0 ? 1.0F : 1.3F);
        }
        player.displayClientMessage(
                slot == 0
                        ? Component.translatable("scc.msg.monitor.slot.auto")
                        : Component.translatable("scc.msg.monitor.slot", slot),
                true);
    }
}
