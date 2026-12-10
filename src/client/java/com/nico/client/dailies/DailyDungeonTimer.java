package com.nico.client.dailies;

/**
 * Measures observed time inside Catacombs
 */
public final class DailyDungeonTimer {
    private static final long MAX_OBSERVED_GAP_MS = 5_000L;
    private long previousSampleMillis = -1L;

    /** Returns whole observed seconds since the previous active sample. */
    public synchronized int sample(long nowMillis, boolean inDungeon) {
        if (!inDungeon || nowMillis < 0L) {
            reset();
            return 0;
        }
        if (previousSampleMillis < 0L) {
            previousSampleMillis = nowMillis;
            return 0;
        }
        long gap = nowMillis - previousSampleMillis;
        if (gap < 0L || gap > MAX_OBSERVED_GAP_MS) {
            previousSampleMillis = nowMillis;
            return 0;
        }
        int seconds = (int) (gap / 1_000L);
        if (seconds > 0) previousSampleMillis += seconds * 1_000L;
        return seconds;
    }

    public synchronized void reset() { previousSampleMillis = -1L; }
}
