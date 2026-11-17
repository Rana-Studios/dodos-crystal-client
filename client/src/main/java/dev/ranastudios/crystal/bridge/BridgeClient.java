package dev.ranastudios.crystal.bridge;

import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.protocol.Bridge;
import dev.ranastudios.crystal.protocol.Codec;
import dev.ranastudios.crystal.protocol.Message;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;

/**
 * Client end of crystal:bridge. Only talks to servers that announce the channel
 * (i.e. run CrystalCore), and only in crystal mode: with crystal mode off the
 * channel is never registered, so servers see no trace of CC.
 */
public final class BridgeClient {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** What the current server's CrystalCore offered; null = no CrystalCore or no handshake yet. */
    private static Message.@Nullable Welcome welcome;

    private BridgeClient() {}

    public static void init() {
        PayloadTypeRegistry.playC2S().register(BridgePayload.TYPE, BridgePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(BridgePayload.TYPE, BridgePayload.CODEC);

        ClientPlayConnectionEvents.INIT.register((handler, client) -> {
            welcome = null;
            if (CrystalMode.on()) {
                // Per-connection receiver: announced to this server only
                ClientPlayNetworking.registerReceiver(BridgePayload.TYPE, (payload, context) -> receive(payload.data()));
            }
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (CrystalMode.on() && ClientPlayNetworking.canSend(BridgePayload.TYPE)) {
                String version = FabricLoader.getInstance().getModContainer("crystal")
                    .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("dev");
                sender.sendPacket(new BridgePayload(Codec.encode(new Message.Hello(Bridge.PROTOCOL, version))));
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> welcome = null);
    }

    private static void receive(byte[] data) {
        switch (Codec.decode(data).orElse(null)) {
            case Message.Welcome w -> {
                welcome = w;
                dev.ranastudios.crystal.mp.Servers.crystalReady();
                LOGGER.info("Crystal: CrystalCore {} on this server, features {}", w.coreVersion(), w.features());
            }
            case Message.KitResult r -> dev.ranastudios.crystal.kits.KitLoader.result(r);
            case null, default -> {}
        }
    }

    /** False when there's no CrystalCore here, crystal mode is off or the message is too big. */
    public static boolean send(Message message) {
        if (!CrystalMode.on() || welcome == null || !ClientPlayNetworking.canSend(BridgePayload.TYPE)) {
            return false;
        }
        byte[] bytes;
        try {
            bytes = Codec.encode(message);
        } catch (IllegalArgumentException e) {
            return false;
        }
        ClientPlayNetworking.send(new BridgePayload(bytes));
        return true;
    }

    public static List<String> features() {
        Message.Welcome w = welcome;
        return w == null ? List.of() : w.features();
    }
}
