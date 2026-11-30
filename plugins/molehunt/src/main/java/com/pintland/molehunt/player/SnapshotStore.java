package com.pintland.molehunt.player;

import java.io.File;
import java.io.IOException;
import java.util.UUID;

/**
 * One file per player in plugins/PintlandMoleHunt/snapshots. A file only exists while the player still
 * has something to get back, so it survives crashes and restarts until they are restored.
 */
public final class SnapshotStore {

    private final File dir;

    public SnapshotStore(File dataFolder) {
        this.dir = new File(dataFolder, "snapshots");
        dir.mkdirs();
    }

    public boolean has(UUID id) {
        return file(id).isFile();
    }

    public void save(UUID id, Snapshot snapshot) throws IOException {
        snapshot.save(file(id));
    }

    public Snapshot load(UUID id) {
        return has(id) ? Snapshot.load(file(id)) : null;
    }

    /** Used when a start is cancelled: the player also gets sent back to where they were. */
    public void markReturnHome(UUID id) throws IOException {
        Snapshot s = load(id);
        if (s != null) save(id, s.withReturnHome());
    }

    public void delete(UUID id) {
        file(id).delete();
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }
}
