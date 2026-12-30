package com.litusscanner.mobil;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Build;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** Tek bir tarama. Ekran donse de surer; arayuz durumu yoklayarak gosterir. */
final class Scanner extends Thread {
    static volatile Scanner current;
    // BlueStacks kendi baslaticisini uygulama listesinden gizler; silinmis sayilmasin
    private static final Set<String> HIDDEN_BY_EMULATOR = new HashSet<>(Arrays.asList("com.bluestacks.gamecenter", "com.bluestacks.home"));

    private final Context context;
    private final boolean deep;
    private final String code;
    private final List<Uri> folders;

    final Report report = new Report();
    volatile String step = "Hazırlanıyor", detail = "";
    volatile int percent;
    volatile boolean done;
    volatile Throwable error;

    Scanner(Context c, boolean deep, String code, List<Uri> folders) {
        super("tarama");
        context = c.getApplicationContext();
        this.deep = deep;
        this.code = code;
        this.folders = new ArrayList<>(folders);
    }

    static void begin(Scanner s) { Cancel.requested = false; current = s; s.start(); }

    @Override public void run() {
        long start = System.currentTimeMillis();
        try { scan(start); }
        catch (InterruptedIOException e) { report.cancelled = true; report.notChecked.add("Tarama kullanıcı tarafından yarıda kesildi: \"" + step + "\" adımı ve sonrası eksik."); }
        catch (IOException | RuntimeException | OutOfMemoryError e) { error = e; report.cancelled = true; report.notChecked.add("Tarama hata yüzünden tamamlanamadı (" + step + "): " + e); }
        report.header.put("Süre", String.format(Locale.ROOT, "%.1f sn", (System.currentTimeMillis() - start) / 1000.0));
        done = true;
    }

    private void at(int percent, String step) throws InterruptedIOException { Cancel.check(); this.percent = percent; this.step = step; detail = ""; }

    private String asset(String name) throws IOException {
        try (InputStream in = context.getAssets().open(name)) { return new String(Text.readAll(in, 1 << 22), StandardCharsets.UTF_8); }
    }

    private void scan(long now) throws IOException {
        // Android 14+, icinde "../" gecen arsivleri hic acmaz; hile bu yolla incelemeden kacabilirdi.
        // Arsivlerden ada gore dosya cikarmadigimiz icin bu denetime ihtiyac yok.
        if (Build.VERSION.SDK_INT >= 34) dalvik.system.ZipPathValidator.clearCallback();
        String modList = asset("imzalar-mod.txt"), mobileList = asset("imzalar-mobil.txt");
        Signatures sig = new Signatures(modList, mobileList);
        Apps apps = new Apps(context);
        AppJudge judge = new AppJudge(sig, now);

        AppFacts self = apps.facts(context.getApplicationInfo());
        if (!code.isEmpty()) report.header.put("Tarama kodu", code);
        report.header.put("Tarih", AppJudge.date(now));
        report.header.put("Tarama türü", deep ? "Derin" : "Hızlı");
        report.header.put("Cihaz", Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE);
        report.header.put("Uygulama", self == null ? "?" : "LitusScanner Mobil " + self.version + ", imza SHA-256 " + self.certSha256);
        report.header.put("İmza listesi", "SHA-256 " + Text.hex(Text.digest("SHA-256").digest((modList + mobileList).getBytes(StandardCharsets.UTF_8))));

        at(2, "Cihaz ayarları");
        Device.check(context, report);

        at(5, "Kullanım geçmişi");
        Map<String, Long> usage = Collections.emptyMap();
        List<ApplicationInfo> installed = apps.installed();
        if (Access.usage(context)) usage = usage(apps, judge, installed, now);
        else report.notChecked.add("Kullanım geçmişi: izin verilmedi. Taramadan önce kaldırılan uygulamalar görünmez.");

        at(10, "Uygulamalar");
        applications(sig, apps, judge, installed, usage);

        at(folders.isEmpty() ? 70 : 60, "Dosyalar");
        Files files = new Files(context, sig, judge, apps, report, t -> detail = t);
        if (Access.files(context)) files.storage(deep);
        else report.notChecked.add("Dosyalar: izin verilmedi. İndirilen APK, mod ve paketlere bakılmadı.");

        at(85, "Seçilen mod klasörleri");
        for (Uri u : folders) files.picked(u);
        if (folders.isEmpty()) report.notChecked.add("Java başlatıcısının mods klasörü seçilmedi (yalnızca Java Edition oynayanlar için gerekli).");
        report.notChecked.add("Çalışan oyunun belleği: root olmadan Android buna izin vermiyor.");
        at(100, "Bitti");
    }

    private Map<String, Long> usage(Apps apps, AppJudge judge, List<ApplicationInfo> installed, long now) {
        Map<String, Long> usage = apps.usage(now);
        Set<String> present = new HashSet<>();
        for (ApplicationInfo a : installed) present.add(a.packageName);
        TreeSet<String> gone = new TreeSet<>(), justNow = new TreeSet<>();
        for (Map.Entry<String, Long> e : usage.entrySet()) {
            if (present.contains(e.getKey()) || HIDDEN_BY_EMULATOR.contains(e.getKey())) continue;
            Finding f = judge.removed(e.getKey(), e.getValue());
            if (f != null) report.findings.add(f);
            else (now - e.getValue() < 24 * AppJudge.HOUR ? justNow : gone).add(e.getKey());
        }
        if (!justNow.isEmpty()) report.findings.add(Finding.of("Kullanım geçmişi", "Son 24 saatte kullanılmış ama kurulu görünmüyor", 40, "Taramadan önce kaldırılmış veya gizlenmiş olabilir, ne olduklarını sor: " + Text.join(justNow, 20)));
        if (!gone.isEmpty()) report.findings.add(Finding.of("Kullanım geçmişi", "Son 30 günde kullanılmış ama kurulu görünmüyor", 10, "Kaldırılmış veya gizlenmiş: " + Text.join(gone, 20)));
        report.checked.add("Kullanım geçmişi: " + usage.size() + " uygulama kaydı (30 gün)");
        return usage;
    }

    private void applications(Signatures sig, Apps apps, AppJudge judge, List<ApplicationInfo> installed, Map<String, Long> usage) throws IOException {
        AtomicInteger count = new AtomicInteger(), read = new AtomicInteger();
        List<Future<?>> jobs = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() - 1)));
        try {
            for (ApplicationInfo app : installed) {
                if (app.packageName.equals(context.getPackageName())) continue;
                jobs.add(pool.submit(() -> {
                    Cancel.check();
                    AppFacts a = apps.facts(app);
                    if (a != null) {
                        Long used = usage.get(a.pkg);
                        a.lastUsed = used == null ? 0 : used;
                        boolean open = !a.system && (deep || judge.worthReading(a));
                        if (open) { detail = a.label; read.incrementAndGet(); }
                        Finding f = judge.judge(a, open ? ApkFacts.read(sig, Apps.apks(app)) : null);
                        if (f != null) report.findings.add(f);
                    }
                    percent = 10 + 50 * count.incrementAndGet() / installed.size();
                    return null;
                }));
            }
            for (Future<?> j : jobs) j.get();
        } catch (ExecutionException e) {
            Cancel.check();
            throw new IOException("uygulama taraması", e.getCause());
        } catch (InterruptedException e) { throw new InterruptedIOException(); }
        finally { pool.shutdownNow(); }
        report.checked.add("Uygulamalar: " + count.get() + " kurulu uygulama, " + read.get() + " tanesinin kodu okundu" + (deep ? "" : " (Hızlı: mağaza dışı kurulumlar, VPN/erişilebilirlik kullananlar ve Minecraft ile ilgili olanlar)"));
    }
}
