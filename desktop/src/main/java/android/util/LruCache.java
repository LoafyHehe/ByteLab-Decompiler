package android.util;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal pure-JVM LruCache compatible with android.util.LruCache for ByteLab Desktop.
 */
public class LruCache<K, V> {
    private final LinkedHashMap<K, V> map;
    private int size;
    private int maxSize;

    public LruCache(int maxSize) {
        if (maxSize <= 0) {
            throw new IllegalArgumentException("maxSize <= 0");
        }
        this.maxSize = maxSize;
        this.map = new LinkedHashMap<>(0, 0.75f, true);
    }

    public final V get(K key) {
        if (key == null) return null;
        synchronized (this) {
            return map.get(key);
        }
    }

    public final V put(K key, V value) {
        if (key == null || value == null) {
            throw new NullPointerException("key == null || value == null");
        }
        V previous;
        synchronized (this) {
            size += safeSizeOf(key, value);
            previous = map.put(key, value);
            if (previous != null) {
                size -= safeSizeOf(key, previous);
            }
        }
        trimToSize(maxSize);
        return previous;
    }

    public void trimToSize(int targetMaxSize) {
        while (true) {
            synchronized (this) {
                if (size < 0 || (map.isEmpty() && size != 0)) {
                    size = 0;
                    map.clear();
                    break;
                }
                if (size <= targetMaxSize || map.isEmpty()) {
                    break;
                }
                Map.Entry<K, V> toEvict = map.entrySet().iterator().next();
                K key = toEvict.getKey();
                V value = toEvict.getValue();
                map.remove(key);
                size -= safeSizeOf(key, value);
            }
        }
    }

    public final void evictAll() {
        trimToSize(-1);
    }

    public final synchronized int size() {
        return size;
    }

    public final synchronized int maxSize() {
        return maxSize;
    }

    private int safeSizeOf(K key, V value) {
        int result = sizeOf(key, value);
        if (result < 0) {
            throw new IllegalStateException("Negative size: " + key + "=" + value);
        }
        return result;
    }

    protected int sizeOf(K key, V value) {
        return 1;
    }
}
