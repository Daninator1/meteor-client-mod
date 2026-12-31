/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.systems.friends;

import com.google.gson.JsonElement;
import meteordevelopment.meteorclient.events.game.GameJoinedEvent;
import meteordevelopment.meteorclient.events.game.GameLeftEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.misc.PlayStatusEntry;
import meteordevelopment.meteorclient.utils.misc.PlayStatusPosition;
import meteordevelopment.meteorclient.utils.network.FailedHttpResponse;
import meteordevelopment.meteorclient.utils.network.Http;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.LOG;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class PlayStatus extends System<PlayStatus> {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final PlayStatusEntry[] NO_ENTRIES = new PlayStatusEntry[0];

    public boolean enabled = false;
    public String name = "";
    public String server = "";
    public String apiKey = "";
    public int updateIntervalInSeconds = 10;
    public PlayStatusEntry[] playStatusEntries = NO_ENTRIES;

    // Lifecycle and HUD state are owned by the client thread.
    private boolean joined;
    private boolean fetching;
    private long nextUpdate;
    private long readGeneration;

    // The writer uses the latest snapshot only. Session changes drop queued heartbeats
    // and force a DELETE for the last attempted POST before publishing a new session.
    private final Object writeLock = new Object();
    private Session session;
    private Session attemptedSession;
    private Heartbeat pendingHeartbeat;
    private boolean writerRunning;

    private record Session(String server, String apiKey, String name) {}

    private record Heartbeat(Session session, String playerName, String world, String dimension,
                             double x, double y, double z) {}

    public PlayStatus() {
        super("play-status");
    }

    public static PlayStatus get() {
        return Systems.get(PlayStatus.class);
    }

    @Override
    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("enabled", this.enabled);
        tag.putString("name", this.name);
        tag.putString("server", this.server);
        tag.putString("apiKey", this.apiKey);
        tag.putInt("updateInterval", this.updateIntervalInSeconds);
        return tag;
    }

    @Override
    public PlayStatus fromTag(CompoundTag tag) {
        this.enabled = tag.getBooleanOr("enabled", this.enabled);
        this.name = tag.getStringOr("name", this.name);
        this.server = tag.getStringOr("server", this.server);
        this.apiKey = tag.getStringOr("apiKey", this.apiKey);
        this.updateIntervalInSeconds = tag.getIntOr("updateInterval", this.updateIntervalInSeconds);
        onSettingsChanged();
        return this;
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        joined = true;
        changeSession(null);
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        joined = false;
        changeSession(null);
    }

    public void onSettingsChanged() {
        if (session != null && (!enabled || !session.equals(new Session(server, apiKey, name)))) {
            changeSession(null);
        } else {
            readGeneration++;
        }
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (!joined || !enabled || server.isBlank() || mc.player == null || mc.level == null) return;

        long now = java.lang.System.nanoTime();
        if (session == null) {
            changeSession(new Session(server, apiKey, name));
            nextUpdate = now;
        }
        if (now - nextUpdate < 0) return;
        nextUpdate = now + TimeUnit.SECONDS.toNanos(Math.max(1, updateIntervalInSeconds));

        if (!session.name().isBlank()) {
            Heartbeat heartbeat = new Heartbeat(session, mc.getUser().getName(), Utils.getWorldName(),
                mc.level.dimension().identifier().toString(), mc.player.getX(), mc.player.getY(), mc.player.getZ());
            synchronized (writeLock) {
                pendingHeartbeat = heartbeat;
                startWriter();
            }
        }
        refreshHud(session);
    }

    private void changeSession(Session next) {
        if (next == null) readGeneration++;
        playStatusEntries = NO_ENTRIES;
        synchronized (writeLock) {
            session = next;
            pendingHeartbeat = null;
            startWriter();
        }
    }

    private void refreshHud(Session source) {
        if (fetching) return;
        fetching = true;
        MeteorExecutor.execute(() -> {
            var entries = fetchPlayStatusEntries(source.server(), source.apiKey());
            mc.execute(() -> {
                fetching = false;
                if (session == source) playStatusEntries = entries;
            });
        });
    }

    public void fetchPlayStatusEntriesAsync(Consumer<PlayStatusEntry[]> onResult) {
        String server = this.server;
        String apiKey = this.apiKey;
        long generation = this.readGeneration;

        MeteorExecutor.execute(() -> {
            PlayStatusEntry[] entries = fetchPlayStatusEntries(server, apiKey);
            mc.execute(() -> {
                if (this.enabled && generation == readGeneration) {
                    onResult.accept(entries);
                }
            });
        });
    }

    private PlayStatusEntry[] fetchPlayStatusEntries(String server, String apiKey) {
        if (server.isBlank()) return NO_ENTRIES;

        try {
            JsonElement response = Http
                .get(server + "/playstatus")
                .apiKey(apiKey)
                .sendJson(JsonElement.class, REQUEST_TIMEOUT);

            return PlayStatusEntry.parseResponse(response);
        } catch (Exception e) {
            LOG.error(e.getMessage());
        }

        return NO_ENTRIES;
    }

    @Nullable
    public static String getCurrentServerKey() {
        // The wire format only has a save folder name for local worlds and "realms" for all Realms.
        // Neither identifies a shared session, so only match servers reported by address.
        if (mc.level == null || mc.isLocalServer()) return null;

        var currentServer = mc.getCurrentServer();
        if (currentServer == null || currentServer.isRealm() || currentServer.ip.isBlank()) return null;

        return currentServer.ip;
    }

    // Called with writeLock held. HTTP runs after releasing the lock.
    private void startWriter() {
        if (!writerRunning && (pendingHeartbeat != null || attemptedSession != null && attemptedSession != session)) {
            writerRunning = true;
            MeteorExecutor.execute(this::drainWrites);
        }
    }

    private void drainWrites() {
        while (true) {
            Session retiring = null;
            Heartbeat heartbeat = null;
            synchronized (writeLock) {
                if (attemptedSession != null && attemptedSession != session) {
                    retiring = attemptedSession;
                    attemptedSession = null;
                } else if (pendingHeartbeat != null) {
                    heartbeat = pendingHeartbeat;
                    pendingHeartbeat = null;
                    // A timed-out POST may have reached the server, so retire it too.
                    attemptedSession = heartbeat.session();
                } else {
                    writerRunning = false;
                    return;
                }
            }

            if (retiring != null) removePlayStatus(retiring);
            else sendOwnPlayStatus(heartbeat);
        }
    }

    private void sendOwnPlayStatus(Heartbeat heartbeat) {
        Session target = heartbeat.session();
        var entry = new PlayStatusEntry(target.name(), heartbeat.playerName(), heartbeat.world(),
            new PlayStatusPosition(heartbeat.x(), heartbeat.y(), heartbeat.z()), heartbeat.dimension());
        sendWrite("publish", () -> Http.post(target.server() + "/playstatus").bodyJson(entry), target);
    }

    private void removePlayStatus(Session target) {
        String pathName = URLEncoder.encode(target.name(), StandardCharsets.UTF_8).replace("+", "%20");
        sendWrite("remove", () -> Http.delete(target.server() + "/playstatus/" + pathName), target);
    }

    private void sendWrite(String action, Supplier<Http.Request> request, Session target) {
        try {
            var response = request.get().apiKey(target.apiKey()).ignoreExceptions().sendResponse(REQUEST_TIMEOUT);
            if (response instanceof FailedHttpResponse<?> failure) {
                LOG.warn("Could not {} Play Status ({})", action, failure.exception().getClass().getSimpleName());
                return;
            }

            int status = response.statusCode();
            if ((status < 200 || status >= 300) && !(action.equals("remove") && status == Http.NOT_FOUND)) {
                LOG.warn("Could not {} Play Status (HTTP {})", action, status);
            }
        } catch (Exception e) {
            LOG.warn("Could not {} Play Status ({})", action, e.getClass().getSimpleName());
        }
    }
}
