/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.mixininterface;

import net.minecraft.client.multiplayer.ServerData;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public interface ISyncedServerData {
    @Nullable UUID meteor$getId();
    @Nullable String meteor$getSyncScope();
    boolean meteor$isSyncPending();
    void meteor$setSync(@Nullable UUID id, @Nullable String scope, boolean pending);

    default void meteor$copySyncFrom(ServerData server) {
        ISyncedServerData source = (ISyncedServerData) server;
        meteor$setSync(source.meteor$getId(), source.meteor$getSyncScope(), source.meteor$isSyncPending());
    }

    default boolean meteor$isOwnedBy(String scope) {
        return meteor$getId() != null && scope.equals(meteor$getSyncScope());
    }
}
