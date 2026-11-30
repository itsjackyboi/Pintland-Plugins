package com.pintland.log.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.pintland.log.client.net.LogPayload;
import com.pintland.log.client.screen.LogBookScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** Entry point: keybind, channel, connection events. Everything else lives in {@link LogClient}. */
public final class PintlandLogClient implements ClientModInitializer {

    public static final String MOD_ID = "pintland_log";
    public static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "log"));
    public static KeyMapping openKey;
    public static KeyMapping quoteKey;
    public static KeyMapping cameraKey;

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(LogPayload.TYPE, LogPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(LogPayload.TYPE, LogPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(LogPayload.TYPE,
                (payload, ctx) -> LogClient.get().receive(payload.data()));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> LogClient.get().onJoin(client));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> LogClient.get().onDisconnect());
        // The server announces its channels a moment after joining. Say hello as soon as it does.
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(LogPayload.TYPE.id())) {
                LogClient.get().sayHello();
            }
        });

        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.pintland_log.open",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));
        quoteKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.pintland_log.quote",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));
        cameraKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.pintland_log.camera",
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_P, CATEGORY));
        com.pintland.log.client.screen.ViewfinderScreen.install();
        Keys.register();
        com.pintland.log.client.screen.InboxScreen.installHint();
        // Citizens NPCs talk in chat: lines from an NPC you photographed become quotes beside the photo.
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
            if (!overlay) {
                LogClient.get().onChatLine(msg.getString());
            }
        });
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.CHAT.register((msg, signed, sender, params, time) ->
                LogClient.get().onChatLine(msg.getString()));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!com.pintland.log.client.screen.ViewfinderScreen.active()) {
                while (cameraKey.consumeClick()) {
                    if (client.screen == null && client.player != null && LogClient.get().connected()) {
                        com.pintland.log.client.screen.ViewfinderScreen.open("photos");
                    }
                }
            }
            while (Keys.quickSnap.consumeClick()) {
                if (client.screen == null && client.player != null && LogClient.get().connected()
                        && !com.pintland.log.client.screen.ViewfinderScreen.active()) {
                    com.pintland.log.client.screen.ViewfinderScreen.openQuick();
                }
            }
            while (Keys.quickNote.consumeClick()) {
                if (client.screen == null && client.player != null && LogClient.get().connected()) {
                    client.setScreen(new com.pintland.log.client.screen.QuickNoteScreen());
                }
            }
            while (Keys.inbox.consumeClick()) {
                if (client.screen == null && client.player != null && !LogClient.get().inbox().isEmpty()) {
                    client.setScreen(new com.pintland.log.client.screen.InboxScreen("log"));
                }
            }
            while (quoteKey.consumeClick()) {
                if (client.screen == null && client.player != null && LogClient.get().connected()) {
                    client.setScreen(new com.pintland.log.client.screen.QuotePickerScreen());
                }
            }
            while (openKey.consumeClick()) {
                if (client.screen == null && client.player != null) {
                    client.setScreen(LogClient.get().bookOrPicker("log"));
                }
            }
        });

        DevAutopilot.install();

        // Test hook for Phase 2: writes a journal page through the offline queue.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(
                ClientCommandManager.literal("lognote")
                        .then(ClientCommandManager.argument("text", StringArgumentType.greedyString())
                                .executes(c -> {
                                    String text = StringArgumentType.getString(c, "text");
                                    String result = LogClient.get().writeJournalPage(text);
                                    c.getSource().sendFeedback(Component.literal(result));
                                    return 1;
                                }))));
    }
}
