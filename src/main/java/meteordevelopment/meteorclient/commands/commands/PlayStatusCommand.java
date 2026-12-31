/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.commands.commands;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import meteordevelopment.meteorclient.commands.Command;
import meteordevelopment.meteorclient.systems.friends.PlayStatus;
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
            if (!PlayStatus.get().enabled) {
                error("Play status is disabled.");
                return 0;
            }

            var playStatusEntries = PlayStatus.get().fetchPlayStatusEntries();
            String currentServer = PlayStatus.getCurrentServerKey();
            String ownPlayerName = mc.getUser().getName();
            var friendsOnServer = Arrays.stream(playStatusEntries)
                .filter(entry -> entry.isFriendOnServer(currentServer, ownPlayerName))
                .toList();

            if (friendsOnServer.isEmpty()) {
                error("No friends currently playing on this server.");
                return 0;
            }

            for (var entry : friendsOnServer) {
                info("%s: %s", entry.name, entry.formatPosition());
            }

            return SINGLE_SUCCESS;
        });
    }
}
