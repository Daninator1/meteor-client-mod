/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.systems.friends;

import com.google.common.hash.Hashing;
import meteordevelopment.meteorclient.mixininterface.IServerListAdditionalMethods;
import meteordevelopment.meteorclient.mixininterface.ISyncedServerData;
import meteordevelopment.meteorclient.systems.System;
import meteordevelopment.meteorclient.systems.Systems;
import meteordevelopment.meteorclient.utils.misc.SyncedServerInfo;
import meteordevelopment.meteorclient.utils.network.Http;
import meteordevelopment.meteorclient.utils.render.MeteorToast;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import static meteordevelopment.meteorclient.MeteorClient.LOG;
import static meteordevelopment.meteorclient.MeteorClient.mc;

public class ServerSync extends System<ServerSync> {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    // Keep refreshes behind any cloud writes queued by the screen callbacks.
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Meteor-Server-Sync");
        thread.setDaemon(true);
        return thread;
    });

    private volatile Connection settings = new Connection(false, "", "");

    public static final class Connection {
        private final boolean enabled;
        private final String server;
        private final String apiKey;
        private final String scope;

        private Connection(boolean enabled, String server, String apiKey) {
            this.enabled = enabled;
            this.server = server;
            this.apiKey = apiKey;
            this.scope = Hashing.sha256()
                .hashString(server.length() + ":" + server + apiKey, StandardCharsets.UTF_8)
                .toString();
        }

        public String scope() {
            return scope;
        }
    }

    public ServerSync() {
        super("server-sync");
    }

    public static ServerSync get() {
        return Systems.get(ServerSync.class);
    }

    public void execute(Runnable task) {
        this.executor.execute(task);
    }

    public @Nullable Connection connection() {
        Connection current = this.settings;
        return current.enabled && !current.server.isBlank() ? current : null;
    }

    public boolean isEnabled() {
        return this.settings.enabled;
    }

    public String server() {
        return this.settings.server;
    }

    public String apiKey() {
        return this.settings.apiKey;
    }

    public void setEnabled(boolean enabled) {
        configure(enabled, server(), apiKey());
    }

    public void setServer(String server) {
        configure(this.settings.enabled, server, apiKey());
    }

    public void setApiKey(String apiKey) {
        configure(this.settings.enabled, server(), apiKey);
    }

    private void configure(boolean enabled, String server, String apiKey) {
        Connection current = this.settings;
        if (enabled != current.enabled || !server.equals(current.server) || !apiKey.equals(current.apiKey)) {
            this.settings = new Connection(enabled, server, apiKey);
        }
    }

    @Override
    public CompoundTag toTag() {
        Connection current = this.settings;
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("enabled", current.enabled);
        tag.putString("server", current.server);
        tag.putString("apiKey", current.apiKey);
        return tag;
    }

    @Override
    public ServerSync fromTag(CompoundTag tag) {
        configure(tag.getBooleanOr("enabled", this.settings.enabled), tag.getStringOr("server", server()), tag.getStringOr("apiKey", apiKey()));
        return this;
    }

    public Optional<SyncedServerInfo[]> getServers(Connection connection) {
        if (connection == null || connection != connection()) return Optional.empty();
        try {
            HttpResponse<SyncedServerInfo[]> httpResponse = Http
                .get(connection.server + "/server")
                .apiKey(connection.apiKey)
                .exceptionHandler(e -> LOG.error("Failed to fetch synced servers", e))
                .sendJsonResponse(SyncedServerInfo[].class, REQUEST_TIMEOUT);

            if (httpResponse.statusCode() != Http.SUCCESS) {
                LOG.warn("Failed to fetch synced servers: HTTP status {}", httpResponse.statusCode());
                return Optional.empty();
            }

            SyncedServerInfo[] response = httpResponse.body();
            if (response == null) {
                LOG.warn("Failed to fetch synced servers: response body was empty");
                return Optional.empty();
            }

            var ids = new HashSet<UUID>();
            for (SyncedServerInfo serverInfo : response) {
                if (serverInfo == null || serverInfo.id == null || serverInfo.name == null || serverInfo.name.isBlank() || serverInfo.address == null || serverInfo.address.isBlank()) {
                    LOG.warn("Failed to fetch synced servers: response contains an incomplete server entry");
                    return Optional.empty();
                }
                if (!ids.add(serverInfo.id)) {
                    LOG.warn("Failed to fetch synced servers: response contains a duplicate server ID");
                    return Optional.empty();
                }
            }

            return Optional.of(response);
        } catch (Exception e) {
            LOG.error("Failed to fetch synced servers", e);
        }

        return Optional.empty();
    }

    public static void reconcile(ServerList servers, SyncedServerInfo[] cloudServers, String scope) {
        IServerListAdditionalMethods localServers = (IServerListAdditionalMethods) servers;
        Set<UUID> cloudIds = new HashSet<>();
        boolean changed = false;
        for (SyncedServerInfo cloud : cloudServers) {
            cloudIds.add(cloud.id);
            ServerData local = localServers.meteor$get(cloud.id, scope);
            if (local == null) {
                // UUID-only saves have no recorded owner. Adopt only an exact match
                // in a successful fetch, without overwriting an unverified local entry.
                local = localServers.meteor$stream().filter(entry -> {
                    ISyncedServerData data = (ISyncedServerData) entry;
                    return data.meteor$getSyncScope() == null && cloud.id.equals(data.meteor$getId())
                        && cloud.name.equals(entry.name) && cloud.address.equals(entry.ip);
                }).findFirst().orElse(null);
                if (local == null) {
                    local = new ServerData(cloud.name, cloud.address, ServerData.Type.OTHER);
                    servers.add(local, false);
                }
                ((ISyncedServerData) local).meteor$setSync(cloud.id, scope, false);
                changed = true;
                continue;
            }

            ISyncedServerData data = (ISyncedServerData) local;
            boolean valuesMatch = cloud.name.equals(local.name) && cloud.address.equals(local.ip);
            if (data.meteor$isSyncPending()) {
                if (valuesMatch) {
                    data.meteor$setSync(cloud.id, scope, false);
                    changed = true;
                }
            } else if (!valuesMatch) {
                local.name = cloud.name;
                local.ip = cloud.address;
                changed = true;
            }
        }

        var localServersToDelete = localServers.meteor$stream().filter(entry -> {
            ISyncedServerData data = (ISyncedServerData) entry;
            return data.meteor$isOwnedBy(scope) && !data.meteor$isSyncPending() && !cloudIds.contains(data.meteor$getId());
        }).toList();
        localServersToDelete.forEach(servers::remove);

        if (changed || !localServersToDelete.isEmpty()) servers.save();
    }

    public void addOrUpdateServer(ServerData server, boolean optIn) {
        Connection connection = connection();
        if (connection == null) return;

        ISyncedServerData data = (ISyncedServerData) server;
        UUID id = data.meteor$getId();
        if (id == null) {
            if (!optIn) return;
            id = UUID.randomUUID();
        } else if (!data.meteor$isOwnedBy(connection.scope())) return;

        // The vanilla callback persists this marker with the local add/edit. Only a
        // later matching cloud read acknowledges it, even across a client restart.
        data.meteor$setSync(id, connection.scope(), true);
        SyncedServerInfo change = new SyncedServerInfo(id, server.name, server.ip);
        sendChange(connection, "save", () -> Http.post(connection.server + "/server").bodyJson(change),
            "Cloud save failed; local server kept");
    }

    public void removeServer(ServerData server) {
        Connection connection = connection();
        ISyncedServerData data = (ISyncedServerData) server;
        UUID id = data.meteor$getId();
        if (connection == null || id == null || !data.meteor$isOwnedBy(connection.scope())) return;

        sendChange(connection, "delete", () -> Http.delete(connection.server + "/server/" + id),
            "Cloud delete failed; server may reappear");
    }

    private void sendChange(Connection connection, String action, Supplier<Http.Request> request, String failureMessage) {
        execute(() -> {
            if (connection != connection() || sendChange(action, request, connection.apiKey)) return;
            mc.execute(() -> {
                if (connection == connection()) {
                    mc.gui.toastManager().addToast(new MeteorToast.Builder("Server Sync").text(failureMessage).build());
                }
            });
        });
    }

    private boolean sendChange(String action, Supplier<Http.Request> request, String key) {
        try {
            int status = request.get()
                .apiKey(key)
                .exceptionHandler(e -> LOG.error("Failed to " + action + " synced server", e))
                .sendResponse(REQUEST_TIMEOUT).statusCode();
            if (status >= 200 && status < 300 || action.equals("delete") && status == Http.NOT_FOUND) return true;
            LOG.warn("Failed to {} synced server: HTTP status {}", action, status);
        } catch (Exception e) {
            LOG.error("Failed to " + action + " synced server", e);
        }
        return false;
    }
}
