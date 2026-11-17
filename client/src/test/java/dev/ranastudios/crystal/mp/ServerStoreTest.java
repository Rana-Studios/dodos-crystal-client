package dev.ranastudios.crystal.mp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServerStoreTest {
    @TempDir
    Path dir;

    private static List<String> names(List<ServerStore.Entry> l) {
        return l.stream().map(e -> e.name).toList();
    }

    @Test
    void savesAndLoadsEverything() {
        Path file = dir.resolve("servers.json");
        ServerStore s = new ServerStore(file);
        ServerStore.Folder cpvp = s.addFolder("CPvP", null);
        ServerStore.Folder eu = s.addFolder("EU", cpvp.id);
        ServerStore.Entry e = s.add("Delve", "play.delvepvp.net", eu.id);
        e.tags = ServerStore.cleanTags(List.of(" Crystal ", "crystal", "EU"));
        e.colour = "#8B6FD6";
        e.pinned = true;
        e.autoReconnect = false;
        e.playtimeMs = 4_000_000;
        s.state().imported = true;
        s.save();

        ServerStore back = new ServerStore(file);
        back.load();
        ServerStore.Entry r = back.byIp("PLAY.delvepvp.net ").orElseThrow();
        assertEquals("Delve", r.name);
        assertEquals(List.of("crystal", "eu"), r.tags, "tags trimmed, lower case, no duplicates");
        assertEquals(eu.id, r.folder);
        assertTrue(r.pinned);
        assertFalse(r.reconnects());
        assertEquals(4_000_000, r.playtimeMs);
        assertTrue(back.state().imported);
        assertEquals(cpvp.id, back.folder(eu.id).orElseThrow().parent);
    }

    @Test
    void handEditedFilesAreRepaired() throws Exception {
        Path file = dir.resolve("servers.json");
        Files.writeString(file, """
            {"sort":"SIDEWAYS","folders":[{"id":"a","name":"A"},{"id":"b","name":"B","parent":"a"},{"id":"c","name":"","parent":"b"}],
             "servers":[{"id":"1","name":"","ip":"x","folder":"gone","colour":"red","resourcePacks":"maybe",
                         "tags":["a","b","c","d","e","f","g"]},{"id":"2"}]}
            """);
        ServerStore s = new ServerStore(file);
        s.load();
        assertEquals(ServerStore.Sort.LAST_PLAYED, s.sort());
        assertNull(s.folder("c").orElseThrow().parent, "c sat two levels deep: moved to the top");
        assertEquals("Folder", s.folder("c").orElseThrow().name);
        assertEquals(1, s.state().servers.size(), "a server with no address is dropped");
        ServerStore.Entry e = s.state().servers.getFirst();
        assertNull(e.folder, "a missing folder means the top");
        assertNull(e.colour, "not a colour");
        assertEquals("prompt", e.resourcePacks);
        assertEquals(ServerStore.MAX_TAGS, e.tags.size());
        assertEquals("Minecraft Server", e.name);
    }

    @Test
    void foldersNestOneLevelOnly() {
        ServerStore s = new ServerStore(null);
        ServerStore.Folder a = s.addFolder("A", null);
        ServerStore.Folder b = s.addFolder("B", a.id);
        ServerStore.Folder c = s.addFolder("C", b.id);
        assertNull(c.parent, "B is already inside A: C can't go in it");
        assertFalse(s.moveFolder(c, b.id));
        assertFalse(s.moveFolder(a, c.id), "A holds B: it can't go inside anything");
        assertFalse(s.moveFolder(a, a.id));
        assertTrue(s.moveFolder(c, a.id));
        assertTrue(s.moveFolder(b, null));
        assertNull(b.parent);
    }

    @Test
    void deletingAFolderMovesWhatItHeldUp() {
        ServerStore s = new ServerStore(null);
        ServerStore.Folder a = s.addFolder("A", null);
        ServerStore.Folder b = s.addFolder("B", a.id);
        ServerStore.Entry inB = s.add("x", "x", b.id);
        ServerStore.Entry inA = s.add("y", "y", a.id);
        s.removeFolder(b);
        assertEquals(a.id, inB.folder);
        s.removeFolder(a);
        assertNull(inA.folder);
        assertNull(inB.folder);
        assertTrue(s.state().folders.isEmpty());
    }

    @Test
    void pinnedFirstThenTheSort() {
        ServerStore s = new ServerStore(null);
        ServerStore.Entry a = s.add("Alpha", "a", null);
        ServerStore.Entry b = s.add("bravo", "b", null);
        ServerStore.Entry c = s.add("Charlie", "c", null);
        a.lastJoined = 1;
        b.lastJoined = 3;
        c.lastJoined = 2;
        Map<String, Long> ping = Map.of("a", 40L, "b", -1L, "c", 20L);
        Map<String, Integer> players = Map.of("a", 5, "b", 500, "c", 50);
        assertEquals(List.of("bravo", "Charlie", "Alpha"), names(s.servers(null, null, e -> ping.get(e.ip), e -> players.get(e.ip))));
        a.pinned = true;
        assertEquals(List.of("Alpha", "bravo", "Charlie"), names(s.servers(null, null, e -> ping.get(e.ip), e -> players.get(e.ip))));
        a.pinned = false;
        s.state().sort = "PING";
        assertEquals(List.of("Charlie", "Alpha", "bravo"), names(s.servers(null, null, e -> ping.get(e.ip), e -> players.get(e.ip))),
            "no answer sorts last");
        s.state().sort = "PLAYERS";
        assertEquals(List.of("bravo", "Charlie", "Alpha"), names(s.servers(null, null, e -> ping.get(e.ip), e -> players.get(e.ip))));
        s.state().sort = "NAME";
        assertEquals(List.of("Alpha", "bravo", "Charlie"), names(s.servers(null, null, e -> ping.get(e.ip), e -> players.get(e.ip))),
            "case doesn't matter");
    }

    @Test
    void tagsFilterAndHaveStableColours() {
        ServerStore s = new ServerStore(null);
        ServerStore.Entry a = s.add("A", "a", null);
        ServerStore.Entry b = s.add("B", "b", null);
        a.tags = List.of("crystal", "eu");
        b.tags = List.of("na");
        assertEquals(List.of("crystal", "eu", "na"), s.allTags());
        assertEquals(List.of("A"), names(s.servers(null, "eu", e -> 0, e -> 0)));
        assertEquals(s.tagColour("eu"), s.tagColour("eu"));
        assertTrue(ServerStore.validColour(s.tagColour("anything")));
        s.state().tagColours.put("eu", "#123456");
        assertEquals("#123456", s.tagColour("eu"));
    }

    @Test
    void movingAServerIntoAFolderThatIsGoneMeansTheTop() {
        ServerStore s = new ServerStore(null);
        ServerStore.Entry e = s.add("A", "a", "nope");
        assertNull(e.folder);
        ServerStore.Folder f = s.addFolder("F", null);
        assertTrue(s.move(e, f.id));
        assertFalse(s.move(e, f.id), "already there");
        assertEquals(1, s.count(f.id));
    }
}
