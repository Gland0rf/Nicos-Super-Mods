package com.nico.client.dailies;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Pure-Java daily task definitions, clock rules, selection and progress logic. */
public final class DailyPlannerState {
    public enum Cycle { UTC_DAY, EASTERN_DAY, AFTER_24_HOURS }
    public record Task(String id, String name, String category, int goal,
                       Cycle cycle, boolean selectedByDefault, String note, boolean autoTrack) { }
    public record Progress(boolean selected, int count, String resetKey,
                           long finishedAtMillis, boolean lastUpdateAutomatic, Set<String> observed) {
        public Progress {
            observed = observed == null ? Set.of() : Set.copyOf(observed);
        }

        public Progress(boolean selected, int count, String resetKey,
                        long finishedAtMillis, boolean lastUpdateAutomatic) {
            this(selected, count, resetKey, finishedAtMillis, lastUpdateAutomatic, Set.of());
        }
    }

    private static final ZoneId EASTERN = ZoneId.of("America/New_York");
    private static final long DAY_MILLIS = 86_400_000L;
    private static final List<Task> TASKS = List.of(
            new Task("dungeons", "Daily Dungeon XP (+50%)", "Dungeons", 1_800,
                    Cycle.UTC_DAY, true, "First 30 minutes spent in Catacombs each UTC day; client-timed", true),
            new Task("commissions", "Daily Commissions", "Mining", 4,
                    Cycle.EASTERN_DAY, true, "4 commissions; server completion title/chat", true),
            new Task("matriarch", "Matriarch / Heavy Pearls", "Crimson Isle", 1,
                    Cycle.UTC_DAY, true, "All pearls collected; Matriarch escape prompt", true),
            new Task("factions", "Faction Quests", "Crimson Isle", 5,
                    Cycle.EASTERN_DAY, true, "5 claimed Town Board rewards", true),
            new Task("experiments", "Experimentation Table", "Enchanting", 1,
                    Cycle.AFTER_24_HOURS, true, "Superpairs completion; estimated 24h cooldown", true),
            new Task("extra_experiments", "Experiment Bits Resets", "Enchanting", 3,
                    Cycle.UTC_DAY, false, "Up to 3 paid bonus charges", true),
            new Task("fetchur", "Fetchur", "Mining", 1,
                    Cycle.EASTERN_DAY, true, "Fetchur's successful hand-in dialogue", true),
            new Task("puzzler", "Puzzler", "Mining", 1,
                    Cycle.AFTER_24_HOURS, false, "Puzzler's powder reward; 24h after completion", true),
            new Task("kuudra", "Daily Kuudra reputation", "Crimson Isle", 5,
                    Cycle.EASTERN_DAY, false, "One clear per tier", true),
            new Task("minibosses", "Faction miniboss reputation", "Crimson Isle", 5,
                    Cycle.EASTERN_DAY, false, "One credited kill per eligible boss", true),
            new Task("gifts", "Tree Gifts", "Foraging", 250,
                    Cycle.UTC_DAY, false, "First 250 Tree Gifts", true),
            new Task("free_trial", "Free Trial Tree Gift", "Foraging", 1,
                    Cycle.UTC_DAY, false, "Basic Safari Ticket from a Tree Gift", true),
            new Task("roses", "Bachelor's Roses", "Farming", 5,
                    Cycle.UTC_DAY, false, "Give roses to five eligible NPCs", true)
    );

    private final Map<String, Progress> progress = new LinkedHashMap<>();

    public static List<Task> tasks() { return TASKS; }

    public static Task task(String id) {
        for (Task task : TASKS) if (task.id().equals(id)) return task;
        throw new IllegalArgumentException("Unknown daily task: " + id);
    }

    public synchronized Progress progress(String id, long now) {
        Task task = task(id);
        Progress old = progress.getOrDefault(id, defaultProgress(task, now));
        String currentKey = key(task, now);
        if (task.cycle() != Cycle.AFTER_24_HOURS && !currentKey.equals(old.resetKey())) {
            old = new Progress(old.selected(), 0, currentKey, 0L, false);
        } else if (task.cycle() == Cycle.AFTER_24_HOURS && old.count() >= task.goal()
                && (old.finishedAtMillis() <= 0 || now >= old.finishedAtMillis() + DAY_MILLIS)) {
            old = new Progress(old.selected(), 0, currentKey, 0L, false);
        }
        progress.put(id, old);
        return old;
    }

    public synchronized void setSelected(String id, boolean selected, long now) {
        Progress old = progress(id, now);
        progress.put(id, new Progress(selected, old.count(), old.resetKey(),
                old.finishedAtMillis(), old.lastUpdateAutomatic(), old.observed()));
    }

    public synchronized void adjust(String id, int delta, boolean automatic, long now) {
        Task task = task(id);
        Progress old = progress(id, now);
        if (automatic && !task.autoTrack()) return;
        update(task, old, (long) old.count() + delta, automatic, old.observed(), now);
    }

    public synchronized boolean apply(DailyAutoCompletion.Evidence event, long now) {
        Task task = task(event.taskId());
        if (!task.autoTrack()) return false;
        Progress old = progress(task.id(), now);
        Set<String> observed = old.observed();
        long next = (long) old.count() + event.amount();
        if (event.observedKey() != null) {
            if (observed.contains(event.observedKey())) return false;
            observed = new HashSet<>(observed);
            observed.add(event.observedKey());
            next = Math.max(old.count(), observed.size());
        } else if (event.minimum()) {
            next = Math.max(old.count(), event.amount());
        }
        return update(task, old, next, true, observed, now);
    }

    private boolean update(Task task, Progress old, long count, boolean automatic, Set<String> observed, long now) {
        int next = (int) Math.clamp(count, 0, task.goal());
        if (next == old.count() && observed.equals(old.observed())) return false;
        long finishedAt = next < task.goal() ? 0L
                : old.count() < task.goal() ? now : old.finishedAtMillis();
        progress.put(task.id(), new Progress(old.selected(), next, old.resetKey(), finishedAt,
                next == old.count() ? old.lastUpdateAutomatic() : automatic, observed));
        return true;
    }

    public synchronized Map<String, Progress> exportProgress() {
        return new LinkedHashMap<>(progress);
    }

    public synchronized void importProgress(Map<String, Progress> stored, long now) {
        progress.clear();
        if (stored == null) return;
        for (Task task : TASKS) {
            Progress entry = stored.get(task.id());
            if (entry != null) {
                int bounded = Math.max(0, Math.min(task.goal(), entry.count()));
                progress.put(task.id(), new Progress(entry.selected(), bounded,
                        entry.resetKey() == null ? "" : entry.resetKey(),
                        Math.max(0L, entry.finishedAtMillis()), entry.lastUpdateAutomatic(), entry.observed()));
            }
        }
        for (Task task : TASKS) progress(task.id(), now);
    }

    /** Absolute next reset, or -1 until a rolling-cooldown task is completed. */
    public synchronized long nextResetMillis(String id, long now) {
        Task task = task(id);
        Progress current = progress(id, now);
        if (task.cycle() == Cycle.AFTER_24_HOURS) {
            return current.finishedAtMillis() == 0L ? -1L : current.finishedAtMillis() + DAY_MILLIS;
        }
        ZoneId zone = task.cycle() == Cycle.UTC_DAY ? ZoneOffset.UTC : EASTERN;
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
    }

    public static String key(Task task, long now) {
        if (task.cycle() == Cycle.AFTER_24_HOURS) return "rolling";
        ZoneId zone = task.cycle() == Cycle.UTC_DAY ? ZoneOffset.UTC : EASTERN;
        return Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString();
    }

    public synchronized List<Task> selectedTasks(long now) {
        List<Task> selected = new ArrayList<>();
        for (Task task : TASKS) if (progress(task.id(), now).selected()) selected.add(task);
        return selected;
    }

    public static String countdown(long millis) {
        if (millis < 0) return "after completion";
        long seconds = Math.max(0, millis / 1000L);
        return String.format("%dh %02dm", seconds / 3600L, (seconds / 60L) % 60L);
    }

    private static Progress defaultProgress(Task task, long now) {
        return new Progress(task.selectedByDefault(), 0, key(task, now), 0L, false);
    }
}
