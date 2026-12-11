package com.nico.client.party;

import com.nico.client.configuration.NsmConfig;
import com.nico.client.configuration.category.FeatureOptions;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class PartySafety {
    private static final String WARNING_MESSAGE_PREFIX = "[NSM] Party transfer command from ";
    private static final String WARNING_MESSAGE_SUFFIX = " was intercepted and terminated. Reason: Player joined party and immediately tries to take lead.";

    private static final StackWalker STACK_WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static final PartySafetyTracker TRACKER = new PartySafetyTracker();
    private static final Set<String> PREFILLED_WARNING_PLAYERS = new HashSet<>();

    private PartySafety() { }

    public static synchronized void onSystemChat(Component component) {
        if (component == null || !enabled() || !isHypixel()) return;
        TRACKER.onChat(component.getString(), System.currentTimeMillis(), recentJoinWindowMillis());
    }

    /** @return true when an automatic outgoing command must be cancelled */
    public static synchronized boolean interceptOutgoingCommand(String rawCommand) {
        if (rawCommand == null || !enabled() || !isHypixel()) return false;

        long now = System.currentTimeMillis();
        Optional<PartySafetyTracker.BlockedTransfer> blocked = TRACKER.transferToBlock(
                rawCommand, wasManuallySubmittedFromChat(), now, recentJoinWindowMillis());
        if (blocked.isEmpty()) return false;

        PartySafetyTracker.BlockedTransfer transfer = blocked.get();
        String sourceMod = resolveSourceMod();
        showBlockedWarning(transfer.target(), transfer.joinedAtMillis(), now, transfer.trigger(), sourceMod);
        if (prefillWarningEnabled()) {
            openPrefilledPartyWarning(transfer.target().toLowerCase(Locale.ROOT), sourceMod);
        }
        return true;
    }

    /** Clear state when leaving a server; other parties cannot inherit an old join window. */
    public static synchronized void reset() {
        TRACKER.clear();
        PREFILLED_WARNING_PLAYERS.clear();
    }

    private static boolean enabled() {
        return NsmConfig.INSTANCE.feature(FeatureOptions.PartySafety.class).enabled;
    }

    private static boolean prefillWarningEnabled() {
        return NsmConfig.INSTANCE.feature(FeatureOptions.PartySafety.class).prefillPartyWarning;
    }

    private static long recentJoinWindowMillis() {
        int seconds = NsmConfig.INSTANCE.feature(FeatureOptions.PartySafety.class).checkWindowSeconds;
        return Math.max(1, seconds) * 1_000L;
    }

    private static boolean wasManuallySubmittedFromChat() {
        return STACK_WALKER.walk(frames -> frames.anyMatch(frame -> {
            String className = frame.getClassName();
            return className.equals("net.minecraft.client.gui.screens.ChatScreen")
                    || className.equals("net.minecraft.client.gui.screens.ChatScreen$");
        }));
    }

    private static String resolveSourceMod() {
        try {
            return STACK_WALKER.walk(frames -> frames
                    .map(StackWalker.StackFrame::getDeclaringClass)
                    .filter(PartySafety::isPossibleExternalModClass)
                    .map(PartySafety::findOwningMod)
                    .flatMap(Optional::stream)
                    .filter(container -> !isIgnoredMod(container))
                    .map(container -> container.getMetadata().getName())
                    .filter(name -> name != null && !name.isBlank())
                    .findFirst()
                    .orElse("unknown"));
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    private static boolean isPossibleExternalModClass(Class<?> clazz) {
        String name = clazz.getName();
        return !name.startsWith("com.nico")
                && !name.startsWith("com.mojang")
                && !name.startsWith("net.fabricmc")
                && !name.startsWith("org.spongepowered")
                && !name.startsWith("com.llamalad7.mixinextras")
                && !name.startsWith("io.netty")
                && !name.startsWith("java.")
                && !name.startsWith("javax.")
                && !name.startsWith("jdk.")
                && !name.startsWith("sun.")
                && !name.startsWith("kotlin.")
                && !name.startsWith("org.jetbrains.");
    }

    private static Optional<ModContainer> findOwningMod(Class<?> clazz) {
        String relativeClassPath = clazz.getName().replace('.', '/') + ".class";
        ModContainer found = null;

        for (ModContainer container : FabricLoader.getInstance().getAllMods()) {
            boolean containsClass = false;
            try {
                for (Path root : container.getRootPaths()) {
                    if (Files.exists(root.resolve(relativeClassPath))) {
                        containsClass = true;
                        break;
                    }
                }
            } catch (Throwable ignored) {
                continue;
            }

            if (!containsClass) continue;

            ModContainer topLevel = topLevelContainer(container);
            if (found == null) {
                found = topLevel;
                continue;
            }

            if (!found.getMetadata().getId().equals(topLevel.getMetadata().getId())) {
                return Optional.empty();
            }
        }

        return Optional.ofNullable(found);
    }

    private static ModContainer topLevelContainer(ModContainer container) {
        ModContainer current = container;
        Set<String> visited = new HashSet<>();

        while (visited.add(current.getMetadata().getId())) {
            Optional<ModContainer> parent = current.getContainingMod();
            if (parent.isEmpty()) break;
            current = parent.get();
        }

        return current;
    }

    private static boolean isIgnoredMod(ModContainer container) {
        String id = container.getMetadata().getId();
        return id.equals("nsm")
                || id.equals("minecraft")
                || id.equals("fabricloader")
                || id.equals("fabric-api")
                || id.startsWith("fabric-");
    }

    private static void showBlockedWarning(String targetName, long joinedAt, long now, String trigger, String sourceMod) {
        double joinedSecondsAgo = Math.max(0L, now - joinedAt) / 1000.0;
        String message = String.format(
                Locale.ROOT,
                "[NSM] Blocked automatic party transfer to %s (joined %.1fs ago, trigger: %s, source: %s)",
                targetName,
                joinedSecondsAgo,
                trigger,
                sourceMod
        );

        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> minecraft.gui.hud.getChat().addClientSystemMessage(Component.literal(message)));
    }

    private static void openPrefilledPartyWarning(String playerKey, String sourceMod) {
        String warning = WARNING_MESSAGE_PREFIX + sourceMod + WARNING_MESSAGE_SUFFIX;
        String chatInput = "/pc " + warning;

        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            synchronized (PartySafety.class) {
                if (PREFILLED_WARNING_PLAYERS.contains(playerKey)) return;
                if (!TRACKER.hasRecentJoin(playerKey, System.currentTimeMillis(), recentJoinWindowMillis())) return;

                // Do not replace another open screen or anything the user is already typing.
                if (minecraft.gui.screen() != null) return;

                PREFILLED_WARNING_PLAYERS.add(playerKey);
                minecraft.gui.setScreen(new ChatScreen(chatInput, true));
            }
        });
    }

    private static boolean isHypixel() {
        Minecraft minecraft = Minecraft.getInstance();
        ServerData server = minecraft.getCurrentServer();
        if (server == null || server.ip == null) return false;

        String address = server.ip.toLowerCase(Locale.ROOT).trim();
        int colon = address.indexOf(':');
        if (colon >= 0) {
            address = address.substring(0, colon);
        }

        return address.equals("hypixel.net") || address.endsWith(".hypixel.net");
    }

}
