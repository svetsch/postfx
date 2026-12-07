package io.postfx;

import com.fasterxml.jackson.databind.JsonNode;
import io.postfx.engine.JsonUtil;
import io.postfx.io.DataLocation;
import io.postfx.io.JsonMerge;
import io.postfx.io.WorkspaceStore;
import io.postfx.io.WorkspaceSync;
import io.postfx.model.Collection;
import io.postfx.model.Environment;
import io.postfx.model.HistoryEntry;
import io.postfx.model.Items;
import io.postfx.model.KeyValue;
import io.postfx.model.RequestItem;
import io.postfx.model.Workspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Several PostFX instances sharing one data folder. */
class WorkspaceSharingTest {

    @Test
    void dataFolderComesFromTheOptionTheEnvironmentTheSettingsOrTheDefault(@TempDir Path dir) throws Exception {
        Path props = dir.resolve("home/postfx.properties");
        Path fallback = dir.resolve("home");
        assertEquals(DataLocation.Source.DEFAULT, resolve(null, null, props, fallback).source());

        Path shared = dir.resolve("shared");
        DataLocation.writeConfigured(props, shared);
        assertEquals(shared, resolve(null, " ", props, fallback).folder());
        assertEquals(DataLocation.Source.SETTINGS, resolve(null, null, props, fallback).source());
        assertEquals(dir.resolve("env"), resolve(null, dir.resolve("env").toString(), props, fallback).folder());
        DataLocation.Resolved opt = resolve(dir.resolve("opt").toString(), dir.resolve("env").toString(), props, fallback);
        assertEquals(dir.resolve("opt"), opt.folder());
        assertEquals(DataLocation.Source.OPTION, opt.source());

        DataLocation.writeConfigured(props, null);
        assertNull(DataLocation.readConfigured(props));

        String before = System.getProperty(DataLocation.PROPERTY);
        try {
            assertArrayEquals(new String[] {"run", "c.json"}, DataLocation.applyOption(new String[] {"--data-dir", "X:/team", "run", "c.json"}));
            assertEquals("X:/team", System.getProperty(DataLocation.PROPERTY));
            assertArrayEquals(new String[0], DataLocation.applyOption(new String[] {"--data-dir=Y:/other"}));
            assertEquals("Y:/other", System.getProperty(DataLocation.PROPERTY));
        } finally {
            if (before == null) System.clearProperty(DataLocation.PROPERTY);
            else System.setProperty(DataLocation.PROPERTY, before);
        }
    }

    private static DataLocation.Resolved resolve(String property, String env, Path props, Path fallback) throws Exception {
        var m = DataLocation.class.getDeclaredMethod("resolve", String.class, String.class, Path.class, Path.class);
        m.setAccessible(true);
        return (DataLocation.Resolved) m.invoke(null, property, env, props, fallback);
    }

    @Test
    void twoInstancesKeepEachOthersChanges(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("workspace.json");
        WorkspaceStore first = new WorkspaceStore(file);
        Workspace a = first.load(); // sample workspace
        first.save(a);

        WorkspaceStore second = new WorkspaceStore(file);
        Workspace b = second.load();

        // A adds a collection and a global, B edits a request and adds another global, both save
        a.collections.add(new Collection("Added in A"));
        a.globals.add(new KeyValue("fromA", "1"));
        assertNull(first.save(a).merged(), "nothing changed on disk yet");

        RequestItem inB = Items.flatten(b.collections.get(0)).get(0);
        inB.request.url = "https://changed-in-b.example";
        b.globals.add(new KeyValue("fromB", "2"));
        b.activeEnvironmentId = null;
        WorkspaceStore.SaveResult saved = second.save(b);
        assertNotNull(saved.merged(), "B merges what A saved meanwhile");
        assertEquals(0, saved.conflicts());

        Workspace onDisk = JsonUtil.MAPPER.readValue(Files.readString(file), Workspace.class);
        assertTrue(onDisk.collections.stream().anyMatch(c -> c.name.equals("Added in A")));
        assertEquals("https://changed-in-b.example", Items.flatten(onDisk.collections.get(0)).get(0).request.url);
        assertTrue(onDisk.globals.stream().anyMatch(g -> g.key.equals("fromA")));
        assertTrue(onDisk.globals.stream().anyMatch(g -> g.key.equals("fromB")));

        // B updates its memory in place
        WorkspaceSync.Changes inMemory = WorkspaceSync.apply(b, saved.merged());
        assertTrue(inMemory.tree);
        assertSame(inB, Items.flatten(b.collections.get(0)).get(0), "unchanged objects are kept");

        // A sees what B saved: its request object is updated in place and reported
        WorkspaceStore.External ext = first.readIfChanged();
        assertNotNull(ext);
        RequestItem inA = Items.flatten(a.collections.get(0)).get(0);
        Collection addedInA = a.collections.get(a.collections.size() - 1);
        Workspace merged = first.mergeExternal(ext, a);
        assertNotNull(merged);
        assertNotNull(a.activeEnvironmentId);
        assertNotNull(merged.activeEnvironmentId, "the active environment stays the one of this instance");
        WorkspaceSync.Changes changes = WorkspaceSync.apply(a, merged);
        assertSame(inA, Items.flatten(a.collections.get(0)).get(0));
        assertEquals("https://changed-in-b.example", inA.request.url);
        assertTrue(changes.changed.contains(inA));
        assertSame(addedInA, a.collections.get(a.collections.size() - 1));
        assertTrue(a.globals.stream().anyMatch(g -> g.key.equals("fromB")));
        assertNull(first.readIfChanged(), "nothing new until someone saves again");

        // a request deleted in A disappears from B
        a.collections.get(0).items.remove(0);
        first.save(a);
        Workspace afterDelete = second.mergeExternal(second.readIfChanged(), b);
        WorkspaceSync.Changes deleted = WorkspaceSync.apply(b, afterDelete);
        assertFalse(deleted.removed.isEmpty());
        assertEquals(a.collections.get(0).items.size(), b.collections.get(0).items.size());
    }

    @Test
    void sameValueChangedOnBothSidesKeepsMine() throws Exception {
        JsonNode base = tree("""
                {"environments": [{"id": "e1", "name": "Dev", "values": [{"key": "url", "value": "a"}]}],
                 "history": [{"timestamp": 1, "name": "one"}], "settings": {"timeoutMs": 1000}}""");
        JsonNode mine = tree("""
                {"environments": [{"id": "e1", "name": "Dev", "values": [{"key": "url", "value": "mine"}]}],
                 "history": [{"timestamp": 2, "name": "two"}, {"timestamp": 1, "name": "one"}], "settings": {"timeoutMs": 1000}}""");
        JsonNode theirs = tree("""
                {"environments": [{"id": "e1", "name": "Development", "values": [{"key": "url", "value": "theirs"}, {"key": "token", "value": "t"}]},
                                  {"id": "e2", "name": "Prod", "values": []}],
                 "history": [{"timestamp": 3, "name": "three"}, {"timestamp": 1, "name": "one"}], "settings": {"timeoutMs": 5000}}""");
        JsonMerge.Result r = JsonMerge.merge(base, mine, theirs);
        assertEquals(1, r.conflicts());
        JsonNode env = r.merged().get("environments");
        assertEquals(2, env.size());
        assertEquals("Development", env.get(0).get("name").asText());
        assertEquals("mine", env.get(0).get("values").get(0).get("value").asText());
        assertEquals("t", env.get(0).get("values").get(1).get("value").asText());
        assertEquals(3, r.merged().get("history").size());
        assertEquals(5000, r.merged().get("settings").get("timeoutMs").asInt());
    }

    @Test
    void historyEntriesFromBothInstancesAreKept() {
        Workspace w = new Workspace();
        HistoryEntry h = new HistoryEntry();
        h.timestamp = 5;
        h.name = "x";
        Workspace newer = new Workspace();
        newer.history.add(h);
        newer.environments.add(new Environment("Dev"));
        WorkspaceSync.Changes c = WorkspaceSync.apply(w, newer);
        assertTrue(c.history);
        assertTrue(c.environments);
        assertEquals(List.of("Dev"), w.environments.stream().map(e -> e.name).toList());
    }

    private static JsonNode tree(String json) throws Exception {
        return JsonUtil.MAPPER.readTree(json);
    }
}
