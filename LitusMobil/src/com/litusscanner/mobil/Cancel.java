package com.litusscanner.mobil;

import java.io.InterruptedIOException;

/** Tarama iptali: uzun donguler arada bir check() cagirir. */
final class Cancel {
    static volatile boolean requested;

    static void check() throws InterruptedIOException {
        if (requested) throw new InterruptedIOException("iptal");
    }
}
