package com.pintland.shootordie.game;

public enum EliminationReason {
    KILLED("eliminated-killed"),
    TIMEOUT("eliminated-timeout"),
    BORDER("eliminated-border"),
    VOID("eliminated-void"),
    ENVIRONMENT("eliminated-environment"),
    LEFT("eliminated-left");

    public final String messageKey;

    EliminationReason(String messageKey) {
        this.messageKey = messageKey;
    }
}
