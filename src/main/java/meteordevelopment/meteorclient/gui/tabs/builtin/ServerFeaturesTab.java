/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client/).
 * Copyright (c) 2021 Meteor Development.
 */

package meteordevelopment.meteorclient.gui.tabs.builtin;

import meteordevelopment.meteorclient.gui.GuiTheme;
import meteordevelopment.meteorclient.gui.tabs.Tab;
import meteordevelopment.meteorclient.gui.tabs.TabScreen;
import meteordevelopment.meteorclient.gui.tabs.WindowTabScreen;
import meteordevelopment.meteorclient.settings.*;
import meteordevelopment.meteorclient.systems.friends.PlayStatus;
import meteordevelopment.meteorclient.systems.friends.ServerSync;
import net.minecraft.client.gui.screens.Screen;

public class ServerFeaturesTab extends Tab {
    public ServerFeaturesTab() {
        super("Server Features");
    }

    @Override
    public TabScreen createScreen(GuiTheme theme) {
        return new PlayStatusScreen(theme, this);
    }

    @Override
    public boolean isScreen(Screen screen) {
        return screen instanceof PlayStatusScreen;
    }

    private static class PlayStatusScreen extends WindowTabScreen {
        private final Settings settings;
        private boolean initializingSettings = true;

        public PlayStatusScreen(GuiTheme theme, Tab tab) {
            super(theme, tab);
            this.settings = this.createSettings();
            this.settings.onActivated();
            this.initializingSettings = false;
        }

        private Settings createSettings() {
            var settings = new Settings();
            this.createGeneralSettings(settings.getDefaultGroup());
            this.createPlayStatusSettings(settings.createGroup("Play Status"));
            this.CreateServerSyncSettings(settings.createGroup("Server Sync"));
            return settings;
        }

        private void createGeneralSettings(SettingGroup sgGeneral) {
            sgGeneral.add(
                new StringSetting.Builder()
                    .name("server")
                    .description("The server to use for play status.")
                    .onChanged(server -> {
                        if (initializingSettings) return;
                        var playStatus = PlayStatus.get();
                        playStatus.server = server;
                        playStatus.onSettingsChanged();
                        ServerSync.get().setServer(server);
                    })
                    .onModuleActivated(setting -> setting.set(showSyncConnection() ? ServerSync.get().server() : PlayStatus.get().server))
                    .build()
            );

            sgGeneral.add(
                new StringSetting.Builder()
                    .name("api-key")
                    .description("The API key to use for the server.")
                    .onChanged(apiKey -> {
                        if (initializingSettings) return;
                        var playStatus = PlayStatus.get();
                        playStatus.apiKey = apiKey;
                        playStatus.onSettingsChanged();
                        ServerSync.get().setApiKey(apiKey);
                    })
                    .onModuleActivated(setting -> setting.set(showSyncConnection() ? ServerSync.get().apiKey() : PlayStatus.get().apiKey))
                    .build()
            );
        }

        private boolean showSyncConnection() {
            ServerSync sync = ServerSync.get();
            return !sync.server().isBlank() && (sync.isEnabled() || PlayStatus.get().server.isBlank());
        }

        private void createPlayStatusSettings(SettingGroup sgPlayStatus) {
            sgPlayStatus.add(
                new BoolSetting.Builder()
                    .name("enabled")
                    .description("Whether to enable sending/receiving play status.")
                    .defaultValue(false)
                    .onChanged(enabled -> {
                        if (initializingSettings) return;
                        var playStatus = PlayStatus.get();
                        playStatus.enabled = enabled;
                        playStatus.onSettingsChanged();
                    })
                    .onModuleActivated(booleanSetting -> booleanSetting.set(PlayStatus.get().enabled))
                    .build()
            );

            sgPlayStatus.add(
                new StringSetting.Builder()
                    .name("name")
                    .description("Your name.")
                    .onChanged(name -> {
                        if (initializingSettings) return;
                        var playStatus = PlayStatus.get();
                        playStatus.name = name;
                        playStatus.onSettingsChanged();
                    })
                    .onModuleActivated(stringSetting -> stringSetting.set(PlayStatus.get().name))
                    .build()
            );

            sgPlayStatus.add(
                new IntSetting.Builder()
                    .name("update-interval")
                    .description("The update interval in seconds.")
                    .onChanged(updateInterval -> PlayStatus.get().updateIntervalInSeconds = updateInterval)
                    .onModuleActivated(intSetting -> intSetting.set(PlayStatus.get().updateIntervalInSeconds))
                    .defaultValue(10)
                    .min(1)
                    .build()
            );
        }

        private void CreateServerSyncSettings(SettingGroup sgServerSync) {
            sgServerSync.add(
                new BoolSetting.Builder()
                    .name("enabled")
                    .description("Whether to enable server syncing.")
                    .defaultValue(false)
                    .onChanged(enabled -> ServerSync.get().setEnabled(enabled))
                    .onModuleActivated(booleanSetting -> booleanSetting.set(ServerSync.get().isEnabled()))
                    .build()
            );
        }

        @Override
        public void initWidgets() {
            // Settings
            add(theme.settings(settings)).minWidth(400).expandX();
        }
    }
}
