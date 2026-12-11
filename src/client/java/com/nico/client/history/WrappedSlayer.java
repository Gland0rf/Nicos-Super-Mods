package com.nico.client.history;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Observes the personal quest shown in the sidebar and the server's completion message. */
final class WrappedSlayer {
    private static final Map<String, String> TYPES = Map.of(
            "revenant horror", "Zombie", "tarantula broodfather", "Spider", "sven packmaster", "Wolf",
            "voidgloom seraph", "Enderman", "inferno demonlord", "Blaze", "riftstalker bloodfiend", "Vampire");
    private static final Pattern BOSS_TIER = Pattern.compile("(.+?) (?:[ivxlcdm]+|[1-9][0-9]*)");
    private static final Pattern RNG_CHAT = Pattern.compile(
            "(?:pray to rngesus(?: drop)?|crazy rare drop|insane drop)! ?\\(?([^()]+?)\\)?(?: \\(.*\\))?");
    private static final Map<String, Set<String>> RNG_LOOT = Map.of(
            "Zombie", Set.of("warden heart", "shard of the shredded", "scythe blade", "beheaded horror", "snake rune"),
            "Spider", Set.of("digested mosquito", "fly swatter", "tarantula talisman", "primordial eye"),
            "Wolf", Set.of("overflux capacitor", "grizzly bait", "red claw egg", "couture rune"),
            "Enderman", Set.of("judgement core", "ender artifact upgrader", "etherwarp merger", "exceedingly rare ender artifact upgrader", "handy blood chalice", "end rune"),
            "Blaze", Set.of("high class archfiend dice", "subzero inverter", "wilson's engineering plans", "gabagool the fish", "fire aspect iii"),
            "Vampire", Set.of("the one iv", "the one iii", "bubba blister", "chocolate chip", "vampiric timecharm"));

    private String type = "";
    private String stage = "";
    private long fightStarted = -1;
    private long fightFinished = -1;
    private long lastQuestSeen = -1;
    private long lastComplete = -1;
    private long lastDrop = -1;
    private String lastDropItem = "";
    private String completedType = "";

    void observeSidebar(List<String> lines, long now) {
        int header = lines.indexOf("Slayer Quest");
        if (header < 0 || header + 2 >= lines.size()) {
            if (!recent(lastQuestSeen, now, 2_000)) clearQuest();
            return;
        }
        var boss = BOSS_TIER.matcher(lines.get(header + 1).toLowerCase(Locale.ROOT));
        if (!boss.matches()) return;
        String observedType = TYPES.get(boss.group(1));
        if (observedType == null) return;
        lastQuestSeen = now;
        String observedStage = lines.get(header + 2);
        if (type.equals(observedType) && stage.equals(observedStage)) return;

        if (observedStage.equals("Slay the boss!")) {
            fightStarted = type.equals(observedType) && (stage.contains("/") || stage.contains("%")) ? now : -1;
            fightFinished = -1;
        } else if (observedStage.equals("Boss slain!")) {
            fightFinished = now;
        } else {
            fightStarted = -1;
            fightFinished = -1;
        }
        type = observedType;
        stage = observedStage;
    }

    record Completion(String type, long fightMillis) { }

    Completion complete(long now) {
        if (recent(lastComplete, now, 500)) return null;
        lastComplete = now;
        completedType = recent(lastQuestSeen, now, 2_000) ? type : "";
        long end = fightFinished >= 0 ? fightFinished : now;
        long duration = fightStarted >= 0 && end > fightStarted ? end - fightStarted : 0;
        clearQuest();
        return new Completion(completedType, duration);
    }

    boolean isRngDrop(String line, long now) {
        var drop = RNG_CHAT.matcher(line.toLowerCase(Locale.ROOT));
        if (!drop.matches()) return false;
        String item = drop.group(1).strip();
        String source = recent(lastComplete, now, 3_000) ? completedType : stage.equals("Slay the boss!") ? type : "";
        if (!RNG_LOOT.getOrDefault(source, Set.of()).contains(item)) return false;
        if (item.equals(lastDropItem) && recent(lastDrop, now, 500)) return false;
        lastDropItem = item;
        lastDrop = now;
        return true;
    }

    boolean diedToActiveBoss(String killer) {
        if (!stage.equals("Slay the boss!")) return false;
        String name = killer.toLowerCase(Locale.ROOT);
        return type.equals(TYPES.get(name));
    }

    void clearQuest() {
        type = "";
        stage = "";
        fightStarted = -1;
        fightFinished = -1;
        lastQuestSeen = -1;
    }

    void reset() {
        clearQuest();
        lastComplete = -1;
        completedType = "";
        lastDrop = -1;
        lastDropItem = "";
    }

    private static boolean recent(long then, long now, long window) {
        return then >= 0 && now >= then && now - then < window;
    }
}
