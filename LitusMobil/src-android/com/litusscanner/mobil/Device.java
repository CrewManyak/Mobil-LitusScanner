package com.litusscanner.mobil;

import android.content.ContentResolver;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.ProxyInfo;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Taramanin guvenilirligini etkileyen cihaz ayarlari. */
final class Device {
    static void check(Context c, Report r) {
        List<String> root = new ArrayList<>();
        for (String p : new String[] { "/system/bin/su", "/system/xbin/su", "/sbin/su", "/vendor/bin/su", "/su/bin/su", "/data/local/xbin/su", "/data/local/bin/su", "/system/app/Superuser.apk", "/data/adb/magisk" })
            if (new File(p).exists()) root.add(p);
        if (Build.TAGS != null && Build.TAGS.contains("test-keys")) root.add("resmî olmayan Android yapısı (test-keys)");
        if (!root.isEmpty()) r.findings.add(Finding.of("Cihaz", "Root izi", 45, "Rootlu cihazda hile uygulamaları kendini bu taramadan gizleyebilir.", Text.join(root, 6)));

        if (hooked()) r.findings.add(Finding.of("Cihaz", "Tarama uygulamasına müdahale ediliyor", 80, "Xposed/LSPosed bu uygulamanın içine yüklenmiş; sonuçlar değiştirilmiş olabilir."));

        if (emulator()) r.findings.add(Finding.of("Cihaz", "Emülatör", 30, "Tarama gerçek telefonda değil emülatörde yapılmış görünüyor.", Build.MANUFACTURER + " " + Build.MODEL + " (" + Build.HARDWARE + ")"));

        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities k = cm.getNetworkCapabilities(n);
            if (k != null && k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                r.findings.add(Finding.of("Cihaz", "VPN açık", 30, "Bazı Bedrock hileleri oyunun trafiğini VPN bağlantısıyla değiştirir. Hangi uygulamanın VPN'i olduğunu sor."));
                break;
            }
        }
        ProxyInfo proxy = cm.getDefaultProxy();
        if (proxy != null && proxy.getHost() != null) r.findings.add(Finding.of("Cihaz", "Ağ vekil sunucusu (proxy) ayarlı", 30, proxy.getHost() + ":" + proxy.getPort()));

        ContentResolver s = c.getContentResolver();
        List<String> dev = new ArrayList<>();
        if (setting(s, Settings.Global.ADB_ENABLED, 0) == 1) dev.add("USB hata ayıklama açık");
        if (setting(s, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1) dev.add("geliştirici seçenekleri açık");
        if (setting(s, Settings.Global.AUTO_TIME, 1) == 0) dev.add("saat elle ayarlanmış (kayıt zamanları yanıltıcı olabilir)");
        if (!dev.isEmpty()) r.findings.add(Finding.of("Cihaz", "Cihaz ayarları", 10, dev.toArray(new String[0])));
        r.checked.add("Cihaz: root, Xposed, emülatör, VPN, proxy ve geliştirici ayarları");
    }

    private static int setting(ContentResolver s, String name, int missing) {
        try { return Settings.Global.getInt(s, name, missing); } catch (SecurityException e) { return missing; }
    }

    private static boolean hooked() {
        for (StackTraceElement e : new Throwable().getStackTrace()) if (e.getClassName().startsWith("de.robv.android.xposed") || e.getClassName().contains("LSPHooker")) return true;
        try { Class.forName("de.robv.android.xposed.XposedBridge", false, ClassLoader.getSystemClassLoader()); return true; }
        catch (ClassNotFoundException e) { return false; }
    }

    private static boolean emulator() {
        String all = (Build.FINGERPRINT + " " + Build.HARDWARE + " " + Build.PRODUCT + " " + Build.MODEL).toLowerCase(java.util.Locale.ROOT);
        if (all.matches(".*(generic_x86|sdk_gphone|goldfish|ranchu|vbox|bluestacks|nox|ldplayer|memu).*")) return true;
        for (String p : new String[] { "/data/.bluestacks.prop", "/system/bin/bstshutdown", "/dev/vboxguest", "/dev/bstvmsg", "/dev/qemu_pipe", "/dev/goldfish_pipe", "/system/bin/nox-prop", "/system/bin/ldinit" }) if (new File(p).exists()) return true;
        return Build.SUPPORTED_ABIS.length > 0 && Build.SUPPORTED_ABIS[0].startsWith("x86");
    }
}
