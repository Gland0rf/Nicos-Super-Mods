package com.nico.client.dailies;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Compact manual checklist. No auto-clicking, sending commands, or inventory interaction. */
public final class DailyPlannerScreen extends Screen {
    private static final int ROW_HEIGHT = 29;
    private final Screen parent;
    private boolean manage;
    private int page;

    public DailyPlannerScreen(Screen parent) {
        super(Component.literal("NSM Daily Planner"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        List<DailyPlannerState.Task> tasks = visibleTasks();
        int count = rowsPerPage();
        page = Math.max(0, Math.min(page, pageCount(tasks.size(), count) - 1));
        int left = (width - panelWidth()) / 2;
        int right = left + panelWidth();
        int first = page * count;
        long now = System.currentTimeMillis();
        DailyPlannerState state = DailyPlannerFeature.state();

        for (int i = first; i < Math.min(tasks.size(), first + count); i++) {
            DailyPlannerState.Task task = tasks.get(i);
            int y = 68 + (i - first) * ROW_HEIGHT;
            int x = right - 133;
            if (manage) {
                boolean selected = state.progress(task.id(), now).selected();
                addRenderableWidget(Button.builder(Component.literal(selected ? "Shown" : "Hidden"), button -> {
                    DailyPlannerFeature.setSelected(task.id(), !selected);
                    rebuildWidgets();
                }).bounds(x - 1, y, 60, 20).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal(task.id().equals("dungeons") ? "-1m" : "-"), button -> {
                    DailyPlannerFeature.adjust(task.id(), task.id().equals("dungeons") ? -60 : -1);
                    rebuildWidgets();
                }).bounds(x + 9, y, 36, 20).build());
                addRenderableWidget(Button.builder(Component.literal(task.id().equals("dungeons") ? "+1m" : "+"), button -> {
                    DailyPlannerFeature.adjust(task.id(), task.id().equals("dungeons") ? 60 : 1);
                    rebuildWidgets();
                }).bounds(x + 99, y, 32, 20).build());
            }
        }
        addRenderableWidget(Button.builder(Component.literal(manage ? "Checklist" : "Choose Tasks"), button -> {
            manage = !manage;
            page = 0;
            rebuildWidgets();
        }).bounds(left, height - 32, 106, 20).build());
        addRenderableWidget(Button.builder(Component.literal("<"), button -> {
            page = Math.max(0, page - 1);
            rebuildWidgets();
        }).bounds(width / 2 - 77, height - 32, 26, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Close"), button -> onClose())
                .bounds(width / 2 - 44, height - 32, 88, 20).build());
        addRenderableWidget(Button.builder(Component.literal(">"), button -> {
            page = Math.min(pageCount(visibleTasks().size(), rowsPerPage()) - 1, page + 1);
            rebuildWidgets();
        }).bounds(width / 2 + 51, height - 32, 26, 20).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xF0101218);
        graphics.centeredText(font, title, width / 2, 12, 0xFFFFFFFF);
        graphics.centeredText(font, manage ? "Choose which tasks appear on your checklist" :
                        "Click + / - to adjust progress.",
                width / 2, 28, 0xFFB9B8CF);
        List<DailyPlannerState.Task> tasks = visibleTasks();
        DailyPlannerState state = DailyPlannerFeature.state();
        long now = System.currentTimeMillis();
        int left = (width - panelWidth()) / 2;
        int count = rowsPerPage();
        int first = page * count;
        for (int i = first; i < Math.min(tasks.size(), first + count); i++) {
            DailyPlannerState.Task task = tasks.get(i);
            DailyPlannerState.Progress progress = state.progress(task.id(), now);
            int y = 68 + (i - first) * ROW_HEIGHT;
            graphics.fill(left, y - 2, left + panelWidth(), y + 24, 0xC9272B36);
            graphics.fill(left, y - 2, left + 3, y + 24,
                    progress.count() == task.goal() ? 0xFF6CE6A1 : 0xFF9A74EF);
            String name = task.name();
            if (name.length() > 28) name = name.substring(0, 27) + "...";
            graphics.text(font, name, left + 9, y + 1, 0xFFF1F1F4, true);
            String details = task.category();
            details += task.autoTrack() ? " | auto" : " | manual";
            if (task.cycle() == DailyPlannerState.Cycle.AFTER_24_HOURS) {
                long reset = state.nextResetMillis(task.id(), now);
                details += reset < 0 ? " | 24h cooldown"
                        : (task.id().equals("experiments") ? " | est. " : " | ready ") + DailyPlannerState.countdown(reset - now);
            } else {
                details += " | " + (task.cycle() == DailyPlannerState.Cycle.UTC_DAY ? "UTC" : "ET")
                        + " " + DailyPlannerState.countdown(state.nextResetMillis(task.id(), now) - now);
            }
            graphics.text(font, details, left + 9, y + 13, 0xFFAAA5BC, true);
            if (!manage) {
                String value = task.id().equals("dungeons")
                        ? (progress.count() / 60) + "m/30m"
                        : progress.count() + "/" + task.goal();
                int x = left + panelWidth() - 83;
                graphics.text(font, value, x, y + 5,
                        progress.count() == task.goal() ? 0xFF62ECAD : 0xFFFFFFFF, true);
            }
        }
        if (tasks.isEmpty()) {
            graphics.centeredText(font, "No tasks selected. Use Choose Tasks to add some.",
                    width / 2, height / 2, 0xFFCCCCCC);
        }
        graphics.centeredText(font, (page + 1) + " / " + pageCount(tasks.size(), count),
                width / 2, height - 48, 0xFF9999AA);
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    private List<DailyPlannerState.Task> visibleTasks() {
        return manage ? DailyPlannerState.tasks() : DailyPlannerFeature.state().selectedTasks(System.currentTimeMillis());
    }

    private int panelWidth() { return Math.min(Math.max(1, width - 28), 570); }
    private int rowsPerPage() { return Math.max(1, (height - 125) / ROW_HEIGHT); }
    private static int pageCount(int entries, int rows) { return Math.max(1, (entries + rows - 1) / rows); }

    @Override
    public void onClose() {
        DailyPlannerFeature.save();
        Minecraft.getInstance().gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
