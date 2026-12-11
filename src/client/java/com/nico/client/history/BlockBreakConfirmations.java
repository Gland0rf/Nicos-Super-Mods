package com.nico.client.history;

import java.util.HashMap;
import java.util.Map;

/**
 * Correlates a locally attempted break with a server block update. A destroy
 * packet by itself is NOT evidence that a block was broken.
 */
public final class BlockBreakConfirmations {
    private static final long MAX_AGE_MS = 3_500L;
    private final Map<String, Attempt> pending = new HashMap<>();

    public synchronized void attempt(String position, String blockId, Integer age, long nowMillis) {
        if (position == null || blockId == null || blockId.equals("air")) return;
        pending.entrySet().removeIf(entry -> nowMillis - entry.getValue().millis > MAX_AGE_MS);
        pending.put(position, new Attempt(blockId, age, nowMillis));
        // Keep memory bounded, even if an unusual client sends many attempts
        if (pending.size() > 1024) pending.clear();
    }

    public synchronized boolean confirmed(String position, String updatedBlockId, Integer updatedAge, long nowMillis) {
        Attempt previous = pending.get(position);
        if (previous == null) return false;
        if (nowMillis < previous.millis || nowMillis - previous.millis > MAX_AGE_MS) {
            pending.remove(position);
            return false;
        }
        boolean destroyed = !previous.blockId.equals(updatedBlockId)
                || (previous.age != null && updatedAge != null && updatedAge < previous.age);
        if (destroyed) pending.remove(position);
        return destroyed;
    }

    public synchronized void clear() { pending.clear(); }

    private record Attempt(String blockId, Integer age, long millis) { }
}
