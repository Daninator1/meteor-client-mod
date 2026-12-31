/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2022 Meteor Development.
 */

package meteordevelopment.meteorclient.mixin;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import meteordevelopment.meteorclient.mixininterface.ISyncedServerData;
import meteordevelopment.meteorclient.systems.friends.ServerSync;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ManageServerScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ManageServerScreen.class)
public class ManageServerScreenMixin extends Screen {

    @Shadow
    private EditBox nameEdit;

    @Shadow
    @Final
    private ServerData serverData;

    @Unique
    private boolean syncWithServer;

    protected ManageServerScreenMixin(final Screen lastScreen, final Component title, final BooleanConsumer callback, final ServerData serverData) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo info) {
        this.addRenderableWidget(
            Button.builder(Component.literal("Use last"), button -> ((ManageServerScreenAccessor) this).getIpEdit().setValue(this.minecraft.options.lastMpIp))
                .pos(this.width / 2 + 104, 106)
                .size(50, 20)
                .build()
        );

        ServerSync.Connection connection = ServerSync.get().connection();
        if (connection != null) {
            ISyncedServerData data = (ISyncedServerData) this.serverData;
            if (data.meteor$getId() != null) {
                String syncedText;
                if (data.meteor$getSyncScope() == null) syncedText = "Sync unverified";
                else if (!data.meteor$isOwnedBy(connection.scope())) syncedText = "Other sync account";
                else syncedText = data.meteor$isSyncPending() ? "Sync pending" : "✅ Synced";
                this.addRenderableWidget(
                    new StringWidget(
                        this.width / 2 + 104,
                        71,
                        this.minecraft.font.width(syncedText),
                        this.minecraft.font.lineHeight,
                        Component.literal(syncedText),
                        this.minecraft.font)
                );
            } else {
                this.addRenderableWidget(
                    Checkbox.builder(Component.literal("Sync"), this.minecraft.font)
                        .pos(this.width / 2 + 104, 68)
                        .onValueChange((checkboxWidget, isChecked) -> this.syncWithServer = isChecked)
                        .selected(this.syncWithServer)
                        .build()
                );
            }
        }
    }

    @Inject(
        method = "init",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/client/gui/screens/ManageServerScreen;nameEdit:Lnet/minecraft/client/gui/components/EditBox;",
            opcode = Opcodes.PUTFIELD,
            shift = At.Shift.AFTER)
    )
    private void onInitIncreaseServerNameMaxLength(CallbackInfo info) {
        this.nameEdit.setMaxLength(1000);
    }

    @Inject(method = "onAdd", at = @At(
        value = "INVOKE",
        target = "Lit/unimi/dsi/fastutil/booleans/BooleanConsumer;accept(Z)V"
    ))
    private void onAddAndClose(CallbackInfo info) {
        ServerSync.get().addOrUpdateServer(this.serverData, this.syncWithServer);
    }
}
