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
import meteordevelopment.meteorclient.utils.network.Http;
import meteordevelopment.meteorclient.utils.network.MeteorExecutor;
import meteordevelopment.meteorclient.utils.world.TickRate;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.nbt.CompoundTag;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.function.Consumer;

import static meteordevelopment.meteorclient.MeteorClient.LOG;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class PlayStatus extends System<PlayStatus> {
    private static final Duration GET_TIMEOUT = Duration.ofSeconds(5);

    public boolean enabled = false;
    public String name = "";
    public String server = "";
    public String apiKey = "";
    public int updateIntervalInSeconds = 10;
    public PlayStatusEntry[] playStatusEntries;
    private float counter;

    public PlayStatus() {
        super("play-status");
    }

    @Override
    public void init() {
        this.counter = 0;
        this.playStatusEntries = new PlayStatusEntry[0];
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
        return this;
    }

    @EventHandler
    private void onGameJoined(GameJoinedEvent event) {
        if (!this.enabled) return;
        this.sendOwnPlayStatus();
    }

    @EventHandler
    private void onGameLeft(GameLeftEvent event) {
        if (!this.enabled) return;
        this.removePlayStatus();
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        var tickRate = TickRate.INSTANCE.getTickRate();
        if (!this.enabled || tickRate == 0.0) return;

        var secondsPassed = 1.0f / tickRate;
        this.counter += secondsPassed;

        if (this.counter >= this.updateIntervalInSeconds) {
            this.counter = 0;
            MeteorExecutor.execute(() -> {
                this.sendOwnPlayStatus();
                var entries = this.fetchPlayStatusEntries();
                synchronized (this) {
                    this.playStatusEntries = entries;
                }
            });
        }
    }

    public PlayStatusEntry[] fetchPlayStatusEntries() {
        return fetchPlayStatusEntries(this.server, this.apiKey);
    }

    public void fetchPlayStatusEntriesAsync(Consumer<PlayStatusEntry[]> onResult) {
        String server = this.server;
        String apiKey = this.apiKey;

        MeteorExecutor.execute(() -> {
            PlayStatusEntry[] entries = fetchPlayStatusEntries(server, apiKey);
            mc.execute(() -> {
                if (this.enabled && server.equals(this.server) && apiKey.equals(this.apiKey)) {
                    onResult.accept(entries);
                }
            });
        });
    }

    private PlayStatusEntry[] fetchPlayStatusEntries(String server, String apiKey) {
        try {
            JsonElement response = Http
                .get(server + "/playstatus")
                .apiKey(apiKey)
                .sendJson(JsonElement.class, GET_TIMEOUT);

            return PlayStatusEntry.parseResponse(response);
        } catch (Exception e) {
            LOG.error(e.getMessage());
        }

        return new PlayStatusEntry[0];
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

    private void sendOwnPlayStatus() {
        PlayStatusEntry entry = null;
        if (mc.player != null && mc.level != null) {
            entry = new PlayStatusEntry(
                this.name,
                mc.getUser().getName(),
                Utils.getWorldName(),
                new PlayStatusPosition(mc.player.getX(), mc.player.getY(), mc.player.getZ()),
                mc.level.dimension().identifier().toString()
            );
        }

        try {
            Http.post(server + "/playstatus")
                .apiKey(this.apiKey)
                .bodyJson(entry)
                .send();
        } catch (Exception e) {
            LOG.error(e.getMessage());
        }
    }

    private void removePlayStatus() {
        try {
            Http.delete(server + "/playstatus/" + this.name)
                .apiKey(this.apiKey)
                .send();
            LOG.debug("Removed current play status");
        } catch (Exception e) {
            LOG.error(e.getMessage());
        }
    }
}
