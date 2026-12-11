package com.nico.client.recruit;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.PlayerTeam;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Local Fabric commands only. This feature never sends chat, command packets or invites. */
public final class GuildRecruiter {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "NSM-Guild-Recruiter");
        thread.setDaemon(true);
        return thread;
    });
    private static final RecruitScanner SCANNER = new RecruitScanner();
    private static final RecruitStore STORE = new RecruitStore(FabricLoader.getInstance().getConfigDir().resolve("nicos_super_mods"));
    private static RecruitFilters filters = RecruitFilters.defaults();
    private static boolean initialized;
    private static Future<?> running;
    private static Object scanWorld;
    private static Object scanConnection;
    private static long generation;
    private static RecruitScanner.Result lastResult;

    private GuildRecruiter() { }

    public static LiteralArgumentBuilder<FabricClientCommandSource> node() {
        if (!initialized) {
            initialized = true;
            try {
                filters = STORE.loadFilters();
            } catch (IOException exception) {
                System.err.println("[NSM Recruit] Could not load recruiter filters; using defaults.");
            }
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                if (running != null && (client.level != scanWorld || client.getConnection() != scanConnection)) {
                    cancel(false);
                    lastResult = null;
                }
            });
        }
        var filterNode = ClientCommands.literal("filter").executes(context -> showFilters());
        for (String field : List.of("level", "mp", "catacombs", "slayer")) {
            filterNode.then(ClientCommands.literal(field).then(ClientCommands.argument("minimum", StringArgumentType.word())
                    .executes(context -> minimum(field, StringArgumentType.getString(context, "minimum")))));
        }
        filterNode.then(ClientCommands.literal("guildless").then(ClientCommands.argument("enabled", BoolArgumentType.bool())
                .executes(context -> save(new RecruitFilters(filters.level(), filters.magicalPower(),
                        filters.catacombs(), filters.slayer(), BoolArgumentType.getBool(context, "enabled"), filters.mode())))));
        var modeNode = ClientCommands.literal("mode");
        for (String mode : List.of("any", "normal", "ironman", "bingo", "island")) {
            modeNode.then(ClientCommands.literal(mode).executes(context -> save(new RecruitFilters(filters.level(),
                    filters.magicalPower(), filters.catacombs(), filters.slayer(), filters.guildless(), mode))));
        }
        filterNode.then(modeNode);
        var ironmanNode = ClientCommands.literal("ironman");
        for (String choice : List.of("only", "exclude", "any")) {
            ironmanNode.then(ClientCommands.literal(choice).executes(context -> save(filters.withIronman(choice))));
        }
        filterNode.then(ironmanNode);
        return ClientCommands.literal("recruit").executes(context -> start())
                .then(ClientCommands.literal("scan").executes(context -> start()))
                .then(ClientCommands.literal("help").executes(context -> help()))
                .then(ClientCommands.literal("filters").executes(context -> showFilters()))
                .then(ClientCommands.literal("results").executes(context -> showResults(1))
                        .then(ClientCommands.argument("page", IntegerArgumentType.integer(1))
                                .executes(context -> showResults(IntegerArgumentType.getInteger(context, "page")))))
                .then(filterNode)
                .then(ClientCommands.literal("reset").executes(context -> save(RecruitFilters.defaults())))
                .then(ClientCommands.literal("key").executes(context -> importKey()))
                .then(ClientCommands.literal("clearkey").executes(context -> clearKey()))
                .then(ClientCommands.literal("cancel").executes(context -> cancel(true)));
    }

    private static int start() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.getConnection() == null) return say("Join a lobby first.");
        if (running != null && !running.isDone()) return say("A scan is running. Use /nsm recruit cancel first.");
        var players = new LinkedHashMap<String, RecruitTabEntry>();
        String self = client.player.getName().getString();
        for (PlayerInfo info : client.getConnection().getOnlinePlayers()) {
            String teamName = PlayerTeam.formatNameForTeam(info.getTeam(), Component.literal(info.getProfile().name())).getString();
            RecruitTabEntry entry = RecruitTabEntry.parse(info.getProfile().name(), info.getProfile().id(),
                    info.getTabListDisplayName() == null ? teamName : info.getTabListDisplayName().getString());
            if (entry == null || entry.name().equalsIgnoreCase(self)) continue;
            if (entry.level() == null) {
                RecruitTabEntry teamEntry = RecruitTabEntry.parse(info.getProfile().name(), info.getProfile().id(), teamName);
                if (teamEntry != null && teamEntry.name().equalsIgnoreCase(entry.name())) entry = entry.merge(teamEntry);
            }
            String name = entry.name().toLowerCase(Locale.ROOT);
            players.merge(name, entry, RecruitTabEntry::merge);
        }
        if (players.isEmpty()) return say("No other player names found in the current tab list.");
        RecruitFilters snapshot = filters;
        List<RecruitTabEntry> lobby = List.copyOf(players.values());
        boolean needsApi = snapshot.requiresApi(lobby);
        String key;
        try {
            key = needsApi ? STORE.loadKey() : null;
        } catch (IOException exception) {
            return say("Could not read the API key. Copy your key and use /nsm recruit key.");
        }
        if (needsApi && key == null) {
            return say("These filters or missing displayed levels need an API key. Copy one from https://developer.hypixel.net, "
                    + "then use /nsm recruit key to import your clipboard.");
        }
        Object world = client.level;
        Object connection = client.getConnection();
        scanWorld = world;
        scanConnection = connection;
        long run = ++generation;
        lastResult = null;
        say("Scanning " + lobby.size() + " players...");
        running = WORKER.submit(() -> {
            try {
                RecruitScanner.Result result = SCANNER.scan(lobby, key, snapshot);
                client.execute(() -> {
                    if (generation == run && client.level == world && client.getConnection() == connection) {
                        lastResult = result;
                        showResults(1);
                    }
                });
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException exception) {
                client.execute(() -> {
                    if (generation == run && client.level == world && client.getConnection() == connection) {
                        say(Component.literal("Scan failed. Try /nsm recruit again.").withStyle(ChatFormatting.RED));
                    }
                });
            } finally {
                client.execute(() -> {
                    if (generation == run) {
                        running = null;
                        scanWorld = null;
                        scanConnection = null;
                    }
                });
            }
        });
        return 1;
    }

    private static int minimum(String field, String text) {
        try {
            String value = text.toLowerCase(Locale.ROOT);
            double multiplier = value.endsWith("b") ? 1_000_000_000 : value.endsWith("m") ? 1_000_000 : value.endsWith("k") ? 1000 : 1;
            double number = Double.parseDouble(multiplier == 1 ? value : value.substring(0, value.length() - 1)) * multiplier;
            return save(filters.withMinimum(field, number));
        } catch (IllegalArgumentException exception) {
            return say("Use a nonnegative minimum, e.g. 100, 500 or 1m. Use 0 to disable this filter.");
        }
    }

    private static int save(RecruitFilters changed) {
        try {
            STORE.saveFilters(changed);
            filters = changed;
            return showFilters();
        } catch (IOException exception) {
            return say("Could not save recruiter filters.");
        }
    }

    private static int importKey() {
        String key;
        try {
            key = Minecraft.getInstance().keyboardHandler.getClipboard().trim();
        } catch (RuntimeException exception) {
            return say("Could not read the clipboard.");
        }
        if (!RecruitStore.validKey(key)) return say("Clipboard does not contain a valid Hypixel API key. Copy only the key, then try again.");
        try {
            cancel(false);
            STORE.saveKey(key);
            return say("API key imported from clipboard and saved locally. Run /nsm recruit to scan. Use /nsm recruit clearkey to remove it.");
        } catch (IOException exception) {
            return say("Could not save the API key.");
        }
    }

    private static int clearKey() {
        try {
            cancel(false);
            STORE.clearKey();
            return say("Saved API key removed.");
        } catch (IOException exception) {
            return say("Could not remove the saved API key.");
        }
    }

    private static int cancel(boolean announce) {
        generation++;
        boolean active = running != null && !running.isDone();
        if (running != null) running.cancel(true);
        running = null;
        scanWorld = null;
        scanConnection = null;
        if (announce) say(active ? "Scan cancelled." : "No scan is running.");
        return 1;
    }

    private static int showFilters() {
        return say(Component.literal("Filters: ").withStyle(ChatFormatting.GOLD).append(Component.literal("level " + RecruitScanner.format(filters.level())
                + ", MP " + RecruitScanner.format(filters.magicalPower()) + ", Catacombs " + RecruitScanner.format(filters.catacombs())
                + ", Slayer XP " + RecruitScanner.format(filters.slayer()) + "; guildless " + filters.guildless() + "; mode "
                + (filters.mode().equals("non_ironman") ? "exclude Ironman" : filters.mode())).withStyle(ChatFormatting.AQUA)));
    }

    private static int showResults(int page) {
        if (lastResult == null) return say("No results yet. Run /nsm recruit.");
        if (page > RecruitChat.pages(lastResult)) return say("Choose a results page from 1 to " + RecruitChat.pages(lastResult) + ".");
        return say(RecruitChat.page(lastResult, page));
    }

    private static int help() {
        say("/nsm recruit [scan] - scan current tab-list players; /nsm recruit cancel - stop.");
        say("/nsm recruit key - import clipboard API key; /nsm recruit clearkey - delete it.");
        say("/nsm recruit filter <level|mp|catacombs|slayer> <minimum> (k/m/b accepted; 0 disables).");
        say("/nsm recruit filter guildless <true|false>; /nsm recruit filter mode <any|normal|ironman|bingo|island>.");
        say("/nsm recruit filter ironman <only|exclude|any>; /nsm recruit results [page] - more matches; hover names for stats.");
        say("/nsm recruit filters - show saved filters; /nsm recruit reset - reset all filters.");
        return say("All recruiter commands run locally. No chat, server commands or invitations are sent.");
    }

    private static int say(String message) {
        return say(Component.literal(message).withStyle(ChatFormatting.GRAY));
    }

    private static int say(Component message) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.sendSystemMessage(Component.literal("[NSM Recruit] ")
                .withStyle(ChatFormatting.DARK_AQUA).append(message));
        return 1;
    }
}
