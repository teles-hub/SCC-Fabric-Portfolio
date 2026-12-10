package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;
import de.scc.calculator.network.payload.TerminalSnapshotPayload;
import java.util.Comparator;
import java.util.function.ToLongFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Terminal sort orders, ported from SCC 1.6.5 {@code SortMode}.
 *
 * <p>Fabric adaptation: the original compared {@code TerminalBlockEntity.Entry};
 * this port compares {@link TerminalSnapshotPayload.Entry}. Chemical rows use
 * the snapshot label for their display name because Mekanism is not part of the
 * port, and recency is keyed through {@link TerminalList#keyOf}.</p>
 */
public enum SortMode {
    AMOUNT("amount"),
    NAME("name"),
    MOD("mod"),
    ID("id"),
    RECENT("recent");

    private final String key;

    SortMode(String key) {
        this.key = key;
    }

    public String key() {
        return this.key;
    }

    public String shortLabel() {
        return switch (this) {
            case AMOUNT -> "123";
            case NAME -> "A-Z";
            case MOD -> "Mod";
            case ID -> "ID";
            case RECENT -> "New";
        };
    }

    public Component label() {
        return Component.translatable("scc.sort." + this.key);
    }

    public SortMode next() {
        SortMode[] modes = values();
        return modes[(this.ordinal() + 1) % modes.length];
    }

    public static SortMode byKey(String key) {
        for (SortMode mode : values()) {
            if (mode.key.equals(key)) {
                return mode;
            }
        }

        return AMOUNT;
    }

    public Comparator<TerminalSnapshotPayload.Entry> comparator() {
        return this.comparator(TerminalSnapshotPayload.Entry::count);
    }

    public Comparator<TerminalSnapshotPayload.Entry> comparator(ToLongFunction<TerminalSnapshotPayload.Entry> count) {
        return switch (this) {
            case AMOUNT -> Comparator.<TerminalSnapshotPayload.Entry>comparingLong(entry -> -count.applyAsLong(entry))
                    .thenComparing(SortMode::displayName);
            case NAME -> Comparator.comparing(SortMode::displayName);
            case MOD -> Comparator.<TerminalSnapshotPayload.Entry, String>comparing(SortMode::namespace)
                    .thenComparing(SortMode::displayName);
            case ID -> Comparator.<TerminalSnapshotPayload.Entry>comparingInt(entry -> {
                        StackKey key = TerminalList.keyOf(entry);
                        return BuiltInRegistries.ITEM.getId(key == null ? entry.display().getItem() : key.item());
                    })
                    .thenComparing(SortMode::displayName);
            case RECENT -> Comparator.<TerminalSnapshotPayload.Entry>comparingLong(
                            entry -> -StockRecency.of(TerminalList.keyOf(entry)))
                    .thenComparingLong(entry -> -count.applyAsLong(entry))
                    .thenComparing(SortMode::displayName);
        };
    }

    private static String displayName(TerminalSnapshotPayload.Entry entry) {
        return entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL
                ? TerminalList.chemicalName(TerminalList.chemicalId(entry))
                : TerminalList.nameOf(TerminalList.keyOf(entry));
    }

    private static String namespace(TerminalSnapshotPayload.Entry entry) {
        if (entry.kind() == TerminalSnapshotPayload.KIND_CHEMICAL) {
            String chemical = TerminalList.chemicalId(entry);
            int colon = chemical.indexOf(58);
            return colon > 0 ? chemical.substring(0, colon) : "minecraft";
        }

        StackKey key = TerminalList.keyOf(entry);
        if (key == null) {
            return "";
        }

        ResourceLocation id = BuiltInRegistries.ITEM.getKey(key.item());
        return id == null ? "" : id.getNamespace();
    }
}
