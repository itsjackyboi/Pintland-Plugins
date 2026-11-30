package com.pintland.titles.client;

import com.pintland.titles.client.net.TitlesPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.resources.Identifier;

/** Entry point: the channel, connection events and the HUD layer. */
public final class PintlandTitlesClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(TitlesPayload.TYPE, TitlesPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(TitlesPayload.TYPE, TitlesPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(TitlesPayload.TYPE, (payload, ctx) -> TitlesClient.get().receive(payload.data()));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> TitlesClient.get().onJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> TitlesClient.get().onDisconnect());
        // The server announces its channels a moment after joining. Say hello as soon as it does.
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(TitlesPayload.TYPE.id())) {
                TitlesClient.get().sayHello();
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> TitlesClient.get().tick());

        // While a card plays, plain titles (a plugin's greeting, the Seasons title) are held back so
        // they never sit on top of it. Players without this mod see those titles as normal.
        HudElementRegistry.replaceElement(VanillaHudElements.TITLE_AND_SUBTITLE, vanilla -> (g, delta) -> {
            if (!TitlesClient.get().busy()) vanilla.render(g, delta);
        });
        // Drawn just above vanilla titles, below chat.
        HudElementRegistry.attachElementAfter(VanillaHudElements.TITLE_AND_SUBTITLE,
                Identifier.fromNamespaceAndPath(TitlesClient.MOD_ID, "card"),
                (g, delta) -> TitlesClient.get().player().render(g, delta));

        DevAutopilot.install();
    }
}
