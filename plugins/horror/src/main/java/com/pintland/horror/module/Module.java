package com.pintland.horror.module;

/**
 * One switchable feature. Started when effects go on (if its switch in config.yml is true) and
 * stopped when they go off. stop() must undo everything start() and the module's tasks changed.
 */
public interface Module {

    /** The key under "modules:" in config.yml. */
    String key();

    void start();

    void stop();
}
