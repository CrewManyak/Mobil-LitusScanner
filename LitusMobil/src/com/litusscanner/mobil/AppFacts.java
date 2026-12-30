package com.litusscanner.mobil;

/** Bir uygulama hakkinda Android'den alinan bilgiler. Karar AppJudge'dadir; boylece Android'siz test edilebilir. */
final class AppFacts {
    String pkg = "", label = "", version = "", installer = "", certSha256 = "", certSubject = "";
    boolean system, vpnService, accessibilityService, accessibilityEnabled;
    /** false: telefonda duran ama kurulu olmayan APK dosyasi */
    boolean installed = true;
    long firstInstall, lastUpdate, lastUsed;
    String path = "";
}
