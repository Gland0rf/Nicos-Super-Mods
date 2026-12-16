package com.nico.client.configuration.category;

import com.google.gson.annotations.Expose;
import com.mojang.blaze3d.platform.InputConstants;
import com.nico.client.history.WrappedConfig;
import com.nico.client.dailies.DailyPlannerFeature;
import com.nico.client.secretTimer.SecretRoomTimerClient;
import io.github.notenoughupdates.moulconfig.annotations.*;

public final class FeatureOptions {
    private FeatureOptions() { }

    public static class IntegratedWiki {
        // SoftConfig encodes mouse bindings as button - 100 to keep them distinct from SDL keyboard codes.
        private static final int DEFAULT_WIKI_SHORTCUT = InputConstants.MOUSE_BUTTON_RIGHT - 100;

        @Expose
        @ConfigOption(
                name = "Enable",
                desc = "Allows opening the Wiki from inventory items."
        )
        @ConfigEditorBoolean
        public boolean wikiShortcutEnabled = true;

        @Expose
        @ConfigOption(
                name = "Wiki Shortcut",
                desc = "The key or mouse button used with Ctrl."
        )
        @ConfigEditorKeybind(defaultKey = DEFAULT_WIKI_SHORTCUT)
        public int wikiShortcutSdl = DEFAULT_WIKI_SHORTCUT;
    }

    public static class LagMonitor {
        @Expose
        @ConfigOption(
                name = "Enabled",
                desc = "Tracks TPS, ping, jitter and connection stalls."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Show HUD",
                desc = "Displays the Lag Monitor HUD when the current location is enabled below."
        )
        @ConfigEditorBoolean
        public boolean showHud = true;

        @Expose
        @ConfigOption(
                name = "Visibility",
                desc = "Choose where the Lag Monitor is active."
        )
        @Accordion
        public Visibility visibility = new Visibility();

        @Expose
        @ConfigOption(
                name = "Design",
                desc = "Customize the Lag Monitor HUD appearance and which values are shown."
        )
        @Accordion
        public Design design = new Design();

        @Expose
        @ConfigOption(
                name = "Show Warning Titles",
                desc = "Shows title alerts for low TPS, high ping, and connection stalls."
        )
        @ConfigEditorBoolean
        public boolean showTitles = true;

        @Expose
        @ConfigOption(
                name = "Show End Report",
                desc = "Shows a lag report when your dungeon run ends. §4Requires Dungeons visibility to be enabled."
        )
        @ConfigEditorBoolean
        public boolean showEndReport = true;

        @Expose
        @ConfigOption(
                name = "Copy TPS Loss",
                desc = "Copies the estimated TPS time loss to your clipboard after a dungeon run."
        )
        @ConfigEditorBoolean
        public boolean copyTpsLossToClipboard = true;

        public static class Visibility {
            @Expose
            @ConfigOption(
                    name = "Dungeons",
                    desc = "Show and sample the Lag Monitor while you are inside a dungeon."
            )
            @ConfigEditorBoolean
            public boolean showInDungeons = true;

            @Expose
            @ConfigOption(
                    name = "Hypixel Outside Dungeons",
                    desc = "Show and sample the Lag Monitor on Hypixel when you are not inside a dungeon."
            )
            @ConfigEditorBoolean
            public boolean showOnHypixelOutsideDungeons = true;

            @Expose
            @ConfigOption(
                    name = "Other Multiplayer Servers",
                    desc = "Show and sample the Lag Monitor on non-Hypixel multiplayer servers."
            )
            @ConfigEditorBoolean
            public boolean showOnOtherServers = false;
        }

        public static class Design {
            @Expose
            @ConfigOption(
                    name = "Background",
                    desc = "Draw the dark background behind the Lag Monitor."
            )
            @ConfigEditorBoolean
            public boolean showBackground = true;

            @Expose
            @ConfigOption(
                    name = "Background Opacity",
                    desc = "Opacity of the HUD background when Background is enabled."
            )
            @ConfigEditorSlider(
                    minValue = 0,
                    maxValue = 100,
                    minStep = 1
            )
            public int backgroundOpacity = 69;

            @Expose
            @ConfigOption(
                    name = "Accent Bar",
                    desc = "Draw the colored lag-status bar on the left side."
            )
            @ConfigEditorBoolean
            public boolean showAccentBar = true;

            @Expose
            @ConfigOption(
                    name = "Header",
                    desc = "Show the 'Lag Monitor' header."
            )
            @ConfigEditorBoolean
            public boolean showHeader = true;

            @Expose
            @ConfigOption(
                    name = "TPS",
                    desc = "Show the estimated server TPS."
            )
            @ConfigEditorBoolean
            public boolean showTps = true;

            @Expose
            @ConfigOption(
                    name = "Ping",
                    desc = "Show your current connection ping."
            )
            @ConfigEditorBoolean
            public boolean showPing = true;

            @Expose
            @ConfigOption(
                    name = "Jitter",
                    desc = "Show ping variation (jitter)."
            )
            @ConfigEditorBoolean
            public boolean showJitter = true;

            @Expose
            @ConfigOption(
                    name = "Packet Gap",
                    desc = "Show packet-gap time when the connection stalls for at least 0.5 seconds."
            )
            @ConfigEditorBoolean
            public boolean showPacketGap = true;

            @Expose
            @ConfigOption(
                    name = "Diagnosis",
                    desc = "Show the current lag diagnosis, such as Server Lag or Network Lag."
            )
            @ConfigEditorBoolean
            public boolean showDiagnosis = true;

            @Expose
            @ConfigOption(
                    name = "Text Shadow",
                    desc = "Draw a shadow behind HUD text."
            )
            @ConfigEditorBoolean
            public boolean textShadow = true;
        }
    }

    public static class InventoryLayouts {
        @Expose
        @ConfigOption(
                name = "Enable",
                desc = "Enable this mod"
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Auto-finish Layout",
                desc = "Automatically stops the active layout once every inventory slot matches."
        )
        @ConfigEditorBoolean
        public boolean autoDisableWhenComplete = true;

        @Expose
        @ConfigOption(
                name = "Highlight Correct Slots",
                desc = "Shows a green overlay on slots that already contain the correct item."
        )
        @ConfigEditorBoolean
        public boolean showCorrectSlots = true;

        @Expose
        @ConfigOption(
                name = "Match Stack Counts",
                desc = "Requires item stack sizes to match the saved layout exactly."
        )
        @ConfigEditorBoolean
        public boolean matchStackCounts = false;
    }

    public static class MemLeak {

        @Expose
        @ConfigOption(
                name = "Enable",
                desc = "Watch for memory that keeps growing and suggest likely causes.\n"
                        + "§cRequires a restart after changing."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Chat Alerts",
                desc = "Show a chat warning when sustained memory growth is detected."
        )
        @ConfigEditorBoolean
        public boolean chatAlerts = true;

        @Expose
        @ConfigOption(
                name = "Auto-clean Temporary NSM Data",
                desc = "Clear temporary dungeon(player tracking when changing or leaving world.\n"
                        + "§7Keeps wiki caches, PBs, routes, layouts, and settings."
        )
        @ConfigEditorBoolean
        public boolean autoCleanupTransientData = true;

        @Expose
        @ConfigOption(
                name = "Analysis Window",
                desc = "Number of recent minutes used when calculating the memory trend."
        )
        @ConfigEditorSlider(
                minValue = 10,
                maxValue = 120,
                minStep = 5
        )
        public int windowMinutes = 30;

        @Expose
        @ConfigOption(
                name = "Minimum Observation Time (minutes)",
                desc = "How long MemLeak must observe memory before issuing a warning."
        )
        @ConfigEditorSlider(
                minValue = 5,
                maxValue = 60,
                minStep = 5
        )
        public int minimumObservationMinutes = 10;

        @Expose
        @ConfigOption(
                name = "Minimum GC Samples",
                desc = "Minimum number of major garbage collections required before evaluating the trend."
        )
        @ConfigEditorSlider(
                minValue = 3,
                maxValue = 20,
                minStep = 1
        )
        public int minimumSamples = 6;

        @Expose
        @ConfigOption(
                name = "Minimum Memory Growth",
                desc = "Required post-GC heap growth before it is considered suspicious."
        )
        @ConfigEditorSlider(
                minValue = 32,
                maxValue = 1024,
                minStep = 32
        )
        public int minimumGrowthMiB = 128;

        @Expose
        @ConfigOption(
                name = "Minimum Growth Rate",
                desc = "Required memory growth per minute before an alert is generated."
        )
        @ConfigEditorSlider(
                minValue = 1,
                maxValue = 128,
                minStep = 1
        )
        public int minimumGrowthMiBPerMinute = 8;
    }

    public static class PartySafety {
        @Expose
        @ConfigOption(
                name = "Enable",
                desc = "Blocks automatic party transfers through commands like \"!pt\" triggered by a player that just joined."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Window",
                desc = "How many seconds after a player joins that this feature should watch for transfers."
        )
        @ConfigEditorSlider(
                minValue = 1,
                maxValue = 60,
                minStep = 1
        )
        public int checkWindowSeconds = 15;

        @Expose
        @ConfigOption(
                name = "Prefill Party Warning",
                desc = "After blocking a transfer, open chat with a party warning ready to send.\n"
                        + "§7You still have to press Enter yourself."
        )
        @ConfigEditorBoolean
        public boolean prefillPartyWarning = true;
    }

    public static class PartyMemory {
        @Expose
        @ConfigOption(
                name = "Enable",
                desc = "Remember party/Dungeon encounters locally and show your history when a known player joins.\n"
        )
        @ConfigEditorBoolean
        public boolean enabled = true;
    }

    public static class SkyblockWrapped {
        @Expose
        @ConfigOption(
                name = "Wrapped Config File",
                desc = "Choose exactly which Wrapped sections/stats are shown in wrapped_config.json"
        )
        @ConfigEditorButton(buttonText = "Open File")
        public transient Runnable openWrappedConfig = WrappedConfig::openConfigFile;
    }

    public static class RoomStacking {
        @Expose
        @ConfigOption(
                name = "Enabled",
                desc = "Detects when two or more dungeon teammates are in the same room."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Self Title Alert",
                desc = "Shows a title alert when you are stacking."
        )
        @ConfigEditorBoolean
        public boolean showSelfTitleAlert = true;

        @Expose
        @ConfigOption(
                name = "Other Players Chat Alert",
                desc = "Sends a chat message when other players are stacking."
        )
        @ConfigEditorBoolean
        public boolean showOtherStackingChatAlert = true;

        @Expose
        @ConfigOption(
                name = "Copy message to clipboard",
                desc = "Copies the displayed title or chat message to you clipboard."
        )
        @ConfigEditorBoolean
        public boolean copyStackingMessageToClipboard = true;

        @Expose
        @ConfigOption(
                name = "Alert Sounds",
                desc = "Plays a sound when stacking is detected."
        )
        @ConfigEditorBoolean
        public boolean playAlertSounds = true;

        @Expose
        @ConfigOption(
                name = "Include Classes In Chat",
                desc = "Shows dungeon classes next to player names in chat alerts."
        )
        @ConfigEditorBoolean
        public boolean includeClassesInChat = true;

        @Expose
        @ConfigOption(
                name = "Ignore Fairy",
                desc = "Does not alert for players stacked in Fairy room."
        )
        @ConfigEditorBoolean
        public boolean ignoreFairy = true;

        @Expose
        @ConfigOption(
                name = "Ignore Blood",
                desc = "Does not alert for players stacked in Blood room."
        )
        @ConfigEditorBoolean
        public boolean ignoreBlood = true;

        @Expose
        @ConfigOption(
                name = "Disable At Secret Percent",
                desc = "Room stacking alerts stop after this total secret percentage."
        )
        @ConfigEditorSlider(
                minValue = 0,
                maxValue = 100,
                minStep = 1
        )
        public int disableRoomStackingAtSecretPercent = 80;
    }

    public static class SecretRoomTimer {
        @Expose
        @ConfigOption(
                name = "Enabled",
                desc = "Times your personal full-secret clears per dungeon room and saves PBs."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Show Start Message",
                desc = "Sends a chat message when a room timer starts."
        )
        @ConfigEditorBoolean
        public boolean showStartMessage = false;

        @Expose
        @ConfigOption(
                name = "Show Progress Messages",
                desc = "Sends chat progress like 2/5 secrets."
        )
        @ConfigEditorBoolean
        public boolean showProgressMessages = true;

        @Expose
        @ConfigOption(
                name = "Show Completion Message",
                desc = "Sends a chat message when you complete all secrets in a room."
        )
        @ConfigEditorBoolean
        public boolean showCompletionMessage = true;

        @Expose
        @ConfigOption(
                name = "Only Announce New PBs",
                desc = "If enabled, only sends a completion message when the time is a new PB."
        )
        @ConfigEditorBoolean
        public boolean onlyAnnounceNewPbs = false;

        @Expose
        @ConfigOption(
                name = "Display All PBs",
                desc = "Prints all saved secret room PBs in chat."
        )
        @ConfigEditorButton(buttonText = "Display")
        public transient Runnable displayAllPbs = SecretRoomTimerClient::displayAllPbs;

        @Expose
        @ConfigOption(
                name = "Reset Current Room PB",
                desc = "Deletes the saved PB for your current dungeon room."
        )
        @ConfigEditorButton(buttonText = "Reset Current")
        public transient Runnable resetCurrentRoomPb = SecretRoomTimerClient::resetCurrentRoomPb;

        @Expose
        @ConfigOption(
                name = "Reset All PBs",
                desc = "Deletes every saved secret room PB."
        )
        @ConfigEditorButton(buttonText = "Reset All")
        public transient Runnable resetAllPbs = SecretRoomTimerClient::resetAllPbs;
    }

    public static class DailyPlanner {
        @Expose
        @ConfigOption(name = "Enabled", desc = "Track your personal SkyBlock dailies locally.")
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(name = "Auto-complete Dailies", desc = "Watch server chat, titles and completion GUIs. Never performs actions for you.")
        @ConfigEditorBoolean
        public boolean autoComplete = true;

        @Expose
        @ConfigOption(name = "Auto-completion Messages", desc = "Show a short confirmation when NSM detects a finished daily.")
        @ConfigEditorBoolean
        public boolean announceAutoCompletion = true;

        @Expose
        @ConfigOption(name = "Reset Reminders", desc = "Warn before your selected UTC and Eastern daily resets.")
        @ConfigEditorBoolean
        public boolean remindBeforeReset = true;

        @Expose
        @ConfigOption(name = "Reminder Minutes", desc = "Warn this many minutes before a daily reset.")
        @ConfigEditorSlider(minValue = 1, maxValue = 60, minStep = 1)
        public int reminderMinutes = 10;

        @Expose
        @ConfigOption(name = "Open Daily Planner", desc = "Open the checklist and choose tracked tasks.")
        @ConfigEditorButton(buttonText = "Open")
        public transient Runnable openPlanner = DailyPlannerFeature::openScreen;
    }

    public static class MinionProfitOverlay {
        @Expose
        @ConfigOption(
                name = "Enabled",
                desc = "Shows the minion profit overlay while a minion GUI is open."
        )
        @ConfigEditorBoolean
        public boolean enabled = true;

        @Expose
        @ConfigOption(
                name = "Show Upgrade ROI",
                desc = "Shows next-tier upgrade cost, profit gain, and payback time."
        )
        @ConfigEditorBoolean
        public boolean showUpgradeRoi = true;

        @Expose
        @ConfigOption(
                name = "Bazaar Price Mode",
                desc = "Instant Sell is realizable now. Instant Buy is an optimistic benchmark, not an achievable instant sale."
        )
        @ConfigEditorDropdown(
                values = {
                        "Instant Sell",
                        "Instant Buy"
                }
        )
        public int bazaarPriceMode = 0;

        @Expose
        @ConfigOption(name = "Bazaar Tax", desc = "Deduct Bazaar sale tax (set your Bazaar Flipper level).")
        @ConfigEditorDropdown(values = {
                "1.25% (Default)", "1.125% (Flipper I)",
                "1.0% (Flipper II)", "0% (Ignore)"
        })
        public int bazaarTaxMode = 0;
    }

}
