/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import meteordevelopment.meteorclient.mixininterface.ISyncedServerData;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.nbt.CompoundTag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

@Mixin(ServerData.class)
public class ServerDataMixin implements ISyncedServerData {

    @Shadow
    @Final
    private static Logger LOGGER;

    @Unique
    private @Nullable UUID id;
    @Unique
    private @Nullable String syncScope;
    @Unique
    private boolean syncPending;

    @Inject(method = "write", at = @At("TAIL"))
    private void onToNbt(CallbackInfoReturnable<CompoundTag> cir) {
        var nbtCompound = cir.getReturnValue();

        if (this.id != null) {
            nbtCompound.putString("id", this.id.toString());
            if (this.syncScope != null) nbtCompound.putString("meteorSyncScope", this.syncScope);
            if (this.syncPending) nbtCompound.putBoolean("meteorSyncPending", true);
        }
    }

    @Inject(method = "read", at = @At("TAIL"))
    private static void onFromNbt(CompoundTag tag, CallbackInfoReturnable<ServerData> cir) {
        var serverData = cir.getReturnValue();

        tag.getString("id").ifPresent(
            value -> {
                try {
                    String scope = tag.getString("meteorSyncScope").orElse(null);
                    ((ISyncedServerData) serverData).meteor$setSync(UUID.fromString(value), scope, tag.getBooleanOr("meteorSyncPending", false));
                } catch (IllegalArgumentException illegalArgumentException) {
                    LOGGER.warn("Malformed server id", illegalArgumentException);
                }
            }
        );
    }

    @Inject(method = "copyFrom", at = @At("TAIL"))
    private void onCopyFrom(ServerData other, CallbackInfo ci) {
        meteor$copySyncFrom(other);
    }

    @Override
    public @Nullable UUID meteor$getId() {
        return id;
    }

    @Override
    public @Nullable String meteor$getSyncScope() {
        return syncScope;
    }

    @Override
    public boolean meteor$isSyncPending() {
        return syncPending;
    }

    @Override
    public void meteor$setSync(@Nullable UUID id, @Nullable String scope, boolean pending) {
        this.id = id;
        this.syncScope = id != null ? scope : null;
        this.syncPending = this.syncScope != null && pending;
    }
}


