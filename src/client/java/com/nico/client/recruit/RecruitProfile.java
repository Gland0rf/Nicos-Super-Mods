package com.nico.client.recruit;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** All statistics come from one selected profile; never combine different profiles. */
public record RecruitProfile(String name, String mode, JsonObject profile, JsonObject member,
                             Double level, Double magicalPower, Double catacombs, Double slayer) {
    private static final int[] CATACOMBS_XP = {
            50, 75, 110, 160, 230, 330, 470, 670, 950, 1340, 1890, 2665, 3760, 5260, 7380,
            10300, 14400, 20000, 27600, 38000, 52500, 71500, 97000, 132000, 180000, 243000,
            328000, 445000, 600000, 800000, 1065000, 1410000, 1900000, 2500000, 3300000,
            4300000, 5600000, 7200000, 9200000, 12000000, 15000000, 19000000, 24000000,
            30000000, 38000000, 48000000, 60000000, 75000000, 93000000, 116250000
    };

    public static RecruitProfile selected(JsonObject response, String uuid) {
        JsonElement profiles = response.get("profiles");
        if (profiles == null || !profiles.isJsonArray()) return null;
        JsonObject chosen = null;
        double latest = -1;
        for (JsonElement element : profiles.getAsJsonArray()) {
            if (!element.isJsonObject()) continue;
            JsonObject profile = element.getAsJsonObject();
            JsonObject member = object(object(profile, "members"), uuid.replace("-", ""));
            if (Boolean.TRUE.equals(bool(profile, "selected"))) {
                return member == null ? null : read(profile, member);
            }
            Double saved = number(member, "last_save");
            double time = saved == null ? 0 : saved;
            if (member != null && time > latest) {
                chosen = profile;
                latest = time;
            }
        }
        return chosen == null ? null : read(chosen, object(object(chosen, "members"), uuid.replace("-", "")));
    }

    private static RecruitProfile read(JsonObject profile, JsonObject member) {
        Double experience = number(object(member, "leveling"), "experience");
        Double mp = number(object(member, "accessory_bag_storage"), "highest_magical_power");
        Double dungeonXp = number(object(object(object(member, "dungeons"), "dungeon_types"), "catacombs"), "experience");
        JsonObject bosses = object(member, "slayer_bosses");
        Double slayer = bosses == null ? null : 0D;
        if (bosses != null) {
            for (JsonElement boss : bosses.asMap().values()) {
                Double xp = boss.isJsonObject() ? number(boss.getAsJsonObject(), "xp") : null;
                if (xp != null) slayer += xp;
            }
        }
        return new RecruitProfile(string(profile, "cute_name", "Unknown"), string(profile, "game_mode", "normal"),
                profile, member, experience == null ? null : Math.floor(experience / 100), mp,
                catacombsLevel(dungeonXp), slayer);
    }

    static Double catacombsLevel(Double xp) {
        if (xp == null) return null;
        int level = 0;
        for (int required : CATACOMBS_XP) {
            if (xp < required) break;
            xp -= required;
            level++;
        }
        return (double) level;
    }

    public static JsonObject object(JsonObject parent, String key) {
        JsonElement value = parent == null ? null : parent.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    public static Double number(JsonObject parent, String key) {
        JsonElement value = parent == null ? null : parent.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return null;
        double number = value.getAsDouble();
        return Double.isFinite(number) && number >= 0 ? number : null;
    }

    public static String string(JsonObject parent, String key, String fallback) {
        JsonElement value = parent == null ? null : parent.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : fallback;
    }

    public static Boolean bool(JsonObject parent, String key) {
        JsonElement value = parent == null ? null : parent.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()
                ? value.getAsBoolean() : null;
    }
}
