package com.pintland.regiontool.client.net;

import com.pintland.regiontool.common.net.Protocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Raw bytes on {@code pintland:regiontool}. The bytes are an {@link com.pintland.regiontool.common.net.Envelope};
 * Minecraft's buffer format is not used inside, so the Paper side reads exactly these bytes.
 */
public record ToolPayload(byte[] data) implements CustomPacketPayload {

    public static final Type<ToolPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(Protocol.CHANNEL_NAMESPACE, Protocol.CHANNEL_PATH));

    public static final StreamCodec<FriendlyByteBuf, ToolPayload> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeBytes(payload.data),
            buf -> {
                byte[] bytes = new byte[buf.readableBytes()];
                buf.readBytes(bytes);
                return new ToolPayload(bytes);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
