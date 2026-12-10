package com.nico.client.recruit;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Local tab-list filtering with HTTP lookups only when enabled filters require them. */
public final class RecruitScanner {
    private final RecruitHttp http;

    public RecruitScanner() {
        this(new RecruitHttp());
    }

    RecruitScanner(RecruitHttp http) {
        this.http = http;
    }

    public Result scan(List<RecruitTabEntry> players, String key, RecruitFilters filters)
            throws InterruptedException {
        int checked = 0, filtered = 0, unavailable = 0, failed = 0;
        List<Match> matches = new ArrayList<>();
        Integer stoppedStatus = null;
        try {
            for (RecruitTabEntry player : players) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                checked++;
                if (filters.excludedByVisibleLevel(player)) {
                    filtered++;
                    continue;
                }
                try {
                    boolean needsProfile = filters.needsProfile(player);
                    String uuid = player.uuid();
                    if ((needsProfile || filters.guildless()) && uuid == null) {
                        JsonObject identity;
                        try {
                            identity = http.publicJson("https://api.mojang.com/users/profiles/minecraft/" + player.name());
                        } catch (RecruitHttp.HttpFailure exception) {
                            throw new IOException("Name lookup failed");
                        }
                        uuid = RecruitProfile.string(identity, "id", "");
                        if (!uuid.matches("[0-9a-fA-F]{32}")) throw new IOException("Player UUID unavailable");
                    }
                    RecruitProfile profile = null;
                    if (needsProfile) {
                        JsonObject response = http.hypixel("skyblock/profiles?uuid=" + uuid, key);
                        profile = RecruitProfile.selected(response, uuid);
                        if (profile == null) {
                            unavailable++;
                            continue;
                        }
                    }
                    if (filters.missingRequired(profile, player.level())) {
                        unavailable++;
                        continue;
                    }
                    if (!filters.matches(profile, player.level())) {
                        filtered++;
                        continue;
                    }
                    if (filters.guildless()) {
                        JsonObject guild = http.hypixel("guild?player=" + uuid, key);
                        if (!guild.has("guild")) throw new IOException("Guild status unavailable");
                        if (!guild.get("guild").isJsonNull()) {
                            filtered++;
                            continue;
                        }
                    }
                    matches.add(new Match(player.name(), profile == null ? null : profile.name(), profile == null ? null : profile.mode(),
                            RecruitFilters.effectiveLevel(profile, player.level()), profile == null ? null : profile.magicalPower(),
                            profile == null ? null : profile.catacombs(), profile == null ? null : profile.slayer(), filters.guildless()));
                } catch (RecruitHttp.HttpFailure exception) {
                    if (exception.status == 401 || exception.status == 403 || exception.status == 429) throw exception;
                    failed++;
                } catch (IOException | RuntimeException exception) {
                    failed++;
                }
            }
        } catch (RecruitHttp.HttpFailure exception) {
            stoppedStatus = exception.status;
        }
        return new Result(matches, players.size(), checked, filtered, unavailable, failed, stoppedStatus);
    }

    public record Match(String name, String profileName, String mode, Double level,
                        Double magicalPower, Double catacombs, Double slayer, boolean guildless) { }

    public record Result(List<Match> matches, int total, int checked, int filtered, int unavailable, int failed,
                         Integer stoppedStatus) {
        public Result {
            matches = List.copyOf(matches);
        }
    }

    public static String format(Double number) {
        if (number == null) return "unknown";
        if (number >= 1_000_000_000) return String.format(java.util.Locale.ROOT, "%.2fb", number / 1_000_000_000);
        if (number >= 1_000_000) return String.format(java.util.Locale.ROOT, "%.2fm", number / 1_000_000);
        if (number >= 10_000) return String.format(java.util.Locale.ROOT, "%.1fk", number / 1000);
        return String.format(java.util.Locale.ROOT, "%.0f", number);
    }
}
