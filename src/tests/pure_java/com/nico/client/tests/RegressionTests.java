package com.nico.client.tests;

import com.nico.client.dailies.DailyDungeonTimer;
import com.nico.client.dailies.DailyAutoCompletion;
import com.nico.client.dailies.DailyPlannerState;
import com.nico.client.history.BlockBreakConfirmations;
import com.nico.client.minions.MinionOutputEstimator;
import com.nico.client.minions.MinionPricing;
import com.nico.client.minions.MinionUpgradeEstimator;
import com.nico.client.minions.base.*;
import com.nico.client.party.PartySafetyTracker;
import com.nico.client.utils.BazaarService;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;

/** Dependency-free regression tests for logic that can run outside Minecraft. */
public final class RegressionTests {
    private static int checks;
    private static final long T0 = 1_850_000_000_000L;
    private static final long WINDOW = 15_000L;
    private static final long GUI_TEST_WINDOW = 11L * 60_000L;

    public static void main(String[] args) throws Exception {
        testPartySafety();
        testDailyPlanner();
        testDailyAutoCompletion();
        testDailyTimer();
        testBlockBreakConfirmations();
        testMinionPricing();
        testMinionModelAndRoi();
        testMinionModifiers();
        System.out.println("PASS: " + checks + " assertions across 8 suites");
    }

    private static void testPartySafety() {
        String[] finders = {
                "Party Finder > Player_123 joined the dungeon group!",
                "Dungeon Finder > [MVP+] Player_123 joined the group!",
                "Kuudra Finder > [VIP] Player_123 has joined the kuudra group!",
                "Party Finder > Player_123 joined the party.",
                "Party Finder > [MVP++] Player_123 joined the dungeon group! (2/5)"
        };
        String[] requests = { "!pt", "!ptme", "!PT", "!pt extra" };
        String[] transfers = {"p transfer Player_123", "party transfer player_123",
                "/party transfer Player_123", " /p transfer PLAYER_123 "};
        for (String joined : finders) {
            for (String request : requests) {
                PartySafetyTracker tracker = new PartySafetyTracker();
                tracker.onChat(joined, T0, WINDOW);
                tracker.onChat("Party > [MVP+] Player_123: " + request, T0 + 1_000, WINDOW);
                for (String command : transfers) {
                    yes(tracker.transferToBlock(command, false, T0 + 2_000, WINDOW).isPresent(),
                            "finder join, trigger and automatic transfer are blocked: " + joined);
                    no(tracker.transferToBlock(command, true, T0 + 2_000, WINDOW).isPresent(),
                            "manually typed transfer must pass");
                }
            }
        }
        PartySafetyTracker t = new PartySafetyTracker();
        no(t.transferToBlock("p transfer Alice", false, T0, WINDOW).isPresent(), "no join");
        t.onChat("Alice joined the party!", T0, WINDOW);
        t.onChat("Party > Alice: !pt", T0 + 100, WINDOW);
        no(t.transferToBlock("p transfer Alice", false, T0 + 200, WINDOW).isPresent(), "ordinary join is safe");
        t.onChat("Party Finder > [MVP++] Alice joined the dungeon group!", T0 + 500, WINDOW);
        no(t.transferToBlock("p transfer Alice", false, T0 + 550, WINDOW).isPresent(), "join alone is insufficient");
        t.onChat("Party > Bob: !pt", T0 + 600, WINDOW);
        no(t.transferToBlock("p transfer Alice", false, T0 + 700, WINDOW).isPresent(), "other player message irrelevant");
        t.onChat("Guild > Alice: !pt", T0 + 600, WINDOW);
        no(t.transferToBlock("p transfer Alice", false, T0 + 700, WINDOW).isPresent(), "guild chat irrelevant");
        t.onChat("Party > [VIP] Alice: !pt", T0 + 800, WINDOW);
        yes(t.hasRecentJoin("ALICE", T0 + 900, WINDOW), "case-insensitive join cache");
        yes(t.transferToBlock("p transfer Alice", false, T0 + 900, WINDOW).isPresent(), "valid trigger");
        no(t.transferToBlock("p transfer Bob", false, T0 + 900, WINDOW).isPresent(), "not blocked for unrelated target");
        no(t.transferToBlock("p invite Alice", false, T0 + 900, WINDOW).isPresent(), "not a transfer");
        no(t.transferToBlock("p transfer Alice not-expected", false, T0 + 900, WINDOW).isPresent(), "no suffix injection");
        t.onChat("[VIP] Alice left the party.", T0 + 1_000, WINDOW);
        no(t.transferToBlock("p transfer Alice", false, T0 + 1_001, WINDOW).isPresent(), "leave removes trigger");
        for (String reset : new String[] {
                "You have left the party.", "You have been kicked from the party!",
                "The party has been disbanded!", "You have joined Bob's party!",
                "You are not currently in a party.", "You have joined the party!"
        }) {
            PartySafetyTracker p = armed("Alice", T0);
            p.onChat(reset, T0 + 3_000, WINDOW);
            no(p.transferToBlock("p transfer Alice", false, T0 + 3_100, WINDOW).isPresent(),
                    "reset clears join cache: " + reset);
        }
        PartySafetyTracker old = armed("Alice", T0);
        no(old.transferToBlock("p transfer Alice", false, T0 + WINDOW + 1, WINDOW).isPresent(),
                "window expires even with fresh transfer");
        no(old.hasRecentJoin("Alice", T0 + WINDOW + 1, WINDOW), "expired key evicted");
        PartySafetyTracker clock = armed("Alice", T0);
        no(clock.transferToBlock("p transfer Alice", false, T0 - 1, WINDOW).isPresent(), "time rollback rejected");
        PartySafetyTracker fresh = armed("Alice", T0);
        fresh.onChat("Party Finder > Alice joined the dungeon group!", T0 + 1_000, WINDOW);
        no(fresh.transferToBlock("p transfer Alice", false, T0 + 1_100, WINDOW).isPresent(), "rejoin invalidates old request");
        fresh.onChat("Party > Alice: !pt", T0 + 1_200, WINDOW);
        yes(fresh.transferToBlock("p transfer Alice", false, T0 + 1_300, WINDOW).isPresent(), "fresh request after rejoin");
        fresh.clear();
        no(fresh.transferToBlock("p transfer Alice", false, T0 + 1_400, WINDOW).isPresent(), "manual clear");
    }

    private static PartySafetyTracker armed(String name, long now) {
        PartySafetyTracker tracker = new PartySafetyTracker();
        tracker.onChat("Party Finder > " + name + " joined the dungeon group!", now, WINDOW);
        tracker.onChat("Party > " + name + ": !ptme", now + 100, WINDOW);
        return tracker;
    }

    private static void testDailyPlanner() {
        DailyPlannerState state = new DailyPlannerState();
        Set<String> ids = new HashSet<>();
        for (DailyPlannerState.Task task : DailyPlannerState.tasks()) {
            yes(ids.add(task.id()), "task ids unique");
            yes(task.goal() > 0, "positive task goal");
            yes(!task.name().isBlank(), "nonempty task name");
            yes(!task.note().isBlank(), "explanation present");
            eq(DailyPlannerState.task(task.id()), task, "lookup by id");
        }
        eq(DailyPlannerState.task("dungeons").goal(), 1800, "30 minutes measured in seconds");
        eq(DailyPlannerState.task("dungeons").cycle(), DailyPlannerState.Cycle.UTC_DAY, "dungeon reset UTC");
        yes(DailyPlannerState.task("dungeons").autoTrack(), "dungeon time auto-tracked");
        eq(DailyPlannerState.task("matriarch").cycle(), DailyPlannerState.Cycle.UTC_DAY, "Matriarch reset UTC");
        eq(DailyPlannerState.task("experiments").cycle(), DailyPlannerState.Cycle.AFTER_24_HOURS,
                "normal Experimentation Table charge renews 24 hours after use");
        eq(DailyPlannerState.task("extra_experiments").cycle(), DailyPlannerState.Cycle.UTC_DAY,
                "purchased additional experiments reset UTC");
        eq(DailyPlannerState.task("commissions").cycle(), DailyPlannerState.Cycle.EASTERN_DAY, "commissions reset ET");
        eq(DailyPlannerState.task("factions").goal(), 5, "five faction quests");
        eq(DailyPlannerState.task("kuudra").goal(), 5, "five Kuudra tiers");
        eq(DailyPlannerState.task("minibosses").goal(), 5, "five reputation bosses");
        eq(DailyPlannerState.task("commissions").goal(), 4, "four bonus commissions");
        yes(state.progress("dungeons", T0).selected(), "dungeon default enabled");
        no(state.progress("puzzler", T0).selected(), "optional task hidden");
        state.setSelected("puzzler", true, T0);
        yes(state.progress("puzzler", T0).selected(), "optional task enabled");
        state.adjust("commissions", 200, false, T0);
        eq(state.progress("commissions", T0).count(), 4, "manual progress capped");
        state.adjust("commissions", -999, false, T0);
        eq(state.progress("commissions", T0).count(), 0, "manual progress floored");
        state.adjust("commissions", 2, true, T0);
        eq(state.progress("commissions", T0).count(), 2, "verified commission auto-tracking enabled");
        state.adjust("dungeons", 500, true, T0);
        eq(state.progress("dungeons", T0).count(), 500, "automatic seconds applied");
        state.adjust("dungeons", 1500, true, T0 + 100);
        eq(state.progress("dungeons", T0 + 100).count(), 1800, "dungeon cap 30 minutes");
        yes(state.progress("dungeons", T0 + 100).lastUpdateAutomatic(), "tracks automatic provenance");
        state.adjust("dungeons", -60, false, T0 + 200);
        eq(state.progress("dungeons", T0 + 200).count(), 1740, "manual correction works");
        no(state.progress("dungeons", T0 + 200).lastUpdateAutomatic(), "manual provenance");
        Map<String, DailyPlannerState.Progress> export = state.exportProgress();
        Set<String> removedTasks = Set.of("daily_grind", "daily_powder", "gems", "wishes", "starlyn", "minions");
        for (String id : removedTasks) {
            export.put(id, new DailyPlannerState.Progress(true, 1, "2026-11-11", 0L, false));
        }
        DailyPlannerState imported = new DailyPlannerState();
        imported.importProgress(export, T0 + 300);
        eq(imported.progress("dungeons", T0 + 300).count(), 1740, "progress round-trips");
        yes(imported.progress("puzzler", T0 + 300).selected(), "selection round-trips");
        for (String id : removedTasks) {
            no(ids.contains(id), "removed task is absent from the planner: " + id);
            no(imported.exportProgress().containsKey(id), "old saves ignore removed task: " + id);
        }
        imported.importProgress(Map.of("dungeons", new DailyPlannerState.Progress(true, 999999, "", -123L, false)), T0);
        eq(imported.progress("dungeons", T0).count(), 0, "old/invalid day is cleared on import");
        state.importProgress(null, T0);
        eq(state.progress("dungeons", T0).count(), 0, "null import is safe");
        long justBeforeUtc = Instant.parse("2026-11-11T23:59:58Z").toEpochMilli();
        state.adjust("dungeons", 1300, true, justBeforeUtc);
        eq(state.progress("dungeons", justBeforeUtc).count(), 1300, "progress before UTC rollover");
        eq(state.nextResetMillis("dungeons", justBeforeUtc), justBeforeUtc + 2000,
                "next UTC reset at midnight");
        eq(state.progress("dungeons", justBeforeUtc + 2000).count(), 0, "progress resets at UTC midnight");
        long nyPre = Instant.parse("2026-11-12T04:59:59Z").toEpochMilli();
        state.adjust("commissions", 1, false, nyPre);
        eq(state.progress("commissions", nyPre).count(), 1, "ET day before midnight");
        eq(state.nextResetMillis("commissions", nyPre), nyPre + 1000, "ET midnight reset");
        eq(state.progress("commissions", nyPre + 1000).count(), 0, "ET day rollover");
        long daylight = Instant.parse("2026-07-01T03:59:59Z").toEpochMilli();
        eq(state.nextResetMillis("factions", daylight), daylight + 1000, "summer EDT midnight is 04 UTC");
        long winter = Instant.parse("2026-01-01T04:59:59Z").toEpochMilli();
        eq(state.nextResetMillis("factions", winter), winter + 1000, "winter EST midnight is 05 UTC");
        long dstSpring = Instant.parse("2026-03-08T04:59:59Z").toEpochMilli();
        eq(state.nextResetMillis("factions", dstSpring), dstSpring + 1000, "spring DST reset day start");
        long dstFall = Instant.parse("2026-11-01T03:59:59Z").toEpochMilli();
        // Until the fall-back transition finishes, the next local midnight is 05 UTC.
        eq(state.nextResetMillis("factions", dstFall), Instant.parse("2026-11-01T04:00:00Z").toEpochMilli(),
                "EDT midnight before fall-back");
        DailyPlannerState roll = new DailyPlannerState();
        roll.adjust("puzzler", 1, false, T0);
        eq(roll.progress("puzzler", T0 + 86399999).count(), 1, "rolling cooldown persists");
        eq(roll.progress("puzzler", T0 + 86400000).count(), 0, "rolling cooldown expires at 24h");
        eq(roll.nextResetMillis("puzzler", T0 + 86400000), -1L, "cooldown available after expiry");
        roll.adjust("experiments", 1, false, T0);
        eq(roll.progress("experiments", T0 + 86_399_999L).count(), 1,
                "normal experiments still on cooldown before 24 hours");
        eq(roll.progress("experiments", T0 + 86_400_000L).count(), 0,
                "normal experiment charge ready after 24 hours");
        roll.importProgress(Map.of("experiments", new DailyPlannerState.Progress(true, 1, "rolling", 0L, false)), T0);
        eq(roll.progress("experiments", T0).count(), 0,
                "invalid rolling cooldown state does not lock task complete forever");
        eq(DailyPlannerState.countdown(-1), "after completion", "unknown cooldown label");
        eq(DailyPlannerState.countdown(3_661_000L), "1h 01m", "countdown display");
        eq(DailyPlannerState.countdown(0), "0h 00m", "zero countdown");
        bad(() -> DailyPlannerState.task("nonexistent"), "unknown task rejected");
    }

    private static void testDailyAutoCompletion() {
        DailyAutoCompletion detector = new DailyAutoCompletion();
        var CHAT = DailyAutoCompletion.Source.CHAT;
        var TITLE = DailyAutoCompletion.Source.TITLE;
        var SUBTITLE = DailyAutoCompletion.Source.SUBTITLE;
        var BAR = DailyAutoCompletion.Source.ACTION_BAR;
        long now = T0;

        for (String actual : new String[] {
                "COMMISSION COMPLETE!", "Commission Completed!", "You completed a commission!",
                "§a§lCOMMISSION COMPLETE!", "COMMISSION\u00a0COMPLETE!", "commission complete!",
                "CLIFFSIDE VEINS TITANIUM Commission Complete! Visit the King to claim your rewards!",
                "Mithril Miner Commission Complete! Visit the King to claim your rewards!"
        }) {
            detector.reset();
            var found = detector.onText(CHAT, actual, true, "DWARVEN_MINES", now);
            eq(found.size(), 1, "commission accepted: " + actual);
            eq(found.getFirst().taskId(), "commissions", "commission id");
            eq(found.getFirst().amount(), 1, "one completion per commission signal");
        }
        for (String irrelevant : new String[] {
                "COMMISSION COMPLETES AT 100%", "Commission Complete (0/4)", "Commissions completed: 2",
                "Guild > TestPlayer: COMMISSION COMPLETE!", "Party > TestPlayer: Commission Complete!",
                "[NSM Dailies] COMISSION COMPLETE!", "Commission almost complete!",
                "COMMISSION COMPLETE! Nice job, Tester!", "You finished a mining quest!",
                "Mithril Miner Commission Complete! Visit the King to claim your rewards?",
                "Mithril Miner Commission Complete! Your rewards were claimed!"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, irrelevant, true, "DWARVEN_MINES", now).size(), 0,
                    "no commission false positive: " + irrelevant);
        }
        detector.reset();
        eq(detector.onText(TITLE, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now).size(), 1,
                "title alone credits commission");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 100).size(), 0,
                "chat echo of title deduplicated");
        eq(detector.onText(TITLE, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 150).size(), 0,
                "rapid title repeat deduplicated");
        eq(detector.onText(TITLE, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 400).size(), 0,
                "repeated identical titles cannot inflate progress");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 500).size(), 0,
                "chat echo of commission deduplicated");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 4000).size(), 1,
                "second cross-channel commission after grace period counts");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now + 4100).size(), 0,
                "replayed identical same-channel commission ignored");
        detector.reset();
        eq(detector.onText(CHAT, "MITHRIL MINER Commission Complete! Visit the King to claim your rewards!",
                true, "DWARVEN_MINES", now).size(), 1, "first named commission counts");
        eq(detector.onText(CHAT, "TITANIUM MINER Commission Complete! Visit the King to claim your rewards!",
                true, "DWARVEN_MINES", now + 500).size(), 1, "different named commission can count immediately");
        eq(detector.onText(CHAT, "TITANIUM MINER Commission Complete! Visit the King to claim your rewards!",
                true, "DWARVEN_MINES", now + 1200).size(), 0, "same named completion replay ignored");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", false, "DWARVEN_MINES", now + 5000).size(), 0,
                "server signal outside SkyBlock ignored");
        eq(detector.onText(CHAT, null, true, "DWARVEN_MINES", now).size(), 0, "null text ignored");
        eq(detector.onText(null, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now).size(), 0,
                "null source ignored");
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", -1).size(), 0,
                "invalid time ignored");
        detector.reset();
        eq(detector.onText(CHAT, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now).size(), 1,
                "reset clears dedup state");
        eq(detector.onText(TITLE, "COMMISSION COMPLETE!", true, "DWARVEN_MINES", now - 1).size(), 1,
                "clock rollback cannot suppress a legitimate signal");

        // Exact messages checked against Hypixel Wiki NPC/Matriarch Game Messages.
        for (String positive : new String[] {
                "Find a way to reach the top of the stomach!",
                "§6Find a way to reach the top of the stomach!"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, positive, true, "CRIMSON_ISLE", now).getFirst().taskId(),
                    "matriarch", "full Matriarch escape prompt credits completion");
        }
        detector.reset();
        eq(detector.onText(CHAT, "You collected a Heavy Pearl!", true, "CRIMSON_ISLE", now).size(), 0,
                "one Matriarch pearl is not full daily");
        eq(detector.onText(CHAT, "Your Matriarch Cubs attribute has granted you 1 additional Heavy Pearl!",
                true, "CRIMSON_ISLE", now).size(), 0, "attribute extra pearl not completion");
        eq(detector.onText(CHAT, "You were digested by The Matriarch.", true,
                "CRIMSON_ISLE", now).size(), 0, "dying in Matriarch not completion");
        eq(detector.onText(TITLE, "ESCAPE!", true, "DUNGEON", now).size(), 0,
                "unrelated escape title not Matriarch");
        eq(detector.onText(TITLE, "ESCAPE!", true, "CRIMSON_ISLE", now).size(), 1,
                "Matriarch escape title credits completion");
        eq(detector.onText(SUBTITLE, "Find a way to get to the top!", true,
                "CRIMSON_ISLE", now + 1).size(), 0, "escape subtitle deduplicated");

        detector.reset();
        for (String positive : new String[] {
                "[NPC] Fetchur: thanks thats probably what i needed",
                "§e[NPC] Fetchur: thanks thats probably what i needed",
                "[NPC] Fetchur: thanks that's probably what i needed!"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, positive, true, "DWARVEN_MINES", now).getFirst().taskId(),
                    "fetchur", "Fetchur accepts hand-in");
        }
        for (String negative : new String[] {
                "[NPC] Fetchur: um yea youre close", "[NPC] Fetchur: wrong amount??",
                "[NPC] Fetchur: take some gifts!", "[NPC] Fetchur: come back another time, maybe tmrw",
                "[NPC] Fetchur: you didnt find my things yet?"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, negative, true, "DWARVEN_MINES", now).size(), 0,
                    "Fetchur unsuccessful/already completed not counted: " + negative);
        }

        detector.reset();
        for (String positive : new String[] {
                "Puzzler gave you 2,500 Mithril Powder for solving the puzzle!",
                "Puzzler gave you 5,000 Mithril Powder for solving the puzzle!",
                "§6Puzzler gave you 2,500 Mithril Powder for solving the puzzle!"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, positive, true, "DWARVEN_MINES", now).getFirst().taskId(),
                    "puzzler", "Puzzler real powder reward");
        }
        for (String negative : new String[] {
                "[NPC] Puzzler: Wrong block try again", "[NPC] Puzzler: Come back tomorrow",
                "You got 2,500 Mithril Powder", "Puzzler gave you 2,500 Mithril Powder",
                "Puzzler gave you 2,500 powder for solving the puzzle!"
        }) {
            detector.reset();
            eq(detector.onText(CHAT, negative, true, "DWARVEN_MINES", now).size(), 0,
                    "Puzzler unrelated signal rejected: " + negative);
        }

        detector.reset();
        eq(detector.onText(CHAT, "You completed your miniboss quest! Visit the Town Board to claim the rewards.",
                        true, "CRIMSON_ISLE", now).size(), 0,
                "do not mistake repeatable miniboss quest ready text for claimed rewards");
        eq(detector.onText(TITLE, "QUEST COMPLETE!", true, "CRIMSON_ISLE", now).size(), 0,
                "a quest complete title without claimed rewards is insufficient");
        eq(detector.onText(CHAT, "Quest reward claimed!", true, "CRIMSON_ISLE", now).size(), 0,
                "generic claim without board context is not a faction claim");
        eq(detector.onTownBoard("Town Board", List.of(), now).size(), 0,
                "opening town board is not completing tasks");
        eq(detector.onTownBoard("Fetch", List.of("Click to claim your rewards!"), now + 1).size(), 0,
                "unclaimed faction rewards do not count");
        var factionClaim = detector.onTownBoard("Fetch", List.of("§a§lCOMPLETE"), now + 2).getFirst();
        var factionState = new DailyPlannerState();
        yes(factionState.apply(factionClaim, now + 2), "finished faction menu credits a claim");
        no(factionState.apply(factionClaim, now + 3), "reopening the same quest does not count again");
        yes(factionState.apply(detector.onTownBoard("Dojo", List.of("COMPLETE"), now + 4).getFirst(), now + 4),
                "a different completed faction quest counts");

        detector.reset();
        eq(detector.onGui("Experimentation Table", List.of("Superpairs"), true, now).size(), 0,
                "opening experimentation table is not completing experiment");
        eq(detector.onGui("Superpairs", List.of("Open Pair", "Open Pair"), true, now + 10).size(), 0,
                "open Superpairs board not completed");
        eq(detector.onGui("Superpairs", List.of("Experiment Over"), true, now + 20).size(), 1,
                "finished Superpairs board detected");
        eq(detector.onGui("Superpairs", List.of("Experiment Over"), true, now + 30).size(), 0,
                "same result gui not counted twice");
        eq(detector.onGui("Superpairs Rewards", List.of("Grand Experience Bottle"), true, now + 40).size(), 0,
                "later result screen is same experiment");
        eq(detector.onGui("Experimentation Table", List.of("Chronomatron"), true, now + 50).size(), 0,
                "leaving reward screen resets signal guard");
        eq(detector.onGui("Superpairs Rewards", List.of("Enchanted Book"), true, now + 60).size(), 1,
                "second separate result screen is recognized");
        eq(detector.onGui("Experimentation Table", List.of(), true, now + GUI_TEST_WINDOW).size(), 0,
                "GUI transition after a long session resets experiment timer");
        eq(detector.onGui("Superpairs Rewards", List.of(), true, now + GUI_TEST_WINDOW + 100).size(), 1,
                "experiment results can be recognized again after 10+ minutes");
        eq(detector.onGui("Superpairs", List.of("Experiment Over"), false, now + 70).size(), 0,
                "non SkyBlock GUI ignored");
        eq(detector.onGui("Superpairs", List.of("Experiment Over"), true, -1).size(), 0,
                "negative timestamp GUI ignored");
        detector.reset();
        eq(detector.onGui("Superpairs", List.of("Experiment Over"), true, now).size(), 1,
                "finished game result item enough without seeing earlier screens");
        eq(detector.onGui("Superpairs", List.of("Click to Start"), true, now + 1).size(), 0,
                "starting a new game not result");
        eq(detector.onGui("", List.of(), true, now + 2).size(), 0,
                "closing GUI not completion");
        detector.reset();
        eq(detector.onGui("Experiment Over", List.of(), true, now).size(), 0,
                "generic results do not identify the experiment type");
        detector.onGui("Superpairs (Metaphysical)", List.of(), true, now + 1);
        detector.onGui("", List.of(), true, now + 2);
        eq(detector.onGui("Experiment Over", List.of(), true, now + 3).getFirst().taskId(), "experiments",
                "generic results after a Superpairs board count across the menu transition");
        eq(detector.onText(CHAT, "You claimed the Superpairs rewards! (Claim)", true, "PRIVATE_ISLAND", now)
                .getFirst().taskId(), "experiments", "official claim chat works without observing the menu");

        detector.reset();
        yes(DailyAutoCompletion.isKuudraClear(CHAT, "  §6§lKUUDRA DOWN!"), "Kuudra clear chat matched");
        no(DailyAutoCompletion.isKuudraClear(TITLE, "VICTORY!"), "generic victory title ignored");
        no(DailyAutoCompletion.isKuudraClear(BAR, "KUUDRA DOWN!"), "Kuudra clear requires game chat");
        eq(DailyAutoCompletion.onKuudraClear(List.of("⏣ Kuudra's Hollow")).size(), 0, "tierless clear ignored");
        var hot = DailyAutoCompletion.onKuudraClear(List.of("  ⏣ Kuudra's Hollow (T2)")).getFirst();
        var burning = DailyAutoCompletion.onKuudraClear(List.of("Kuudra's Hollow (T3)")).getFirst();
        var reputation = new DailyPlannerState();
        yes(reputation.apply(hot, now), "first tier counts");
        var afterReconnect = new DailyPlannerState();
        afterReconnect.importProgress(reputation.exportProgress(), now + 1);
        no(afterReconnect.apply(hot, now + 2), "same tier after reconnect stays deduplicated");
        yes(afterReconnect.apply(burning, now + 3), "a different tier counts");
        eq(afterReconnect.progress("kuudra", now + 4).count(), 2, "two unique tiers completed");
        yes(afterReconnect.apply(hot, now + 86_400_000), "same tier is available on the following day");
        eq(afterReconnect.progress("kuudra", now + 86_400_001).count(), 1, "tier evidence rolls over with its day");
        eq(detector.onText(CHAT, "§6§lBLADESOUL DOWN!", true, "CRIMSON_ISLE", now).getFirst().taskId(),
                "minibosses", "dedicated miniboss reward chat counts");
        eq(detector.onText(CHAT, "BLADESOUL DOWN!", true, "HUB", now).size(), 0, "miniboss requires Crimson Isle");

        detector.reset();
        var paid = detector.onText(CHAT, "☕ You bought a bonus charge for the Experimentation Table! (2/3)",
                        true, "PRIVATE_ISLAND", now).getFirst();
        eq(paid.taskId(), "extra_experiments", "explicit paid charge credited");
        var purchases = new DailyPlannerState();
        yes(purchases.apply(paid, now), "purchase notice reconciles missed charges");
        no(purchases.apply(paid, now + 10), "duplicate purchase notification does not count again");
        eq(purchases.progress("extra_experiments", now + 11).count(), 2, "server reports two paid charges");
        eq(detector.onText(CHAT, "You can reset your Experimentation Table for 150 Bits!",
                true, "PRIVATE_ISLAND", now + 5).size(), 0, "possible reset not purchased");

        eq(detector.onText(CHAT, "+5 rewards gained! (hover)", true, "GALATEA", now).size(), 0,
                "a reward line outside a Tree Gift summary is ignored");
        var gift = detector.onText(CHAT, "§9§lTREE GIFT\n  +5 rewards gained! (hover)", true, "GALATEA", now,
                "§2Forest Essence x4\n§2Basic Safari Ticket§8 x1");
        eq(gift.stream().map(DailyAutoCompletion.Evidence::taskId).toList(), List.of("gifts", "free_trial"),
                "one confirmed gift with the Free Trial ticket is counted for both tasks");
        eq(detector.onText(CHAT, "+5 rewards gained! (hover)", true, "GALATEA", now + 1).size(), 0,
                "a gift summary is consumed once");
        eq(detector.onText(CHAT, "Vincent accepts your rose and is delighted to visit your Garden soon.",
                true, "HUB", now).getFirst().taskId(), "roses", "accepted rose is recorded");
        eq(detector.onText(CHAT, "Sorry, but this person is not eligible for a rose.", true, "HUB", now).size(), 0,
                "rejected rose does not count");

        for (var task : DailyPlannerState.tasks()) {
            yes(task.autoTrack(), "auto evidence configured for: " + task.id());
        }
        eq(DailyAutoCompletion.normalize(" §cHi\u00a0  THERE §a "), "hi there",
                "normalization removes formatting and nonbreaking spaces");
        eq(DailyAutoCompletion.normalize(null), "", "null safe normalization");
        eq(DailyAutoCompletion.normalize("Don't and don’t"), "don't and don't",
                "smart apostrophe normalization");

        // Evidence -> state integration and persistence-friendly cycle bounds.
        DailyPlannerState state = new DailyPlannerState();
        detector.reset();
        for (int i = 0; i < 7; i++) {
            for (var signal : detector.onText(CHAT, "COMMISSION COMPLETE!", true,
                    "DWARVEN_MINES", now + i * 10_000L)) {
                state.adjust(signal.taskId(), signal.amount(), true, now + i * 10_000L);
            }
        }
        eq(state.progress("commissions", now + 70_000L).count(), 4, "commissions cap at four");
        for (var signal : detector.onText(CHAT, "Find a way to reach the top of the stomach!",
                true, "CRIMSON_ISLE", now)) state.adjust(signal.taskId(), signal.amount(), true, now);
        eq(state.progress("matriarch", now).count(), 1, "Matriarch marked once for day");
        var snapshot = state.exportProgress();
        DailyPlannerState restored = new DailyPlannerState();
        restored.importProgress(snapshot, now + 100_000L);
        eq(restored.progress("commissions", now + 100_000L).count(), 4, "auto commission progress persisted");
        eq(restored.progress("matriarch", now + 100_000L).count(), 1, "auto Matriarch progress persisted");
    }

    private static void testDailyTimer() {
        DailyDungeonTimer timer = new DailyDungeonTimer();
        eq(timer.sample(10_000, false), 0, "not in dungeon no credit");
        eq(timer.sample(10_000, true), 0, "first sample baseline");
        eq(timer.sample(10_500, true), 0, "subsecond not credited yet");
        eq(timer.sample(11_000, true), 1, "one observed second");
        eq(timer.sample(13_100, true), 2, "multiple observed seconds");
        eq(timer.sample(13_999, true), 0, "fractional remainder carried");
        eq(timer.sample(14_000, true), 1, "fractional remainder completes second");
        eq(timer.sample(14_010, false), 0, "leaving dungeon resets clock");
        eq(timer.sample(114_010, true), 0, "no offline time credited");
        eq(timer.sample(115_010, true), 1, "resume from baseline");
        eq(timer.sample(130_010, true), 0, "long stalled tick skipped");
        eq(timer.sample(131_010, true), 1, "clock resumes after stalled tick");
        eq(timer.sample(130_900, true), 0, "backward clock not credited");
        eq(timer.sample(131_900, true), 1, "clock resume after rollback");
        timer.reset();
        eq(timer.sample(500_000, true), 0, "explicit reset clears carried time");
        eq(timer.sample(-1, true), 0, "negative timestamp ignored");
        eq(timer.sample(600_000, true), 0, "baseline after invalid timestamp");
        eq(timer.sample(601_000, true), 1, "proper post-invalid second");
        DailyPlannerState daily = new DailyPlannerState();
        DailyDungeonTimer measured = new DailyDungeonTimer();
        long start = Instant.parse("2026-11-11T12:00:00Z").toEpochMilli();
        measured.sample(start, true);
        for (int seconds = 1; seconds <= 1900; seconds++) {
            int delta = measured.sample(start + seconds * 1000L, true);
            daily.adjust("dungeons", delta, true, start + seconds * 1000L);
        }
        eq(daily.progress("dungeons", start + 1900_000L).count(), 1800, "observed time caps at 30 minutes");
    }

    private static void testBlockBreakConfirmations() {
        BlockBreakConfirmations blocks = new BlockBreakConfirmations();
        no(blocks.confirmed("1,2,3", "air", null, T0), "server change without attempt ignored");
        blocks.attempt("1,2,3", "oak_log", null, T0);
        no(blocks.confirmed("1,2,3", "oak_log", null, T0 + 500), "same block not a break");
        no(blocks.confirmed("1,2,4", "air", null, T0 + 500), "other position not counted");
        yes(blocks.confirmed("1,2,3", "air", null, T0 + 600), "authoritative destruction confirmed");
        no(blocks.confirmed("1,2,3", "air", null, T0 + 700), "same break cannot count twice");
        blocks.attempt("2,3,4", "wheat", 7, T0);
        yes(blocks.confirmed("2,3,4", "wheat", 0, T0 + 200), "crop age decreases after harvest");
        blocks.attempt("2,3,4", "wheat", 0, T0);
        no(blocks.confirmed("2,3,4", "wheat", 7, T0 + 200), "growth does not count as harvest");
        blocks.attempt("3,4,5", "stone", null, T0);
        no(blocks.confirmed("3,4,5", "air", null, T0 + 3_501), "expired attempt does not count");
        blocks.attempt("3,4,6", "stone", null, T0 + 500);
        no(blocks.confirmed("3,4,6", "air", null, T0), "time rollback rejected");
        blocks.attempt(null, "wheat", 5, T0);
        blocks.attempt("4,5,6", null, null, T0);
        blocks.attempt("4,5,7", "air", null, T0);
        no(blocks.confirmed("4,5,7", "stone", null, T0 + 10), "air candidates ignored");
        blocks.attempt("5,5,5", "carrots", 7, T0);
        no(blocks.confirmed("5,5,5", "carrots", null, T0 + 10), "no age data cannot prove crop harvest");
        yes(blocks.confirmed("5,5,5", "carrots", 0, T0 + 20), "later correct server update confirms");
        blocks.attempt("6,6,6", "melon", null, T0);
        blocks.clear();
        no(blocks.confirmed("6,6,6", "air", null, T0 + 1), "disconnect clears pending breaks");
        for (int i = 0; i <= 1024; i++) blocks.attempt("8,9," + i, "log", null, T0);
        no(blocks.confirmed("8,9,0", "air", null, T0 + 1), "bounded cache drops stale batch");
    }

    private static void testMinionPricing() {
        eq(MinionPricing.outputMode(0), BazaarService.PriceMode.INSTANT_SELL, "default sells into buy orders");
        eq(MinionPricing.outputMode(1), BazaarService.PriceMode.INSTANT_BUY, "optimistic displayed market benchmark");
        eq(MinionPricing.outputMode(200), BazaarService.PriceMode.INSTANT_SELL, "invalid config price mode falls back");
        eq(MinionPricing.ingredientMode(), BazaarService.PriceMode.INSTANT_BUY, "purchase materials from sell offers");
        near(MinionPricing.taxRate(0), .0125, 1e-9, "default bazaar tax");
        near(MinionPricing.taxRate(1), .01125, 1e-9, "Bazaar Flipper I tax");
        near(MinionPricing.taxRate(2), .010, 1e-9, "Bazaar Flipper II tax");
        near(MinionPricing.taxRate(3), 0, 1e-9, "ignore tax setting");
        near(MinionPricing.taxRate(-1), .0125, 1e-9, "invalid tax mode safe default");
    }

    private static MinionDefinition wheatDefinition(double tierTwoSpeed) {
        return MinionDefinition.of("WHEAT", 2, Map.of(1, 10.0D, 2, tierTwoSpeed),
                MinionOutputDrop.base("WHEAT", 1));
    }

    private static void testMinionModelAndRoi() throws IOException {
        BazaarService prices = new BazaarService().price("WHEAT", 3, 8).price("DIAMOND", 10, 20);
        MinionOutputEstimator estimator = new MinionOutputEstimator();
        MinionDefinition def = wheatDefinition(8.0);
        MinionSetup setup = new MinionSetup(def, 1);
        MinionEstimate base = estimator.estimate(setup, prices);
        near(base.cyclesPerDay(), 4320, 1e-9, "two actions per harvest");
        near(base.itemsPerDay().get("WHEAT"), 4320, 1e-9, "items/day");
        near(base.coinsPerDay(), 4320 * 3 * .9875, 1e-6, "instant sell minus tax");
        near(estimator.estimate(setup.setPriceMode(BazaarService.PriceMode.INSTANT_BUY), prices).coinsPerDay(),
                4320 * 8 * .9875, 1e-6, "optimistic alternative price mode");
        near(estimator.estimate(setup.setSaleTaxRate(0), prices).coinsPerDay(), 4320 * 8, 1e-6,
                "tax switch affects value");
        setup = new MinionSetup(def, 1)
                .addModifier(MinionModifier.speed("Fuel", 25))
                .addModifier(MinionModifier.speed("Flycatcher", 20));
        MinionEstimate faster = estimator.estimate(setup, prices);
        near(faster.cyclesPerDay(), 4320 * 1.45, 1e-7, "speed bonuses add, not multiply");
        setup.addModifier(MinionModifier.outputMultiplier("Catalyst", 3));
        MinionEstimate catalyst = estimator.estimate(setup, prices);
        near(catalyst.itemsPerDay().get("WHEAT"), 4320 * 1.45 * 3, 1e-7, "catalyst multiplies output");
        setup.addModifier(MinionModifier.extraDrop("Spread", MinionOutputDrop.extra("DIAMOND", .1)));
        MinionEstimate diamonds = estimator.estimate(setup, prices);
        near(diamonds.itemsPerDay().get("DIAMOND"), 4320 * 1.45 * .1, 1e-7,
                "diamond spreading unaffected by catalyst multiplier");
        no(diamonds.missingBazaarPrices().contains("DIAMOND"), "found extra drop value");
        prices.missing("DIAMOND");
        MinionEstimate partial = estimator.estimate(setup, prices);
        yes(partial.missingBazaarPrices().contains("DIAMOND"), "missing price explicitly reported");
        no(partial.coinValueByProduct().containsKey("DIAMOND"), "missing drop excluded from partial gross");
        prices.price("DIAMOND", 10, 20);
        MinionUpgradeRecipe recipe = new MinionUpgradeRecipe(1, 2,
                List.of(new MinionUpgradeMaterial("WHEAT", "Wheat", 64)));
        MinionData data = new MinionData("WHEAT", "Wheat Minion", "FARMING", 2,
                true, "exact", def, Map.of(1, recipe));
        MinionUpgradeEstimator upgrades = new MinionUpgradeEstimator(estimator);
        MinionUpgradeEstimate u = upgrades.estimateNextUpgrade(data, new MinionSetup(def, 1), prices).orElseThrow();
        near(u.upgradeCost(), 512, 1e-8, "materials valued at instant-buy, not instant-sell");
        near(u.extraCoinsPerDay(), (5400 - 4320) * 3 * .9875, 1e-7, "next tier income delta");
        near(u.paybackDays(), 512 / ((5400 - 4320) * 3 * .9875), 1e-8, "upgrade ROI payback");
        yes(u.costComplete(), "all upgrade materials available");
        yes(u.outputComplete(), "all output prices available");
        yes(u.canPayBack(), "positive increase has ROI");
        no(upgrades.estimateNextUpgrade(data, new MinionSetup(def, 2), prices).isPresent(), "max tier no upgrade");
        no(upgrades.estimateNextUpgrade(new MinionData("WHEAT", "Wheat", "FARMING", 2,
                        true, "exact", def, Map.of()), new MinionSetup(def, 1), prices).isPresent(),
                "missing recipe returns no estimate");
        prices.missing("WHEAT");
        MinionUpgradeEstimate missing = upgrades.estimateNextUpgrade(data, new MinionSetup(def, 1), prices).orElseThrow();
        no(missing.costComplete(), "missing purchase price invalidates total cost");
        no(missing.outputComplete(), "missing production price invalidates ROI");
        no(missing.canPayBack(), "missing price never produces fake payback");
        yes(Double.isNaN(missing.upgradeCost()), "unknown total represented by NaN");
        prices.price("WHEAT", 3, 8);
        MinionDefinition slow = wheatDefinition(12);
        MinionData slower = new MinionData("WHEAT", "Wheat", "FARMING", 2,
                true, "exact", slow, Map.of(1, recipe));
        MinionUpgradeEstimate badInvestment = upgrades.estimateNextUpgrade(slower, new MinionSetup(slow, 1), prices).orElseThrow();
        no(badInvestment.canPayBack(), "upgrading into slower minion cannot pay back");
        near(badInvestment.extraCoinsPerDay(), (3600 - 4320) * 3 * .9875, 1e-7, "negative value gain reported");
        bad(() -> new MinionSetup(def, 0), "minion tier must be positive");
        bad(() -> new MinionSetup(def, 1).setSaleTaxRate(1), "tax cannot equal 100%");
        bad(() -> new MinionSetup(def, 1).setSaleTaxRate(-.01), "negative tax rejected");
        bad(() -> new MinionSetup(def, 1).setSaleTaxRate(Double.NaN), "NaN tax rejected");
    }

    private static void testMinionModifiers() {
        MinionDefinition spider = MinionDefinition.of("SPIDER", 2, Map.of(1, 20D), MinionOutputDrop.base("STRING", 1));
        MinionDefinition zombie = MinionDefinition.of("ZOMBIE", 2, Map.of(1, 20D), MinionOutputDrop.base("ROTTEN_FLESH", 1));
        MinionDefinition wheat = wheatDefinition(8D);
        near(MinionModifierFactory.fromItemName("Enchanted Charcoal", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 20, 1e-8, "enchanted charcoal +20%");
        near(MinionModifierFactory.fromItemName("Everburning Flame", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 35, 1e-8, "flame +35% noncombat");
        near(MinionModifierFactory.fromItemName("Everburning Flame", zombie, "COMBAT").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 40, 1e-8, "flame +40% combat");
        near(MinionModifierFactory.fromItemName("Everburning Flame", spider, "COMBAT").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 35, 1e-8, "spider minion flame exception");
        no(MinionModifierFactory.fromItemName("Everburning Flame", zombie).orElseThrow().isModeled(),
                "unknown minion category must not guess flame speed");
        no(MinionModifierFactory.fromItemName("Budget Hopper", wheat, "FARMING").orElseThrow().isModeled(),
                "budget hopper unsupported rather than bogus Bazaar revenue");
        yes(MinionModifierFactory.fromItemName("Budget Hopper", wheat, "FARMING").orElseThrow()
                .getNote().contains("50%"), "budget hopper uses 2026 NPC percentage");
        yes(MinionModifierFactory.fromItemName("Enchanted Hopper", wheat, "FARMING").orElseThrow()
                .getNote().contains("70%"), "enchanted hopper uses 2026 NPC percentage");
        near(MinionModifierFactory.fromItemName("Foul Flesh", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 90, 1e-8, "foul flesh speed");
        near(MinionModifierFactory.fromItemName("Catalyst", wheat, "FARMING").orElseThrow()
                .getModifier().getOutputMultiplier(), 3, 1e-8, "catalyst output boost");
        near(MinionModifierFactory.fromItemName("Hyper Catalyst", wheat, "FARMING").orElseThrow()
                .getModifier().getOutputMultiplier(), 4, 1e-8, "hyper catalyst output boost");
        near(MinionModifierFactory.fromItemName("Flycatcher", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 20, 1e-8, "flycatcher speed");
        near(MinionModifierFactory.fromItemName("Mithril Infusion", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 10, 1e-8, "mithril infusion speed");
        near(MinionModifierFactory.fromItemName("Free Will", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 10, 1e-8, "free will speed");
        near(MinionModifierFactory.fromItemName("Postcard", wheat, "FARMING").orElseThrow()
                .getModifier().getAdditiveSpeedPercent(), 5, 1e-8, "postcard speed");
        near(MinionModifierFactory.fromItemName("Diamond Spreading", wheat, "FARMING").orElseThrow()
                        .getModifier().getExtraDropsPerCycle().get(0).getAmountPerCycle(), .1, 1e-8,
                "diamond spreading expected 10% extra per harvested resource");
        no(MinionModifierFactory.fromItemName("Super Compactor 3000", wheat, "FARMING").orElseThrow().isModeled(),
                "compactor must be explicitly unmodeled");
        no(MinionModifierFactory.fromItemName("Solar Panel", wheat, "FARMING").orElseThrow().isModeled(),
                "conditional solar bonus not blindly applied");
        no(MinionModifierFactory.fromItemName("made-up fuel", wheat, "FARMING").isPresent(),
                "unknown item not treated as fuel");
    }

    private static void yes(boolean value, String msg) { checks++; if (!value) throw new AssertionError(msg); }
    private static void no(boolean value, String msg) { yes(!value, msg); }
    private static void eq(Object actual, Object expected, String msg) {
        checks++;
        if (!Objects.equals(actual, expected)) throw new AssertionError(msg + ": expected " + expected + " got " + actual);
    }
    private static void near(double actual, double expected, double epsilon, String msg) {
        checks++;
        if (!Double.isFinite(actual) || Math.abs(actual - expected) > epsilon)
            throw new AssertionError(msg + ": expected " + expected + " got " + actual);
    }
    private static void bad(Runnable body, String msg) {
        checks++;
        try { body.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(msg + ": expected IllegalArgumentException");
    }
}
