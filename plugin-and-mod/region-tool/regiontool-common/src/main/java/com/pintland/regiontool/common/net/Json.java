package com.pintland.regiontool.common.net;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** The one Gson setup used for every payload. Gson ignores unknown fields by default. */
public final class Json {
    private Json() {}

    public static final Gson GSON = new GsonBuilder()
            .disableHtmlEscaping()
            .create();
}
