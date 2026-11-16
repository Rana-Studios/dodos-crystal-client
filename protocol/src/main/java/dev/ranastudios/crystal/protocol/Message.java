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
     * Client to server: load a kit. Each item is one ItemStack in Minecraft's
     * JSON form ({@code {"id": ..., "count": ..., "components": {...}}}), slot
     * order 0-8 hotbar, 9-35 inventory, 36-39 boots to helmet, 40 offhand;
     * null = empty. {@code refill}: top up instead of replacing. The server
     * checks every item against its own rules before giving anything, and
     * never deserialises item data it didn't check (D-27).
     */
    record KitLoad(List<String> items, boolean refill) implements Message {
        public KitLoad {
            items = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(items));
        }
    }

    /** Server to client: the answer to kit.load. {@code reason} is plain English, empty when ok. */
    record KitResult(boolean ok, String reason) implements Message {}
}
