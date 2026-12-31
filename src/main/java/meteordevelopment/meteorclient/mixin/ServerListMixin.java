/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import meteordevelopment.meteorclient.mixininterface.IServerListAdditionalMethods;
import meteordevelopment.meteorclient.mixininterface.ISyncedServerData;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

@Mixin(ServerList.class)
public class ServerListMixin implements IServerListAdditionalMethods {
    @Shadow
    @Final
    private List<ServerData> serverList;

    @Shadow
    @Final
    private List<ServerData> hiddenServerList;

    @Override
    public @Nullable ServerData meteor$get(UUID id, String scope) {
        return meteor$stream().filter(server -> {
            ISyncedServerData data = (ISyncedServerData) server;
            return id.equals(data.meteor$getId()) && data.meteor$isOwnedBy(scope);
        }).findFirst().orElse(null);
    }

    @Override
    public Stream<ServerData> meteor$stream() {
        return Stream.concat(this.serverList.stream(), this.hiddenServerList.stream());
    }

    @ModifyExpressionValue(method = "set(Lnet/minecraft/client/multiplayer/ServerData;Ljava/util/List;)Z", at = @At(
        value = "INVOKE",
        target = "Ljava/lang/String;equals(Ljava/lang/Object;)Z"
    ))
    private static boolean matchSyncIdentity(boolean addressMatches, @Local(argsOnly = true) ServerData data, @Local(ordinal = 1) ServerData target) {
        ISyncedServerData sourceSync = (ISyncedServerData) data;
        ISyncedServerData targetSync = (ISyncedServerData) target;
        // Vanilla's icon/resource-pack save must not overwrite a same-name/address row from another account.
        return addressMatches
            && Objects.equals(sourceSync.meteor$getId(), targetSync.meteor$getId())
            && Objects.equals(sourceSync.meteor$getSyncScope(), targetSync.meteor$getSyncScope());
    }
}
