package com.google.android.datatransport;

/**
 * Stand-in for the part of Google's reporting library that the face tracker calls. The real one sends
 * usage statistics to Google; Frontlit sends nothing to anyone, so this version does nothing at all.
 */
public abstract class Event<T> {
    public static <T> Event<T> ofData(T payload) {
        return null;
    }
}
