package com.nico.client.recruit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.nico.client.utils.AtomicFiles;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Keep the credential separate from ordinary settings, command history and logs. */
public final class RecruitStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Pattern KEY = Pattern.compile("[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private final Path directory;

    public RecruitStore(Path directory) {
        this.directory = directory;
    }

    public RecruitFilters loadFilters() throws IOException {
        Path file = directory.resolve("recruiter_filters.json");
        if (!Files.exists(file)) return RecruitFilters.defaults();
        try {
            RecruitFilters filters = GSON.fromJson(Files.readString(file), RecruitFilters.class);
            if (filters == null) throw new IllegalArgumentException();
            return filters;
        } catch (RuntimeException exception) {
            throw new IOException("Invalid recruiter filters");
        }
    }

    public void saveFilters(RecruitFilters filters) throws IOException {
        AtomicFiles.writeStringAtomically(directory.resolve("recruiter_filters.json"), GSON.toJson(filters), StandardCharsets.UTF_8);
    }

    public String loadKey() throws IOException {
        Path file = directory.resolve("hypixel-api-key.txt");
        if (!Files.exists(file)) return null;
        String key = Files.readString(file, StandardCharsets.UTF_8).trim();
        return validKey(key) ? key : null;
    }

    public void saveKey(String key) throws IOException {
        if (!validKey(key)) throw new IllegalArgumentException("Invalid key format");
        AtomicFiles.writeStringAtomically(directory.resolve("hypixel-api-key.txt"), key, StandardCharsets.UTF_8);
    }

    public void clearKey() throws IOException {
        Files.deleteIfExists(directory.resolve("hypixel-api-key.txt"));
    }

    public static boolean validKey(String key) {
        return key != null && KEY.matcher(key).matches();
    }
}
