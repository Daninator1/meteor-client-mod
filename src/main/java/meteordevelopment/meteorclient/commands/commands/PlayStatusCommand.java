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

            playStatus.fetchPlayStatusEntriesAsync(entries -> {
                if (mc.getConnection() == connection && connection.getConnection().isConnected()) reportEntries(entries);
            });

            return SINGLE_SUCCESS;
        });
    }

    private void reportEntries(PlayStatusEntry[] playStatusEntries) {
        if (playStatusEntries.length == 0) {
            error("No friends currently playing on this server.");
            return;
        }

        Arrays.stream(playStatusEntries).forEach(playStatusEntry ->
            info("%s: %.0f, %.0f, %.0f (%s)",
                playStatusEntry.name,
                playStatusEntry.position.x,
                playStatusEntry.position.y,
                playStatusEntry.position.z,
                playStatusEntry.dimension));
    }
}
