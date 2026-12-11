package com.nico.client;

import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public class UpdateChecker {

    // CONFIGURATION
    private static final String MOD_ID = "nsm";
    private static final String MOD_NAME = "Nico's Super Mods";
    private static final String PROJECT_ID = "nsm";
    private static final String GITHUB_USERNAME = "Gland0rf";

    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID + "/UpdateChecker");

    private static final HttpClient HTTP_CLIENT =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();

    private static boolean started = false;
    private static boolean notified = false;

    private static volatile UpdateInfo availableUpdate;

    private record UpdateInfo(
            String currentVersion,
            String latestVersion,
            String downloadUrl
    ) { }

    private UpdateChecker() { }

    public static void init() {
        if (started) return;
        started = true;

        checkForUpdates();

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (notified || availableUpdate == null) return;
            if (client.player == null) return;

            notified = true;
            notifyPlayer(client, availableUpdate);
        });
    }

    private static void checkForUpdates() {
        FabricLoader loader = FabricLoader.getInstance();

        String currentVersion = loader
                .getModContainer(MOD_ID)
                .orElseThrow()
                .getMetadata()
                .getVersion()
                .getFriendlyString();

        String minecraftVersion = loader
                .getModContainer("minecraft")
                .orElseThrow()
                .getMetadata()
                .getVersion()
                .getFriendlyString();

        LOGGER.info(
                "Checking for updates: {} on Minecraft {}",
                currentVersion,
                minecraftVersion
        );

        String loaders = URLEncoder.encode(
                "[\"fabric\"]",
                StandardCharsets.UTF_8
        );

        String gameVersions = URLEncoder.encode(
                "[\"" + minecraftVersion + "\"]",
                StandardCharsets.UTF_8
        );

        String url = "https://api.modrinth.com/v2/project/"
                + PROJECT_ID
                + "/version?loaders=" + loaders
                + "&game_versions=" + gameVersions;

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header(
                        "User-Agent",
                        GITHUB_USERNAME + "/" + MOD_ID + "/" + currentVersion
                )
                .header("Accept", "application/json")
                .GET()
                .build();

        HTTP_CLIENT.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString()
        ).thenAccept(response -> {
            if (response.statusCode() != 200) {
                LOGGER.warn(
                        "Modrinth returned HTTP {}",
                        response.statusCode()
                );
                return;
            }

            try {
                var versions = JsonParser
                        .parseString(response.body())
                        .getAsJsonArray();

                Version current = parseVersion(currentVersion);
                Version newest = current;

                UpdateInfo bestUpdate = null;

                for (var entry : versions) {
                    var version = entry.getAsJsonObject();

                    // Ignore alpha and beta releases.
                    if (!version.get("version_type").getAsString().equals("release")) continue;

                    String latestVersion = version
                            .get("version_number")
                            .getAsString();

                    Version candidate = parseVersion(latestVersion);

                    if (candidate.compareTo(newest) > 0) {
                        newest = candidate;

                        String versionId = version
                                .get("id")
                                .getAsString();

                        String downloadUrl =
                                "https://modrinth.com/mod/"
                                    + PROJECT_ID
                                    + "/version/"
                                    + versionId;

                        bestUpdate = new UpdateInfo(
                                currentVersion,
                                latestVersion,
                                downloadUrl
                        );
                    }
                }

                availableUpdate = bestUpdate;

                if (bestUpdate != null) {
                    LOGGER.info(
                            "Update available: {} -> {}",
                            bestUpdate.currentVersion(),
                            bestUpdate.latestVersion()
                    );
                } else {
                    LOGGER.info("No newer compatible release found.");
                }
            } catch (Exception exception) {
                LOGGER.warn(
                        "Could not process Modrinth response",
                        exception
                );
            }
        }).exceptionally(error -> {
            LOGGER.warn("Update check failed", error);
            return null;
        });
    }

    private static Version parseVersion(String version) throws Exception {
        return Version.parse(version.split("\\+", 2)[0]);
    }

    private static void notifyPlayer(Minecraft client, UpdateInfo update) {
        if (client.player == null) return;

        Component message = Component.literal("[" + MOD_NAME + "] ")
                .withStyle(ChatFormatting.GOLD)
                .append(
                        Component.literal("Update available! ")
                                .withStyle(ChatFormatting.GREEN)
                )
                .append(
                        Component.literal(
                                update.currentVersion()
                                        + " -> "
                                + update.latestVersion()
                        ).withStyle(ChatFormatting.WHITE)
                );

        Component download = Component.literal(
                    "[Download on Modrinth]"
                )
                .withStyle(
                        ChatFormatting.AQUA,
                        ChatFormatting.UNDERLINE
                )
                .withStyle(style -> style.withClickEvent(
                        new ClickEvent.OpenUrl(
                                URI.create(update.downloadUrl())
                        )
                ));

        client.player.sendSystemMessage(message);
        client.player.sendSystemMessage(download);
    }

}
