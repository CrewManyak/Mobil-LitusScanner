package com.litusscanner.mobil;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** APK dosyasinin icinde ne var? (kod ve yerel kutuphaneler). Yalnizca okur. */
final class ApkFacts {
    boolean minecraftEngine, readable = true;
    final Set<String> hits = new TreeSet<>();

    static ApkFacts read(Signatures sig, Iterable<File> apks) throws InterruptedIOException {
        ApkFacts f = new ApkFacts();
        for (File apk : apks) {
            try (ZipFile zip = new ZipFile(apk)) {
                for (ZipEntry e : Collections.list(zip.entries())) {
                    Cancel.check();
                    String n = e.getName();
                    if (n.endsWith("/libminecraftpe.so")) { f.minecraftEngine = true; continue; }  // 200+ MB'lik oyun motoru: icerigi taranmaz
                    if (!(n.endsWith(".dex") || (n.startsWith("lib/") && n.endsWith(".so")) || (n.startsWith("assets/") && n.matches(".*\\.(js|lua|json|jar)$")))) continue;
                    try (InputStream in = zip.getInputStream(e)) { sig.dex.find(in, 256L << 20, f.hits); }
                }
            } catch (InterruptedIOException e) { throw e; }
            catch (IOException | IllegalArgumentException e) { f.readable = false; }
        }
        return f;
    }
}
