package com.pintland.regiontool.common.net;

/** A message that could not be parsed. Receivers log it and drop that one message. */
public class ProtocolException extends Exception {
    public ProtocolException(String message) {
        super(message);
    }
}
