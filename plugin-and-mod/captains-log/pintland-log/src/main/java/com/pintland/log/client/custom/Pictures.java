package com.pintland.log.client.custom;

import com.google.gson.JsonObject;
import com.pintland.log.client.LogClient;
import com.pintland.log.common.Png;
import java.util.UUID;

/**
 * Where every photo and sketch goes: into the Gallery the moment it exists (so nothing taken is
 * ever lost), then, if the player picks one, a copy on the last page of another tab.
 */
public final class Pictures {
    private Pictures() {}

    /** A picture saved to the Gallery: its id and the revision the next change builds on. */
    public static final class Saved {
        public final String id;
        int rev = 1;

        Saved(String id) {
            this.id = id;
        }
    }

    /** The server's size limit, a little under so the request itself fits too. */
    private static int limitBytes() {
        com.google.gson.JsonObject c = LogClient.get().config();
        int kb = 256;
        if (c != null && c.has("customization") && c.getAsJsonObject("customization").has("max-image-kb")) {
            kb = c.getAsJsonObject("customization").get("max-image-kb").getAsInt();
        }
        return Math.max(32, kb) * 1024 - 2048;
    }

    /** Encode to fit the server's limit. */
    public static Png.Fitted fit(int w, int h, int[] argb) {
        return Png.encodeFitting(w, h, argb, limitBytes());
    }

    /** Save a new picture straight into the Gallery. */
    public static Saved toGallery(int w, int h, int[] argb, String title, JsonObject meta) {
        Png.Fitted f = fit(w, h, argb);
        Saved s = new Saved(UUID.randomUUID().toString());
        LogClient.get().uploadPicture(s.id, null, "photos", title, f.png(), meta);
        LogClient.get().expectGalleryToast(s.id);
        return s;
    }

    /** The player changed the look or caption after it was saved: the Gallery picture is updated. */
    public static void update(Saved s, int w, int h, int[] argb, String title, JsonObject meta) {
        Png.Fitted f = fit(w, h, argb);
        LogClient.get().uploadPicture(s.id, s.rev, "photos", title, f.png(), meta);
        s.rev++;
    }

    /** Add a Gallery picture to the end of another tab too. */
    public static void file(Saved s, String tab) {
        if (tab != null && !"photos".equals(tab)) {
            LogClient.get().pageAction("file", s.id, null, null, false, tab);
        }
    }

    /** Taken back (Retake): the Gallery copy goes to the Trash, where it can still be restored. */
    public static void retract(Saved s) {
        try {
            LogClient.get().hide(s.id);
        } catch (java.io.IOException e) {
            LogClient.LOG.warn("Could not move the retaken picture to the Trash", e);
        }
    }
}
