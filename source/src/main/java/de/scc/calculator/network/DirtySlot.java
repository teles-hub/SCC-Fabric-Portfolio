package de.scc.calculator.network;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

/**
 * Slot that forces its backing container to re-notify after every change, like
 * the original {@code DirtySlot} did for the NeoForge item handler.
 */
public class DirtySlot extends Slot {
    private final Runnable dirty;

    public DirtySlot(Container container, int index, int x, int y, Runnable dirty) {
        super(container, index, x, y);
        this.dirty = dirty;
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (this.dirty != null) {
            this.dirty.run();
        }
    }
}
