package com.nico.client.history;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.awt.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class WrappedScreen extends Screen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy");
    private static final long AUTO_ADVANCE_MS = 9_000L;
    private static final long ENTER_ANIMATION_MS = 520L;
    private static final int FOOTER_HEIGHT = 96;

    static final int[][] PALETTES = {
            {0xFF4D00FF, 0xFFFF3D81},
            {0xFF007A5A, 0xFF85E85A},
            {0xFF002F6C, 0xFF17B7FF},
            {0xFF7A1700, 0xFFFFB000},
            {0xFF32115F, 0xFFD35CFF},
            {0xFF00485C, 0xFF25E4C4},
            {0xFF6B003A, 0xFFFF6188},
            {0xFF3B4D00, 0xFFB8EA32}
    };

    private final Screen parent;
    private final YearMonth month;
    private final WrappedStore.WrappedSnapshot snapshot;
    private final WrappedConfig.Settings settings;
    private final List<Slide> slides;

    private int slideIndex;
    private long slideStartedAt;
    private boolean paused;
    private long pausedAt;
    private String exportStatus = "";

    public WrappedScreen(Screen parent, YearMonth month) {
        super(Component.literal("SkyBlock Wrapped"));
        this.parent = parent;
        this.month = month;
        this.snapshot = SkyblockHistoryFeature.snapshot(month);
        this.settings = WrappedConfig.load();
        this.slides = buildSlides(snapshot, settings, SkyblockHistoryFeature.isPartyMemoryEnabled());
        this.slideStartedAt = System.currentTimeMillis();
    }

    @Override
    protected void init() {
        slideIndex = Math.max(0, Math.min(slideIndex, slides.size() - 1));
        slideStartedAt = System.currentTimeMillis();

        int buttonWidth = 116;
        int buttonGap = 8;
        int buttonY = height - 28;
        int left = width / 2 - buttonWidth - buttonGap / 2;

        addRenderableWidget(
                Button.builder(Component.literal("Export as PDF"), button -> exportPdf())
                        .bounds(left, buttonY, buttonWidth, 20)
                        .build()
        );

        addRenderableWidget(
                Button.builder(Component.literal("Open Export Folder"), button -> openExportFolder())
                        .bounds(left + buttonWidth + buttonGap, buttonY, buttonWidth, 20)
                        .build()
        );
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        if (slides.isEmpty()) {
            graphics.fill(0, 0, width, height, 0xFF11131A);
            graphics.centeredText(font, "Wrapped has nothing to show yet.", width / 2, height / 2, 0xFFFFFFFF);
            super.extractRenderState(graphics, mouseX, mouseY, a);
            return;
        }

        long now = System.currentTimeMillis();
        maybeAutoAdvance(now);

        Slide slide = slides.get(slideIndex);
        renderBackground(graphics, slide);
        renderProgress(graphics, now);
        renderSlide(graphics, slide, now, mouseX, mouseY);
        renderNavigationHint(graphics);
        renderExportFolder(graphics);

        super.extractRenderState(graphics, mouseX, mouseY, a);
    }

    private void renderBackground(GuiGraphicsExtractor graphics, Slide slide) {
        int[] palette = PALETTES[Math.floorMod(slide.palette(), PALETTES.length)];
        int top = mix(0xFF10131D, palette[0], 0.30);
        int bottom = mix(0xFF10131D, palette[1], 0.13);

        int strips = Math.max(18, Math.min(48, height / 8));
        for (int i = 0; i < strips; i++) {
            double t = strips <= 1 ? 0.0 : (double) i / (strips - 1);
            int y1 = i * height / strips;
            int y2 = (i + 1) * height / strips + 1;
            graphics.fill(0, y1, width, y2, mix(top, bottom, t));
        }

        graphics.fill(0, 0, width, 3, palette[1]);
        graphics.fill(0, height - 78, width, height, 0x55000000);
    }

    private void renderProgress(GuiGraphicsExtractor graphics, long now) {
        int count = slides.size();
        int gap = 3;
        int left = 12;
        int right = width - 12;
        int available = Math.max(1, right - left - gap * (count - 1));
        int segmentWidth = Math.max(2, available / Math.max(1, count));
        double currentProgress;
        if (slideIndex == slides.size() - 1) {
            currentProgress = 1.0;
        } else {
            long progressNow = paused && pausedAt > 0 ? pausedAt : now;
            currentProgress = clamp01((double) (progressNow - slideStartedAt) / AUTO_ADVANCE_MS);
        }

        int x = left;
        for (int i = 0; i < count; i++) {
            int actualRight = i == count - 1 ? right : x + segmentWidth;
            graphics.fill(x, 8, actualRight, 11, 0x55FFFFFF);
            if (i < slideIndex) {
                graphics.fill(x, 8, actualRight, 11, 0xFFFFFFFF);
            } else if (i == slideIndex) {
                int filled = x + (int) ((actualRight - x) * currentProgress);
                graphics.fill(x, 8, filled, 11, 0xFFFFFFFF);
            }
            x = actualRight + gap;
        }
    }

    private void renderSlide(GuiGraphicsExtractor graphics, Slide slide, long now, int mouseX, int mouseY) {
        double enter = clamp01((double) (now - slideStartedAt) / ENTER_ANIMATION_MS);
        double eased = 1.0 - Math.pow(1.0 - enter, 3.0);
        int offsetY = (int) ((1.0 - eased) * 22.0);
        int alpha = (int) (255 * Math.min(1.0, enter * 1.35));

        if (slide.kind() == SlideKind.TIME) {
            renderTimeSlide(graphics, slide, alpha, mouseX, mouseY);
            return;
        }

        int contentWidth = Math.min(610, Math.max(1, width - 36));
        int left = (width - contentWidth) / 2;
        int top = Math.max(20, height / 2 - 150) + Math.min(7, offsetY);
        int titleY = slide.kicker().isBlank() ? top : top + 16;

        if (!slide.kicker().isBlank()) {
            renderScaledCentered(graphics, slide.kicker().toUpperCase(Locale.ROOT), width / 2, top, 0.95f, withAlpha(0xFFFFFFFF, Math.max(80, alpha * 3 / 4)), true);
        }
        renderScaledCentered(graphics, slide.title(), width / 2, titleY, titleScale(slide.title()), withAlpha(0xFFFFFFFF, Math.max(80, alpha * 3 / 4)), true);

        if (!slide.subtitle().isBlank()) {
            graphics.centeredText(font, font.plainSubstrByWidth(slide.subtitle(), contentWidth), width / 2, titleY + 27,
                    withAlpha(0xFFFFFFFF, Math.max(90, alpha * 4 / 5)));
        }

        if (slide.kind() == SlideKind.INTRO) {
            renderIntro(graphics, titleY + 43, alpha);
            return;
        }

        renderStatGrid(graphics, slide.stats(), left, titleY + (slide.subtitle().isBlank() ? 28 : 43), contentWidth, alpha, 8);
    }

    private void renderIntro(GuiGraphicsExtractor graphics, int y, int alpha) {
        String range = snapshot.start.format(DATE) + "  -  " + snapshot.end.format(DATE);
        graphics.centeredText(font, range, width / 2, y, withAlpha(0xFFDADADA, alpha));
        graphics.centeredText(font, month.format(MONTH) + " in SkyBlock", width / 2, y + 18, withAlpha(0xFFEFEFEF, alpha));

        if (settings.enabled && settings.time.enabled && settings.time.playtime && snapshot.playtimeSeconds > 0) {
            renderScaledCentered(graphics, formatDuration(snapshot.playtimeSeconds), width / 2, y + 48, 1.65f, withAlpha(0xFFFFFFFF, alpha), true);
            graphics.centeredText(font, snapshot.legacyPlaytimeSeconds > 0 ? "estimated playtime" : "tracked playtime",
                    width / 2, y + 68, withAlpha(0xFFEFEFEF, alpha));
        }
    }

    private int renderStatGrid(GuiGraphicsExtractor graphics, List<Stat> stats, int left, int top, int contentWidth, int alpha, int maxStats) {
        int shown = Math.min(maxStats, stats.size());
        if (shown <= 0) {
            graphics.centeredText(font, "Nothing meaningful was recorded for this card.", width / 2, top + 22, withAlpha(0xFFEFEFEF, alpha));
            return top + 48;
        }

        int columns = shown > 1 ? 2 : 1;
        int gap = 5;
        int cardWidth = (contentWidth - gap * (columns - 1)) / columns;
        int rows = (shown + columns - 1) / columns;
        int cardHeight = Math.max(20, Math.min(42, (height - FOOTER_HEIGHT + 16 - top - (rows - 1) * gap) / rows));

        for (int i = 0; i < shown; i++) {
            Stat stat = stats.get(i);
            int column = i % columns;
            int row = i / columns;
            int x = left + column * (cardWidth + gap);
            int y = top + row * (cardHeight + gap);

            graphics.fill(x, y, x + cardWidth, y + cardHeight, withAlpha(0xFF05050A, Math.max(55, alpha / 2)));
            graphics.fill(x, y, x + 3, y + cardHeight, withAlpha(0xFFFFFFFF, Math.max(80, alpha * 3 / 4)));

            String value = font.plainSubstrByWidth(stat.value(), Math.max(20, cardWidth - 18));
            String label = font.plainSubstrByWidth(stat.label(), Math.max(20, cardWidth - 18));
            graphics.text(font, value, x + 10, y + Math.max(1, cardHeight / 4 - 3), withAlpha(0xFFFFFFFF, alpha), true);
            graphics.text(font, label, x + 10, y + cardHeight - 10, withAlpha(0xFFDADADA, Math.max(75, alpha * 4 / 5)), false);
        }

        return top + rows * (cardHeight + gap);
    }

    private void renderTimeSlide(GuiGraphicsExtractor graphics, Slide slide, int alpha, int mouseX, int mouseY) {
        int contentWidth = Math.min(540, width - 24);
        boolean showCalendar = settings.time.daysPlayedHeatmap && !snapshot.playtimeByDay.isEmpty();
        int left = (width - contentWidth) / 2;
        int top = Math.max(20, (height - 330) / 2);
        int bottom = height - FOOTER_HEIGHT + 16;
        int panelTop = top + 43;
        int color = withAlpha(0xFFFFFFFF, alpha);
        renderScaledCentered(graphics, slide.title(), width / 2, top, 1.4f, color, true);
        graphics.centeredText(font, font.plainSubstrByWidth(slide.subtitle(), contentWidth), width / 2, top + 21, color);

        int statWidth = showCalendar ? Math.min(190, contentWidth * 2 / 5) : Math.min(240, contentWidth);
        int statLeft = showCalendar ? left : (width - statWidth) / 2;
        int cardHeight = Math.max(20, Math.min(32, (bottom - panelTop) / Math.max(1, slide.stats().size()) - 3));
        for (int i = 0; i < slide.stats().size(); i++) {
            Stat stat = slide.stats().get(i);
            int y = panelTop + i * (cardHeight + 3);
            graphics.fill(statLeft, y, statLeft + statWidth, y + cardHeight, 0xC80C1018);
            graphics.text(font, font.plainSubstrByWidth(stat.value(), statWidth - 12), statLeft + 6, y + 2, color, true);
            graphics.text(font, font.plainSubstrByWidth(stat.label(), statWidth - 12), statLeft + 6, y + cardHeight - 10,
                    withAlpha(0xFFB4C0CC, alpha), false);
        }
        if (showCalendar) {
            int calendarLeft = slide.stats().isEmpty() ? left : left + statWidth + 12;
            renderHeatmap(graphics, calendarLeft, left + contentWidth, panelTop, bottom, alpha, mouseX, mouseY);
        }
    }

    private void renderHeatmap(GuiGraphicsExtractor graphics, int left, int right, int top, int bottom,
                               int alpha, int mouseX, int mouseY) {
        var calendar = WrappedCalendar.of(snapshot.start, snapshot.end, snapshot.playtimeByDay);
        int center = (left + right) / 2;
        int gap = 2;
        int cellWidth = Math.min(34, (right - left - 12) / 7);
        int rowHeight = Math.max(9, Math.min(23, (bottom - top - 30) / calendar.rows()));
        int gridLeft = center - 7 * cellWidth / 2;
        int gridTop = top + 21;
        int textColor = withAlpha(0xFFFFFFFF, alpha);
        graphics.centeredText(font, calendar.activeDays() + " of " + calendar.days().size() + " days with playtime", center, top, textColor);
        for (int i = 0; i < 7; i++) {
            graphics.centeredText(font, WrappedCalendar.WEEKDAYS.get(i).substring(0, 1),
                    gridLeft + i * cellWidth + cellWidth / 2, top + 10, textColor);
        }
        for (var day : calendar.days()) {
            int x = gridLeft + day.column() * cellWidth;
            int y = gridTop + day.row() * rowHeight;
            graphics.fill(x, y, x + cellWidth - gap, y + rowHeight - 1, day.color());
            graphics.centeredText(font, Integer.toString(day.date().getDayOfMonth()), x + (cellWidth - gap) / 2,
                    y + (rowHeight - 8) / 2, textColor);
            if (mouseX >= x && mouseX < x + cellWidth - gap && mouseY >= y && mouseY < y + rowHeight - 1) {
                String label = day.date().format(DATE) + " · " + formatShortDuration(day.seconds());
                graphics.setTooltipForNextFrame(font, Component.literal(label), mouseX, mouseY);
            }
        }
        int legendY = gridTop + calendar.rows() * rowHeight + 2;
        int legendWidth = WrappedCalendar.LEGEND.stream().mapToInt(label -> font.width(label) + 12).sum();
        int x = center - legendWidth / 2;
        for (int i = 0; i < WrappedCalendar.LEGEND.size(); i++) {
            String label = WrappedCalendar.LEGEND.get(i);
            graphics.fill(x, legendY, x + 6, legendY + 6, WrappedCalendar.legendColor(i));
            graphics.text(font, label, x + 8, legendY - 1, textColor, false);
            x += font.width(label) + 12;
        }
    }

    private void renderNavigationHint(GuiGraphicsExtractor graphics) {
        String hint = paused
                ? "◀ / ▶ navigate   •   SPACE next   •   P resume   •   ESC close"
                : "◀ / ▶ navigate   •   SPACE next   •   P pause   •   click sides";
        int footerTop = height - FOOTER_HEIGHT;
        graphics.centeredText(font, (slideIndex + 1) + " / " + slides.size(), width / 2, footerTop + 21, 0x99FFFFFF);
        graphics.centeredText(font, hint, width / 2, footerTop + 34, 0xCCFFFFFF);
    }

    private void renderExportFolder(GuiGraphicsExtractor graphics) {
        String location = WrappedPdfExporter.exportDirectory().toString();
        int footerTop = height - FOOTER_HEIGHT;
        String visiblePath = font.plainSubstrByWidth("Export folder: " + location, Math.max(120, width - 36));
        graphics.centeredText(font, visiblePath, width / 2, footerTop + 55, 0xFFB8B8C4);


        if (!exportStatus.isBlank()) {
            int color = exportStatus.startsWith("Saved") || exportStatus.startsWith("Opened")
                    ? 0xFFB9F6C5
                    : 0xFFFFB8B8;
            String visibleStatus = font.plainSubstrByWidth(exportStatus, Math.max(120, width - 36));
            graphics.centeredText(font, visibleStatus, width / 2, footerTop + 44, color);
        }
    }

    private void maybeAutoAdvance(long now) {
        if (paused || slides.size() <= 1 || slideIndex >= slides.size() - 1) return;
        if (now - slideStartedAt >= AUTO_ADVANCE_MS) setSlide(slideIndex + 1);
    }

    static List<Slide> buildSlides(WrappedStore.WrappedSnapshot snapshot, WrappedConfig.Settings settings, boolean memory) {
        List<Slide> result = new ArrayList<>();
        if (!settings.enabled) {
            result.add(new Slide("SKYBLOCK WRAPPED", "Display disabled", "Enable Wrapped in NSM settings.", List.of(), 0, SlideKind.INTRO));
            return result;
        }

        int palette = 0;
        result.add(new Slide("Your Skyblock", "Wrapped", "A recap built from your SkyBlock history.",
                List.of(), palette++, SlideKind.INTRO));

        // TIME
        if (settings.time.enabled) {
            List<Stat> stats = new ArrayList<>();
            String period = dateRange(snapshot);
            boolean showSessions = settings.time.numberOfSessions || settings.time.longestSession || settings.time.averageSessionLength;
            if (settings.time.playtime) stats.add(new Stat(playtimeLabel(snapshot), formatDuration(snapshot.playtimeSeconds)));
            if (snapshot.sessions > 0) {
                if (settings.time.numberOfSessions) stats.add(new Stat("Recorded sessions", formatCount(snapshot.sessions)));
                if (settings.time.longestSession) stats.add(new Stat("Longest session", formatShortDuration(snapshot.longestSessionSeconds)));
                if (settings.time.averageSessionLength) stats.add(new Stat("Average session", formatShortDuration(snapshot.averageSessionSeconds())));
            } else if (showSessions && snapshot.legacyPlaytimeSeconds > 0) {
                period = "Session details unavailable for this month";
            }
            if (!stats.isEmpty() || settings.time.daysPlayedHeatmap && snapshot.playtimeSeconds > 0
                    || showSessions && snapshot.legacyPlaytimeSeconds > 0) {
                result.add(new Slide("", "SkyBlock playtime", period, stats, palette++, SlideKind.TIME));
            }
        }

        var transactions = snapshot.transactions;
        if (settings.financials.enabled && transactions.hasActivity()) {
            List<Stat> stats = new ArrayList<>();
            if (settings.financials.coinsEarned) stats.add(new Stat("Recorded sale proceeds", formatCoins(transactions.earned)));
            if (settings.financials.coinsSpent) stats.add(new Stat("Recorded purchase costs", formatCoins(transactions.spent)));
            if (settings.financials.netCoinChange) stats.add(new Stat("Net from recorded trades", signedCoins(transactions.net())));
            if (settings.financials.mostExpensiveBuy && transactions.largestBuy.signum() > 0) {
                stats.add(new Stat("Largest recorded purchase", formatCoins(transactions.largestBuy) + subjectSuffix(transactions.largestBuyItem)));
            }
            if (!stats.isEmpty()) {
                result.add(new Slide("", "Financials", "Sales and purchases detected from transaction messages.", stats, palette++, SlideKind.STANDARD));
            }
        }

        // MOST USED ITEMS, PETS, ARMOR
        if (settings.mostUsed.enabled && (!snapshot.armorSetSeconds.isEmpty() || !snapshot.petSeconds.isEmpty() || !snapshot.itemSeconds.isEmpty())) {
            List<Stat> stats = new ArrayList<>();
            if (settings.mostUsed.armorSet && !snapshot.armorSetSeconds.isEmpty()) {
                stats.add(usedStat("Armor setup", snapshot.armorSetSeconds));
            }
            if (settings.mostUsed.bestFriendPet && !snapshot.petSeconds.isEmpty()) {
                stats.add(usedStat("Most active pet", snapshot.petSeconds));
            }
            if (settings.mostUsed.item && !snapshot.itemSeconds.isEmpty()) {
                stats.add(usedStat("Most held item", snapshot.itemSeconds));
            }
            if (!stats.isEmpty()) result.add(new Slide("", "Your favorite companions", "", stats, palette++, SlideKind.STANDARD));
        }

        if (settings.dungeons.enabled && (snapshot.dungeonRuns > 0 || snapshot.dungeonDeaths > 0)) {
            List<Stat> stats = new ArrayList<>();
            if (settings.dungeons.runs) stats.add(new Stat("Runs", formatCount(snapshot.dungeonRuns)));
            if (settings.dungeons.failedRuns) stats.add(new Stat("Failed runs", formatCount(snapshot.dungeonFailedRuns)));
            if (settings.dungeons.deaths) stats.add(new Stat("Deaths", formatCount(snapshot.dungeonDeaths)));
            if (settings.dungeons.mostPlayedFloor && !snapshot.dungeonFloorRuns.isEmpty()) {
                stats.add(new Stat("Most played floor", snapshot.topInt(snapshot.dungeonFloorRuns)));
            }
            if (settings.dungeons.fastestRun && snapshot.fastestDungeonSeconds > 0) {
                stats.add(new Stat("Fastest run", formatShortDuration(snapshot.fastestDungeonSeconds)));
            }
            if (memory) {
                if (settings.dungeons.uniquePlayersPlayedWith) stats.add(new Stat("Unique teammates", formatCount(snapshot.dungeonTeammateRuns.size())));
                if (settings.dungeons.playerPlayedWithMost && !snapshot.dungeonTeammateRuns.isEmpty()) {
                    stats.add(new Stat("Dungeon partner", topWithCount(snapshot.dungeonTeammateRuns)));
                }
                if (settings.dungeons.reunion && !snapshot.dungeonReunionGapDays.isEmpty()) {
                    Map.Entry<String, Integer> reunion = snapshot.dungeonReunionGapDays.entrySet().stream()
                            .max(Map.Entry.comparingByValue()).orElse(null);
                    if (reunion != null) stats.add(new Stat("Reunion", reunion.getKey() + " · " + reunion.getValue() + "d apart"));
                }
            }
            if (!stats.isEmpty()) result.add(new Slide("", "The Catacombs", "", stats, palette++, SlideKind.STANDARD));
        }

        if (settings.slayers.enabled && snapshot.slayerBosses > 0) {
            List<Stat> stats = new ArrayList<>();
            if (settings.slayers.bossesKilled) stats.add(new Stat("Quest completions", formatCount(snapshot.slayerBosses)));
            if (settings.slayers.mostPlayedSlayer && !snapshot.slayerBossesByType.isEmpty()) {
                stats.add(new Stat("Most played Slayer", snapshot.topInt(snapshot.slayerBossesByType)));
            }
            if (settings.slayers.fastestBoss && !snapshot.fastestSlayerMillis.isEmpty()) {
                Map.Entry<String, Long> fastest = snapshot.fastestSlayerMillis.entrySet().stream()
                        .filter(entry -> entry.getValue() != null && entry.getValue() > 0)
                        .min(Map.Entry.comparingByValue()).orElse(null);
                if (fastest != null) stats.add(new Stat("Fastest boss", fastest.getKey() + " · " + formatMillis(fastest.getValue())));
            }
            if (settings.slayers.rngDrops && snapshot.slayerRngDrops > 0) {
                stats.add(new Stat("Confirmed RNG drops", formatCount(snapshot.slayerRngDrops)));
            }
            if (!stats.isEmpty()) result.add(new Slide("", "Slayers", "", stats, palette++, SlideKind.STANDARD));
        }

        // MINING, min 50 ores mined, 1 commission, or forge used
        if (settings.mining.enabled && (sumLong(snapshot.minedResources) >= 50 || snapshot.commissionsCompleted > 0 || snapshot.forgeBusySeconds > 0)) {
            List<Stat> stats = new ArrayList<>();
            if (settings.mining.mostMinedResource && !snapshot.minedResources.isEmpty()) {
                stats.add(new Stat("Most mined resource", snapshot.topLong(snapshot.minedResources)));
            }
            if (settings.mining.commissionsCompleted) stats.add(new Stat("Commissions", formatCount(snapshot.commissionsCompleted)));
            if (settings.mining.forgeWorkingTime && snapshot.forgeBusySeconds > 0) {
                stats.add(new Stat("Forge working time", formatDuration(snapshot.forgeBusySeconds)));
            }
            if (!stats.isEmpty()) result.add(new Slide("", "Mining", "", stats, palette++, SlideKind.STANDARD));
        }

        // FARMING, min 100 crops broken, 1 contest, or 1 pest killed
        if (settings.farming.enabled && (snapshot.cropsBroken >= 100 || snapshot.jacobContests > 0 || snapshot.pestsKilled > 0)) {
            List<Stat> stats = new ArrayList<>();
            if (settings.farming.cropsBroken) stats.add(new Stat("Crops broken", formatCount(snapshot.cropsBroken)));
            String crop = snapshot.farmedCrops.entrySet().stream()
                    .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null && entry.getValue() > 0)
                    .filter(entry -> !entry.getKey().matches("(?i)\\(?unknown\\)?"))
                    .max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("");
            if (settings.farming.mostFarmedCrop && !crop.isBlank()) stats.add(new Stat("Favorite crop", crop));
            if (settings.farming.jacobContestsEntered) stats.add(new Stat("Jacob's contests", formatCount(snapshot.jacobContests)));
            if (settings.farming.pestsKilled) stats.add(new Stat("Pests cleared", formatCount(snapshot.pestsKilled)));
            if (!stats.isEmpty()) result.add(new Slide("", "Farming", "", stats, palette++, SlideKind.STANDARD));
        }

        long fishingSeconds = snapshot.waterFishingSeconds + snapshot.lavaFishingSeconds;
        if (settings.fishing.enabled && (fishingSeconds > 0 || snapshot.seaCreaturesCaught > 0 || snapshot.fishingDeaths > 0)) {
            List<Stat> stats = new ArrayList<>();
            if (settings.fishing.preferredWaterOrLava && fishingSeconds > 0) {
                String preference = snapshot.lavaFishingSeconds > snapshot.waterFishingSeconds ? "Lava" : "Water";
                long preferred = Math.max(snapshot.lavaFishingSeconds, snapshot.waterFishingSeconds);
                long percentage = Math.round(preferred * 100.0 / fishingSeconds);
                stats.add(new Stat("Preferred fishing", preference + " · " + percentage + "%"));
            }
            if (settings.fishing.seaCreaturesCaught) stats.add(new Stat("Sea creatures caught", formatCount(snapshot.seaCreaturesCaught)));
            if (settings.fishing.rareSeaCreatureCount) stats.add(new Stat("Rare sea creatures caught", formatCount(snapshot.rareSeaCreatures)));
            if (settings.fishing.deaths) stats.add(new Stat("Deaths to sea creatures", formatCount(snapshot.fishingDeaths)));
            String subtitle = fishingSeconds > 0 ? formatShortDuration(fishingSeconds) + " with a bobber in water or lava" : "";
            if (!stats.isEmpty()) result.add(new Slide("", "Fishing", subtitle, stats, palette++, SlideKind.STANDARD));
        }

        // FORAGING, min 50 logs broken
        if (settings.foraging.enabled && snapshot.logsBroken >= 50) {
            List<Stat> stats = new ArrayList<>();
            if (settings.foraging.logsBroken) stats.add(new Stat("Logs broken", formatCount(snapshot.logsBroken)));
            if (settings.foraging.mostChoppedWood && !snapshot.choppedWoods.isEmpty()) {
                stats.add(new Stat("Most chopped wood", snapshot.topLong(snapshot.choppedWoods)));
            }
            if (!stats.isEmpty()) result.add(new Slide("", "Foraging", "", stats, palette++, SlideKind.STANDARD));
        }

        // KUUDRA, min 1 run
        if (settings.kuudra.enabled && snapshot.kuudraRuns > 0) {
            List<Stat> stats = new ArrayList<>();
            if (settings.kuudra.runs) stats.add(new Stat("Runs", formatCount(snapshot.kuudraRuns)));
            if (settings.kuudra.failedRuns) stats.add(new Stat("Failed runs", formatCount(snapshot.kuudraFailedRuns)));
            if (settings.kuudra.favoriteTier && !snapshot.kuudraTierRuns.isEmpty()) stats.add(new Stat("Most played tier", snapshot.topInt(snapshot.kuudraTierRuns)));
            if (settings.kuudra.fastestRun && snapshot.fastestKuudraSeconds > 0) stats.add(new Stat("Fastest clear", formatShortDuration(snapshot.fastestKuudraSeconds)));
            if (settings.kuudra.slowestRun && snapshot.slowestKuudraSeconds > 0) stats.add(new Stat("Slowest clear", formatShortDuration(snapshot.slowestKuudraSeconds)));
            if (!stats.isEmpty()) result.add(new Slide("", "Kuudra", "", stats, palette++, SlideKind.STANDARD));
        }

        // TIMED EVENTS, min 1 participation
        if (settings.timedEvents.enabled && settings.timedEvents.eventsParticipatedIn && !snapshot.timedEventInstances.isEmpty()) {
            List<Stat> stats = snapshot.timedEventInstances.entrySet().stream()
                    .map(entry -> Map.entry(entry.getKey(), entry.getValue().size()))
                    .sorted(Map.Entry.<String, Integer>comparingByValue()
                            .reversed()
                            .thenComparing(Map.Entry::getKey))
                    .limit(8)
                    .map(entry -> new Stat(
                            eventCountLabel(entry.getKey()) + " · " + formatCount(entry.getValue()),
                            entry.getKey()
                    ))
                    .toList();
            result.add(new Slide("", "Events", "", stats, palette++, SlideKind.STANDARD));
        }

        // RIFT, at least motes spent or earned, or death
        if (settings.rift.enabled && (snapshot.riftMotesEarned > 0 || snapshot.riftMotesSpent > 0 || !snapshot.riftDeathsByCause.isEmpty())) {
            List<Stat> stats = new ArrayList<>();
            if (settings.rift.motesEarned && snapshot.riftMotesEarned > 0) stats.add(new Stat("Motes gained", formatCount(snapshot.riftMotesEarned)));
            if (settings.rift.motesSpent && snapshot.riftMotesSpent > 0) stats.add(new Stat("Motes lost or spent", formatCount(snapshot.riftMotesSpent)));
            if (settings.rift.deathsByMob && !snapshot.riftDeathsByCause.isEmpty()) stats.add(new Stat("Top death cause", topWithCount(snapshot.riftDeathsByCause)));
            if (!stats.isEmpty()) result.add(new Slide("", "The Rift", "", stats, palette++, SlideKind.STANDARD));
        }

        // Memory, chat messages
        if (settings.other.enabled) {
            List<Stat> stats = new ArrayList<>();
            if (memory && settings.other.uniquePlayersEncountered) stats.add(new Stat("Unique familiar players", formatCount(snapshot.encounterDays.size())));
            if (memory && settings.other.recurringPlayers) {
                long recurring = snapshot.encounterDays.values().stream().filter(value -> value != null && value >= 2).count();
                stats.add(new Stat("Recurring players", formatCount(recurring)));
            }
            if (memory && settings.other.regularPlayers) {
                long regulars = snapshot.encounterDays.values().stream().filter(value -> value != null && value >= 5).count();
                stats.add(new Stat("Seen on 5+ days", formatCount(regulars)));
            }

            if (memory && settings.other.playerSeenMost && !snapshot.encounteredPlayers.isEmpty()) stats.add(new Stat("Most encountered", topWithCount(snapshot.encounteredPlayers)));
            if (memory && settings.other.dungeonPartner && !snapshot.dungeonTeammateRuns.isEmpty()) stats.add(new Stat("Dungeon partner", topWithCount(snapshot.dungeonTeammateRuns)));
            if (memory && settings.other.reunion && !snapshot.reunionGapDays.isEmpty()) {
                Map.Entry<String, Integer> reunion = snapshot.reunionGapDays.entrySet().stream()
                        .max(Map.Entry.comparingByValue()).orElse(null);
                if (reunion != null) stats.add(new Stat("Longest reunion", reunion.getKey() + " · " + reunion.getValue() + "d apart"));
            }
            if (settings.other.chatMessagesSent) stats.add(new Stat("Chat messages sent", formatCount(snapshot.chatMessagesSent)));
            if (!stats.isEmpty()) {
                result.add(new Slide("", memory ? "Social" : "Other", memory ? "Your SkyBlock history was not solo." : "A few things outside the grind.", stats, palette++, SlideKind.STANDARD));
            }
        }

        List<Stat> ending = new ArrayList<>();
        if (settings.time.enabled && settings.time.playtime) ending.add(new Stat(playtimeLabel(snapshot), formatDuration(snapshot.playtimeSeconds)));
        if (settings.financials.enabled && settings.financials.netCoinChange && transactions.hasActivity()) {
            ending.add(new Stat("Net from recorded trades", signedCoins(transactions.net())));
        }
        String secondHome = snapshot.topLong(snapshot.areaSeconds);
        if (!secondHome.isBlank()) ending.add(new Stat("Second home", secondHome));
        result.add(new Slide("That was your Skyblock!", "See you next time.", dateRange(snapshot), ending, palette++, SlideKind.STANDARD));

        return result;
    }

    private static String eventCountLabel(String event) {
        return switch (event) {
            case "Dark Auction" -> "Visits";
            case "Bingo" -> "Months with profile activity";
            case "Hoppity's Hunt" -> "SkyBlock years with egg finds";
            case "Mythological Ritual" -> "SkyBlock years with burrows dug";
            case "Season of Jerry", "Spooky Festival" -> "SkyBlock years observed";
            default -> "Event records";
        };
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            if (event.x() < width * 0.38) previousSlide();
            else nextSlide();
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        int shortcutKey = event.shortcutKey();
        if (key == InputConstants.KEY_RIGHT || shortcutKey == 'd' || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            nextSlide();
            return true;
        }
        if (key == InputConstants.KEY_LEFT || shortcutKey == InputConstants.KEYCODE_A) {
            previousSlide();
            return true;
        }
        if (key == InputConstants.KEY_SPACE) {
            nextSlide();
            return true;
        }
        if (shortcutKey == 'p') {
            togglePause();
            return true;
        }
        if (key == InputConstants.KEY_HOME) {
            setSlide(0);
            return true;
        }
        if (key == InputConstants.KEY_END) {
            setSlide(slides.size() - 1);
            return true;
        }
        return super.keyPressed(event);
    }

    private void togglePause() {
        long now = System.currentTimeMillis();
        if (paused) {
            slideStartedAt +=Math.max(0L, now - pausedAt);
            paused = false;
            pausedAt = 0L;
        } else {
            paused = true;
            pausedAt = now;
        }
    }

    private void nextSlide() {
        if (slideIndex >= slides.size() - 1) return;
        setSlide(slideIndex + 1);
    }

    private void previousSlide() {
        if (slideIndex <= 0) return;
        setSlide(slideIndex - 1);
    }

    private void setSlide(int index) {
        slideIndex = Math.max(0, Math.min(index, slides.size() - 1));
        slideStartedAt = System.currentTimeMillis();
        paused = false;
        pausedAt = 0L;
    }

    private void exportPdf() {
        try {
            Path exported = WrappedPdfExporter.export(month, snapshot, slides, settings);
            exportStatus = "Saved: " + exported.getFileName();
        } catch (IOException exception) {
            System.err.println("[NSM Wrapped] Could not export PDF: " + exception.getMessage());
            exportStatus = "Export failed: " + exception.getMessage();
        }
    }

    private void openExportFolder() {
        try {
            Path directory = WrappedPdfExporter.ensureExportDirectory();
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                exportStatus = "Could not open export folder on this system";
                return;
            }
            Desktop.getDesktop().open(directory.toFile());
            exportStatus = "Opened: config/nicos_super_mods/wrapped_exports";
        } catch (Exception exception) {
            System.err.println("[NSM Wrapped] Could not open export folder: " + exception.getMessage());
            exportStatus = "Could not open export folder";
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void renderScaledCentered(GuiGraphicsExtractor graphics, String text, int centerX, int y, float scale, int color, boolean shadow) {
        if (text == null || text.isBlank()) return;
        String visible = font.plainSubstrByWidth(text, Math.max(40, (int) ((width - 36) / Math.max(0.1f, scale))));
        float logicalWidth = font.width(visible);
        graphics.pose().pushMatrix();
        graphics.pose().translate(centerX - logicalWidth * scale / 2.0f, y);
        graphics.pose().scale(scale, scale);
        graphics.text(font, visible, 0, 0, color, shadow);
        graphics.pose().popMatrix();
    }

    private float titleScale(String text) {
        int length = text == null ? 0 : text.length();
        if (length <= 13) return 2.35f;
        if (length <= 20) return 1.85f;
        return 1.45f;
    }

    private static String playtimeLabel(WrappedStore.WrappedSnapshot snapshot) {
        return snapshot.legacyPlaytimeSeconds > 0 ? "Estimated playtime" : "Playtime";
    }

    private static String dateRange(WrappedStore.WrappedSnapshot snapshot) {
        return snapshot.start.format(DATE) + " - " + snapshot.end.format(DATE);
    }

    private static Stat usedStat(String label, Map<String, Long> map) {
        Map.Entry<String, Long> top = map.entrySet().stream()
                .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank())
                .max(Map.Entry.comparingByValue()).orElse(null);
        if (top == null) return new Stat(label, "Unknown");
        return new Stat(label, top.getKey() + " · " + formatDuration(top.getValue()));
    }

    private static String topWithCount(Map<String, Integer> map) {
        Map.Entry<String, Integer> top = map.entrySet().stream()
                .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank())
                .max(Map.Entry.comparingByValue()).orElse(null);
        return top == null ? "Unknown" : top.getKey() + " · " + formatCount(top.getValue());
    }

    private static long sumLong(Map<String, Long> values) {
        long total = 0L;
        for (Long value : values.values()) if (value != null && value > 0) total += value;
        return total;
    }

    private static String subjectSuffix(String subject) {
        return subject == null || subject.isBlank() ? "" : " · " + subject;
    }

    private static String formatCount(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    private static String formatCoins(BigDecimal value) {
        BigDecimal abs = value.abs();
        if (abs.compareTo(BigDecimal.valueOf(1_000_000_000L)) >= 0) return compactCoins(value, 9) + "b";
        if (abs.compareTo(BigDecimal.valueOf(1_000_000L)) >= 0) return compactCoins(value, 6) + "m";
        if (abs.compareTo(BigDecimal.valueOf(1_000L)) >= 0) return compactCoins(value, 3) + "k";
        return value.stripTrailingZeros().toPlainString();
    }

    private static String signedCoins(BigDecimal value) {
        return (value.signum() > 0 ? "+" : "") + formatCoins(value);
    }

    private static String compactCoins(BigDecimal value, int places) {
        return value.movePointLeft(places).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    static String formatDuration(long seconds) {
        if (seconds <= 0) return "0s";
        long days = seconds / 86_400L;
        long hours = (seconds % 86_400L) / 3_600L;
        long minutes = (seconds % 3_600L) / 60L;
        if (days > 0) return days + "d " + hours + "h " + minutes + "m";
        if (hours > 0) return hours + "h " + minutes + "m";
        return formatShortDuration(seconds);
    }

    private static String formatShortDuration(long seconds) {
        if (seconds <= 0) return "0s";
        long minutes = seconds / 60L;
        long remainder = seconds % 60L;
        return minutes > 0 ? minutes + "m " + remainder + "s" : remainder + "s";
    }

    private static String formatMillis(long millis) {
        if (millis <= 0) return "-";
        long seconds = millis / 1000L;
        long tenths = (millis % 1000L) / 100L;
        return seconds + "." + tenths + "s";
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    private static int mix(int from, int to, double t) {
        double clamped = clamp01(t);
        int fr = (from >> 16) & 0xFF;
        int fg = (from >> 8) & 0xFF;
        int fb = from & 0xFF;
        int tr = (to >> 16) & 0xFF;
        int tg = (to >> 8) & 0xFF;
        int tb = to & 0xFF;
        int r = (int) Math.round(fr + (tr - fr) * clamped);
        int g = (int) Math.round(fg + (tg - fg) * clamped);
        int b = (int) Math.round(fb + (tb - fb) * clamped);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    enum SlideKind {
        INTRO,
        TIME,
        STANDARD
    }

    record Stat(String label, String value) { }

    record Slide(
            String kicker,
            String title,
            String subtitle,
            List<Stat> stats,
            int palette,
            SlideKind kind
    ) { }
}
