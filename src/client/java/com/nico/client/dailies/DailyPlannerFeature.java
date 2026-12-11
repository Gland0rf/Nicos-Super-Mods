package com.nico.client.dailies;

import com.nico.client.configuration.NsmConfig;
import com.nico.client.configuration.category.FeatureOptions;
import com.nico.client.utils.LocationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.PlayerTeam;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class DailyPlannerFeature {
    private static DailyPlannerStore store;
    private static final Set<String> REMINDED = new HashSet<>();
    private static final DailyDungeonTimer DUNGEON_TIMER = new DailyDungeonTimer();
    private static final DailyAutoCompletion AUTO_COMPLETION = new DailyAutoCompletion();
    private static long lastProgressSaveMillis;

    private DailyPlannerFeature() { }

    public static void initialize() {
        if (store != null) return;
        store = new DailyPlannerStore();
    }

    public static DailyPlannerState state() {
        initialize();
        return store.state();
    }

    public static void save() {
        if (store != null) store.save();
    }

    public static void adjust(String id, int amount) {
        state().adjust(id, amount, false, System.currentTimeMillis());
        save();
    }

    public static void setSelected(String id, boolean selected) {
        state().setSelected(id, selected, System.currentTimeMillis());
        save();
    }

    public static void openScreen() {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.setScreen(new DailyPlannerScreen(mc.gui.screen())));
    }

    public static void openScreen(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> mc.gui.setScreen(new DailyPlannerScreen(parent)));
    }

    public static void onDisconnect() {
        AUTO_COMPLETION.reset();
        DUNGEON_TIMER.reset();
        REMINDED.clear();
        save();
    }

    /** Only server-sent game chat/title/actionbar text is passed here. */
    public static void onServerText(DailyAutoCompletion.Source source, Component component) {
        if (!autoEnabled() || component == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !LocationUtils.isInSkyblock()) return;
        long now = System.currentTimeMillis();
        String text = component.getString();
        if (DailyAutoCompletion.isKuudraClear(source, text)) {
            applyEvidence(DailyAutoCompletion.onKuudraClear(sidebarLines(mc)), now);
            return;
        }
        String hover = source == DailyAutoCompletion.Source.CHAT && text.contains("rewards gained!")
                ? readHoverText(component) : "";
        applyEvidence(AUTO_COMPLETION.onText(source, text, true,
                LocationUtils.getCurrentArea().name(), now, hover), now);
    }

    private static String readHoverText(Component component) {
        StringBuilder text = new StringBuilder();
        component.visit((style, contents) -> {
            if (style.getHoverEvent() instanceof HoverEvent.ShowText hover) {
                text.append(hover.value().getString()).append('\n');
            }
            return Optional.empty();
        }, Style.EMPTY);
        return text.toString();
    }

    private static List<String> sidebarLines(Minecraft mc) {
        if (mc.level == null) return List.of();
        var scoreboard = mc.level.getScoreboard();
        var objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
        if (objective == null) return List.of();
        return scoreboard.listPlayerScores(objective).stream()
                .map(score -> PlayerTeam.formatNameForTeam(scoreboard.getPlayersTeam(score.owner()), score.ownerName()))
                .map(Component::getString).toList();
    }

    /** Samples server menus every client tick so a quick claim is still observed. */
    public static void observeContainer() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !LocationUtils.isInSkyblock() || !autoEnabled()) return;
        long now = System.currentTimeMillis();
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) {
            AUTO_COMPLETION.onGui("", List.of(), true, now);
            AUTO_COMPLETION.onTownBoard("", List.of(), now);
            return;
        }
        String title = screen.getTitle().getString();
        String lowerTitle = DailyAutoCompletion.normalize(title);
        if (LocationUtils.getCurrentArea() == LocationUtils.Island.CRIMSON_ISLE) {
            List<String> lore = List.of();
            if (screen.getMenu().slots.size() > 22) {
                Slot center = screen.getMenu().slots.get(22);
                if (center.container != mc.player.getInventory()) {
                    lore = center.getItem().getOrDefault(DataComponents.LORE, ItemLore.EMPTY)
                            .lines().stream().map(Component::getString).toList();
                }
            }
            applyEvidence(AUTO_COMPLETION.onTownBoard(title, lore, now), now);
        }
        if (!lowerTitle.startsWith("superpairs")) {
            applyEvidence(AUTO_COMPLETION.onGui(title, List.of(), true, now), now);
            return;
        }
        List<String> serverSlotNames = new ArrayList<>();
        for (Slot slot : screen.getMenu().slots) {
            if (slot == null || !slot.hasItem() || slot.container == mc.player.getInventory()) continue;
            serverSlotNames.add(slot.getItem().getHoverName().getString());
        }
        applyEvidence(AUTO_COMPLETION.onGui(title, serverSlotNames, true, now), now);
    }

    private static void applyEvidence(List<DailyAutoCompletion.Evidence> evidence, long now) {
        if (evidence.isEmpty()) return;
        DailyPlannerState state = state();
        boolean changed = false;
        for (DailyAutoCompletion.Evidence event : evidence) {
            int before = state.progress(event.taskId(), now).count();
            changed |= state.apply(event, now);
            announceIfFinished(event.taskId(), event.reason(), state.progress(event.taskId(), now), before);
        }
        if (changed) save();
    }

    private static void announceIfFinished(String id, String reason, DailyPlannerState.Progress progress, int before) {
        if (progress.count() <= before || !progress.selected()) return;
        var task = DailyPlannerState.task(id);
        if (progress.count() < task.goal()) return;
        var config = NsmConfig.INSTANCE.feature(FeatureOptions.DailyPlanner.class);
        var player = Minecraft.getInstance().player;
        if (config.announceAutoCompletion && player != null) {
            player.sendSystemMessage(Component.literal("§d[NSM Dailies] §a✓ §f" + task.name() + " §7(" + reason + ")"));
        }
    }

    private static boolean autoEnabled() {
        FeatureOptions.DailyPlanner config = NsmConfig.INSTANCE.feature(FeatureOptions.DailyPlanner.class);
        return config.enabled && config.autoComplete;
    }

    /** Called once a second from the normal client tick; no external requests. */
    public static void tick() {
        long now = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        boolean active = autoEnabled() && mc.player != null && LocationUtils.isInSkyblock()
                && LocationUtils.isInDungeon();
        int seconds = DUNGEON_TIMER.sample(now, active);
        if (seconds > 0) {
            DailyPlannerState state = state();
            int before = state.progress("dungeons", now).count();
            state.adjust("dungeons", seconds, true, now);
            var progress = state.progress("dungeons", now);
            announceIfFinished("dungeons", "30 minutes in the Catacombs", progress, before);
            if (progress.count() != before
                    && (now - lastProgressSaveMillis >= 15_000L
                    || progress.count() >= DailyPlannerState.task("dungeons").goal())) {
                save();
                lastProgressSaveMillis = now;
            }
        }
        if (!enabled() || !LocationUtils.isInSkyblock()) return;
        FeatureOptions.DailyPlanner config = NsmConfig.INSTANCE.feature(FeatureOptions.DailyPlanner.class);
        if (!config.remindBeforeReset) return;
        long advance = Math.max(1, config.reminderMinutes) * 60_000L;
        DailyPlannerState state = state();
        EnumMap<DailyPlannerState.Cycle, List<String>> pending = new EnumMap<>(DailyPlannerState.Cycle.class);
        List<String> rollingReadySoon = new ArrayList<>();
        List<String> rollingMarkers = new ArrayList<>();
        for (DailyPlannerState.Task task : state.selectedTasks(now)) {
            if (task.cycle() == DailyPlannerState.Cycle.AFTER_24_HOURS) {
                long readyAt = state.nextResetMillis(task.id(), now);
                long remain = readyAt - now;
                String marker = "rolling:" + task.id() + ":" + readyAt;
                if (readyAt > 0 && remain > 0 && remain <= advance && !REMINDED.contains(marker)) {
                    rollingReadySoon.add(task.name());
                    rollingMarkers.add(marker);
                }
                continue;
            }
            if (state.progress(task.id(), now).count() >= task.goal()) continue;
            long remain = state.nextResetMillis(task.id(), now) - now;
            if (remain > 0 && remain <= advance) {
                String marker = task.cycle() + ":" + DailyPlannerState.key(task, now);
                if (REMINDED.contains(marker)) continue;
                pending.computeIfAbsent(task.cycle(), ignored -> new ArrayList<>()).add(task.name());
            }
        }
        if (pending.isEmpty() && rollingReadySoon.isEmpty()) return;
        if (mc.player == null) return;
        for (var entry : pending.entrySet()) {
            DailyPlannerState.Cycle cycle = entry.getKey();
            String marker = cycle + ":" + DailyPlannerState.key(
                    DailyPlannerState.tasks().stream().filter(task -> task.cycle() == cycle).findFirst().orElseThrow(), now);
            REMINDED.add(marker);
            String label = cycle == DailyPlannerState.Cycle.UTC_DAY ? "UTC" : "Hypixel Eastern";
            mc.player.sendSystemMessage(Component.literal("§d[NSM Dailies] §7" + label
                    + " reset soon. Unfinished: §f" + String.join(", ", entry.getValue())
                    + "§7. §b/nsm dailies"));
        }
        if (!rollingReadySoon.isEmpty()) {
            REMINDED.addAll(rollingMarkers);
            mc.player.sendSystemMessage(Component.literal("§d[NSM Dailies] §7Ready in "
                    + config.reminderMinutes + "m or less: §f" + String.join(", ", rollingReadySoon)
                    + "§7. §b/nsm dailies"));
        }
        if (REMINDED.size() > 120) REMINDED.clear();
    }

    private static boolean enabled() {
        return NsmConfig.INSTANCE.feature(FeatureOptions.DailyPlanner.class).enabled;
    }
}
