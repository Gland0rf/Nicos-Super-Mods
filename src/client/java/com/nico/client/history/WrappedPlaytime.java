package com.nico.client.history;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** Times confirmed SkyBlock visits, including visits interrupted by a short server transfer. */
final class WrappedPlaytime {
    private static final long MAX_SAMPLE_GAP = 3;
    private static final long TRANSFER_GRACE = 60;
    private long lastConfirmed = Long.MIN_VALUE;
    private boolean previousActive;
    private String sessionId;

    void sample(long second, boolean active, ZoneId zone, Recorder recorder) {
        if (!active) {
            previousActive = false;
            return;
        }
        long gap = sessionId == null ? Long.MAX_VALUE : second - lastConfirmed;
        if (gap < 0 || gap > TRANSFER_GRACE) sessionId = UUID.randomUUID().toString();
        if (previousActive && gap > 0 && gap <= MAX_SAMPLE_GAP) {
            long start = lastConfirmed;
            while (start < second) {
                LocalDate date = Instant.ofEpochSecond(start).atZone(zone).toLocalDate();
                long midnight = date.plusDays(1).atStartOfDay(zone).toEpochSecond();
                long end = Math.min(second, midnight);
                recorder.record(date, sessionId, end - start);
                start = end;
            }
        }
        previousActive = true;
        lastConfirmed = second;
    }

    void worldChanged() {
        previousActive = false;
    }

    @FunctionalInterface
    interface Recorder {
        void record(LocalDate date, String sessionId, long seconds);
    }
}
