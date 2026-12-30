package com.litusscanner.mobil;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.os.Build;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Android'in paket ve kullanim bilgilerini AppFacts'e cevirir. */
final class Apps {
    private final Context context;
    private final PackageManager pm;
    private final Set<String> enabledServices = new HashSet<>();

    @SuppressWarnings("deprecation")
    private static final int FLAGS = PackageManager.GET_SERVICES | (Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);

    Apps(Context c) {
        context = c;
        pm = c.getPackageManager();
        AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
        for (AccessibilityServiceInfo i : am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
            if (i.getResolveInfo() != null) enabledServices.add(i.getResolveInfo().serviceInfo.packageName);
        // servis henuz baglanmamissa yukaridaki listede gorunmez; ayarda "paket/sinif:paket/sinif" olarak durur
        String setting = null;
        try { setting = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES); }
        catch (SecurityException ignored) { }            // bazi yeni surumler okutmayabilir; yukaridaki liste yeterli
        if (setting != null) for (String s : setting.split(":")) if (s.indexOf('/') > 0) enabledServices.add(s.substring(0, s.indexOf('/')));
    }

    List<ApplicationInfo> installed() { return pm.getInstalledApplications(0); }

    /** Kurulu uygulama; bu arada kaldirildiysa null. */
    AppFacts facts(ApplicationInfo app) {
        PackageInfo p;
        try { p = pm.getPackageInfo(app.packageName, FLAGS); }
        catch (PackageManager.NameNotFoundException e) { return null; }
        AppFacts f = from(p, app);
        f.system = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        f.installer = installer(app.packageName);
        f.accessibilityEnabled = enabledServices.contains(app.packageName);
        f.firstInstall = p.firstInstallTime;
        f.lastUpdate = p.lastUpdateTime;
        return f;
    }

    /** Kurulu olmayan APK dosyasi; Android okuyamiyorsa null. */
    AppFacts archive(File apk) {
        PackageInfo p = pm.getPackageArchiveInfo(apk.getPath(), FLAGS);
        if (p == null || p.applicationInfo == null) return null;
        p.applicationInfo.sourceDir = p.applicationInfo.publicSourceDir = apk.getPath();
        AppFacts f = from(p, p.applicationInfo);
        f.installed = false;
        f.path = apk.getPath();
        return f;
    }

    private AppFacts from(PackageInfo p, ApplicationInfo app) {
        AppFacts f = new AppFacts();
        f.pkg = app.packageName;
        f.label = String.valueOf(pm.getApplicationLabel(app)).trim();
        f.version = p.versionName == null ? "" : p.versionName;
        if (p.services != null)
            for (ServiceInfo s : p.services) {
                f.vpnService |= "android.permission.BIND_VPN_SERVICE".equals(s.permission);
                f.accessibilityService |= "android.permission.BIND_ACCESSIBILITY_SERVICE".equals(s.permission);
            }
        Signature s = signer(p);
        if (s != null) {
            f.certSha256 = Text.hex(Text.digest("SHA-256").digest(s.toByteArray()));
            try { f.certSubject = ((X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(s.toByteArray()))).getSubjectX500Principal().toString(); }
            catch (CertificateException ignored) { }
        }
        return f;
    }

    @SuppressWarnings("deprecation")
    private static Signature signer(PackageInfo p) {
        Signature[] all = p.signatures;
        if (Build.VERSION.SDK_INT >= 28) all = p.signingInfo == null ? null : p.signingInfo.getApkContentsSigners();
        return all == null || all.length == 0 ? null : all[0];
    }

    @SuppressWarnings("deprecation")
    private String installer(String pkg) {
        String i = null;
        try { i = Build.VERSION.SDK_INT >= 30 ? pm.getInstallSourceInfo(pkg).getInstallingPackageName() : pm.getInstallerPackageName(pkg); }
        catch (PackageManager.NameNotFoundException | IllegalArgumentException ignored) { }
        return i == null ? "" : i;
    }

    static List<File> apks(ApplicationInfo app) {
        List<File> l = new ArrayList<>();
        l.add(new File(app.sourceDir));
        if (app.splitSourceDirs != null) for (String s : app.splitSourceDirs) l.add(new File(s));
        return l;
    }

    /** paket -> son kullanim, son 30 gun. Kaldirilmis uygulamalar da gecer. */
    Map<String, Long> usage(long now) {
        Map<String, Long> last = new HashMap<>();
        UsageStatsManager m = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
        for (Map.Entry<String, UsageStats> e : m.queryAndAggregateUsageStats(now - 30L * 24 * AppJudge.HOUR, now).entrySet())
            if (e.getValue().getTotalTimeInForeground() > 0) last.put(e.getKey(), e.getValue().getLastTimeUsed());
        UsageEvents events = m.queryEvents(now - 7L * 24 * AppJudge.HOUR, now);
        UsageEvents.Event e = new UsageEvents.Event();
        while (events != null && events.getNextEvent(e))
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                Long old = last.get(e.getPackageName());
                if (old == null || old < e.getTimeStamp()) last.put(e.getPackageName(), e.getTimeStamp());
            }
        return last;
    }
}
