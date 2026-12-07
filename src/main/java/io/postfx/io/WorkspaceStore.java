package io.postfx.io;

import com.fasterxml.jackson.databind.JsonNode;
import io.postfx.engine.JsonUtil;
import io.postfx.model.Workspace;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Loads / saves the workspace as JSON in the data folder (see {@link DataLocation}): atomic write,
 * one backup. Several PostFX instances may share the file: a save takes a lock file, and when
 * another instance wrote the file since this one last read or wrote it, both versions are merged
 * ({@link JsonMerge}) instead of one overwriting the other.
 */
public class WorkspaceStore {
    private static final Map<Path, ReentrantLock> JVM_LOCKS = new ConcurrentHashMap<>();
    private static final long LOCK_TIMEOUT_MS = 10_000;

    private final Path file;
    private final DataLocation.Resolved location;
    /** The file as this instance last read or wrote it (null: not read yet, or no file). */
    private JsonNode base;
    private FileTime seenTime;
    private long seenSize = -1;

    public WorkspaceStore(Path file) {
        this(file, null);
    }

    private WorkspaceStore(Path file, DataLocation.Resolved location) {
        this.file = file.toAbsolutePath().normalize();
        this.location = location;
    }

    public static WorkspaceStore defaultStore() {
        DataLocation.Resolved where = DataLocation.resolve();
        return new WorkspaceStore(where.folder().resolve("workspace.json"), where);
    }

    public Path file() {
        return file;
    }

    /** Where the data folder comes from (null for a store opened on an explicit file). */
    public DataLocation.Resolved location() {
        return location;
    }

    public boolean exists() {
        return Files.exists(file);
    }

    public synchronized Workspace load() throws IOException {
        if (!Files.exists(file)) return SampleWorkspace.create();
        JsonNode tree = readTree();
        Workspace ws = JsonUtil.MAPPER.treeToValue(tree, Workspace.class);
        base = tree;
        return ws;
    }

    /** Outcome of a save: the merged workspace when another instance had changed the file, else null. */
    public record SaveResult(Workspace merged, int conflicts) {}

    public SaveResult save(Workspace ws) throws IOException {
        JsonNode mine = tree(ws);
        synchronized (this) {
            return withLock(() -> {
                JsonNode onDisk = Files.exists(file) ? readTree() : null;
                JsonNode toWrite = mine;
                Workspace merged = null;
                int conflicts = 0;
                if (onDisk != null && !onDisk.equals(base) && !onDisk.equals(mine)) {
                    JsonMerge.Result r = JsonMerge.merge(base == null ? JsonUtil.MAPPER.createObjectNode() : base, mine, onDisk);
                    toWrite = keepLocal(r.merged(), mine);
                    conflicts = r.conflicts();
                    if (!toWrite.equals(mine)) merged = JsonUtil.MAPPER.treeToValue(toWrite, Workspace.class);
                }
                write(toWrite);
                base = toWrite;
                return new SaveResult(merged, conflicts);
            });
        }
    }

    /** The file content written by another instance since this one last read or wrote it, or null. */
    public record External(JsonNode content, JsonNode base) {}

    /** Cheap check, safe from any thread: has the file changed since it was last read, written or checked? */
    public synchronized External readIfChanged() throws IOException {
        FileTime time;
        long size;
        try {
            time = Files.getLastModifiedTime(file);
            size = Files.size(file);
        } catch (NoSuchFileException e) {
            return null;
        }
        if (time.equals(seenTime) && size == seenSize) return null;
        JsonNode tree = readTree();
        if (tree.equals(base)) return null;
        return new External(tree, base);
    }

    /**
     * Merges what another instance wrote ({@link #readIfChanged()}) into {@code mine}: the merged
     * workspace, or null when there is nothing to change (or the file was written again meanwhile).
     */
    public synchronized Workspace mergeExternal(External ext, Workspace mine) throws IOException {
        if (ext == null || ext.base() != base) return null; // saved in between: the next check reads it again
        JsonNode mineTree = tree(mine);
        JsonNode merged = keepLocal(JsonMerge.merge(base == null ? JsonUtil.MAPPER.createObjectNode() : base, mineTree, ext.content()).merged(), mineTree);
        base = ext.content();
        return merged.equals(mineTree) ? null : JsonUtil.MAPPER.treeToValue(merged, Workspace.class);
    }

    /** Values that belong to this instance and are never taken from another one. */
    private static JsonNode keepLocal(JsonNode merged, JsonNode mine) {
        if (merged instanceof com.fasterxml.jackson.databind.node.ObjectNode o) {
            JsonNode active = mine.get("activeEnvironmentId");
            if (active == null) o.remove("activeEnvironmentId");
            else o.set("activeEnvironmentId", active);
        }
        return merged;
    }

    /** As the file would hold it: through text, so that numbers compare equal to the ones read from the file. */
    private static JsonNode tree(Workspace ws) throws IOException {
        return JsonUtil.MAPPER.readTree(JsonUtil.toJson(ws));
    }

    private JsonNode readTree() throws IOException {
        FileTime time = Files.getLastModifiedTime(file);
        long size = Files.size(file);
        JsonNode tree = JsonUtil.MAPPER.readTree(Files.readString(file, StandardCharsets.UTF_8));
        seenTime = time;
        seenSize = size;
        return tree;
    }

    private void write(JsonNode tree) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        Files.writeString(tmp, JsonUtil.toPrettyJson(tree), StandardCharsets.UTF_8);
        if (Files.exists(file)) {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        seenTime = Files.getLastModifiedTime(file);
        seenSize = Files.size(file);
    }

    private interface IoAction<T> {
        T run() throws IOException;
    }

    /** Runs the action holding the lock file, so that two instances never read-merge-write at once. */
    private <T> T withLock(IoAction<T> action) throws IOException {
        ReentrantLock jvm = JVM_LOCKS.computeIfAbsent(file, f -> new ReentrantLock());
        jvm.lock();
        try {
            Files.createDirectories(file.getParent());
            Path lockFile = file.resolveSibling(file.getFileName() + ".lock");
            try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                FileLock lock = null;
                long until = System.currentTimeMillis() + LOCK_TIMEOUT_MS;
                while (lock == null) {
                    lock = ch.tryLock();
                    if (lock == null) {
                        if (System.currentTimeMillis() > until) throw new IOException("The workspace is locked by another PostFX: " + lockFile);
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Interrupted while waiting for " + lockFile);
                        }
                    }
                }
                try {
                    return action.run();
                } finally {
                    lock.release();
                }
            }
        } finally {
            jvm.unlock();
        }
    }
}
