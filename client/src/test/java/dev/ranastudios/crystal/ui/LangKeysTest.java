package dev.ranastudios.crystal.ui;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every text key the code names in full ("crystal.options.restore_kits") is in en_us.json,
 * so no screen ever shows a raw key. Keys built at run time (settings, choices) are
 * checked by CrystalConfigTest.
 */
class LangKeysTest {
    /** A quoted literal that looks like a text key: crystal. then at least two more parts. */
    private static final Pattern KEY = Pattern.compile("\"(crystal\\.[a-z0-9_]+\\.[a-z0-9_.]*[a-z0-9_])\"");
    /** Literals that look like keys but are file names or system properties. */
    private static final Set<String> NOT_TEXT = Set.of("crystal.bench.nopatch");

    @Test
    void everyKeyInTheCodeHasEnglishText() throws IOException {
        Set<String> lang;
        try (var in = getClass().getResourceAsStream("/assets/crystal/lang/en_us.json")) {
            lang = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().keySet();
        }
        Path src = sources();
        Set<String> missing = new TreeSet<>();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> s = Files.walk(src)) {
            s.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        assertTrue(files.size() > 50, "found the sources at " + src);
        for (Path p : files) {
            Matcher m = KEY.matcher(Files.readString(p));
            while (m.find()) {
                String k = m.group(1);
                if (!lang.contains(k) && !NOT_TEXT.contains(k) && !k.endsWith(".json")) {
                    missing.add(k + " (" + p.getFileName() + ")");
                }
            }
        }
        assertEquals(Set.of(), missing, "keys with no English text");
    }

    /** client/src/main/java, found from wherever Gradle runs the test (client/versions/<version>). */
    private static Path sources() {
        for (Path d = Path.of("").toAbsolutePath(); d != null; d = d.getParent()) {
            for (Path c : List.of(d.resolve("src/main/java/dev/ranastudios/crystal"), d.resolve("client/src/main/java/dev/ranastudios/crystal"))) {
                if (Files.isDirectory(c)) {
                    return c;
                }
            }
        }
        throw new IllegalStateException("client sources not found from " + Path.of("").toAbsolutePath());
    }
}
