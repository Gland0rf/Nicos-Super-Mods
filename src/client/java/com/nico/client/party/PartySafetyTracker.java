package com.nico.client.party;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PartySafetyTracker {
    private static final Pattern USERNAME_AT_END = Pattern.compile("([A-Za-z0-9_]{1,16})$");
    private static final Pattern FINDER_JOIN = Pattern.compile(
            "^(?:Party|Dungeon|Kuudra)\\s+Finder\\s*>\\s*(.*?)\\s+"
                    + "(?:has\\s+)?joined\\s+(?:the\\s+)?(?:(?:dungeon|kuudra)\\s+)?"
                    + "(?:group|party)[!.]?(?:\\s+\\([^)]*\\))?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEMBER_LEFT = Pattern.compile(
            "^(?:Party\\s*>\\s*)?(?:\\[[^]]+]\\s*)*([A-Za-z0-9_]{1,16})\\s+"
                    + "(?:has\\s+)?(?:left\\s+the\\s+(?:party|dungeon group|kuudra group)|"
                    + "been\\s+removed\\s+from\\s+the\\s+party|was\\s+kicked\\s+from\\s+the\\s+party)"
                    + "[.!]?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRANSFER_REQUEST = Pattern.compile("^!(?:pt|ptme)(?:\\s+.*)?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRANSFER_COMMAND = Pattern.compile(
            "^/?(?:p|party)\\s+transfer\\s+([A-Za-z0-9_]{1,16})$", Pattern.CASE_INSENSITIVE);
    private static final String CHAT_PREFIX = "Party > ";

    private final Map<String, Long> finderJoins = new HashMap<>();
    private final Map<String, Trigger> requests = new HashMap<>();

    public synchronized void onChat(String rawText, long nowMillis, long windowMillis) {
        cleanup(nowMillis, windowMillis);
        if (rawText == null) return;
        String text = rawText.replaceAll("(?i)\\u00a7[0-9A-FK-OR]", "").strip();
        if (text.isBlank()) return;
        if (isPartySessionEnd(text)) {
            clear();
            return;
        }
        Matcher left = MEMBER_LEFT.matcher(text);
        if (left.matches()) {
            String player = normalize(left.group(1));
            finderJoins.remove(player);
            requests.remove(player);
            return;
        }
        Matcher join = FINDER_JOIN.matcher(text);
        if (join.matches()) {
            String player = username(join.group(1));
            if (!player.isEmpty()) {
                finderJoins.put(normalize(player), nowMillis);
                requests.remove(normalize(player));
            }
            return;
        }
        if (!text.startsWith(CHAT_PREFIX)) return;
        int colon = text.indexOf(':', CHAT_PREFIX.length());
        if (colon == -1) return;
        String speaker = username(text.substring(CHAT_PREFIX.length(), colon));
        if (speaker.isEmpty()) return;
        String message = text.substring(colon + 1).strip();
        if (!TRANSFER_REQUEST.matcher(message).matches()) return;
        String key = normalize(speaker);
        Long joinedAt = finderJoins.get(key);
        if (joinedAt != null && nowMillis >= joinedAt && nowMillis - joinedAt <= windowMillis) {
            requests.put(key, new Trigger(nowMillis, message));
        }
    }

    public synchronized Optional<BlockedTransfer> transferToBlock(
            String rawCommand, boolean manuallySubmitted, long nowMillis, long windowMillis) {
        if (manuallySubmitted || rawCommand == null) return Optional.empty();
        cleanup(nowMillis, windowMillis);
        Matcher matcher = TRANSFER_COMMAND.matcher(rawCommand.strip());
        if (!matcher.matches()) return Optional.empty();
        String name = matcher.group(1);
        String key = normalize(name);
        Long joinedAt = finderJoins.get(key);
        Trigger trigger = requests.get(key);
        if (joinedAt == null || trigger == null || trigger.millis < joinedAt
                || nowMillis < trigger.millis || nowMillis - joinedAt > windowMillis
                || nowMillis - trigger.millis > windowMillis) return Optional.empty();
        return Optional.of(new BlockedTransfer(name, joinedAt, trigger.message));
    }

    public synchronized boolean hasRecentJoin(String player, long nowMillis, long windowMillis) {
        cleanup(nowMillis, windowMillis);
        return finderJoins.containsKey(normalize(player));
    }

    public synchronized void clear() {
        finderJoins.clear();
        requests.clear();
    }

    private void cleanup(long nowMillis, long windowMillis) {
        finderJoins.entrySet().removeIf(entry -> nowMillis - entry.getValue() > windowMillis
                || nowMillis < entry.getValue());
        requests.entrySet().removeIf(entry -> {
            Long joined = finderJoins.get(entry.getKey());
            return joined == null || entry.getValue().millis < joined
                    || nowMillis - entry.getValue().millis > windowMillis;
        });
    }

    private static String username(String raw) {
        String cleaned = raw.replaceAll("\\[[^]]+]", "").replaceAll("[.!]+$", "").strip();
        Matcher matcher = USERNAME_AT_END.matcher(cleaned);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static String normalize(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }

    private static boolean isPartySessionEnd(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.equals("you have left the party.") || lower.equals("you have left the party")
                || lower.equals("you left the party.") || lower.equals("you left the party")
                || lower.contains("you have been kicked from the party")
                || lower.contains("you were kicked from the party")
                || lower.contains("the party was disbanded")
                || lower.contains("the party has been disbanded")
                || lower.matches("^(?:\\[[^]]+]\\s*)*[a-z0-9_]{1,16} has disbanded the party!$")
                || lower.contains("you are not currently in a party")
                || lower.equals("you have joined the party!")
                || lower.equals("you have joined the party.")
                || (lower.startsWith("you have joined ")
                && (lower.endsWith("'s party!") || lower.endsWith("’s party!")));
    }

    private record Trigger(long millis, String message) { }
    public record BlockedTransfer(String target, long joinedAtMillis, String trigger) { }
}
