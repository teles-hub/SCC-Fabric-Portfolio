package de.scc.calculator.network;

import net.minecraft.core.Direction;
import net.minecraft.world.inventory.DataSlot;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Contract for a network BlockEntity that can be hosted on one face of an SCC
 * Cable Bus. Hosted parts remain real BlockEntity instances, but their state
 * and lifecycle are owned by the bus while attached.
 */
public interface SccHostedNetworkPart extends NetworkNode {
    SccCableBusBlockEntity sccHost();
    Direction sccHostSide();
    void sccAttachTo(SccCableBusBlockEntity host, Direction side);

    /**
     * Server-to-client data channel for a menu whose BlockEntity may be hosted
     * on a Cable Bus. The bus update tag only carries rendering state, so a
     * hosted part's client BlockEntity is a shell with default fields; menus
     * publish the real server values into vanilla data slots instead.
     *
     * <p>Vanilla {@code ClientboundContainerSetDataPacket} carries each value
     * as a signed 16-bit short, so every helper here only ever stores 16 bits
     * per slot: use {@link #split}/{@link #joined} for ints, {@link #wide}/
     * {@link #wideValue} for longs and {@link #text} for short ASCII strings.</p>
     */
    final class MenuData {
        private final DataSlot[] slots;

        public MenuData(int size, Consumer<DataSlot> registrar) {
            if (size < 0) throw new IllegalArgumentException("size");
            slots = new DataSlot[size];
            for (int index = 0; index < size; index++) {
                slots[index] = DataSlot.standalone();
                registrar.accept(slots[index]);
            }
        }

        public int get(int index) {
            return slots[index].get();
        }

        public void set(int index, int value) {
            slots[index].set(value);
        }

        public boolean flag(int index) {
            return slots[index].get() != 0;
        }

        public void flag(int index, boolean value) {
            slots[index].set(value ? 1 : 0);
        }

        /** Stores a full 32-bit value in two short-safe slots. */
        public void split(int index, int value) {
            slots[index].set(value & 0xFFFF);
            slots[index + 1].set((value >>> 16) & 0xFFFF);
        }

        public int joined(int index) {
            return (slots[index + 1].get() << 16) | (slots[index].get() & 0xFFFF);
        }

        /** Stores a full 64-bit value in four short-safe slots. */
        public void wide(int index, long value) {
            split(index, (int) value);
            split(index + 2, (int) (value >>> 32));
        }

        public long wideValue(int index) {
            return ((long) joined(index + 2) << 32) | (joined(index) & 0xFFFFFFFFL);
        }

        /** Stores one UTF-16 code unit per slot, so every character survives the 16-bit data slot. */
        public void text(int index, int length, @Nullable String value) {
            String text = value == null ? "" : value;
            for (int part = 0; part < length; part++) {
                slots[index + part].set(part < text.length() ? text.charAt(part) : 0);
            }
        }

        public String text(int index, int length) {
            StringBuilder out = new StringBuilder(length);
            for (int part = 0; part < length; part++) {
                int value = slots[index + part].get();
                if (value == 0) break;
                out.append((char) value);
            }
            return out.toString();
        }
    }
}
