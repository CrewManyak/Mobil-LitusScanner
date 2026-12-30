package com.litusscanner.mobil;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Paylasilan depolamadaki ve oyuncunun sectigi klasorlerdeki mod, APK ve paketler. */
final class Files {
    // oyunun kendi dosyalari: mod degildir
    private static final Set<String> GAME_FILES = new HashSet<>(Arrays.asList("libraries", "assets", "natives", "cache", ".cache", "runtimes"));
    private static final Set<String> PACKS = new HashSet<>(Arrays.asList("mcpack", "mcaddon", "mcworld", "mctemplate", "zip"));
    private static final Set<String> NAME_ONLY = new HashSet<>(Arrays.asList("apks", "xapk", "apkm", "rar", "7z", "so", "lua", "js"));
    private static final Pattern XRAY = Pattern.compile("x[ _-]?ray", Pattern.CASE_INSENSITIVE);

    interface Step { void now(String text); }

    private final Context context;
    private final Signatures sig;
    private final AppJudge judge;
    private final Apps apps;
    private final Report report;
    private final Step step;
    private final Map<String, Finding> seen = new HashMap<>();
    private int files, mods, apks, denied;

    Files(Context c, Signatures sig, AppJudge judge, Apps apps, Report report, Step step) {
        context = c; this.sig = sig; this.judge = judge; this.apps = apps; this.report = report; this.step = step;
    }

    void storage(boolean deep) throws InterruptedIOException {
        File root = Environment.getExternalStorageDirectory();
        if (deep) {
            walk(root, 0);
            File[] volumes = new File("/storage").listFiles();   // SD kart
            if (volumes != null) for (File v : volumes) if (v.getName().matches("[0-9A-F]{4}-[0-9A-F]{4}")) walk(v, 0);
        } else {
            File[] top = root.listFiles();
            if (top != null) for (File f : top)
                if (f.isFile()) file(f);
                else if (f.getName().matches("(?i)downloads?|documents|games|.*(minecraft|pojav|launcher|mods|fcl).*")) walk(f, 0);
        }
        report.checked.add("Dosyalar (" + (deep ? "tüm paylaşılan depolama" : "İndirilenler, Belgeler, games ve başlatıcı klasörleri") + "): " + files + " dosya, " + mods + " jar, " + apks + " APK");
        if (denied > 0) report.notChecked.add(denied + " klasör okunamadı.");
        report.notChecked.add("Diğer uygulamaların özel klasörleri (Android/data): Android izin vermiyor. Java başlatıcısının modları için \"mods klasörü seç\" kullanılmalı.");
    }

    private void walk(File dir, int depth) throws InterruptedIOException {
        Cancel.check();
        String p = dir.getPath();
        if (p.endsWith("/Android/data") || p.endsWith("/Android/obb") || GAME_FILES.contains(dir.getName()) || depth > 24) return;
        File[] list = dir.listFiles();
        if (list == null) { denied++; return; }
        for (File f : list) if (f.isDirectory()) walk(f, depth + 1); else file(f);
    }

    private void file(File f) throws InterruptedIOException {
        Cancel.check();
        files++;
        String name = f.getName(), ext = extension(name);
        if (ext.equals("jar")) mod(f, name, f.getPath());
        else if (ext.equals("apk")) apk(f);
        else if (PACKS.contains(ext) || NAME_ONLY.contains(ext)) {
            String why = clue(name, "Dosya adında");
            if (why.isEmpty() && PACKS.contains(ext)) why = packClue(f);
            if (!why.isEmpty()) report.findings.add(Finding.of("Dosya", name, 60, why, "Değiştirilme: " + AppJudge.date(f.lastModified())).at(f.getPath()));
        }
    }

    // "mod.jar.disabled" ve "mod.disabled" kapatilmis moddur
    private static String extension(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".disabled")) { n = n.substring(0, n.length() - 9); if (n.lastIndexOf('.') < 0) return "jar"; }
        return n.substring(n.lastIndexOf('.') + 1);
    }

    private String clue(String text, String where) {
        java.util.regex.Matcher m = sig.brand.matcher(text);
        if (m.find()) return where + " bilinen bir istemcinin adı geçiyor: " + m.group();
        m = XRAY.matcher(text);
        if (m.find()) return where + " X-ray geçiyor.";
        m = sig.fileTerm.matcher(text);
        return m.find() ? where + " hile modülü adı geçiyor: " + m.group() : "";
    }

    /** Kaynak/davranis paketinin kendi tanitimi. */
    private String packClue(File f) {
        try (ZipFile z = new ZipFile(f)) {
            for (ZipEntry e : Collections.list(z.entries())) {
                if (!e.getName().endsWith("manifest.json") && !e.getName().endsWith("pack.mcmeta")) continue;
                String t;
                try (InputStream in = z.getInputStream(e)) { t = new String(Text.readAll(in, 1 << 18), StandardCharsets.UTF_8); }
                java.util.regex.Matcher m = Pattern.compile("\"(?:name|description)\"\\s*:\\s*\"([^\"]{1,200})\"").matcher(t);
                while (m.find()) { String why = clue(m.group(1), "Paketin kendi tanıtımında"); if (!why.isEmpty()) return why; }
            }
        } catch (IOException | IllegalArgumentException ignored) { }   // sifreli/bozuk arsiv: adi zaten kontrol edildi
        return "";
    }

    private void apk(File f) throws InterruptedIOException {
        apks++;
        step.now(f.getName());
        AppFacts a = apps.archive(f);
        if (a == null) {
            String why = clue(f.getName(), "Dosya adında");
            if (!why.isEmpty()) report.findings.add(Finding.of("Dosya", f.getName(), 60, why, "APK okunamadı.").at(f.getPath()));
            return;
        }
        if (a.pkg.equals(context.getPackageName())) return;
        Finding x = judge.judge(a, ApkFacts.read(sig, Collections.singletonList(f)));
        if (x != null) report.findings.add(x.because("Dosya tarihi: " + AppJudge.date(f.lastModified())));
    }

    private void mod(File f, String name, String path) throws InterruptedIOException {
        mods++;
        step.now(name);
        String key = null;
        try { key = name + ModAnalyzer.sha1(f); }
        catch (InterruptedIOException e) { throw e; }
        catch (IOException ignored) { }                  // analyze() okunamadigini zaten bildirir
        Finding known = seen.get(key);
        if (known != null) { known.at(known.where + "\n" + path); return; }   // ayni dosya baska klasorde: bir kez say
        Finding x = ModAnalyzer.analyze(sig, f, name, path, context.getCacheDir());
        if (key != null) seen.put(key, x);
        report.findings.add(x);
    }

    /** Oyuncunun dosya seciciyle verdigi klasor (PojavLauncher vb. burada gorunur). */
    void picked(Uri tree) throws InterruptedIOException {
        int before = mods;
        List<String> failed = new ArrayList<>();
        String root = DocumentsContract.getTreeDocumentId(tree);
        documents(tree, root, "", 0, failed);
        String shown = root.substring(root.lastIndexOf('/') + 1);
        report.checked.add("Seçilen klasör \"" + shown + "\": " + (mods - before) + " jar");
        if (mods == before && failed.isEmpty()) report.notChecked.add("Seçilen klasörde (\"" + shown + "\") hiç .jar yok; yanlış klasör seçilmiş olabilir.");
        if (!failed.isEmpty()) report.notChecked.add("Seçilen klasörde okunamayanlar: " + Text.join(failed, 10));
    }

    private void documents(Uri tree, String id, String path, int depth, List<String> failed) throws InterruptedIOException {
        Cancel.check();
        if (depth > 12) return;
        ContentResolver r = context.getContentResolver();
        List<String[]> items = new ArrayList<>();
        try (Cursor c = r.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), new String[] { Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE }, null, null, null)) {
            while (c != null && c.moveToNext()) items.add(new String[] { c.getString(0), String.valueOf(c.getString(1)), c.getString(2) });
        } catch (RuntimeException e) { failed.add(path.isEmpty() ? "/" : path); return; }   // saglayici uygulama hata verdi veya izin geri alindi
        for (String[] d : items) {
            String shown = path + "/" + d[1];
            if (Document.MIME_TYPE_DIR.equals(d[2])) { if (!GAME_FILES.contains(d[1])) documents(tree, d[0], shown, depth + 1, failed); continue; }
            if (!extension(d[1]).equals("jar")) continue;
            File copy = null;
            try {
                copy = File.createTempFile("mod", ".jar", context.getCacheDir());
                try (InputStream in = r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, d[0])); OutputStream out = new FileOutputStream(copy)) {
                    byte[] b = new byte[1 << 16];
                    int n;
                    while ((n = in.read(b)) >= 0) { Cancel.check(); out.write(b, 0, n); }
                }
                mod(copy, d[1], shown);
            } catch (InterruptedIOException e) { throw e; }
            catch (IOException | RuntimeException e) { failed.add(shown); }
            finally { if (copy != null) copy.delete(); }
        }
    }
}
