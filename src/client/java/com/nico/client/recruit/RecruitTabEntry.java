package com.nico.client.recruit;

import java.util.UUID;
import java.util.regex.Pattern;

/** Hypixel's custom tab rows can have synthetic profile names and UUIDs. */
public record RecruitTabEntry(String name, String uuid, Double level) {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern DISPLAY = Pattern.compile(
            "^(?:\\[(?<level>\\d+)\\]\\s*(?:\\[[^]]+\\]\\s*)?|\\[(?:VIP|MVP|YOUTUBE|ADMIN|MOD|HELPER)[^]]*\\]\\s*)"
                    + "(?<name>[A-Za-z0-9_]{1,16})(?:\\s.*)?$");

    public static RecruitTabEntry parse(String rawName, UUID id, String display) {
        boolean realProfile = rawName != null && NAME.matcher(rawName).matches() && id != null && id.version() == 4;
        String text = display == null ? "" : display.replaceAll("\u00a7.", "").trim();
        var match = DISPLAY.matcher(text);
        if (match.matches()) {
            String name = match.group("name");
            Double level = match.group("level") == null ? null : Double.parseDouble(match.group("level"));
            if (level != null && !Double.isFinite(level)) level = null;
            return new RecruitTabEntry(name, realProfile && name.equalsIgnoreCase(rawName) ? id.toString().replace("-", "") : null, level);
        }
        if (realProfile && (text.isEmpty() || Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(rawName) + "(?![A-Za-z0-9_])")
                .matcher(text).find())) {
            return new RecruitTabEntry(rawName, id.toString().replace("-", ""), null);
        }
        return null;
    }

    public RecruitTabEntry merge(RecruitTabEntry other) {
        return new RecruitTabEntry(name, uuid != null ? uuid : other.uuid, level != null ? level : other.level);
    }
}
