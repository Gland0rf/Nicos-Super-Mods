package com.nico.client.history;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.nico.client.utils.AtomicFiles;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

public final class WrappedStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int SCHEMA_VERSION = 2;
    private final Path file;
    private final Data data;
    private boolean preserveOriginal;
    private boolean readOnly;
    private boolean dirty;

    public WrappedStore() {
        this(FabricLoader.getInstance().getConfigDir().resolve("nicos_super_mods").resolve("wrapped.json"));
    }

    WrappedStore(Path file) {
        this.file = file;
        data = load();
    }

    public synchronized DayStats today() {
        return day(LocalDate.now());
    }

    public synchronized DayStats day(LocalDate date) {
        String key = date.toString();
        DayStats stats = data.days.computeIfAbsent(key, ignored -> new DayStats());
        dirty = true;
        return stats;
    }

    public synchronized void markDirty() {
        dirty = true;
    }

    public synchronized boolean recordEventInstance(String event, String instanceId) {
        if (event == null || event.isBlank() || instanceId == null || instanceId.isBlank()) return false;

        for (DayStats existing : data.days.values()) {
            existing.normalize();
            Set<String> ids = existing.timedEventInstances.get(event);
            if (ids != null && ids.contains(instanceId)) return false;
        }

        DayStats today = day(LocalDate.now());
        today.timedEventInstances.computeIfAbsent(event, ignored -> new HashSet<>()).add(instanceId);
        dirty = true;
        return true;
    }

    public synchronized WrappedSnapshot snapshot(int days) {
        int safeDays = Math.max(1, Math.min(3650, days));
        LocalDate end = LocalDate.now();
        LocalDate start = end.minusDays(safeDays - 1L);
        return snapshot(start, end);
    }

    public synchronized WrappedSnapshot snapshot(YearMonth month) {
        Objects.requireNonNull(month, "month");
        return snapshot(month.atDay(1), month.atEndOfMonth());
    }

    /**
     * Returns completed calendar months for which at least one day of history exists.
     * The current month is intentionally excluded so Wrapped never exposes partial data.
     */
    public synchronized List<YearMonth> completedMonths() {
        YearMonth currentMonth = YearMonth.now();
        Set<YearMonth> months = new TreeSet<>(Comparator.reverseOrder());

        for (String key : data.days.keySet()) {
            try {
                YearMonth month = YearMonth.from(LocalDate.parse(key));
                if (month.isBefore(currentMonth)) months.add(month);
            } catch (RuntimeException ignored) {
                // Ignore malformed legacy entries
            }
        }

        return List.copyOf(months);
    }

    private WrappedSnapshot snapshot(LocalDate start, LocalDate end) {
        WrappedSnapshot result = new WrappedSnapshot(start, end);

        for (Map.Entry<String, DayStats> entry : data.days.entrySet()) {
            LocalDate date;
            try {
                date = LocalDate.parse(entry.getKey());
            } catch (RuntimeException ignored) {
                continue;
            }
            if (date.isBefore(start) || date.isAfter(end)) continue;
            result.merge(date, entry.getValue());
        }
        return result;
    }

    public synchronized void saveIfDirty() {
        if (!dirty) return;
        save();
    }

    public synchronized void save() {
        if (readOnly || !dirty) return;
        try {
            if (preserveOriginal) {
                Path backup = file.resolveSibling(file.getFileName() + ".backup-" + UUID.randomUUID());
                Files.copy(file, backup);
                preserveOriginal = false;
                System.err.println("[NSM Wrapped] Preserved the original history in " + backup.getFileName());
            }
            AtomicFiles.writeAtomically(file, temporary -> {
                try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                    GSON.toJson(data, writer);
                }
            });
            dirty = false;
        } catch (IOException exception) {
            System.err.println("[NSM Wrapped] Could not save wrapped data: " + exception.getMessage());
        }
    }

    private Data load() {
        Data loaded = new Data();
        if (Files.notExists(file)) return loaded;

        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            JsonElement version = root.get("schemaVersion");
            if (version != null && !version.isJsonNull() && version.getAsInt() > SCHEMA_VERSION) {
                readOnly = true;
                System.err.println("[NSM Wrapped] History uses a newer schema. The file is read-only.");
            }
            var days = root.getAsJsonObject("days");
            if (days == null) throw new IllegalArgumentException("missing days object");
            for (var entry : days.entrySet()) {
                try {
                    LocalDate.parse(entry.getKey());
                    DayStats day = GSON.fromJson(entry.getValue(), DayStats.class);
                    if (day == null) throw new IllegalArgumentException("empty day");
                    day.normalize();
                    loaded.days.put(entry.getKey(), day);
                } catch (RuntimeException exception) {
                    preserveOriginal = true;
                    System.err.println("[NSM Wrapped] Skipped an invalid day: " + entry.getKey());
                }
            }
        } catch (IOException exception) {
            readOnly = true;
            System.err.println("[NSM Wrapped] Could not read history: " + exception.getMessage());
        } catch (RuntimeException exception) {
            preserveOriginal = true;
            System.err.println("[NSM Wrapped] Could not load wrapped data: " + exception.getMessage());
        }
        return loaded;
    }

    private static final class Data {
        final int schemaVersion = SCHEMA_VERSION;
        final Map<String, DayStats> days = new TreeMap<>();
    }

    static final class Transactions {
        BigDecimal earned = BigDecimal.ZERO;
        BigDecimal spent = BigDecimal.ZERO;
        BigDecimal largestBuy = BigDecimal.ZERO;
        String largestBuyItem = "";

        void record(WrappedSignals.Trade trade) {
            if (trade.amount().signum() <= 0) return;
            if (trade.purchase()) {
                spent = spent.add(trade.amount());
                notePurchase(trade.amount(), trade.item());
            } else {
                earned = earned.add(trade.amount());
            }
        }

        void merge(Transactions day) {
            if (day == null) return;
            if (day.earned != null) earned = earned.add(day.earned.max(BigDecimal.ZERO));
            if (day.spent != null) spent = spent.add(day.spent.max(BigDecimal.ZERO));
            if (day.largestBuy != null) notePurchase(day.largestBuy, day.largestBuyItem);
        }

        private void notePurchase(BigDecimal amount, String item) {
            if (amount.compareTo(largestBuy) > 0) {
                largestBuy = amount;
                largestBuyItem = item == null ? "" : item;
            }
        }

        boolean hasActivity() { return earned.signum() > 0 || spent.signum() > 0; }
        BigDecimal net() { return earned.subtract(spent); }
    }

    public static final class DayStats {
        // Legacy counters stay serializable so old saves can be opened or backed up without losing data.
        public long playtimeSeconds;
        public int sessions;
        public long longestSessionSeconds;
        public Map<String, Long> playtimeBySession = new HashMap<>();

        public long coinsEarned;
        public long coinsSpent;
        public long taxesPaid;
        public long biggestPurchase;
        public String biggestPurchaseItem = "";
        public long biggestSale;
        public String biggestSaleItem = "";
        Transactions transactions = new Transactions();

        public Map<String, Long> itemSeconds = new HashMap<>();
        public Map<String, Long> armorSetSeconds = new HashMap<>();
        public Map<String, Long> petSeconds = new HashMap<>();
        public Map<String, Long> observedItemSeconds = new HashMap<>();
        public Map<String, Long> observedArmorSeconds = new HashMap<>();
        public Map<String, Long> observedPetSeconds = new HashMap<>();
        public Map<String, Long> areaSeconds = new HashMap<>();

        public int dungeonRuns;
        public int dungeonFailedRuns;
        public int dungeonDeaths;
        public int confirmedDungeonRuns;
        public int confirmedDungeonFailedRuns;
        public int confirmedDungeonDeaths;
        public long fastestDungeonSeconds;
        public long slowestDungeonSeconds;
        public Map<String, Integer> dungeonFloorRuns = new HashMap<>();
        public Map<String, Integer> confirmedDungeonFloors = new HashMap<>();
        public Map<String, Integer> dungeonTeammateRuns = new HashMap<>();
        public Map<String, Integer> dungeonReunionGapDays = new HashMap<>();
        public long bestDungeonClearSeconds;

        public int slayerBosses;
        public int slayerDeaths;
        public int slayerRngDrops;
        public Map<String, Integer> slayerBossesByType = new HashMap<>();
        public int confirmedSlayerRngDrops;
        public Map<String, Integer> confirmedSlayerTypes = new HashMap<>();
        public Map<String, Long> fastestSlayerMillis = new HashMap<>();

        public Map<String, Long> minedResources = new HashMap<>();
        public int commissionsCompleted;
        public int confirmedCommissions;
        public long forgeBusySeconds;

        public long cropsBroken;
        public Map<String, Long> farmedCrops = new HashMap<>();
        public int jacobsContests;
        public int pestsKilled;
        public int confirmedPestKills;
        public int confirmedJacobContests;

        public long waterFishingSeconds;
        public long lavaFishingSeconds;
        public int seaCreaturesKilled;
        public int rareSeaCreatures;
        public int fishingDeaths;
        public long waterBobberSeconds;
        public long lavaBobberSeconds;
        public int seaCreaturesCaught;
        public int rareSeaCreaturesCaught;
        public int seaCreatureDeaths;

        public long logsBroken;
        public Map<String, Long> choppedWoods = new HashMap<>();

        public int kuudraRuns;
        public int kuudraFailedRuns;
        public int confirmedKuudraRuns;
        public int confirmedKuudraFailedRuns;
        public long fastestKuudraSeconds;
        public long slowestKuudraSeconds;
        public Map<String, Integer> kuudraTierRuns = new HashMap<>();
        public Map<String, Integer> confirmedKuudraTiers = new HashMap<>();
        public long bestKuudraClearSeconds;
        public long longestKuudraClearSeconds;

        public Map<String, Set<String>> timedEventInstances = new HashMap<>();

        public long riftMotesEarned;
        public long riftMotesSpent;
        public long observedMotesGained;
        public long observedMotesLost;
        public Map<String, Integer> riftDeathsByCause = new HashMap<>();

        public int chatMessagesSent;
        public Map<String, Integer> encounteredPlayers = new HashMap<>();
        public Map<String, Integer> reunions = new HashMap<>();
        public Map<String, Integer> reunionGapDays = new HashMap<>();

        void normalize() {
            if (playtimeBySession == null) playtimeBySession = new HashMap<>();
            if (observedItemSeconds == null) observedItemSeconds = new HashMap<>();
            if (observedArmorSeconds == null) observedArmorSeconds = new HashMap<>();
            if (observedPetSeconds == null) observedPetSeconds = new HashMap<>();
            if (confirmedSlayerTypes == null) confirmedSlayerTypes = new HashMap<>();
            if (biggestPurchaseItem == null) biggestPurchaseItem = "";
            if (biggestSaleItem == null) biggestSaleItem = "";
            if (itemSeconds == null) itemSeconds = new HashMap<>();
            if (armorSetSeconds == null) armorSetSeconds = new HashMap<>();
            if (petSeconds == null) petSeconds = new HashMap<>();
            if (areaSeconds == null) areaSeconds = new HashMap<>();
            if (dungeonFloorRuns == null) dungeonFloorRuns = new HashMap<>();
            if (confirmedDungeonFloors == null) confirmedDungeonFloors = new HashMap<>();
            if (dungeonTeammateRuns == null) dungeonTeammateRuns = new HashMap<>();
            if (dungeonReunionGapDays == null) dungeonReunionGapDays = new HashMap<>();
            if (transactions == null) transactions = new Transactions();
            if (transactions.earned == null) transactions.earned = BigDecimal.ZERO;
            if (transactions.spent == null) transactions.spent = BigDecimal.ZERO;
            if (transactions.largestBuy == null) transactions.largestBuy = BigDecimal.ZERO;
            if (slayerBossesByType == null) slayerBossesByType = new HashMap<>();
            if (fastestSlayerMillis == null) fastestSlayerMillis = new HashMap<>();
            if (minedResources == null) minedResources = new HashMap<>();
            if (farmedCrops == null) farmedCrops = new HashMap<>();
            if (choppedWoods == null) choppedWoods = new HashMap<>();
            if (kuudraTierRuns == null) kuudraTierRuns = new HashMap<>();
            if (confirmedKuudraTiers == null) confirmedKuudraTiers = new HashMap<>();
            if (timedEventInstances == null) timedEventInstances = new HashMap<>();
            if (riftDeathsByCause == null) riftDeathsByCause = new HashMap<>();
            if (encounteredPlayers == null) encounteredPlayers = new HashMap<>();
            if (reunions == null) reunions = new HashMap<>();
            if (reunionGapDays == null) reunionGapDays = new HashMap<>();
        }
    }

    public static final class WrappedSnapshot {
        public final LocalDate start;
        public final LocalDate end;
        public final Map<LocalDate, Long> playtimeByDay = new TreeMap<>();
        private final Map<String, Long> playtimeBySession = new HashMap<>();
        public long legacyPlaytimeSeconds;
        public long sessionPlaytimeSeconds;

        public long playtimeSeconds;
        public int sessions;
        public long longestSessionSeconds;
        final Transactions transactions = new Transactions();

        public final Map<String, Long> itemSeconds = new HashMap<>();
        public final Map<String, Long> armorSetSeconds = new HashMap<>();
        public final Map<String, Long> petSeconds = new HashMap<>();
        public final Map<String, Long> areaSeconds = new HashMap<>();

        public int dungeonRuns;
        public int dungeonFailedRuns;
        public int dungeonDeaths;
        public long fastestDungeonSeconds;
        public final Map<String, Integer> dungeonFloorRuns = new HashMap<>();
        public final Map<String, Integer> dungeonTeammateRuns = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        public final Map<String, Integer> dungeonReunionGapDays = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        public int slayerBosses;
        public int slayerDeaths;
        public int slayerRngDrops;
        public final Map<String, Integer> slayerBossesByType = new HashMap<>();
        public final Map<String, Long> fastestSlayerMillis = new HashMap<>();

        public final Map<String, Long> minedResources = new HashMap<>();
        public int commissionsCompleted;
        public long forgeBusySeconds;

        public long cropsBroken;
        public final Map<String, Long> farmedCrops = new HashMap<>();
        public int jacobContests;
        public int pestsKilled;

        public long waterFishingSeconds;
        public long lavaFishingSeconds;
        public int seaCreaturesCaught;
        public int rareSeaCreatures;
        public int fishingDeaths;

        public long logsBroken;
        public final Map<String, Long> choppedWoods = new HashMap<>();

        public int kuudraRuns;
        public int kuudraFailedRuns;
        public long fastestKuudraSeconds;
        public long slowestKuudraSeconds;
        public final Map<String, Integer> kuudraTierRuns = new HashMap<>();

        public final Map<String, Set<String>> timedEventInstances = new HashMap<>();
        public long riftMotesEarned;
        public long riftMotesSpent;
        public final Map<String, Integer> riftDeathsByCause = new HashMap<>();
        public int chatMessagesSent;
        public final Map<String, Integer> encounteredPlayers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        /** Number of distinct days in this Wrapped range on which each player was encountered. */
        public final Map<String, Integer> encounterDays = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        public final Map<String, Integer> reunions = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        /** Largest observed gap before meeting a player again, in real days. */
        public final Map<String, Integer> reunionGapDays = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        WrappedSnapshot(LocalDate start, LocalDate end) {
            this.start = start;
            this.end = end;
        }

        void merge(LocalDate date, DayStats day) {
            day.normalize();
            long confirmedSeconds = 0;
            if (day.playtimeBySession != null) {
                for (var entry : day.playtimeBySession.entrySet()) {
                    Long seconds = entry.getValue();
                    if (entry.getKey() == null || seconds == null || seconds <= 0) continue;
                    confirmedSeconds += seconds;
                    long total = playtimeBySession.merge(entry.getKey(), seconds, Long::sum);
                    longestSessionSeconds = Math.max(longestSessionSeconds, total);
                }
            }
            sessions = playtimeBySession.size();
            sessionPlaytimeSeconds += confirmedSeconds;
            long legacySeconds = Math.max(0, day.playtimeSeconds);
            legacyPlaytimeSeconds += legacySeconds;
            playtimeByDay.put(date, confirmedSeconds + legacySeconds);
            playtimeSeconds += confirmedSeconds + legacySeconds;
            transactions.merge(day.transactions);

            mergeLong(itemSeconds, day.observedItemSeconds);
            mergeLong(armorSetSeconds, day.observedArmorSeconds);
            mergeLong(petSeconds, day.observedPetSeconds);
            day.areaSeconds.forEach((area, seconds) -> {
                if (!knownLabel(area) || !positive(seconds)) return;
                String name = area.equalsIgnoreCase("Thorrus Canyon") ? "Torrhus Canyon" : area;
                areaSeconds.merge(name, seconds, Long::sum);
            });

            dungeonRuns += Math.max(0, day.confirmedDungeonRuns);
            dungeonFailedRuns += Math.clamp(day.confirmedDungeonFailedRuns, 0, Math.max(0, day.confirmedDungeonRuns));
            dungeonDeaths += Math.max(0, day.confirmedDungeonDeaths);
            fastestDungeonSeconds = minPositive(fastestDungeonSeconds, day.bestDungeonClearSeconds);
            mergeInt(dungeonFloorRuns, day.confirmedDungeonFloors);
            mergeInt(dungeonTeammateRuns, day.dungeonTeammateRuns);
            mergePlayers(dungeonReunionGapDays, day.dungeonReunionGapDays, Math::max);

            slayerBosses += day.slayerBosses;
            slayerDeaths += day.slayerDeaths;
            slayerRngDrops += day.confirmedSlayerRngDrops;
            mergeInt(slayerBossesByType, day.confirmedSlayerTypes);
            mergeFastest(fastestSlayerMillis, day.fastestSlayerMillis);

            mergeLong(minedResources, day.minedResources);
            commissionsCompleted += Math.max(0, day.confirmedCommissions);
            forgeBusySeconds += day.forgeBusySeconds;

            cropsBroken += day.cropsBroken;
            mergeLong(farmedCrops, day.farmedCrops);
            jacobContests += Math.max(0, day.confirmedJacobContests);
            pestsKilled += Math.max(0, day.confirmedPestKills);

            waterFishingSeconds += day.waterBobberSeconds;
            lavaFishingSeconds += day.lavaBobberSeconds;
            seaCreaturesCaught += day.seaCreaturesCaught;
            rareSeaCreatures += day.rareSeaCreaturesCaught;
            fishingDeaths += day.seaCreatureDeaths;

            logsBroken += day.logsBroken;
            mergeLong(choppedWoods, day.choppedWoods);

            kuudraRuns += Math.max(0, day.confirmedKuudraRuns);
            kuudraFailedRuns += Math.clamp(day.confirmedKuudraFailedRuns, 0, Math.max(0, day.confirmedKuudraRuns));
            fastestKuudraSeconds = minPositive(fastestKuudraSeconds, day.bestKuudraClearSeconds);
            slowestKuudraSeconds = Math.max(slowestKuudraSeconds, day.longestKuudraClearSeconds);
            mergeInt(kuudraTierRuns, day.confirmedKuudraTiers);

            day.timedEventInstances.forEach((event, instances) -> {
                if (!knownLabel(event) || instances == null) return;
                for (String id : instances) {
                    if (knownLabel(id)) timedEventInstances.computeIfAbsent(event, ignored -> new HashSet<>()).add(id);
                }
            });

            riftMotesEarned += Math.max(0, day.observedMotesGained);
            riftMotesSpent += Math.max(0, day.observedMotesLost);
            mergeInt(riftDeathsByCause, day.riftDeathsByCause);

            chatMessagesSent +=  day.chatMessagesSent;
            mergePlayers(encounteredPlayers, day.encounteredPlayers, Integer::sum);
            day.encounteredPlayers.entrySet().stream().filter(entry -> knownLabel(entry.getKey()) && positive(entry.getValue()))
                    .map(entry -> entry.getKey().toLowerCase(Locale.ROOT)).distinct()
                    .forEach(player -> encounterDays.merge(player, 1, Integer::sum));
            mergePlayers(reunions, day.reunions, Integer::sum);
            mergePlayers(reunionGapDays, day.reunionGapDays, Math::max);
        }

        public long averageSessionSeconds() {
            return sessions <= 0 ? 0 : sessionPlaytimeSeconds / sessions;
        }

        public String topLong(Map<String, Long> values) {
            return values.entrySet().stream()
                    .filter(entry -> knownLabel(entry.getKey()) && positive(entry.getValue()))
                    .max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                    .map(Map.Entry::getKey)
                    .orElse("");
        }

        public String topInt(Map<String, Integer> values) {
            return values.entrySet().stream()
                    .filter(entry -> knownLabel(entry.getKey()) && positive(entry.getValue()))
                    .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                    .map(Map.Entry::getKey)
                    .orElse("");
        }

        private static long minPositive(long left, long right) {
            if (left <= 0) return right;
            if (right <= 0) return left;
            return Math.min(left, right);
        }

        private static void mergeLong(Map<String, Long> into, Map<String, Long> from) {
            from.forEach((key, value) -> {
                if (knownLabel(key) && positive(value)) into.merge(key, value, Long::sum);
            });
        }

        private static void mergeInt(Map<String, Integer> into, Map<String, Integer> from) {
            from.forEach((key, value) -> {
                if (knownLabel(key) && positive(value)) into.merge(key, value, Integer::sum);
            });
        }

        private static void mergePlayers(Map<String, Integer> into, Map<String, Integer> from,
                                         java.util.function.BinaryOperator<Integer> combine) {
            from.forEach((key, value) -> {
                if (knownLabel(key) && positive(value)) into.merge(key, value, combine);
            });
        }

        private static void mergeFastest(Map<String, Long> into, Map<String, Long> from) {
            from.forEach((key, value) -> {
                if (knownLabel(key) && positive(value)) into.merge(key, value, WrappedSnapshot::minPositive);
            });
        }

        private static boolean positive(Number value) { return value != null && value.longValue() > 0; }
        private static boolean knownLabel(String key) {
            return key != null && !key.isBlank() && !key.strip().matches("(?i)\\(?unknown\\)?");
        }
   }
}
