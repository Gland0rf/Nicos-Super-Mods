package com.nico.client.history;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Shared calendar placement and playtime scale for the screen and PDF. */
record WrappedCalendar(List<Day> days, int rows, int activeDays) {
    static final List<String> WEEKDAYS = List.of("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun");
    static final List<String> LEGEND = List.of("0", "<30m", "30m–2h", "2–4h", "4h+");
    private static final int[] COLORS = {0xFF252832, 0xFF164747, 0xFF1F6561, 0xFF307F73, 0xFF3B8E7B};

    record Day(LocalDate date, long seconds, int column, int row) {
        int color() {
            int band = seconds == 0 ? 0 : seconds < 1_800 ? 1 : seconds < 7_200 ? 2 : seconds < 14_400 ? 3 : 4;
            return COLORS[band];
        }
    }

    static WrappedCalendar of(LocalDate start, LocalDate end, Map<LocalDate, Long> playtime) {
        List<Day> days = new ArrayList<>();
        int activeDays = 0;
        int first = start.getDayOfWeek().getValue() - 1;
        for (LocalDate day = start; !day.isAfter(end); day = day.plusDays(1)) {
            int cell = first + (int) ChronoUnit.DAYS.between(start, day);
            long seconds = Math.max(0, playtime.getOrDefault(day, 0L));
            days.add(new Day(day, seconds, cell % 7, cell / 7));
            if (seconds > 0) activeDays++;
        }
        int rows = days.isEmpty() ? 0 : days.getLast().row() + 1;
        return new WrappedCalendar(List.copyOf(days), rows, activeDays);
    }

    static int legendColor(int index) {
        return COLORS[index];
    }
}
