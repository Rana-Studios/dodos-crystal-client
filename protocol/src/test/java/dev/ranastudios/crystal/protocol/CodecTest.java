package dev.ranastudios.crystal.protocol;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class CodecTest {

    private static Message roundTrip(Message m) {
        return Codec.decode(Codec.encode(m)).orElseThrow();
    }

    @Test
    void helloRoundTrips() {
        Message m = new Message.Hello(Bridge.PROTOCOL, "0.1.0");
        assertEquals(m, roundTrip(m));
    }

    @Test
    void welcomeRoundTrips() {
        Message m = new Message.Welcome("0.1.0", List.of(Bridge.FEATURE_KIT_LOAD));
        assertEquals(m, roundTrip(m));
    }

    @Test
    void kitLoadKeepsEmptySlots() {
        List<String> items = new ArrayList<>(Arrays.asList(new String[41]));
        items.set(0, "AAEC");
        items.set(40, "AwQF");
        Message m = new Message.KitLoad(items, false);
        assertEquals(m, roundTrip(m));
    }

    @Test
    void fullKitFitsInOnePayload() {
        // 41 slots of a heavily enchanted item, about 400 bytes of NBT each
        byte[] nbt = new byte[400];
        Arrays.fill(nbt, (byte) 0x5a);
        String item = Base64.getEncoder().encodeToString(nbt);
        List<String> items = new ArrayList<>();
        for (int i = 0; i < 41; i++) {
            items.add(item);
        }
        assertTrue(Codec.encode(new Message.KitLoad(items, false)).length <= Bridge.MAX_PAYLOAD);
    }

    @Test
    void oversizedEncodeThrows() {
        List<String> items = List.of("A".repeat(Bridge.MAX_PAYLOAD));
        assertThrows(IllegalArgumentException.class, () -> Codec.encode(new Message.KitLoad(items, false)));
    }

    @Test
    void junkDecodesToEmpty() {
        for (String junk : List.of("", "null", "[]", "42", "{", "{}", "{\"type\":\"nope\"}",
                "{\"type\":\"hello\"}", "{\"type\":\"hello\",\"protocol\":\"x\",\"clientVersion\":\"1\"}",
                "{\"type\":\"hello\",\"protocol\":1}",
                "{\"type\":\"welcome\",\"coreVersion\":\"1\",\"features\":[null]}",
                "{\"type\":\"welcome\",\"coreVersion\":\"1\",\"features\":[{}]}",
                "{\"type\":\"kit.load\",\"items\":{}}", "{\"type\":\"kit.load\",\"items\":[[]]}",
                "{\"type\":7}", "{\"type\":{}}")) {
            assertEquals(Optional.empty(), Codec.decode(junk.getBytes(StandardCharsets.UTF_8)), junk);
        }
    }

    @Test
    void oversizedDecodeIsIgnored() {
        assertEquals(Optional.empty(), Codec.decode(new byte[Bridge.MAX_PAYLOAD + 1]));
    }
}
