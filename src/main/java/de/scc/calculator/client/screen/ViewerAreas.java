package de.scc.calculator.client.screen;

import de.scc.calculator.platform.storage.SccFluidStack;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * Áreas extras e "ghost slots" expostas pelas telas para visualizadores de
 * receita (JEI/EMI).
 *
 * <p>Mapeamento de tipos do NeoForge para o Fabric: {@code FluidStack} vira
 * {@link SccFluidStack}, a representação em mB do port que espelha
 * fluido + quantidade + componentes e converte para
 * {@code FluidVariant} + droplets quando necessário. {@code FluidVariant}
 * sozinho não carrega quantidade, por isso não substitui o {@code FluidStack}.</p>
 */
public final class ViewerAreas {
    public static volatile List<Rect2i> dragTargets = List.of();
    @Nullable
    public static volatile Object dragScreen;

    private ViewerAreas() {
    }

    public interface Extra {
        List<Rect2i> sccExtraAreas();
    }

    public interface Ghost {
        List<ViewerAreas.GhostSlot> sccGhostSlots();
    }

    public record GhostSlot(
            Rect2i area, @Nullable Consumer<ItemStack> accept, @Nullable Consumer<SccFluidStack> acceptFluid,
            @Nullable Consumer<String> acceptChemical
    ) {
        public GhostSlot(Rect2i area, Consumer<ItemStack> accept) {
            this(area, accept, null, null);
        }

        public GhostSlot(Rect2i area, @Nullable Consumer<ItemStack> accept, @Nullable Consumer<SccFluidStack> acceptFluid) {
            this(area, accept, acceptFluid, null);
        }

        public ViewerAreas.GhostSlot withChemical(@Nullable Consumer<String> acceptChemical) {
            return new ViewerAreas.GhostSlot(this.area, this.accept, this.acceptFluid, acceptChemical);
        }

        public static ViewerAreas.GhostSlot fluid(Rect2i area, Consumer<SccFluidStack> acceptFluid) {
            return new ViewerAreas.GhostSlot(area, null, acceptFluid, null);
        }
    }

    public record Spot(ItemStack stack, Rect2i area) {
    }
}
