package com.google.android.datatransport.cct;

import com.google.android.datatransport.runtime.Destination;

/**
 * Stand-in for the part of Google's reporting library that the face tracker calls. The real one sends
 * usage statistics to Google; Frontlit sends nothing to anyone, so this version does nothing at all.
 */
public final class CCTDestination implements Destination {
    public static final CCTDestination INSTANCE = new CCTDestination();

    private CCTDestination() {}
}
