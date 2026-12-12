package de.scc.calculator.compat.jade;

import de.scc.calculator.network.SccItemStore;
import de.scc.calculator.network.SccStorageBlock;
import de.scc.calculator.network.SccStorageBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import snownee.jade.api.Accessor;
import snownee.jade.api.ui.IDisplayHelper;
import snownee.jade.api.ui.IElementHelper;
import snownee.jade.api.view.ClientViewGroup;
import snownee.jade.api.view.IClientExtensionProvider;
import snownee.jade.api.view.IServerExtensionProvider;
import snownee.jade.api.view.ItemView;
import snownee.jade.api.view.ViewGroup;

final class SccStorageItemsProvider implements IServerExtensionProvider<ItemStack>, IClientExtensionProvider<ItemStack, ItemView> {
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath("scc", "storage_items");
    private static final int MAX_KINDS = 54;
    private static final String COUNTS = "scc_counts";

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public List<ViewGroup<ItemStack>> getGroups(Accessor<?> accessor) {
        if (!(accessor.getTarget() instanceof SccStorageBlockEntity storage)) return null;
        if (storage.kind() != SccStorageBlock.Kind.ITEM) return null;
        List<SccItemStore.Kind> summary = storage.storage().itemSummary(MAX_KINDS);
        if (summary.isEmpty()) return List.of();

        int size = Math.min(MAX_KINDS, summary.size());
        ArrayList<ItemStack> stacks = new ArrayList<>(size);
        long[] counts = new long[size];
        for (int index = 0; index < size; index++) {
            SccItemStore.Kind kind = summary.get(index);
            stacks.add(kind.item());
            counts[index] = kind.count();
        }
        ViewGroup<ItemStack> group = new ViewGroup<>(stacks);
        group.getExtraData().putLongArray(COUNTS, counts);
        return List.of(group);
    }

    @Override
    public List<ClientViewGroup<ItemView>> getClientGroups(Accessor<?> accessor, List<ViewGroup<ItemStack>> groups) {
        return ClientViewGroup.map(groups, ItemView::new, (server, client) -> {
            CompoundTag extra = server.getExtraData();
            long[] counts = extra.getLongArray(COUNTS);
            for (int index = 0; index < client.views.size() && index < counts.length; index++) {
                ItemView view = client.views.get(index);
                long count = counts[index];
                view.amountText(IDisplayHelper.get().humanReadableNumber(count, "", false));
                view.description(List.of(IElementHelper.get().text(
                        Component.literal(String.format(Locale.ROOT, "%,d", count) + "\u00D7 ")
                                .append(IDisplayHelper.get().stripColor(view.item.getHoverName())))));
            }
        });
    }
}
