package dev.ranastudios.crystal.practice.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ranastudios.crystal.mode.CrystalMode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Consumer;

/**
 * The Paper server jar every Custom world runs (D-59): downloaded from the PaperMC API on first use
 * (the newest stable build for this Minecraft version), checked against the API's sha256, kept in
 * {@code .crystal/runtime/}. A jar whose hash no longer matches is downloaded again.
 */
public final class PaperRuntime {
    /** The Paper version: the same Minecraft version as the game (M10). Newest stable build, else the newest one. */
    //? if >=26.1 {
    /*public static final String VERSION = "26.3";
    *///?} else {
    public static final String VERSION = "1.21.11";
    //?}
    private static final String API = "https://fill.papermc.io/v3/projects/paper/versions/" + VERSION + "/builds";
    private static final String AGENT = "DodosCrystalClient (custom worlds)";

    private PaperRuntime() {}

    public static Path dir() {
        return CrystalMode.dir().resolve("runtime");
    }

    public static Path jar() {
        return dir().resolve("paper-" + VERSION + ".jar");
    }

    private static Path shaFile() {
        return dir().resolve("paper-" + VERSION + ".sha256");
    }

    /** Ready to use without downloading: the jar is there and still matches its recorded hash. */
    public static boolean present() {
        try {
            return Files.isRegularFile(jar()) && Files.isRegularFile(shaFile())
                && sha256(Files.readAllBytes(jar())).equals(Files.readString(shaFile()).trim());
        } catch (IOException e) {
            return false;
        }
    }

    /** The jar, downloading it first if needed. Blocking: call off the render thread. */
    public static Path ensure(Consumer<String> status) throws IOException, InterruptedException {
        if (present()) {
            return jar();
        }
        Files.createDirectories(dir());
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build();
        status.accept("crystal.custom.status.finding");
        String body = http.send(HttpRequest.newBuilder(URI.create(API)).header("User-Agent", AGENT).timeout(Duration.ofSeconds(30)).build(),
            HttpResponse.BodyHandlers.ofString()).body();
        JsonArray builds = JsonParser.parseString(body).getAsJsonArray();
        JsonObject best = null;
        for (JsonElement e : builds) {
            JsonObject b = e.getAsJsonObject();
            boolean stable = "STABLE".equals(b.has("channel") ? b.get("channel").getAsString() : "");
            if (best == null || stable && (!"STABLE".equals(best.get("channel").getAsString()) || b.get("id").getAsInt() > best.get("id").getAsInt())
                    || !stable && !"STABLE".equals(best.get("channel").getAsString()) && b.get("id").getAsInt() > best.get("id").getAsInt()) {
                best = b;
            }
        }
        if (best == null) {
            throw new IOException("PaperMC lists no build for " + VERSION);
        }
        JsonObject dl = best.getAsJsonObject("downloads").getAsJsonObject("server:default");
        String url = dl.get("url").getAsString();
        String sha = dl.getAsJsonObject("checksums").get("sha256").getAsString();
        status.accept("crystal.custom.status.downloading");
        byte[] data = http.send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", AGENT).timeout(Duration.ofMinutes(5)).build(),
            HttpResponse.BodyHandlers.ofByteArray()).body();
        if (!sha256(data).equals(sha)) {
            throw new IOException("the Paper download failed its sha256 check");
        }
        Path tmp = dir().resolve("paper-" + VERSION + ".jar.part");
        Files.write(tmp, data);
        Files.move(tmp, jar(), StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(shaFile(), sha);
        return jar();
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
