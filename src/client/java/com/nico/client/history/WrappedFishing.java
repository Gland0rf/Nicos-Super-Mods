package com.nico.client.history;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Matches personal catch announcements and known sea-creature death causes. */
final class WrappedFishing {
    private static final Map<String, Boolean> ANNOUNCEMENTS = new HashMap<>();
    private static final Map<String, Boolean> CREATURES = new HashMap<>();

    static {
        try (var resource = WrappedFishing.class.getResourceAsStream("/assets/nicossupermods/wrapped/sea-creatures.tsv")) {
            if (resource == null) throw new IOException("sea-creatures.tsv missing");
            try (var reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.isBlank() || line.startsWith("#")) continue;
                    String[] fields = line.split("\t", 3);
                    if (fields.length != 3) continue;
                    boolean rare = fields[0].equals("1");
                    CREATURES.put(normalize(fields[1]), rare);
                    if (!fields[2].isBlank()) ANNOUNCEMENTS.put(normalize(fields[2]), rare);
                }
            }
        } catch (IOException exception) {
            System.err.println("[NSM Wrapped] Unable to read sea-creature names: " + exception.getMessage());
        }
    }

    private long lastDoubleHook = -1;

    record Catch(int count, boolean rare) { }

    Catch onChat(String line, long now) {
        String match = normalize(line);
        if (match.equals("it's a double hook!") || match.equals("it's a double hook! woot woot!")) {
            lastDoubleHook = now;
            return null;
        }
        Boolean rare = ANNOUNCEMENTS.get(match);
        if (rare == null) return null;
        boolean doubled = lastDoubleHook >= 0 && now >= lastDoubleHook && now - lastDoubleHook <= 500;
        lastDoubleHook = -1;
        return new Catch(doubled ? 2 : 1, rare);
    }

    static boolean isSeaCreature(String name) {
        String normalized = normalize(name);
        return CREATURES.containsKey(normalized)
                || CREATURES.containsKey(normalized.replaceFirst("^(?:a |an |the )", ""));
    }

    void reset() {
        lastDoubleHook = -1;
    }

    private static String normalize(String text) {
        return text.strip().replace('’', '\'').toLowerCase(Locale.ROOT);
    }
}
