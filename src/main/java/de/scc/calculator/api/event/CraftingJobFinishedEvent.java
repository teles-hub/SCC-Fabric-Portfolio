package de.scc.calculator.api.event;

import de.scc.calculator.SccLog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Fabric port of the original event fired when a craft job finishes
 * successfully.
 *
 * <p>The original extends the NeoForge {@code Event} and is posted on the mod
 * event bus. Fabric has no equivalent bus, so listeners register with
 * {@link #listen(Consumer)} and dispatch happens through {@link #post}. A
 * listener error is logged and does not stop the others, matching bus
 * isolation.</p>
 */
public class CraftingJobFinishedEvent {
    private static final List<Consumer<CraftingJobFinishedEvent>> LISTENERS = new CopyOnWriteArrayList<>();

    @Nullable private final ServerLevel level;
    private final ItemStack result;
    private final long count;
    private final int steps;
    @Nullable private final UUID owner;

    public CraftingJobFinishedEvent(@Nullable ServerLevel level, ItemStack result,
                                    long count, int steps, @Nullable UUID owner) {
        this.level = level;
        this.result = result == null ? ItemStack.EMPTY : result.copy();
        this.count = count;
        this.steps = steps;
        this.owner = owner;
    }

    public static void listen(Consumer<CraftingJobFinishedEvent> listener) {
        if (listener != null) LISTENERS.add(listener);
    }

    public static void unlisten(Consumer<CraftingJobFinishedEvent> listener) {
        LISTENERS.remove(listener);
    }

    public static void post(CraftingJobFinishedEvent event) {
        if (event == null) return;
        for (Consumer<CraftingJobFinishedEvent> listener : LISTENERS) {
            try {
                listener.accept(event);
            } catch (Throwable error) {
                SccLog.caught("events", "crafting job finished listener", error);
            }
        }
    }

    @Nullable
    public ServerLevel getLevel() {
        return level;
    }

    public ItemStack getResult() {
        return result.copy();
    }

    public long getCount() {
        return count;
    }

    public int getSteps() {
        return steps;
    }

    @Nullable
    public UUID getOwner() {
        return owner;
    }
}
