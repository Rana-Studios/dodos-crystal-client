package dev.ranastudios.crystal.protocol.kit;

import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * Kit share codes: {@code CK1.} + base64url(deflate(kit JSON)). One line of
 * text, safe to paste in chat. Decoding is size-capped before and after
 * inflating, so a pasted code can't hold a kit big enough to hurt the game;
 * whether the items are legal is up to where the kit is used.
 */
public final class ShareCode {
    public static final String PREFIX = "CK1.";
    /** Longest code accepted (characters): far above any real kit. */
    public static final int MAX_CODE = 48_000;
    /** Largest kit JSON accepted after inflating. */
    public static final int MAX_JSON = 256 * 1024;
    /** Largest single item, as JSON: a kit item with every enchantment is ~2 KB. */
    public static final int MAX_ITEM_JSON = 8 * 1024;

    private ShareCode() {}

    public static String encode(Kit kit) {
        Kit shared = kit.copy();
        shared.base = null;
        shared.created = 0;
        byte[] json = shared.toJson().toString().getBytes(StandardCharsets.UTF_8);
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(json);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        d.end();
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }

    /** The kit in the code; throws IllegalArgumentException with a plain reason when it isn't a valid code. */
    public static Kit decode(String code) {
        String s = code.strip();
        if (!s.startsWith(PREFIX)) {
            throw new IllegalArgumentException("not a Crystal kit code");
        }
        if (s.length() > MAX_CODE) {
            throw new IllegalArgumentException("code is too long");
        }
        byte[] packed;
        try {
            packed = Base64.getUrlDecoder().decode(s.substring(PREFIX.length()));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("code is damaged");
        }
        Inflater inf = new Inflater();
        inf.setInput(packed);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    throw new IllegalArgumentException("code is damaged");
                }
                out.write(buf, 0, n);
                if (out.size() > MAX_JSON) {
                    throw new IllegalArgumentException("kit in the code is too big");
                }
            }
        } catch (DataFormatException e) {
            throw new IllegalArgumentException("code is damaged");
        } finally {
            inf.end();
        }
        Kit kit;
        try {
            kit = Kit.fromJsonString(out.toString(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("code is damaged");
        }
        for (JsonObject item : kit.items.values()) {
            if (item.toString().length() > MAX_ITEM_JSON) {
                throw new IllegalArgumentException("an item in the code is too big");
            }
        }
        kit.base = null;
        kit.created = 0;
        return kit;
    }
}
