/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.commands.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.friends.PlayStatus;
import meteordevelopment.meteorclient.utils.misc.PlayStatusEntry;
import net.minecraft.commands.suggestions.SuggestionContext;

import java.util.Arrays;

import static meteordevelopment.meteorclient.MeteorClient.mc;

public class PlayStatusCommand extends Command {
    public PlayStatusCommand() {
        super("play-status", "Lets you show the play status of your friends on this server.", "ps");
    }

    @Override
    public void build(LiteralArgumentBuilder<SuggestionContext> builder) {
        builder.executes(context -> {
            PlayStatus playStatus = PlayStatus.get();
            if (!playStatus.enabled) {
                error("Play status is disabled.");
                return 0;
            }

            var connection = mc.getConnection();
            if (connection == null || !connection.getConnection().isConnected()) return 0;

            String currentServer = PlayStatus.getCurrentServerKey();
            if (currentServer == null) {
                error("No friends currently playing on this server.");
                return 0;
            }

            String ownPlayerName = mc.getUser().getName();
            playStatus.fetchPlayStatusEntriesAsync(entries -> {
                if (mc.getConnection() == connection && connection.getConnection().isConnected()
                    && currentServer.equals(PlayStatus.getCurrentServerKey())) {
                    reportEntries(entries, currentServer, ownPlayerName);
                }
            });

            return SINGLE_SUCCESS;
        });
    }

    private void reportEntries(PlayStatusEntry[] entries, String currentServer, String ownPlayerName) {
        var friendsOnServer = Arrays.stream(entries)
            .filter(entry -> entry.isFriendOnServer(currentServer, ownPlayerName))
            .toList();

        if (friendsOnServer.isEmpty()) {
            error("No friends currently playing on this server.");
            return;
        }

        for (var entry : friendsOnServer) {
            info("%s: %s", entry.name, entry.formatPosition());
        }
    }
}
