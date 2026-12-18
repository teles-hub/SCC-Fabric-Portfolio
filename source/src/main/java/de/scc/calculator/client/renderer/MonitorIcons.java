package de.scc.calculator.client.renderer;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import de.scc.calculator.calc.StackKey;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Small bounded caches for the per-frame monitor icon lookups. Renderers run on
 * the client thread only, and the encoded key string is stable while a monitor's
 * watched/job target does not change.
 */
final class MonitorIcons {
    /** Large enough for every icon a full monitor wall or network terminal can show at once. */
    private static final int CACHE_LIMIT = 2048;
    private static final Map<String, ItemStack> KEYS = lru();
    private static final Map<Item, ItemStack> ITEMS = lru();

    private MonitorIcons() { }

    private static <K> Map<K, ItemStack> lru() {
        return new LinkedHashMap<>(64, 0.75F, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<K, ItemStack> eldest) {
                return size() > CACHE_LIMIT;
            }
        };
    }

    static ItemStack of(String encoded) {
        if (encoded == null || encoded.isEmpty()) return ItemStack.EMPTY;
        ItemStack cached = KEYS.get(encoded);
        if (cached != null) return cached;
        StackKey key = StackKey.decode(encoded);
        ItemStack icon = key == null ? ItemStack.EMPTY : key.display();
        KEYS.put(encoded, icon);
        return icon;
    }

    static ItemStack of(Item item) {
        if (item == null) return ItemStack.EMPTY;
        return ITEMS.computeIfAbsent(item, ItemStack::new);
    }
}
