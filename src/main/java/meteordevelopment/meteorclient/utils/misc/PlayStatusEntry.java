/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.utils.misc;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.regex.Pattern;

public class PlayStatusEntry {
    // The multiplayer list uses this name in both a texture identifier and a skin lookup URL.
    private static final Pattern PLAYER_NAME = Pattern.compile("[a-zA-Z0-9_.-]+");

    public String name;
    public String playerName;
    public String server;
    public String dimension;
    public PlayStatusPosition position;

    public PlayStatusEntry(String name, String playerName, String server, PlayStatusPosition position, String dimension) {

        this.name = name;
        this.playerName = playerName;
        this.server = server;
        this.position = position;
        this.dimension = dimension;
    }

    public static PlayStatusEntry[] parseResponse(@Nullable JsonElement response) {
        if (response == null || !response.isJsonArray()) return new PlayStatusEntry[0];

        var entries = new ArrayList<PlayStatusEntry>();
        for (JsonElement row : response.getAsJsonArray()) {
            if (!row.isJsonObject()) continue;

            PlayStatusEntry entry = parseRow(row.getAsJsonObject());
            if (entry != null) entries.add(entry);
        }

        return entries.toArray(PlayStatusEntry[]::new);
    }

    @Nullable
    private static PlayStatusEntry parseRow(JsonObject row) {
        String name = readText(row, "name");
        String playerName = readText(row, "playerName");
        String server = readText(row, "server");
        String dimension = readText(row, "dimension");
        JsonElement position = row.get("position");
        if (name == null || playerName == null || server == null || dimension == null
            || position == null || !position.isJsonObject() || !PLAYER_NAME.matcher(playerName).matches()) return null;

        Identifier dimensionId = Identifier.tryParse(dimension);
        if (dimensionId == null || dimensionId.getPath().isEmpty()) return null;

        JsonObject coordinates = position.getAsJsonObject();
        double x = readCoordinate(coordinates, "x");
        double y = readCoordinate(coordinates, "y");
        double z = readCoordinate(coordinates, "z");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return null;

        return new PlayStatusEntry(name, playerName, server, new PlayStatusPosition(x, y, z), dimension);
    }

    @Nullable
    private static String readText(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;

        String text = value.getAsString();
        return text.isBlank() ? null : text;
    }

    private static double readCoordinate(JsonObject object, String key) {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return Double.NaN;

        return value.getAsDouble();
    }

    public boolean isOwnPlayer(String ownPlayerName) {
        return playerName.equalsIgnoreCase(ownPlayerName);
    }

    public boolean isFriendOnServer(@Nullable String currentServer, String ownPlayerName) {
        return server.equals(currentServer) && !isOwnPlayer(ownPlayerName);
    }

    public String formatPosition() {
        return String.format("%.0f, %.0f, %.0f (%s)", position.x, position.y, position.z, dimension);
    }
}
