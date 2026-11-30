package com.pintland.log.server.db;

/**
 * Decides whether an incoming edit should be flagged as a conflict.
 *
 * <p>A conflict never blocks or drops anything: the revision is always saved. The flag only
 * makes the book show "two versions of this page exist", so the player can pick.
 */
public final class RevisionPolicy {
    private RevisionPolicy() {}

    /**
     * @param baseRev the revision the player was looking at when they edited (null if the client
     *                did not say, e.g. an older mod or a create replayed as an edit)
     * @param headRev the newest revision currently stored
     * @return true if the edit should be flagged as a conflict
     */
    public static boolean isConflict(Integer baseRev, int headRev) {
        // TODO(human): decide which edits get the "two versions kept" flag.
        // Flagging everything is the safe placeholder: nothing is lost, the book just over-warns.
        return true;
    }
}
