package de.scc.calculator.client.rei;

import de.scc.calculator.client.screen.ViewerAreas;
import de.scc.calculator.platform.storage.SccFluidStack;
import java.util.List;
import java.util.stream.Stream;
import me.shedaniel.math.Point;
import me.shedaniel.math.Rectangle;
import me.shedaniel.rei.api.client.gui.drag.DraggedAcceptorResult;
import me.shedaniel.rei.api.client.gui.drag.DraggableStack;
import me.shedaniel.rei.api.client.gui.drag.DraggableStackVisitor;
import me.shedaniel.rei.api.client.gui.drag.DraggingContext;
import me.shedaniel.rei.api.common.entry.EntryStack;
import net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * REI equivalent of the original JEI {@code SccGhostSlots} and EMI
 * {@code GhostDrop}: exposes the {@link ViewerAreas.GhostSlot} areas as drag
 * targets and accepts dropped item/fluid stacks.
 *
 * <p>Adaptations: REI highlights the returned bounds itself, so the SCC
 * {@code ViewerAreas.dragTargets} overlay is not filled here (screens already
 * render it for JEI). The chemical branch of the originals is omitted because
 * {@code MekChemicals} is not part of the Fabric port.</p>
 */
public final class SccReiGhostSlots implements DraggableStackVisitor<AbstractContainerScreen<?>> {
    @Override
    public <R extends Screen> boolean isHandingScreen(R screen) {
        return screen instanceof ViewerAreas.Ghost;
    }

    @Override
    public Stream<BoundsProvider> getDraggableAcceptingBounds(
            DraggingContext<AbstractContainerScreen<?>> context, DraggableStack stack) {
        Dragged dragged = draggedOf(stack);
        if (dragged == null) {
            return Stream.empty();
        }

        return slotsOf(context.getScreen()).stream()
                .filter(slot -> accepts(slot, dragged))
                .map(slot -> BoundsProvider.ofRectangle(rectangle(slot.area())));
    }

    @Override
    public DraggedAcceptorResult acceptDraggedStack(
            DraggingContext<AbstractContainerScreen<?>> context, DraggableStack stack) {
        Dragged dragged = draggedOf(stack);
        if (dragged == null) {
            return DraggedAcceptorResult.PASS;
        }

        Point point = context.getCurrentPosition();
        for (ViewerAreas.GhostSlot slot : slotsOf(context.getScreen())) {
            if (!slot.area().contains(point.x, point.y) || !accepts(slot, dragged)) {
                continue;
            }

            try {
                if (dragged.item() != null) {
                    slot.accept().accept(dragged.item());
                } else if (dragged.fluid() != null) {
                    slot.acceptFluid().accept(dragged.fluid().copy());
                }
                return DraggedAcceptorResult.ACCEPTED;
            } catch (Throwable error) {
                return DraggedAcceptorResult.PASS;
            }
        }

        return DraggedAcceptorResult.PASS;
    }

    private static boolean accepts(ViewerAreas.GhostSlot slot, Dragged dragged) {
        return dragged.item() != null ? slot.accept() != null : slot.acceptFluid() != null;
    }

    @Nullable
    private static Dragged draggedOf(DraggableStack stack) {
        try {
            EntryStack<?> entry = stack.getStack();
            if (entry == null || entry.isEmpty()) {
                return null;
            }

            Object value = entry.getValue();
            if (value instanceof ItemStack item && !item.isEmpty()) {
                return new Dragged(item, null);
            }
            if (value instanceof dev.architectury.fluid.FluidStack fluid && !fluid.isEmpty()) {
                SccFluidStack converted = SccFluidStack.fromVariant(
                        FluidVariant.of(fluid.getFluid(), fluid.getPatch()), fluid.getAmount());
                return converted.isEmpty() ? null : new Dragged(null, converted);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<ViewerAreas.GhostSlot> slotsOf(Screen screen) {
        if (screen instanceof ViewerAreas.Ghost ghost) {
            try {
                List<ViewerAreas.GhostSlot> slots = ghost.sccGhostSlots();
                return slots == null ? List.of() : slots;
            } catch (Throwable error) {
                return List.of();
            }
        }
        return List.of();
    }

    private static Rectangle rectangle(Rect2i area) {
        return new Rectangle(area.getX(), area.getY(), area.getWidth(), area.getHeight());
    }

    private record Dragged(@Nullable ItemStack item, @Nullable SccFluidStack fluid) {
    }
}
