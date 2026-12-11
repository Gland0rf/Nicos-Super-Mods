package com.nico.client.recruit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Dedicated HTTP transport: the key is only attached to api.hypixel.net. */
public class RecruitHttp {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private long nextHypixelRequest;

    public JsonObject hypixel(String path, String key) throws IOException, InterruptedException {
        long wait = nextHypixelRequest - System.currentTimeMillis();
        if (wait > 0) Thread.sleep(wait);
        // Keep pacing across scans, including scans stopped by throttling.
        nextHypixelRequest = System.currentTimeMillis() + 1200;
        return get(URI.create("https://api.hypixel.net/v2/" + path), key);
    }

    public JsonObject publicJson(String url) throws IOException, InterruptedException {
        return get(URI.create(url), null);
    }

    private JsonObject get(URI uri, String key) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json").header("User-Agent", "Nicos-Super-Mods-Guild-Recruiter");
        if (key != null) request.header("API-Key", key);
        HttpResponse<byte[]> response = client.send(request.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        if (key != null) {
            long remaining = response.headers().firstValueAsLong("RateLimit-Remaining").orElse(-1);
            long reset = Math.clamp(response.headers().firstValueAsLong("RateLimit-Reset").orElse(60), 1, 300);
            if (remaining >= 0) {
                nextHypixelRequest = Math.max(nextHypixelRequest, System.currentTimeMillis()
                        + (remaining == 0 ? reset * 1000 + 500 : reset * 1000 / remaining + 100));
            }
        }
        int status = response.statusCode();
        if (status == 429) {
            if (key != null) nextHypixelRequest = Math.max(nextHypixelRequest, System.currentTimeMillis() + 60_000);
            throw new HttpFailure(status);
        }
        if (status != 200) throw new HttpFailure(status);
        byte[] bytes = response.body();
        if (bytes.length > 16 * 1024 * 1024) throw new IOException("Response too large");
        JsonObject json;
        try {
            json = JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IOException("Invalid API response");
        }
        if (key != null && !Boolean.TRUE.equals(RecruitProfile.bool(json, "success"))) {
            if (Boolean.TRUE.equals(RecruitProfile.bool(json, "throttle"))) {
                nextHypixelRequest = System.currentTimeMillis() + 60_000;
                throw new HttpFailure(429);
            }
            if (RecruitProfile.string(json, "cause", "").toLowerCase(java.util.Locale.ROOT).contains("invalid api key")) {
                throw new HttpFailure(403);
            }
            // Never echo the body or request: either could contain credentials.
            throw new IOException("Hypixel rejected the request");
        }
        return json;
    }

    public static final class HttpFailure extends IOException {
        public final int status;
        public HttpFailure(int status) {
            super("API HTTP " + status);
            this.status = status;
        }
    }
}
