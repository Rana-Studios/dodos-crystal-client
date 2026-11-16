package dev.ranastudios.crystal.practice;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class WorldStoreTest {
    @TempDir Path tmp;

    private WorldStore store() {
        return new WorldStore(tmp.resolve("worlds"));
    }

    private static WorldMeta meta(String name) {
        WorldMeta m = new WorldMeta();
        m.name = name;
        m.preset = "test";
        return m;
    }

    private static List<String> names(WorldStore s) {
        return s.list().stream().map(e -> e.meta().name).toList();
    }

    @Test
    void createSaveListRoundTrips() {
        WorldStore s = store();
        WorldStore.Entry e = s.create(meta("Obi Cycle!"), 1000);
        assertTrue(WorldStore.isValidId(e.id()), e.id());
        assertTrue(e.id().startsWith("obi-cycle-"), e.id());
        e.meta().recordRun(42);
        s.save(e);
        WorldStore.Entry back = s.get(e.id()).orElseThrow();
        assertEquals("Obi Cycle!", back.meta().name);
        assertEquals(42, back.meta().bestScore);
        assertEquals(List.of(42), back.meta().recentScores);
        assertEquals(1000, back.meta().created);
    }

    @Test
    void orderIsPinnedThenLastPlayedThenNeverPlayed() {
        WorldStore s = store();
        var a = s.create(meta("a"), 1);
        var b = s.create(meta("b"), 2);
        var c = s.create(meta("c"), 3);
        var d = s.create(meta("d"), 4);
        a.meta().lastPlayed = 100;
        s.save(a);
        b.meta().lastPlayed = 200;
        s.save(b);
        // c and d never played: newest created first, after the played ones
        assertEquals(List.of("b", "a", "d", "c"), names(s));
        s.setPinned(c, true);
        s.setPinned(a, true);
        assertEquals(List.of("c", "a", "b", "d"), names(s));
        s.movePinned(a.id(), 0);
        assertEquals(List.of("a", "c", "b", "d"), names(s));
        s.setPinned(s.get(a.id()).orElseThrow(), false);
        assertEquals(List.of("c", "b", "a", "d"), names(s));
    }

    @Test
    void recentRunsKeepTheLastTen() {
        WorldMeta m = new WorldMeta();
        for (int i = 0; i < 15; i++) {
            m.recordRun(i);
        }
        assertEquals(10, m.recentScores.size());
        assertEquals(5, m.recentScores.getFirst());
        assertEquals(14, m.bestScore);
        assertFalse(m.recordRun(3));
        assertTrue(m.recordRun(200));
        assertEquals(100, m.bestScore);
    }

    @Test
    void brokenOrMissingMetaIsSkippedNotFatal() throws IOException {
        WorldStore s = store();
        s.create(meta("good"), 1);
        Files.createDirectories(s.root().resolve("no-meta"));
        Files.createDirectories(s.root().resolve("bad-json"));
        Files.writeString(s.root().resolve("bad-json").resolve(WorldStore.META), "{not json");
        Files.createDirectories(s.root().resolve("weird"));
        Files.writeString(s.root().resolve("weird").resolve(WorldStore.META),
            "{\"name\":\"\",\"ruleset\":\"hacked\",\"bestScore\":999,\"recentScores\":[1,null,500]}");
        List<WorldStore.Entry> all = s.list();
        assertEquals(2, all.size());
        WorldMeta weird = s.get("weird").orElseThrow().meta();
        assertEquals(WorldMeta.VANILLA, weird.ruleset);
        assertEquals(-1, weird.bestScore);
        assertEquals(List.of(1), weird.recentScores);
        assertFalse(weird.name.isBlank());
    }

    @Test
    void duplicateCopiesFilesButNotScoresOrLock() throws IOException {
        WorldStore s = store();
        var e = s.create(meta("x"), 1);
        Files.writeString(e.dir().resolve("level.dat"), "L");
        Files.writeString(e.dir().resolve("session.lock"), "lock");
        Files.createDirectories(e.dir().resolve("region"));
        Files.writeString(e.dir().resolve("region/r.0.0.mca"), "R");
        e.meta().recordRun(90);
        e.meta().pinned = true;
        s.save(e);
        var copy = s.duplicate(e, 5);
        assertEquals("x (copy)", copy.meta().name);
        assertEquals(-1, copy.meta().bestScore);
        assertFalse(copy.meta().pinned);
        assertEquals("R", Files.readString(copy.dir().resolve("region/r.0.0.mca")));
        assertFalse(Files.exists(copy.dir().resolve("session.lock")));
    }

    @Test
    void exportThenImportRoundTrips() throws IOException {
        WorldStore s = store();
        var e = s.create(meta("shared"), 1);
        Files.writeString(e.dir().resolve("level.dat"), "L");
        Files.writeString(e.dir().resolve("session.lock"), "lock");
        e.meta().recordRun(77);
        s.save(e);
        Path zip = tmp.resolve("shared.zip");
        WorldZip.export(e.dir(), zip);
        var imported = s.importZip(zip, 9);
        assertNotEquals(e.id(), imported.id());
        assertEquals("shared", imported.meta().name);
        assertEquals(-1, imported.meta().bestScore, "someone else's scores don't carry over");
        assertEquals("L", Files.readString(imported.dir().resolve("level.dat")));
        assertFalse(Files.exists(imported.dir().resolve("session.lock")));
    }

    private Path zip(String... entries) throws IOException {
        Path zip = tmp.resolve("in-" + System.nanoTime() + ".zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (String name : entries) {
                out.putNextEntry(new ZipEntry(name));
                out.write((name.endsWith(WorldStore.META) ? "{\"name\":\"zipped\"}" : "x").getBytes());
                out.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void importAcceptsOneTopLevelFolder() throws IOException {
        WorldStore s = store();
        var e = s.importZip(zip("My World/crystal.json", "My World/level.dat"), 1);
        assertTrue(Files.exists(e.dir().resolve("level.dat")));
    }

    @Test
    void importRefusesPathsThatLeaveTheFolder() throws IOException {
        WorldStore s = store();
        for (String evil : List.of("../evil.txt", "a/../../evil.txt", "/evil.txt", "C:/evil.txt", "a\\..\\evil.txt")) {
            Path z = zip("crystal.json", evil);
            assertThrows(WorldZip.BadZipException.class, () -> s.importZip(z, 1), evil);
        }
        assertFalse(Files.exists(tmp.resolve("evil.txt")));
        assertFalse(Files.exists(tmp.resolve("worlds/evil.txt")));
        assertEquals(List.of(), s.list(), "nothing half-imported is left behind");
    }

    @Test
    void importRefusesNonWorldsAndMultipleWorlds() throws IOException {
        WorldStore s = store();
        assertThrows(WorldZip.BadZipException.class, () -> s.importZip(zip("level.dat"), 1));
        assertThrows(WorldZip.BadZipException.class, () -> s.importZip(zip("a/crystal.json", "b/crystal.json"), 1));
        assertThrows(WorldZip.BadZipException.class, () -> s.importZip(zip("a/b/crystal.json"), 1));
    }

    @Test
    void importStopsAtTheSizeCap() throws IOException {
        Path z = tmp.resolve("bomb.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(z))) {
            out.putNextEntry(new ZipEntry("crystal.json"));
            out.write("{}".getBytes());
            out.closeEntry();
            out.putNextEntry(new ZipEntry("big.bin"));
            out.write(new byte[2 * 1024 * 1024]);
            out.closeEntry();
        }
        Path target = tmp.resolve("worlds/bomb");
        assertThrows(WorldZip.BadZipException.class, () -> WorldZip.extract(z, target, 1024 * 1024, 100));
        assertFalse(Files.exists(target));
        assertThrows(WorldZip.BadZipException.class, () -> WorldZip.extract(z, target, Long.MAX_VALUE, 1));
    }
}
