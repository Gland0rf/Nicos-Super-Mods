package com.nico.client.dailies;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.nico.client.utils.AtomicFiles;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** User's local choices and progress */
public final class DailyPlannerStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir()
            .resolve("nicos_super_mods").resolve("dailies.json");
    private final DailyPlannerState state = new DailyPlannerState();

    public DailyPlannerStore() {
        try {
            if (Files.exists(FILE)) {
                try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    Map<String, DailyPlannerState.Progress> stored = GSON.fromJson(reader,
                            new TypeToken<Map<String, DailyPlannerState.Progress>>() { }.getType());
                    state.importProgress(stored, System.currentTimeMillis());
                }
            }
        } catch (Exception exception) {
            System.err.println("[NSM Dailies] Could not load local planner data: " + exception.getMessage());
        }
    }

    public DailyPlannerState state() { return state; }

    public synchronized void save() {
        try {
            AtomicFiles.writeAtomically(FILE, temp -> {
                try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                    GSON.toJson(state.exportProgress(), writer);
                }
            });
        } catch (Exception exception) {
            System.err.println("[NSM Dailies] Could not save local planner data: " + exception.getMessage());
        }
    }
}
