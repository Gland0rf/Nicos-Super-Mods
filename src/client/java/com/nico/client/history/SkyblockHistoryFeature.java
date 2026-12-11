package com.nico.client.history;

import com.nico.client.configuration.NsmConfig;
import com.nico.client.dungeon.DungeonTeammateScanner;
import com.nico.client.utils.LocationUtils;
import com.nico.client.utils.SkyblockItemResolver;
import com.nico.client.history.PlayerMemoryStore.PlayerMemory;
import com.nico.client.history.PlayerMemoryStore.PreviousEncounter;
import com.nico.client.history.WrappedStore.DayStats;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SkyblockHistoryFeature {
    private static final WrappedStore WRAPPED = new WrappedStore();
    private static final PlayerMemoryStore PLAYER_MEMORY = new PlayerMemoryStore();

    // Hypixel Skyblock epoch: Early Spring 1st, Year 1 at 2019-06-11 17:55 UTC
    // One Skyblock day is 20 real minutes and one year is 372 Skyblock days.
    private static final long SKYBLOCK_EPOCH_MILLIS = 1_560_275_700_000L;
    private static final long SKYBLOCK_DAY_MILLIS = 20L * 60_000L;
    private static final long SKYBLOCK_YEAR_MILLIS = 372L * SKYBLOCK_DAY_MILLIS;

    private static final Pattern USERNAME_AT_END = Pattern.compile("([A-Za-z0-9_]{1,16})$");
    private static final Pattern JOINED_EXISTING_PARTY = Pattern.compile(
                  "(?i)^you have joined\\s+(?:\\[[^]]+]\\s*)?([A-Za-z0-9_]{1,16})['’]s party!$"
    );
    private static final Pattern PARTY_CHAT_SENDER = Pattern.compile(
            "(?i)^party\\s*>\\s*(?:\\[[^]]+]\\s*)?([A-Za-z0-9_]{1,16})\\s*:"
    );
    private static final Pattern PARTY_MEMBER_LEFT = Pattern.compile(
            "(?i)^(?:\\[[^]]+]\\s*)?([A-Za-z0-9_]{1,16})\\s+(?:left the party\\.?|has left the party\\.?|has been removed from the party\\.?|was removed from your party.*|was kicked from the party.*|has been kicked from the party.*)$"
    );

    private static final Pattern PET_TAB = Pattern.compile("(?i)^(?:pet:\\s*)?\\[lvl [0-9,]+] (.+)$");
    private static final Pattern PET_EQUIP = Pattern.compile("(?i)^(?:you summoned your|autopet equipped your) (.+?)!(?: view rule(?: \\(\\d+\\))?)?$");
    private static final Pattern DEATH = Pattern.compile("(?i)^☠ (you|[a-z0-9_]{1,16}) (.+)$");


    private static final Set<String> CROP_BLOCKS = Set.of(
            "wheat", "carrots", "potatoes", "nether_wart", "cocoa", "cactus",
            "sugar_cane", "melon", "pumpkin", "brown_mushroom", "red_mushroom",
            "sunflower", "rose_bush"
    );

    private static final Set<String> MINING_AREAS = Set.of(
            "Gold Mine", "Deep Caverns", "Dwarven Mines", "Crystal Hollows", "Mineshaft"
    );

    private static boolean initialized;
    private static int tickCounter;
    private static int saveCounter;
    private static final WrappedPlaytime PLAYTIME = new WrappedPlaytime();
    private static final WrappedSlayer SLAYER = new WrappedSlayer();
    private static final WrappedFishing FISHING = new WrappedFishing();
    private static final Map<BlockPos, PendingHarvest> PENDING_HARVESTS = new HashMap<>();
    private record PendingHarvest(BlockState state, LocationUtils.Island area, long time) { }
    private static long lastActivitySecond = Long.MIN_VALUE;
    private static String currentPet = "";
    private static long lastPetMessage;
    private static ClientLevel observedLevel;
    private static String observedLobbyId;
    private static LocationUtils.Island previousArea = LocationUtils.Island.UNKNOWN;

    private static long dungeonStartMillis;
    private static String dungeonFloor = "";
    private static long dungeonElapsed;
    private static boolean dungeonFinished;
    private static final Set<String> dungeonTeammates = new LinkedHashSet<>();
    private static final Map<String, Integer> dungeonReunions = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private static final Set<String> currentPartyMembers = new HashSet<>();


    private static String currentKuudraTier = "";
    private static long kuudraElapsed;
    private static boolean kuudraResultSeen;
    private static long jacobContestEndedAt = -1;
    private static long currentMotes = -1L;

    private static final Set<String> runtimeEventInstances = new HashSet<>();

    private SkyblockHistoryFeature() { }

    public static synchronized void initialize() {
        if (initialized) return;

        WrappedConfig.ensureExists();
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onDisconnect());

        initialized = true;
        System.out.println("[NSM History] Party Memory + Skyblock Wrapped initialized");
    }

    public static WrappedStore.WrappedSnapshot snapshot(int days) {
        return WRAPPED.snapshot(days);
    }

    public static WrappedStore.WrappedSnapshot snapshot(YearMonth month) {
        return WRAPPED.snapshot(month);
    }

    public static List<YearMonth> completedWrappedMonths() {
        return WRAPPED.completedMonths();
    }

    public static PlayerMemory playerMemory(String playerName) {
        return PLAYER_MEMORY.get(playerName);
    }

    public static boolean isPartyMemoryEnabled() {
        return partyMemoryEnabled();
    }

    public static void onOutgoingChat() {
        if (!tracking()) return;
        WRAPPED.today().chatMessagesSent++;
        WRAPPED.markDirty();
    }

    public static void onBlockBreakAttempt(BlockPos pos) {
        if (!tracking() || pos == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        var area = LocationUtils.getCurrentArea();
        var state = minecraft.level.getBlockState(pos);
        if (state.isAir()) return;
        long now = System.currentTimeMillis();
        PENDING_HARVESTS.values().removeIf(pending -> now - pending.time() > 5_000);
        PENDING_HARVESTS.put(pos.immutable(), new PendingHarvest(state, area, now));
    }

    public static void onServerBlockUpdate(BlockPos pos, BlockState replacement) {
        PendingHarvest pending = PENDING_HARVESTS.get(pos);
        if (pending == null) return;
        if (pending.state().getBlock() == replacement.getBlock() && cropAge(replacement) >= cropAge(pending.state())) return;
        PENDING_HARVESTS.remove(pos);
        if (!tracking() || System.currentTimeMillis() - pending.time() > 5_000) return;
        Minecraft minecraft = Minecraft.getInstance();
        String block = BuiltInRegistries.BLOCK.getKey(pending.state().getBlock()).getPath();

        LocationUtils.Island area = pending.area();
        if (area != LocationUtils.getCurrentArea()) return;

        String crop = cropName(block, minecraft);
        if (crop != null && (area == LocationUtils.Island.GARDEN || area == LocationUtils.Island.FARMING_ISLAND)) {
            DayStats day = WRAPPED.today();
            day.cropsBroken++;
            day.farmedCrops.merge(crop, 1L, Long::sum);
        }

        String wood = woodName(block, area);
        if (wood != null && (area == LocationUtils.Island.THE_PARK || area == LocationUtils.Island.GALATEA || area == LocationUtils.Island.THORRUS_CANYON)) {
            DayStats day = WRAPPED.today();
            day.logsBroken++;
            day.choppedWoods.merge(wood, 1L, Long::sum);
        }

        if (MINING_AREAS.contains(area.displayName)) {
            String resource = miningResourceName(block);
            if (resource != null) WRAPPED.today().minedResources.merge(resource, 1L, Long::sum);
        }
    }

    private static int cropAge(BlockState state) {
        for (var property : state.getProperties()) {
            if (property.getName().equals("age") && state.getValue(property) instanceof Integer age) return age;
        }
        return -1;
    }

    private static void startDungeon(Minecraft minecraft) {
        if (dungeonFinished || dungeonStartMillis > 0) return;
        dungeonStartMillis = System.currentTimeMillis();
        dungeonTeammates.clear();
        dungeonReunions.clear();
        sampleDungeonPlayers(minecraft);
    }

    private static void finishDungeon(boolean failed) {
        if (dungeonStartMillis <= 0 && (dungeonFloor.isBlank() || dungeonElapsed <= 0)) return;

        long now = System.currentTimeMillis();
        DayStats day = WRAPPED.today();
        day.confirmedDungeonRuns++;
        if (failed) day.confirmedDungeonFailedRuns++;
        if (!failed && dungeonElapsed > 0) day.bestDungeonClearSeconds = minPositive(day.bestDungeonClearSeconds, dungeonElapsed);
        if (!dungeonFloor.isBlank()) day.confirmedDungeonFloors.merge(dungeonFloor, 1, Integer::sum);

        if (partyMemoryEnabled()) {
            Minecraft minecraft = Minecraft.getInstance();
            String self = minecraft.player == null ? "" : minecraft.player.getName().getString();
            for (String teammate : dungeonTeammates) {
                if (teammate.equalsIgnoreCase(self)) continue;
                day.dungeonTeammateRuns.merge(teammate, 1, Integer::sum);
                Integer reunion = dungeonReunions.get(teammate);
                if (reunion != null) day.dungeonReunionGapDays.merge(teammate, reunion, Math::max);
            }
            PLAYER_MEMORY.recordDungeonRun(dungeonTeammates, now);
        }
        WRAPPED.markDirty();

        dungeonStartMillis = 0L;
        dungeonFloor = "";
        dungeonElapsed = 0;
        dungeonFinished = true;
        dungeonTeammates.clear();
        dungeonReunions.clear();
    }

    public static void onTitle(Component component) {
        Minecraft minecraft = Minecraft.getInstance();
        Objective sidebar = skyblockSidebar(minecraft);
        if (sidebar == null || component == null) return;
        observeWorld(minecraft);
        String text = clean(component.getString()).toLowerCase(Locale.ROOT);
        boolean failed = text.equals("defeat") || text.equals("defeat!");
        if (!failed && !text.equals("victory") && !text.equals("victory!")) return;
        observeRunSidebar(sidebarLines(minecraft, sidebar));
        if (!currentKuudraTier.isBlank()) {
            if (failed) finishKuudra(true);
        } else {
            finishDungeon(failed);
        }
    }

    private static void tick(Minecraft minecraft) {
        observeWorld(minecraft);
        long now = System.currentTimeMillis();
        long second = now / 1_000;
        Objective sidebar = skyblockSidebar(minecraft);
        PLAYTIME.sample(second, sidebar != null, ZoneId.systemDefault(), (date, session, seconds) ->
                WRAPPED.day(date).playtimeBySession.merge(session, seconds, Long::sum));
        if (sidebar != null) {
            List<String> lines = sidebarLines(minecraft, sidebar);
            SLAYER.observeSidebar(lines, now);
            observeRunSidebar(lines);
            if (lastActivitySecond != second) {
                sampleSecond(minecraft, now);
                sampleMotes(lines);
                lastActivitySecond = second;
            }
        } else if (lastActivitySecond != Long.MIN_VALUE) {
            clearObservedActivity();
        }

        if (++tickCounter % 20 != 0) return;

        saveCounter++;
        if (saveCounter >= 30) {
            saveCounter = 0;
            WRAPPED.saveIfDirty();
            PLAYER_MEMORY.saveIfDirty();
        }
    }

    private static void observeWorld(Minecraft minecraft) {
        String lobbyId = LocationUtils.getLobbyId();
        if (lobbyId != null && lobbyId.isBlank()) lobbyId = null;
        boolean levelChanged = minecraft.level != observedLevel;
        boolean lobbyChanged = lobbyId != null && observedLobbyId != null && !lobbyId.equals(observedLobbyId);
        if (levelChanged || lobbyId != null) observedLobbyId = lobbyId;
        if (!levelChanged && !lobbyChanged) return;
        observedLevel = minecraft.level;
        PLAYTIME.worldChanged();
        clearObservedActivity();
        resetRuns();
    }

    private static void observeRunSidebar(List<String> lines) {
        String floor = WrappedSignals.dungeonFloor(lines);
        if (!floor.isBlank() && !dungeonFinished) {
            dungeonFloor = floor;
            dungeonElapsed = Math.max(dungeonElapsed, WrappedSignals.elapsedSeconds(lines));
        }
        String tier = WrappedSignals.kuudraTier(lines);
        if (!tier.isBlank()) {
            currentKuudraTier = tier;
            kuudraElapsed = Math.max(kuudraElapsed, WrappedSignals.elapsedSeconds(lines));
        }
    }

    private static Objective skyblockSidebar(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) return null;
        var sidebar = minecraft.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        return sidebar != null && sidebar.getName().equals("SBScoreboard") ? sidebar : null;
    }

    private static List<String> sidebarLines(Minecraft minecraft, Objective objective) {
        var scoreboard = minecraft.level.getScoreboard();
        return scoreboard.listPlayerScores(objective).stream()
                .sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed())
                .map(score -> PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(score.owner()), score.ownerName()).getString())
                .map(SkyblockHistoryFeature::clean).toList();
    }

    private static void sampleSecond(Minecraft minecraft, long now) {
        DayStats day = WRAPPED.today();
        LocationUtils.Island area = LocationUtils.getCurrentArea();
        if (area != LocationUtils.Island.UNKNOWN && area != LocationUtils.Island.SINGLE_PLAYER) {
            day.areaSeconds.merge(area.displayName, 1L, Long::sum);
        }
        observeAreaTransition(area);

        ItemStack held = minecraft.player.getMainHandItem();
        String heldName = companionItemName(held);
        if (!heldName.isBlank()) day.observedItemSeconds.merge(heldName, 1L, Long::sum);

        String armor = armorSetName(minecraft.player);
        if (!armor.isBlank()) day.observedArmorSeconds.merge(armor, 1L, Long::sum);

        String tabPet = detectPetFromTab(minecraft);
        if (tabPet != null && now - lastPetMessage >= 3_000) currentPet = tabPet;
        if (!currentPet.isBlank()) day.observedPetSeconds.merge(currentPet, 1L, Long::sum);

        var bobber = minecraft.player.fishing;
        if (bobber != null) {
            if (bobber.isInLava()) day.lavaBobberSeconds++;
            else if (bobber.isInWater()) day.waterBobberSeconds++;
        }
        sampleTabSignals(minecraft, area);
        if (partyMemoryEnabled() && !dungeonFinished && (!dungeonFloor.isBlank() || dungeonStartMillis > 0)) {
            sampleDungeonPlayers(minecraft);
        }

        WRAPPED.markDirty();
    }

    private static void observeAreaTransition(LocationUtils.Island area) {
        if (area == previousArea) return;
        long now = System.currentTimeMillis();

        if (area == LocationUtils.Island.DARK_AUCTION) recordEventInstance("Dark Auction", darkAuctionInstanceId(now));
        if (area != LocationUtils.Island.RIFT) currentMotes = -1L;

        previousArea = area;
    }

    private static void sampleDungeonPlayers(Minecraft minecraft) {
        if (!partyMemoryEnabled() || minecraft.player == null || minecraft.level == null) return;
        String self = minecraft.player.getName().getString();
        Set<String> teammates = DungeonTeammateScanner.getDungeonTeammateNames();
        long now = System.currentTimeMillis();

        for (String teammate : teammates) {
            if (teammate == null || teammate.isBlank() || teammate.equalsIgnoreCase(self)) continue;
            if (!dungeonFinished && dungeonTeammates.add(teammate)) {
                PlayerMemory memory = PLAYER_MEMORY.get(teammate);
                if (memory != null && memory.lastSeenMillis > 0) {
                    long gapDays = (now - memory.lastSeenMillis) / 86_400_000L;
                    if (gapDays >= 30) dungeonReunions.put(teammate, (int) Math.min(Integer.MAX_VALUE, gapDays));
                }
            }
            PLAYER_MEMORY.observePlayer(teammate, now);

            DayStats day = WRAPPED.today();
            if (!day.encounteredPlayers.containsKey(teammate)) {
                day.encounteredPlayers.put(teammate, 1);
                WRAPPED.markDirty();
            }

            for (Player player : minecraft.level.players()) {
                if (!player.getName().getString().equalsIgnoreCase(teammate)) continue;
                String clazz = DungeonTeammateScanner.getDungeonClassForPlayer(player);
                PLAYER_MEMORY.recordDungeonClassSample(teammate, clazz);
                break;
            }
        }
    }

    public static void onServerChat(Component component) {
        Minecraft minecraft = Minecraft.getInstance();
        Objective sidebar = skyblockSidebar(minecraft);
        if (sidebar == null || component == null) return;
        observeWorld(minecraft);
        long now = System.currentTimeMillis();
        var lines = sidebarLines(minecraft, sidebar);
        SLAYER.observeSidebar(lines, now);
        observeRunSidebar(lines);
        for (String line : component.getString().split("\\R")) parseChatLine(clean(line), now);
    }

    private static void parseChatLine(String text, long now) {
        if (text.isBlank()) return;

        if (partyMemoryEnabled()) parsePartyMemory(text, now);
        else currentPartyMembers.clear();
        parsePet(text, now);
        var trade = WrappedSignals.trade(text);
        if (trade != null) WRAPPED.today().transactions.record(trade);
        parseRunMessage(text);
        parseSlayer(text, now);
        var catchEvent = FISHING.onChat(text, now);
        if (catchEvent != null) {
            DayStats day = WRAPPED.today();
            day.seaCreaturesCaught += catchEvent.count();
            if (catchEvent.rare()) day.rareSeaCreaturesCaught += catchEvent.count();
        }
        parseActivityMessages(text, now);
        parseDeath(text);
    }

    private static void parsePartyMemory(String text, long now) {
        if (!partyMemoryEnabled()) return;
        String lower = text.toLowerCase(Locale.ROOT);
        Matcher joinedExisting = JOINED_EXISTING_PARTY.matcher(text);
        if (joinedExisting.matches()) {
            currentPartyMembers.clear();
            trackPartyMember(joinedExisting.group(1), now);
            return;
        }

        String rosterPrefix = lower.startsWith("you'll be partying with:")
                ? "you'll be partying with:"
                : lower.startsWith("you’ll be partying with:") ? "you’ll be partying with:" : "";
        if (!rosterPrefix.isBlank()) {
            String roster = text.substring(rosterPrefix.length()).trim();
            for (String rawMember : roster.split(",")) {
                String playerName = extractPartyUsername(rawMember);
                if (!playerName.isBlank()) trackPartyMember(playerName, now);
            }
            return;
        }

        // Somebody joined a party we were already in.
        int joinedIndex = lower.indexOf(" joined the party.");
        if (joinedIndex >= 0) {
            String playerName = extractPartyUsername(text.substring(0, joinedIndex));
            if (!playerName.isBlank()) trackPartyMember(playerName, now);
            return;
        }

        // Party chat is also a strong membership signal and recovers if the
        // initial roster announcement was missed because of a whatever idk
        Matcher partyChat = PARTY_CHAT_SENDER.matcher(text);
        if (partyChat.find()) {
            trackPartyMember(partyChat.group(1), now);
            return;
        }

        // A later party should count as a new encounter, so forget the current roster when
        // the local player leaves or the party ceases to exist.
        if (lower.equals("you have left the party.")
                || lower.equals("you have left the party")
                || lower.contains("you have been kicked from the party")
                || lower.contains("you were kicked from the party")
                || lower.contains("the party was disbanded")
                || lower.contains("the party has been disbanded")
                || lower.contains("you are not currently in a party")) {
            currentPartyMembers.clear();
            return;
        }

        // If another member leaves, allow a later rejoin to count as another encounter.
        Matcher memberLeft = PARTY_MEMBER_LEFT.matcher(text);
        if (memberLeft.matches()) {
            currentPartyMembers.remove(memberLeft.group(1).toLowerCase(Locale.ROOT));
        }
    }

    private static void trackPartyMember(String playerName, long now) {
        if (playerName == null || playerName.isBlank()) return;

        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && playerName.equalsIgnoreCase(minecraft.player.getName().getString())) return;

        String key = playerName.toLowerCase(Locale.ROOT);
        if (!currentPartyMembers.add(key)) {
            // Refresh recency, but do not turn every party-chat message into a new encounter.
            PLAYER_MEMORY.observePlayer(playerName, now);
            return;
        }

        PreviousEncounter previous = PLAYER_MEMORY.recordPartyJoin(playerName, now);
        DayStats day = WRAPPED.today();
        day.encounteredPlayers.merge(playerName, 1, Integer::sum);

        if (previous.known()) {
            long days = previous.daysSince(now);
            if (days >= 30) {
                day.reunions.merge(playerName, 1, Integer::sum);
                day.reunionGapDays.merge(playerName, (int) Math.min(Integer.MAX_VALUE, days), Math::max);
            }
            showPlayerMemoryLine(playerName, previous, days);
        }
        WRAPPED.markDirty();
    }

    private static String extractPartyUsername(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String cleaned = raw
                .replaceAll("\\[[^]]+]", "")
                .replace("●", " ")
                .replace("○", " ")
                .replaceAll("[.!]+$", "")
                .trim();
        Matcher matcher = USERNAME_AT_END.matcher(cleaned);
        return matcher.find() ? matcher.group(1) : "";
    }

    private static void showPlayerMemoryLine(String playerName, PreviousEncounter previous, long days) {
        Minecraft minecraft = Minecraft.getInstance();
        StringBuilder line = new StringBuilder("§8↻ §b").append(playerName).append(" §7- ");
        if (previous.dungeonRuns() > 0) line.append(previous.dungeonRuns()).append(" runs together");
        else line.append(previous.encounters()).append(" previous encounters");
        if (!previous.usualClass().equalsIgnoreCase("Unknown")) line.append(" §8| §7usually ").append(previous.usualClass());
        if (days > 0) line.append(" §8| §7last seen ").append(days).append(days == 1 ? " day ago" : " days ago");

        minecraft.execute(() -> minecraft.gui.getChat().addClientSystemMessage(Component.literal(line.toString())));
    }

    private static void parsePet(String text, long now) {
        var equipped = PET_EQUIP.matcher(text);
        if (equipped.matches()) {
            currentPet = sanitizePetName(equipped.group(1));
            lastPetMessage = now;
        } else if (text.equalsIgnoreCase("You despawned your pet!")
                || !currentPet.isBlank() && text.equalsIgnoreCase("You despawned your " + currentPet + "!")) {
            currentPet = "";
            lastPetMessage = now;
        }
    }

    private static void parseRunMessage(String text) {
        if (text.equals("Dungeon starts in 1 second.") || text.equals("Dungeon starts in one second.")) {
            startDungeon(Minecraft.getInstance());
        } else if (text.equalsIgnoreCase("KUUDRA DOWN!")) {
            finishKuudra(false);
        } else if (WrappedSignals.dungeonResult(text)) {
            finishDungeon(false);
        }
    }

    private static void parseSlayer(String text, long now) {
        if (text.equalsIgnoreCase("SLAYER QUEST COMPLETE!")) {
            var completion = SLAYER.complete(now);
            if (completion == null) return;
            DayStats day = WRAPPED.today();
            day.slayerBosses++;
            if (!completion.type().isBlank()) {
                day.confirmedSlayerTypes.merge(completion.type(), 1, Integer::sum);
                if (completion.fightMillis() > 0) {
                    day.fastestSlayerMillis.merge(completion.type(), completion.fightMillis(), SkyblockHistoryFeature::minPositive);
                }
            }
        } else if (text.equalsIgnoreCase("SLAYER QUEST STARTED!") || text.equalsIgnoreCase("SLAYER QUEST FAILED!")) {
            SLAYER.clearQuest();
        } else if (SLAYER.isRngDrop(text, now)) {
            WRAPPED.today().confirmedSlayerRngDrops++;
        }
    }

    private static void parseActivityMessages(String text, long now) {
        if (WrappedSignals.commission(text)) WRAPPED.today().confirmedCommissions++;

        if (LocationUtils.getCurrentArea() == LocationUtils.Island.GARDEN) {
            if (WrappedSignals.pestKill(text)) WRAPPED.today().confirmedPestKills++;
            if (text.equalsIgnoreCase("[NPC] Jacob: The Farming Contest is over!")) {
                jacobContestEndedAt = now;
            } else if (jacobContestEndedAt >= 0 && now - jacobContestEndedAt <= 10_000 && WrappedSignals.jacobResult(text)) {
                String instance = "jacob:day:" + skyblockAbsoluteDay(jacobContestEndedAt);
                if (recordEventInstance("Jacob's Farming Contest", instance)) WRAPPED.today().confirmedJacobContests++;
                jacobContestEndedAt = -1;
            }
        }

        if (text.startsWith("You dug out a Griffin Burrow!") || text.startsWith("You finished the Griffin burrow chain!")) {
            recordEventInstance("Mythological Ritual", "mythological:year:" + skyblockYear(now));
        }
        if (WrappedSignals.hoppityEgg(text)) {
            recordEventInstance("Hoppity's Hunt", "hoppity:year:" + skyblockYear(now));
        }
    }

    private static void sampleTabSignals(Minecraft minecraft, LocationUtils.Island area) {
        if (minecraft.getConnection() == null) return;
        boolean jerryWave = false;
        boolean bingoProfile = false;
        for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String line = clean(display.getString());
            if (area == LocationUtils.Island.JERRY_WORKSHOP && line.matches("(?i)(?:Next Wave: .+|Wave: [0-9]+.*)")) {
                jerryWave = true;
            }
            if (line.equalsIgnoreCase("Profile: Bingo") || line.equalsIgnoreCase("Bingo Profile")) bingoProfile = true;
        }
        long now = System.currentTimeMillis();
        if (jerryWave) recordEventInstance("Season of Jerry", "jerry:year:" + skyblockYear(now));
        if (bingoProfile) {
            YearMonth month = YearMonth.from(Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC));
            recordEventInstance("Bingo", "bingo:" + month);
        }
    }

    private static void sampleMotes(List<String> sidebar) {
        long balance = LocationUtils.getCurrentArea() == LocationUtils.Island.RIFT ? WrappedSignals.motesBalance(sidebar) : -1;
        if (balance >= 0 && currentMotes >= 0 && balance != currentMotes) {
            long delta = balance - currentMotes;
            if (delta > 0) WRAPPED.today().observedMotesGained += delta;
            else WRAPPED.today().observedMotesLost += -delta;
        }
        currentMotes = balance;
    }
    private static void parseDeath(String text) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        var death = DEATH.matcher(text);
        if (!death.matches() || !death.group(1).equalsIgnoreCase("You")
                && !death.group(1).equalsIgnoreCase(minecraft.player.getGameProfile().name())) return;

        LocationUtils.Island area = LocationUtils.getCurrentArea();
        String cause = deathCause(death.group(2));
        if (!dungeonFinished && (!dungeonFloor.isBlank() || dungeonStartMillis > 0)) WRAPPED.today().confirmedDungeonDeaths++;
        if (SLAYER.diedToActiveBoss(cause)) WRAPPED.today().slayerDeaths++;
        if (area == LocationUtils.Island.RIFT) WRAPPED.today().riftDeathsByCause.merge(cause, 1, Integer::sum);
        if (WrappedFishing.isSeaCreature(cause)) WRAPPED.today().seaCreatureDeaths++;
    }

    private static void finishKuudra(boolean failed) {
        if (currentKuudraTier.isBlank() || kuudraResultSeen) return;
        kuudraResultSeen = true;
        DayStats day = WRAPPED.today();
        day.confirmedKuudraRuns++;
        day.confirmedKuudraTiers.merge(currentKuudraTier, 1, Integer::sum);
        if (failed) day.confirmedKuudraFailedRuns++;
        else if (kuudraElapsed > 0) {
            day.bestKuudraClearSeconds = minPositive(day.bestKuudraClearSeconds, kuudraElapsed);
            day.longestKuudraClearSeconds = Math.max(day.longestKuudraClearSeconds, kuudraElapsed);
        }
    }
    private static boolean recordEventInstance(String event, String instanceId) {
        String runtimeKey = event + "|" + instanceId;
        if (!runtimeEventInstances.add(runtimeKey)) return false;
        return WRAPPED.recordEventInstance(event, instanceId);
    }

    private static long skyblockYear(long now) {
        long elapsed = Math.max(0L, now - SKYBLOCK_EPOCH_MILLIS);
        return Math.floorDiv(elapsed, SKYBLOCK_YEAR_MILLIS) + 1L;
    }

    private static long skyblockAbsoluteDay(long now) {
        long elapsed = Math.max(0L, now - SKYBLOCK_EPOCH_MILLIS);
        return Math.floorDiv(elapsed, SKYBLOCK_DAY_MILLIS);
    }

    private static String darkAuctionInstanceId(long now) {
        // Dark Auction opens at :55.
        long shiftedHour = Math.floorDiv(now + 5L * 60_000L, 60L * 60_000L);
        return "dark-auction:hour:" + shiftedHour;
    }

    private static String detectPetFromTab(Minecraft minecraft) {
        if (minecraft.getConnection() == null) return null;
        for (PlayerInfo info : minecraft.getConnection().getOnlinePlayers()) {
            Component display = info.getTabListDisplayName();
            if (display == null) continue;
            String line = clean(display.getString());
            if (line.equalsIgnoreCase("No pet selected") || line.equalsIgnoreCase("Pet: None")) return "";
            var match = PET_TAB.matcher(line);
            if (match.matches()) return sanitizePetName(match.group(1));
        }
        return null;
    }

    private static String sanitizePetName(String raw) {
        if (raw == null) return "";
        return raw
                .replaceAll("\\[[^]]+]", "")
                .replaceAll("[✦\\p{Co}]|[!.]+$", "")
                .trim();
    }

    private static String armorSetName(Player player) {
        List<String> pieces = new ArrayList<>(4);
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            String name = companionItemName(player.getItemBySlot(slot));
            if (!name.isBlank()) pieces.add(name);
        }
        if (pieces.size() < 2) return "";

        Map<String, Integer> bases = new LinkedHashMap<>();
        for (String piece : pieces) bases.merge(stripArmorPiece(piece), 1, Integer::sum);
        for (var entry : bases.entrySet()) {
            if (entry.getValue() >= 3 && !entry.getKey().isBlank()) return entry.getKey();
        }
        return String.join(" + ", pieces);
    }

    private static String companionItemName(ItemStack stack) {
        SkyblockItemResolver.ItemIdentity identity = SkyblockItemResolver.resolveIdentity(stack);
        if (identity.internalId().isBlank() || identity.internalId().equalsIgnoreCase("SKYBLOCK_MENU")) return "";
        String name = identity.displayNameWithoutModifier().replaceAll("[\\p{Co}✪✿]", "").strip();
        if (name.equalsIgnoreCase("SkyBlock Menu (Click)")) return "";
        return name;
    }

    private static String stripArmorPiece(String name) {
        return name.replaceFirst("(?i)^(helmet|chestplate|leggings|boots) of ", "")
                .replaceFirst("(?i)\\s+(helmet|chestplate|tunic|leggings|pants|boots)$", "").strip();
    }

    private static String cropName(String block, Minecraft minecraft) {
        if (!CROP_BLOCKS.contains(block)) return null;
        return switch (block) {
            case "carrots" -> "Carrot";
            case "potatoes" -> "Potato";
            case "nether_wart" -> "Nether Wart";
            case "cocoa" -> "Cocoa Beans";
            case "sugar_cane" -> "Sugar Cane";
            case "brown_mushroom", "red_mushroom" -> "Mushroom";
            case "rose_bush" -> "Wild Rose";
            case "sunflower" -> isGardenNight(minecraft) ? "Moonflower" : "Sunflower";
            default -> title(block);
        };
    }

    private static boolean isGardenNight(Minecraft minecraft) {
        if (minecraft == null || minecraft.level == null) return false;
        long time = Math.floorMod(minecraft.level.getOverworldClockTime(), 24_000L);
        return time >= 13_000L || time < 1_000L;
    }

    private static String woodName(String block, LocationUtils.Island area) {
        if (block == null || block.isBlank()) return null;
        String normalized = block.toLowerCase(Locale.ROOT);

        if (area == LocationUtils.Island.GALATEA) {
            if (isAnyWood(normalized, "spruce") || isAnyWood(normalized, "oak")) return "Fig";
            if (isAnyWood(normalized, "mangrove")) return "Mangrove";
            return null;
        }

        if (area == LocationUtils.Island.THORRUS_CANYON) {
            if (isAnyWood(normalized, "birch") || isAnyWood(normalized, "mangrove")) return "Helix";
            return null;
        }

        if (normalized.startsWith("stripped_")) normalized = normalized.substring("stripped_".length());
        if (normalized.endsWith("_log")) normalized = normalized.substring(0, normalized.length() - 4);
        else if (normalized.endsWith("_wood")) normalized = normalized.substring(0, normalized.length() - 5);
        else if (normalized.endsWith("_stem")) normalized = normalized.substring(0, normalized.length() - 5);
        else if (normalized.endsWith("_hyphae")) normalized = normalized.substring(0, normalized.length() - 8);
        else return null;
        return title(normalized);
    }

    private static boolean isAnyWood(String block, String type) {
        String value = block.startsWith("stripped_") ? block.substring("stripped_".length()) : block;
        return value.equals(type + "_log") || value.equals(type + "_wood")
                || value.equals(type + "_stem") || value.equals(type + "_hyphae");
    }

    private static String miningResourceName(String block) {
        String value = block.replace("deepslate_", "");
        if (value.endsWith("_ore")) return title(value.substring(0, value.length() - 4));
        return switch (value) {
            case "coal_block" -> "Coal";
            case "iron_block" -> "Iron";
            case "gold_block" -> "Gold";
            case "diamond_block" -> "Diamond";
            case "emerald_block" -> "Emerald";
            case "redstone_block" -> "Redstone";
            case "lapis_block" -> "Lapis";
            default -> null;
        };
    }

    private static String deathCause(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        int by = lower.lastIndexOf(" by ");
        if (by >= 0 && by + 4 < text.length()) return text.substring(by + 4).replaceAll("[.!]+$", "").trim();
        if (lower.contains("void")) return "Void";
        if (lower.contains("fell")) return "Fall";
        return "Unknown";
    }

    private static String clean(String text) {
        return text == null ? "" : text.replaceAll("(?i)§[0-9A-FK-ORX]", "").replaceAll("\\s+", " ").trim();
    }

    private static String title(String raw) {
        StringBuilder result = new StringBuilder();
        for (String word : raw.split("_")) {
            if (word.isBlank()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return result.toString();
    }

    private static long minPositive(long left, long right) {
        if (left <= 0) return right;
        if (right <= 0) return left;
        return Math.min(left, right);
    }

    private static boolean partyMemoryEnabled() {
        return NsmConfig.INSTANCE.other.partyMemory.enabled;
    }

    private static boolean tracking() {
        return skyblockSidebar(Minecraft.getInstance()) != null;
    }

    private static void clearObservedActivity() {
        lastActivitySecond = Long.MIN_VALUE;
        previousArea = LocationUtils.Island.UNKNOWN;
        currentMotes = -1;
        jacobContestEndedAt = -1;
        currentPet = "";
        lastPetMessage = 0;
        PENDING_HARVESTS.clear();
        SLAYER.reset();
        FISHING.reset();
    }

    private static void resetRuns() {
        dungeonStartMillis = 0;
        dungeonElapsed = 0;
        dungeonFloor = "";
        dungeonFinished = false;
        dungeonTeammates.clear();
        dungeonReunions.clear();
        currentKuudraTier = "";
        kuudraElapsed = 0;
        kuudraResultSeen = false;
    }

    private static void onDisconnect() {
        PLAYTIME.worldChanged();
        clearObservedActivity();
        resetRuns();
        observedLevel = null;
        observedLobbyId = null;
        currentPartyMembers.clear();
        WRAPPED.saveIfDirty();
        PLAYER_MEMORY.saveIfDirty();
    }
}
