package com.nico.client.dailies;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts observed, server-originated SkyBlock messages and inventory screens
 * into evidence for Daily Planner. This class is deliberately independent of
 * Minecraft so Hypixel message changes and false positives can be regression-tested.
 *
 * No commands, clicks, or inventory actions are ever performed by this tracker.
 */
public final class DailyAutoCompletion {
    public enum Source { CHAT, TITLE, SUBTITLE, ACTION_BAR }
    public record Evidence(String taskId, int amount, String reason, boolean minimum, String observedKey) {
        public Evidence(String taskId, int amount, String reason) {
            this(taskId, amount, reason, false, null);
        }

        private static Evidence minimum(String taskId, int amount, String reason) {
            return new Evidence(taskId, amount, reason, true, null);
        }

        private static Evidence distinct(String taskId, String key, String reason) {
            return new Evidence(taskId, 1, reason, false, key);
        }
    }

    private record Recent(Source source, long timestamp, String signature) { }

    // A title + chat or subtitle may describe the same event. A second actual
    // commission from the SAME channel, however, must still be countable.
    private static final long CROSS_CHANNEL_DUPLICATE_MS = 3_000L;
    private static final long SAME_CHANNEL_DUPLICATE_MS = 300L;
    private static final long IDENTICAL_MESSAGE_DUPLICATE_MS = 8_000L;
    private static final long GUI_HISTORY_MS = 10L * 60_000L;
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern FORMATTING = Pattern.compile("(?i)\\u00a7[0-9a-fk-or]");
    private static final Pattern PUZZLER_REWARD = Pattern.compile(
            "(?i)^puzzler gave you [0-9][0-9,]* mithril powder for solving the puzzle!$");
    private static final Pattern FETCHUR_REWARD = Pattern.compile(
            "(?i)^\\[npc] fetchur: thanks that'?s probably what i needed[!.]?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern COMMISSION = Pattern.compile(
            "(?i)^(?:commission complete!|commission completed!|"
                    + "you (?:have )?completed (?:a |the )?commission[!.]|"
                    + "[a-z0-9][a-z0-9 '/-]{2,95} commission complete! "
                    + "visit (?:the king|an emissary|the king or an emissary) "
                    + "to claim your rewards!)$");
    private static final Pattern EXPERIMENT_PAID_RESET = Pattern.compile(
            "(?:☕\\s*)?you bought a bonus charge for the experimentation table! \\(([1-3])/3\\)");
    private static final Pattern SUPERPAIRS_CLAIM = Pattern.compile(
            "you claimed the superpairs rewards!(?: \\(claim\\))?");
    private static final Pattern KUUDRA_TIER = Pattern.compile("(?:⏣ )?kuudra's hollow \\(t([1-5])\\)");
    private static final Set<String> MINIBOSSES = Set.of("ashfang", "barbarian duke x", "bladesoul",
            "mage outlaw", "magma boss");
    private static final Pattern ROSE_ACCEPTED = Pattern.compile(".{1,80} accepts your rose and is delighted to visit your garden soon\\.");
    private static final String ROSE_LIMIT = "you have already given out the maximum number of roses for today! come back tomorrow to give out more.";
    private static final Set<String> FACTION_QUESTS = Set.of("fishing", "rescue", "miniboss", "fetch", "dojo", "kuudra");
    private static final Pattern TREE_GIFT_REWARDS = Pattern.compile("\\+[1-9][0-9,]* rewards gained!(?: \\(hover\\))?");
    private static final Pattern SAFARI_TICKET = Pattern.compile("basic safari ticket\\s*x?[1-9][0-9,]*");
    private static final Pattern PLAYER_CHAT = Pattern.compile(
            "(?i)^(?:(?:party|guild|officer|coop|co-op|all|from|to)\\s*>|"
                    + "\\[(?!npc\\])[^]]+\\] [a-z0-9_]{1,16}:)");

    private final Map<String, Recent> recent = new HashMap<>();
    private long lastTownBoardMillis = -1L;
    private String completedQuestMenu;
    private long lastSuperpairsMillis = -1L;
    private long treeGiftHeaderMillis = -1L;
    private boolean sawSuperpairsResult;

    public synchronized List<Evidence> onText(
            Source source, String rawText, boolean inSkyBlock, String area, long nowMillis) {
        return onText(source, rawText, inSkyBlock, area, nowMillis, "");
    }

    public synchronized List<Evidence> onText(
            Source source, String rawText, boolean inSkyBlock, String area, long nowMillis, String hoverText) {
        if (!inSkyBlock || rawText == null || nowMillis < 0 || source == null) return List.of();
        // Some reward summaries arrive as one component with embedded line breaks.
        List<Evidence> found = new ArrayList<>();
        for (String line : rawText.split("\\R")) {
            readLine(found, source, normalize(line), area, nowMillis, hoverText);
        }
        return List.copyOf(found);
    }

    private void readLine(List<Evidence> found, Source source, String text, String area, long nowMillis, String hoverText) {
        if (text.isEmpty() || text.startsWith("[nsm ")
                || text.startsWith("[nicos super mods")
                || PLAYER_CHAT.matcher(text).find()) return;

        String currentArea = area == null ? "" : area.toUpperCase(Locale.ROOT);

        if (COMMISSION.matcher(text).matches()) {
            offer(found, new Evidence("commissions", 1, "Commission completed"), source, nowMillis, text);
        } else if ("CRIMSON_ISLE".equals(currentArea)
                && (text.equals("find a way to reach the top of the stomach!")
                || (source == Source.TITLE && text.equals("escape!"))
                || (source == Source.SUBTITLE && text.equals("find a way to get to the top!")))) {
            // Matriarch's escape instruction only appears when all available
            // pearls have been collected.
            offer(found, new Evidence("matriarch", 1, "All Matriarch pearls collected"), source, nowMillis, text);
        } else if (FETCHUR_REWARD.matcher(text).matches()) {
            offer(found, new Evidence("fetchur", 1, "Fetchur accepted the requested items"), source, nowMillis, text);
        } else if (PUZZLER_REWARD.matcher(text).matches()) {
            offer(found, new Evidence("puzzler", 1, "Puzzler powder reward received"), source, nowMillis, text);
        } else if (source == Source.CHAT) {
            readChat(found, text, currentArea, nowMillis, hoverText);
        }
    }

    private void readChat(List<Evidence> found, String text, String area, long now, String hoverText) {
        var paidCharge = EXPERIMENT_PAID_RESET.matcher(text);
        if (paidCharge.matches()) {
            found.add(Evidence.minimum("extra_experiments", Integer.parseInt(paidCharge.group(1)), "Paid bonus charge"));
        } else if (SUPERPAIRS_CLAIM.matcher(text).matches()) {
            found.add(new Evidence("experiments", 1, "Superpairs rewards claimed"));
        } else if (area.equals("CRIMSON_ISLE") && text.endsWith(" down!")) {
            String boss = text.substring(0, text.length() - " down!".length());
            if (MINIBOSSES.contains(boss)) found.add(Evidence.distinct("minibosses", boss, "Miniboss defeated"));
        } else if (ROSE_ACCEPTED.matcher(text).matches()) {
            offer(found, new Evidence("roses", 1, "Rose accepted"), Source.CHAT, now, text);
        } else if (text.equals(ROSE_LIMIT)) {
            found.add(Evidence.minimum("roses", 5, "Daily rose limit reached"));
        } else if (area.equals("GALATEA") || area.equals("THORRUS_CANYON")) {
            if (text.equals("tree gift")) {
                treeGiftHeaderMillis = now;
            } else if (isRecent(treeGiftHeaderMillis, now, 3_000L) && TREE_GIFT_REWARDS.matcher(text).matches()) {
                treeGiftHeaderMillis = -1L;
                found.add(new Evidence("gifts", 1, "Tree Gift received"));
                if (hoverText != null && hoverText.lines().map(DailyAutoCompletion::normalize)
                        .anyMatch(line -> SAFARI_TICKET.matcher(line).matches())) {
                    found.add(new Evidence("free_trial", 1, "Basic Safari Ticket in Tree Gift"));
                }
            }
        }
    }

    public static boolean isKuudraClear(Source source, String text) {
        return source == Source.CHAT && normalize(text).equals("kuudra down!");
    }

    public static List<Evidence> onKuudraClear(List<String> scoreboardLines) {
        for (String line : scoreboardLines) {
            var tier = KUUDRA_TIER.matcher(normalize(line));
            if (tier.matches()) {
                return List.of(Evidence.distinct("kuudra", tier.group(1), "Kuudra tier " + tier.group(1) + " defeated"));
            }
        }
        return List.of();
    }

    public synchronized List<Evidence> onTownBoard(String title, List<String> centerLore, long now) {
        title = normalize(title);
        if (!title.equals(completedQuestMenu)) completedQuestMenu = null;
        if (title.contains("town board") || title.contains("faction quests")) {
            lastTownBoardMillis = now;
        } else if (isRecent(lastTownBoardMillis, now, GUI_HISTORY_MS) && FACTION_QUESTS.contains(title)
                && completedQuestMenu == null
                && centerLore.stream().map(DailyAutoCompletion::normalize).anyMatch("complete"::equals)) {
            completedQuestMenu = title;
            return List.of(Evidence.distinct("factions", title, "Town Board reward claimed"));
        }
        return List.of();
    }

    public synchronized List<Evidence> onGui(
            String rawTitle, List<String> rawServerSlotNames, boolean inSkyBlock, long nowMillis) {
        if (!inSkyBlock || nowMillis < 0) {
            lastSuperpairsMillis = -1L;
            sawSuperpairsResult = false;
            lastTownBoardMillis = -1L;
            return List.of();
        }
        String title = normalize(rawTitle);
        boolean superpairs = title.equals("superpairs") || title.startsWith("superpairs (");
        boolean rewardsTitle = title.equals("superpairs rewards")
                || title.equals("experiment over") && isRecent(lastSuperpairsMillis, nowMillis, GUI_HISTORY_MS);
        if (!superpairs && !rewardsTitle) {
            // The server can close one menu before opening its replacement.
            if (title.isEmpty()) return List.of();
            sawSuperpairsResult = false;
            lastSuperpairsMillis = -1L;
            return List.of();
        }
        if (superpairs) lastSuperpairsMillis = nowMillis;

        boolean overSlot = false;
        boolean rewardsSlot = false;
        if (rawServerSlotNames != null) {
            for (String rawSlot : rawServerSlotNames) {
                String slot = normalize(rawSlot);
                if (slot.equals("experiment over") || slot.startsWith("experiment over!")) overSlot = true;
                if (slot.startsWith("superpairs rewards") || slot.startsWith("experiment rewards")) rewardsSlot = true;
            }
        }
        if (!rewardsTitle && !overSlot && !rewardsSlot) {
            sawSuperpairsResult = false;
            return List.of();
        }
        if (sawSuperpairsResult) return List.of();
        sawSuperpairsResult = true;
        // A distinct results screen is observable evidence of a game finishing.
        return List.of(new Evidence("experiments", 1, "Superpairs results shown"));
    }

    /** Clears transient message and GUI deduplication state between servers. */
    public synchronized void reset() {
        recent.clear();
        lastTownBoardMillis = -1L;
        completedQuestMenu = null;
        lastSuperpairsMillis = -1L;
        treeGiftHeaderMillis = -1L;
        sawSuperpairsResult = false;
    }

    private void offer(List<Evidence> results, Evidence evidence, Source source, long nowMillis, String text) {
        Recent last = recent.get(evidence.taskId());
        if (last != null && nowMillis >= last.timestamp()) {
            long gap = nowMillis - last.timestamp();
            long window = last.source() != source ? CROSS_CHANNEL_DUPLICATE_MS
                    : last.signature().equals(text)
                    ? IDENTICAL_MESSAGE_DUPLICATE_MS : SAME_CHANNEL_DUPLICATE_MS;
            if (gap < window) return;
        }
        recent.put(evidence.taskId(), new Recent(source, nowMillis, text));
        results.add(evidence);
    }

    private static boolean isRecent(long previous, long now, long window) {
        return previous >= 0 && now >= previous && now - previous <= window;
    }

    public static String normalize(String raw) {
        if (raw == null) return "";
        return WHITESPACE.matcher(FORMATTING.matcher(raw)
                        .replaceAll("")
                        .replace('\u00a0', ' ')
                        .replace('’', '\'')
                        .trim())
                .replaceAll(" ")
                .toLowerCase(Locale.ROOT);
    }
}
