package dev.ranastudios.crystal.protocol;

import java.util.List;

/** Every message on the crystal:bridge channel. */
public sealed interface Message {

    /** Client to server, first message after joining. */
    record Hello(int protocol, String clientVersion) implements Message {}

    /** Server to client, the answer to hello: the features the client may use. */
    record Welcome(String coreVersion, List<String> features) implements Message {
        public Welcome {
            features = List.copyOf(features);
        }
    }

    /**
     * Client to server: load a kit. Each item is one ItemStack in Paper's
     * serializeAsBytes format (NBT + DataVersion), base64 encoded. Slot order:
     * 0-8 hotbar, 9-35 inventory, 36-39 boots to helmet, 40 offhand; null = empty.
     * The server validates every item against its own rules before giving it.
     */
    record KitLoad(List<String> items) implements Message {}
}
