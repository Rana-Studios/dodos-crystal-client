package dev.ranastudios.crystal.bridge;

import dev.ranastudios.crystal.protocol.Bridge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Raw bytes on crystal:bridge; the protocol module owns what they mean. */
public record BridgePayload(byte[] data) implements CustomPacketPayload {
    public static final Type<BridgePayload> TYPE = new Type<>(Identifier.parse(Bridge.CHANNEL));

    public static final StreamCodec<FriendlyByteBuf, BridgePayload> CODEC = StreamCodec.of(
        (buf, payload) -> buf.writeBytes(payload.data),
        buf -> {
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            return new BridgePayload(data);
        }
    );

    @Override
    public Type<BridgePayload> type() {
        return TYPE;
    }
}
