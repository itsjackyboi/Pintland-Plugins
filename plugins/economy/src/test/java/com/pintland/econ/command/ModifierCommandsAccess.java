package com.pintland.econ.command;

/** Test access to the package-private modifier factor parser. */
public final class ModifierCommandsAccess {

    private ModifierCommandsAccess() {
    }

    public static double parse(String s) {
        return ModifierCommands.parseFactor(s);
    }
}
