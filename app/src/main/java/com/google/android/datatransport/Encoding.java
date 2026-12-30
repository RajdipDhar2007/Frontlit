package com.google.android.datatransport;

/**
 * Stand-in for the part of Google's reporting library that the face tracker calls. The real one sends
 * usage statistics to Google; Frontlit sends nothing to anyone, so this version does nothing at all.
 */
public final class Encoding {
    private Encoding() {}

    public static Encoding of(String name) {
        return new Encoding();
    }
}
