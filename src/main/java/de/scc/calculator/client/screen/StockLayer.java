package de.scc.calculator.client.screen;

import de.scc.calculator.calc.StackKey;

import java.util.AbstractMap;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.AbstractSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Map.Entry;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Copy-on-write overlay over a stock map: reads fall through to the base map
 * while edits are kept in a small delta map on top. Removed base entries are
 * remembered as {@code null} values in the delta. All behaviour is preserved
 * from the original SCC 1.6.5; nothing here was NeoForge-specific.
 */
final class StockLayer extends AbstractMap<StackKey, Long> {
    private final Map<StackKey, Long> base;
    private final HashMap<StackKey, Long> top;

    StockLayer(Map<StackKey, Long> base) {
        this(base, new HashMap<>());
    }

    private StockLayer(Map<StackKey, Long> base, HashMap<StackKey, Long> top) {
        this.base = base;
        this.top = top;
    }

    StockLayer copy() {
        return new StockLayer(this.base, new HashMap<>(this.top));
    }

    boolean adopt(Map<StackKey, Long> other) {
        if (other instanceof StockLayer layer && layer.base == this.base) {
            this.top.clear();
            this.top.putAll(layer.top);
            return true;
        }

        return false;
    }

    @Override
    public Long get(Object key) {
        return this.top.containsKey(key) ? this.top.get(key) : this.base.get(key);
    }

    @Override
    public Long getOrDefault(Object key, Long fallback) {
        Long value = this.get(key);
        return value == null ? fallback : value;
    }

    @Override
    public boolean containsKey(Object key) {
        return this.top.containsKey(key) ? this.top.get(key) != null : this.base.containsKey(key);
    }

    @Override
    public Long put(StackKey key, Long value) {
        Long previous = this.get(key);
        if (value == null) {
            this.remove(key);
        } else {
            this.top.put(key, value);
        }

        return previous;
    }

    @Override
    public Long remove(Object key) {
        Long previous = this.get(key);
        if (this.base.containsKey(key)) {
            if (key instanceof StackKey stackKey) {
                this.top.put(stackKey, null);
            }
        } else {
            this.top.remove(key);
        }

        return previous;
    }

    @Override
    public void clear() {
        this.top.clear();

        for (StackKey key : this.base.keySet()) {
            this.top.put(key, null);
        }
    }

    @Override
    public int size() {
        int size = this.base.size();

        for (Entry<StackKey, Long> entry : this.top.entrySet()) {
            boolean inBase = this.base.containsKey(entry.getKey());
            if (entry.getValue() == null) {
                if (inBase) {
                    size--;
                }
            } else if (!inBase) {
                size++;
            }
        }

        return size;
    }

    @Override
    public boolean isEmpty() {
        return this.size() == 0;
    }

    @Override
    public Set<Entry<StackKey, Long>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Entry<StackKey, Long>> iterator() {
                return new Iterator<>() {
                    private final Iterator<Entry<StackKey, Long>> lower = StockLayer.this.base.entrySet().iterator();
                    private final Iterator<Entry<StackKey, Long>> upper = StockLayer.this.top.entrySet().iterator();
                    private Entry<StackKey, Long> next = this.advance();

                    private Entry<StackKey, Long> advance() {
                        while (this.lower.hasNext()) {
                            Entry<StackKey, Long> entry = this.lower.next();
                            if (!StockLayer.this.top.containsKey(entry.getKey())) {
                                return new SimpleImmutableEntry<>(entry);
                            }
                        }

                        while (this.upper.hasNext()) {
                            Entry<StackKey, Long> entry = this.upper.next();
                            if (entry.getValue() != null) {
                                return new SimpleImmutableEntry<>(entry);
                            }
                        }

                        return null;
                    }

                    @Override
                    public boolean hasNext() {
                        return this.next != null;
                    }

                    @Override
                    public Entry<StackKey, Long> next() {
                        if (this.next == null) {
                            throw new NoSuchElementException();
                        }

                        Entry<StackKey, Long> entry = this.next;
                        this.next = this.advance();
                        return entry;
                    }
                };
            }

            @Override
            public int size() {
                return StockLayer.this.size();
            }
        };
    }
}
