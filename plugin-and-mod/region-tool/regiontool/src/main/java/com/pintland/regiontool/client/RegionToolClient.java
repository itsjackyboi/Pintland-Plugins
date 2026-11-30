package com.pintland.regiontool.client;

import com.pintland.regiontool.client.net.ToolPayload;
import com.pintland.regiontool.client.render.ToolHud;
import com.pintland.regiontool.client.render.ToolRenderer;
import com.pintland.regiontool.client.screen.ChatLog;
import com.pintland.regiontool.client.screen.EditorScreen;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.C2SPlayChannelEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/** Entry point: the channel, keys, connection events, world drawing and the HUD. */
public final class RegionToolClient implements ClientModInitializer {

    public static final String MOD_ID = "pintland_regiontool";

    @Override
    public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(ToolPayload.TYPE, ToolPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(ToolPayload.TYPE, ToolPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(ToolPayload.TYPE, (payload, ctx) -> ToolClient.get().receive(payload.data()));

        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ToolClient.get().onJoin());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ToolClient.get().onDisconnect());
        // The server announces its channels a moment after joining. Say hello only if ours is among them,
        // so on any other server the mod never sends a thing.
        C2SPlayChannelEvents.REGISTER.register((handler, sender, client, channels) -> {
            if (channels.contains(ToolPayload.TYPE.id())) ToolClient.get().sayHello();
        });

        Keys.register();
        ClientTickEvents.END_CLIENT_TICK.register(client -> SelectionTool.get().tick(client));

        // Every frame, before drawing: where the crosshair points, and any drag in progress.
        WorldRenderEvents.END_EXTRACTION.register(ctx -> {
            Minecraft mc = Minecraft.getInstance();
            ToolHud.captureCamera(ctx.viewMatrix(), ctx.cullProjectionMatrix(), ctx.camera().position());
            SelectionTool.get().frame(mc, ctx.tickCounter().getGameTimeDeltaPartialTick(false));
        });
        WorldRenderEvents.END_MAIN.register(ToolRenderer::render);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, Identifier.fromNamespaceAndPath(MOD_ID, "hud"), ToolHud::render);

        // While the editor is open its panels replace the game's HUD: no hotbar, crosshair or bars
        // poking through. Chat lines are kept and shown inside the editor instead.
        for (Identifier id : new Identifier[] {VanillaHudElements.HOTBAR, VanillaHudElements.CROSSHAIR, VanillaHudElements.ARMOR_BAR,
                VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR, VanillaHudElements.AIR_BAR, VanillaHudElements.MOUNT_HEALTH,
                VanillaHudElements.INFO_BAR, VanillaHudElements.EXPERIENCE_LEVEL, VanillaHudElements.HELD_ITEM_TOOLTIP,
                VanillaHudElements.STATUS_EFFECTS, VanillaHudElements.CHAT}) {
            HudElementRegistry.replaceElement(id, vanilla -> (g, delta) -> {
                if (!(Minecraft.getInstance().screen instanceof EditorScreen)) vanilla.render(g, delta);
            });
        }
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) ChatLog.add(message);
        });
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, at) -> ChatLog.add(message));

        DevAutopilot.install();
    }
}
