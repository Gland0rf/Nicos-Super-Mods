package com.nico.client.recruit;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class RecruitRegressionTests {
    private static final String A = "11111111111141118111111111111111";
    private static final String B = "22222222222242228222222222222222";
    private static int assertions;

    public static void main(String[] args) throws Exception {
        profilesAndFilters();
        tabRows();
        persistence();
        scans();
        compactResults();
        localOnly();
        System.out.println("Recruiter regressions passed: " + assertions + " assertions.");
    }

    private static void profilesAndFilters() {
        JsonObject response = json("{profiles:[{cute_name:'Apple',selected:false,members:{'" + A + "':{leveling:{experience:60000},last_save:999}}},"
                + "{cute_name:'Pear',selected:true,members:{'" + A + "':{leveling:{experience:10099},"
                + "accessory_bag_storage:{highest_magical_power:500},dungeons:{dungeon_types:{catacombs:{experience:125}}},"
                + "slayer_bosses:{zombie:{xp:1000},spider:{xp:250}}}}}]}");
        RecruitProfile profile = RecruitProfile.selected(response, A);
        check(profile.name().equals("Pear"), "selected profile beats richer profile");
        check(profile.level() == 100 && profile.magicalPower() == 500 && profile.catacombs() == 2 && profile.slayer() == 1250,
                "statistics and XP boundaries");
        check(profile.mode().equals("normal"), "missing mode means normal");
        check(RecruitFilters.defaults().withMinimum("level", 100).matches(profile, null), "inclusive minimum");
        check(!RecruitFilters.defaults().withMinimum("level", 101).matches(profile, null), "do not use alt profile level");
        check(RecruitFilters.defaults().withMinimum("level", 101).matches(profile, 150D), "visible level takes precedence over API level");
        check(!new RecruitFilters(0, 0, 0, 0, false, "ironman").matches(profile, null), "mode filter");
        RecruitProfile ironman = new RecruitProfile("Pear", "ironman", profile.profile(), profile.member(),
                profile.level(), profile.magicalPower(), profile.catacombs(), profile.slayer());
        check(RecruitFilters.defaults().withIronman("only").matches(ironman, null), "Ironman only includes Ironman");
        check(!RecruitFilters.defaults().withIronman("only").matches(profile, null), "Ironman only excludes normal");
        check(RecruitFilters.defaults().withIronman("exclude").matches(profile, null), "exclude Ironman includes normal");
        check(!RecruitFilters.defaults().withIronman("exclude").matches(ironman, null), "exclude Ironman excludes Ironman");
        check(RecruitFilters.defaults().withIronman("only").withIronman("any").matches(profile, null), "any resets Ironman filter");
        check(RecruitFilters.defaults().withMinimum("level", 101).withIronman("only").matches(ironman, null) == false,
                "Ironman combines with minimums");
        RecruitProfile unknown = RecruitProfile.selected(json("{profiles:[{selected:true,members:{'" + A + "':{}}}]}"), A);
        check(unknown.level() == null && unknown.magicalPower() == null && unknown.catacombs() == null && unknown.slayer() == null,
                "missing statistics stay unknown");
        check(RecruitFilters.defaults().matches(unknown, null), "disabled filters allow unknown statistics");
        for (String field : List.of("level", "mp", "catacombs", "slayer")) {
            check(!RecruitFilters.defaults().withMinimum(field, 1).matches(unknown, null), "missing " + field + " excluded");
        }
        check(RecruitProfile.number(json("{value:-1}"), "value") == null, "negative API statistic is unknown");
        check(RecruitProfile.number(json("{value:'100'}"), "value") == null, "malformed API statistic is unknown");
        check(RecruitProfile.selected(json("{profiles:null}"), A) == null, "no profiles");
        check(RecruitProfile.selected(json("{profiles:[{members:{'" + A + "':{last_save:100}},cute_name:'Old'},"
                + "{members:{'" + A + "':{last_save:200}},cute_name:'New'}]}"), A).name().equals("New"), "latest fallback");
        check(RecruitProfile.selected(response, "11111111-1111-4111-8111-111111111111").name().equals("Pear"), "dashed UUID");
        try {
            RecruitFilters.defaults().withMinimum("level", Double.NaN);
            throw new AssertionError("NaN minimum accepted");
        } catch (IllegalArgumentException expected) { assertions++; }
    }

    private static void tabRows() {
        UUID real = UUID.fromString("11111111-1111-4111-8111-111111111111");
        check(RecruitTabEntry.parse("Recruit_123", real, null).uuid().equals(A), "real game profile UUID");
        RecruitTabEntry custom = RecruitTabEntry.parse("!A-a", real, "\u00a7a[250] [MVP+] Recruit_123 \u2726");
        check(custom.name().equals("Recruit_123") && custom.uuid() == null, "custom rows resolve actual name");
        check(custom.level() == 250, "read displayed level directly from colored tab text");
        check(RecruitTabEntry.parse("Recruit_123", real, "[100] Recruit_123").level() == 100, "scoreboard team text includes level");
        check(RecruitTabEntry.parse("!A-b", null, "[0] Recruit_123").level() == 0, "visible level zero is valid");
        check(RecruitTabEntry.parse("!A-b", null, "[MVP++] Recruit_123").level() == null, "rank is not a level");
        RecruitTabEntry realEntry = RecruitTabEntry.parse("Recruit_123", real, null);
        check(custom.merge(realEntry).uuid().equals(A) && custom.merge(realEntry).level() == 250,
                "merge real UUID without losing custom-row level");
        check(realEntry.merge(custom).uuid().equals(A) && realEntry.merge(custom).level() == 250,
                "merge custom-row level without losing real UUID");
        check(RecruitTabEntry.parse("!A-b", null, "[MVP++] Recruit_123").name().equals("Recruit_123"), "ranked row");
        check(RecruitTabEntry.parse("TabRow", real, "Area: Hub") == null, "synthetic row with valid-looking profile ignored");
        check(RecruitTabEntry.parse("TabRow", real, "[250] Recruit_123").name().equals("Recruit_123"), "displayed name beats synthetic profile name");
        for (String header : List.of("Players (20)", "Area: Hub", "Bank: 100m", "Skills", "[200]", "[MVP+]")) {
            check(RecruitTabEntry.parse("!A-z", null, header) == null, "ignore header " + header);
        }
        check(RecruitTabEntry.parse("NPC", UUID.nameUUIDFromBytes(new byte[]{1}), null) == null, "ignore offline NPC profile");
    }

    private static void persistence() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build"), "recruit-test-");
        RecruitStore store = new RecruitStore(directory);
        try {
            check(store.loadKey() == null && store.loadFilters().equals(RecruitFilters.defaults()), "empty configuration");
            RecruitFilters filters = new RecruitFilters(100, 500, 30, 1e6, true, "normal");
            store.saveFilters(filters);
            check(store.loadFilters().equals(filters), "filter persistence");
            JsonObject legacy = JsonParser.parseString(Files.readString(directory.resolve("recruiter_filters.json"))).getAsJsonObject();
            legacy.addProperty("networth", 1.5e9);
            Files.writeString(directory.resolve("recruiter_filters.json"), legacy.toString());
            check(store.loadFilters().equals(filters), "old NW minimum ignored without losing other saved filters");
            store.saveFilters(filters.withIronman("exclude"));
            check(!Files.readString(directory.resolve("recruiter_filters.json")).contains("networth"), "NW removed from saved filters");
            check(store.loadFilters().equals(filters.withIronman("exclude")), "Ironman exclusion persists");
            String key = "11111111-1111-4111-8111-111111111111";
            store.saveKey(key);
            check(store.loadKey().equals(key), "key persistence");
            check(!Files.readString(directory.resolve("recruiter_filters.json")).contains(key), "key separate from filters");
            check(!RecruitStore.validKey("/api " + key) && !RecruitStore.validKey("hello"), "only keys accepted");
            store.clearKey();
            check(store.loadKey() == null, "key deletion");
            Files.writeString(directory.resolve("recruiter_filters.json"), "{broken");
            try {
                store.loadFilters();
                throw new AssertionError("Corrupt filters accepted");
            } catch (IOException expected) { assertions++; }
        } finally {
            Files.deleteIfExists(directory.resolve("recruiter_filters.json"));
            Files.deleteIfExists(directory.resolve("hypixel-api-key.txt"));
            Files.deleteIfExists(directory);
        }
    }

    private static void scans() throws Exception {
        FakeHttp http = new FakeHttp();
        RecruitScanner scanner = new RecruitScanner(http);
        var players = List.of(new RecruitTabEntry("Alpha", A, null), new RecruitTabEntry("Beta", B, null));
        RecruitScanner.Result result = scanner.scan(players, "test-key", RecruitFilters.defaults().withMinimum("level", 100));
        check(result.matches().stream().anyMatch(match -> match.name().equals("Beta")), "matching player listed");
        check(result.matches().stream().noneMatch(match -> match.name().equals("Alpha")), "below threshold excluded");
        check(http.profileCalls == 2 && http.guildCalls == 0, "fresh profiles, no unneeded guild requests");
        scanner.scan(players, "test-key", RecruitFilters.defaults().withMinimum("level", 100));
        check(http.profileCalls == 4, "new scan refetches required profiles");
        result = scanner.scan(players, "test-key", new RecruitFilters(0, 0, 0, 0, true, "any"));
        check(http.profileCalls == 4 && http.guildCalls == 2, "guild-only scan avoids profile requests");
        check(result.matches().stream().noneMatch(match -> match.name().equals("Alpha"))
                        && result.matches().stream().anyMatch(match -> match.name().equals("Beta")),
                "guildless filtering");
        for (int status : new int[]{403, 429}) {
            http.failure = status;
            int callsBefore = http.profileCalls;
            result = scanner.scan(players, "test-key", RecruitFilters.defaults().withMinimum("level", 100));
            check(http.profileCalls == callsBefore + 1, "fatal API error stops subsequent requests");
            check(result.stoppedStatus() == status && RecruitChat.page(result, 1).getString().contains(status == 429 ? "Rate limited" : "Key rejected"),
                    "actionable API failure in the single result message");
        }
        http.failure = 0;
        http.privateProfiles = true;
        result = new RecruitScanner(http).scan(players, "test-key", RecruitFilters.defaults().withMinimum("level", 100));
        check(result.unavailable() == 2, "private or nonexistent profiles reported");
        http.privateProfiles = false;

        FakeHttp localHttp = new FakeHttp();
        RecruitScanner localScanner = new RecruitScanner(localHttp);
        var visiblePlayers = List.of(new RecruitTabEntry("Alpha", null, 50D), new RecruitTabEntry("Beta", null, 300D));
        RecruitFilters levelOnly = RecruitFilters.defaults().withMinimum("level", 100);
        check(!levelOnly.requiresApi(visiblePlayers), "visible-level-only scan needs no API key");
        result = localScanner.scan(visiblePlayers, null, levelOnly);
        check(result.matches().size() == 1 && result.matches().getFirst().level() == 300 && result.filtered() == 1,
                "local level filtering and reporting");
        check(localHttp.profileCalls == 0 && localHttp.guildCalls == 0 && localHttp.publicCalls == 0,
                "level-only scan makes no HTTP requests, including UUID resolution or prices");
        check(result.matches().getFirst().profileName() == null && result.matches().getFirst().mode() == null,
                "local scan does not invent profile data");
        check(!RecruitChat.page(result, 1).getString().contains("NW"), "local results render without NW");
        result = localScanner.scan(players, null, RecruitFilters.defaults());
        check(result.matches().size() == 2 && localHttp.profileCalls == 0, "disabled filters require no API, even without displayed levels");
        check(levelOnly.requiresApi(players), "missing visible level uses API fallback");

        RecruitFilters mpAndLevel = levelOnly.withMinimum("mp", 500);
        result = localScanner.scan(visiblePlayers, "test-key", mpAndLevel);
        check(localHttp.profileCalls == 1 && localHttp.publicCalls == 1 && result.matches().size() == 1,
                "reject low visible level before profile and UUID lookups");
        check(result.matches().getFirst().level() == 300, "displayed level retained when API returns a different level");
        var lowPlayers = List.of(visiblePlayers.getFirst());
        check(!mpAndLevel.requiresApi(lowPlayers), "all candidates visibly below minimum need no API key");
        localScanner.scan(lowPlayers, null, mpAndLevel);
        check(localHttp.profileCalls == 1 && localHttp.publicCalls == 1, "all-low lobby does not fetch profiles");
        result = localScanner.scan(visiblePlayers, "test-key", levelOnly.withIronman("only"));
        check(result.matches().size() == 1 && result.matches().getFirst().mode().equals("ironman"), "Ironman filter still fetches profile mode");
        Thread.currentThread().interrupt();
        try {
            scanner.scan(players, "test-key", RecruitFilters.defaults());
            throw new AssertionError("Cancellation ignored");
        } catch (InterruptedException expected) {
            Thread.interrupted();
            assertions++;
        }
    }

    private static void compactResults() {
        List<RecruitScanner.Match> matches = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            matches.add(new RecruitScanner.Match("Recruit_" + i, "Pear", i == 0 ? "ironman" : "normal",
                    100D, 500D, 30D, 1e6, true));
        }
        RecruitScanner.Result result = new RecruitScanner.Result(matches, 100, 100, 0, 0, 0, null);
        check(RecruitChat.pages(result) == 20, "large lobby paginated into bounded results");
        java.util.Set<String> shown = new java.util.HashSet<>();
        for (int page = 1; page <= RecruitChat.pages(result); page++) {
            Component message = RecruitChat.page(result, page);
            List<Component> names = message.getSiblings().stream().filter(part -> part.getString().startsWith("Recruit_")).toList();
            check(names.size() == RecruitChat.PAGE_SIZE, "at most five names per message");
            check(!message.getString().contains("\n") && !message.getString().contains("Slayer"), "one compact message without inline stats");
            for (Component name : names) {
                check(shown.add(name.getString()), "no duplicated or lost results across pages");
                check(name.getStyle().getColor() != null && name.getStyle().getClickEvent() == null, "colored name without executing commands");
                check(name.getStyle().getHoverEvent() instanceof HoverEvent.ShowText hover
                        && hover.value().getString().contains("Slayer XP: 1.00m"), "statistics preserved in hover");
            }
        }
        check(shown.size() == 100, "all matches remain available on demand");
        RecruitScanner.Result empty = new RecruitScanner.Result(List.of(), 20, 20, 0, 20, 0, null);
        Component message = RecruitChat.page(empty, 1);
        check(message.getString().contains("No matches"), "empty scan has a concise result");
        check(message.getSiblings().getFirst().getStyle().getHoverEvent() instanceof HoverEvent.ShowText hover
                && hover.value().getString().contains("20 missing/private"), "missing-data details preserved in summary hover");
        try {
            RecruitChat.page(result, 21);
            throw new AssertionError("Invalid page accepted");
        } catch (IllegalArgumentException expected) { assertions++; }
    }

    private static void localOnly() throws Exception {
        Path root = Path.of("src/client/java/com/nico/client/recruit");
        try (var files = Files.list(root)) {
            for (Path source : files.filter(file -> file.toString().endsWith(".java")).toList()) {
                String text = Files.readString(source);
                check(!java.util.regex.Pattern.compile("\\b(sendCommand|sendChat|sendUnsignedCommand|sendUnattendedCommand|handleChatInput|performCommand)\\s*\\(")
                        .matcher(text).find(), "no game command/chat sender in " + source.getFileName());
                check(!text.contains("Serverbound") && !text.contains("ClickEvent.RunCommand"), "no outbound packets or runnable links");
            }
        }
        String command = Files.readString(root.resolve("GuildRecruiter.java"));
        check(command.contains("ClientCommands.literal(\"recruit\")") && command.contains("sendSystemMessage"), "client-only registration and feedback");
        check(command.contains("keyboardHandler.getClipboard()") && !command.contains("argument(\"key\""), "clipboard key never enters command arguments");
    }

    private static final class FakeHttp extends RecruitHttp {
        int profileCalls, guildCalls, publicCalls, failure;
        boolean privateProfiles;

        @Override public JsonObject publicJson(String url) throws IOException {
            publicCalls++;
            if (url.startsWith("https://api.mojang.com/users/profiles/minecraft/")) return json("{id:'" + (url.endsWith("Beta") ? B : A) + "'}");
            throw new AssertionError("Unexpected public request: " + url);
        }

        @Override public JsonObject hypixel(String path, String key) throws IOException {
            check(key.equals("test-key"), "key supplied only to Hypixel transport");
            if (path.startsWith("skyblock/profiles")) {
                profileCalls++;
                if (failure != 0) throw new HttpFailure(failure);
                if (privateProfiles) return json("{success:true,profiles:null}");
                String uuid = path.contains(A) ? A : B;
                return json("{success:true,profiles:[{selected:true,cute_name:'Pear',game_mode:'" + (uuid.equals(B) ? "ironman" : "normal")
                        + "',members:{'" + uuid + "':{accessory_bag_storage:{highest_magical_power:600},leveling:{experience:"
                        + (uuid.equals(A) ? 5000 : 20000) + "}}}}]}");
            }
            if (path.startsWith("guild")) {
                guildCalls++;
                JsonObject result = json("{success:true}");
                result.add("guild", path.contains(A) ? new JsonObject() : JsonNull.INSTANCE);
                return result;
            }
            throw new AssertionError("Unexpected authenticated request: " + path);
        }
    }

    private static JsonObject json(String value) { return JsonParser.parseString(value).getAsJsonObject(); }
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
}
