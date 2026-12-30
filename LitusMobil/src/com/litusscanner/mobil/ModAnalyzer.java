package com.litusscanner.mobil;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Java Edition modu (.jar) incelemesi. Dosyayi yalnizca okur, calistirmaz. */
final class ModAnalyzer {
    private static final long MAX_ENTRY = 64L << 20, MAX_NESTED = 64L << 20;
    private static final int MAX_DEPTH = 4;
    private static final Pattern CHEAT_FOLDERS = Pattern.compile("(^|/)(modules?|features?|hacks?|cheats?)/(combat|movement|render|player|misc|world|exploit|visual|ghost|legit|rage)/", Pattern.CASE_INSENSITIVE);
    private static final Pattern MOD_ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    // tehlikeli davranis gostermesi beklenmeyen, taklit edilen populer modlar
    private static final Set<String> POPULAR = new HashSet<>(Arrays.asList("lithium", "sodium", "iris", "fabric-api", "modmenu", "ferritecore", "lazydfu", "starlight",
        "entityculling", "memoryleakfix", "krypton", "c2me", "immediatelyfast"));

    private final Signatures sig;
    private final File temp;

    private final Set<String> hits = new HashSet<>(), clients = new TreeSet<>(), cluster = new TreeSet<>(), where = new TreeSet<>();
    private final List<String> skipped = new ArrayList<>();
    private boolean cheatFolders, download, exfil, exec;
    private int classes, obfuscated;
    private String modId = "";

    private ModAnalyzer(Signatures sig, File temp) { this.sig = sig; this.temp = temp; }

    /** name: gosterilecek dosya adi; temp: ic ice jar'lar icin gecici klasor. Temiz modda BILGI duzeyinde bulgu doner. */
    static Finding analyze(Signatures sig, File jar, String name, String path, File temp) throws InterruptedIOException {
        ModAnalyzer a = new ModAnalyzer(sig, temp);
        Finding f;
        try (ZipFile zip = new ZipFile(jar)) {
            a.inspect(zip, 0, "");
            f = a.verdict(name);
        } catch (InterruptedIOException e) { throw e; }
        catch (IOException | IllegalArgumentException e) {
            f = Finding.of("Mod", name, 45, "Dosya açılamadı (şifreli, bozuk veya jar değil); içeriği kontrol edilemedi.");
        }
        try { f.because("SHA-1: " + sha1(jar) + " (modrinth.com ile karşılaştırılabilir)"); }
        catch (InterruptedIOException e) { throw e; }
        catch (IOException ignored) { f.because("SHA-1 hesaplanamadı."); }
        return f.at(path);
    }

    static String sha1(File f) throws IOException {
        MessageDigest d = Text.digest("SHA-1");
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) >= 0) { Cancel.check(); d.update(b, 0, n); }
        }
        return Text.hex(d.digest());
    }

    private void inspect(ZipFile zip, int depth, String prefix) throws IOException {
        for (ZipEntry e : Collections.list(zip.entries())) {
            Cancel.check();
            String n = e.getName();
            if (e.isDirectory()) continue;
            if (n.endsWith(".jar")) { nested(zip, e, depth, prefix); continue; }   // Fabric META-INF/jars, Forge META-INF/jarjar ve digerleri
            boolean isClass = n.endsWith(".class");
            Set<String> here = new HashSet<>();
            sig.mods.find(n, here);
            if (isClass) className(n);
            if (isClass || n.endsWith(".json") || n.endsWith(".toml") || n.endsWith("MANIFEST.MF")) {
                if (e.getSize() > MAX_ENTRY) skipped.add(prefix + n);
                try { content(zip, e, isClass, depth, here); }
                catch (InterruptedIOException x) { throw x; }
                catch (IOException x) { skipped.add(prefix + n); }              // sifreli veya bozuk girdi
            }
            hits.addAll(here);
            here.removeAll(sig.genericNames);
            if (!here.isEmpty() && where.size() < 40) where.add(prefix + n + " (" + Text.join(new TreeSet<>(here), 6) + ")");
        }
    }

    private void content(ZipFile zip, ZipEntry e, boolean isClass, int depth, Set<String> here) throws IOException {
        if (e.getSize() > 1 << 20) {
            try (InputStream in = zip.getInputStream(e)) { sig.mods.find(in, MAX_ENTRY, here); }
            return;
        }
        byte[] b;
        try (InputStream in = zip.getInputStream(e)) { b = Text.readAll(in, 1 << 20); }
        sig.mods.find(new ByteArrayInputStream(b), MAX_ENTRY, here);
        if (isClass) {
            String t = new String(b, StandardCharsets.ISO_8859_1);
            exec |= t.contains("java/lang/Runtime") && t.contains("getRuntime") && t.contains("exec");
            if (t.contains("openConnection")) {
                download |= t.contains("HttpURLConnection") && t.contains("FileOutputStream");
                exfil |= t.contains("setDoOutput") && t.contains("getOutputStream") && t.contains("getProperty");
            }
        } else if (depth == 0 && e.getName().equals("fabric.mod.json")) {
            java.util.regex.Matcher m = MOD_ID.matcher(new String(b, StandardCharsets.UTF_8));
            if (m.find()) modId = m.group(1);
        }
    }

    private void className(String n) {
        classes++;
        String client = sig.clientOfClass(n);
        if (client != null) clients.add(client);
        String simple = n.substring(n.lastIndexOf('/') + 1, n.length() - 6);
        int d = simple.indexOf('$');
        if (d > 0) simple = simple.substring(0, d);
        if (sig.clusterNames.contains(simple)) cluster.add(simple);
        if (CHEAT_FOLDERS.matcher(n).find()) cheatFolders = true;
        int run = 0, max = 0;
        for (String s : n.substring(0, n.length() - 6).split("/")) { run = s.length() == 1 ? run + 1 : 0; max = Math.max(max, run); }
        if (max >= 3) obfuscated++;
    }

    private void nested(ZipFile zip, ZipEntry e, int depth, String prefix) throws IOException {
        String name = prefix + e.getName();
        if (depth >= MAX_DEPTH || e.getSize() > MAX_NESTED) { skipped.add(name); return; }
        File f = File.createTempFile("nested", ".jar", temp);
        try {
            try (InputStream in = zip.getInputStream(e); OutputStream out = new FileOutputStream(f)) {
                byte[] b = new byte[1 << 16];
                long total = 0;
                int n;
                while ((n = in.read(b)) >= 0) {
                    Cancel.check();
                    if ((total += n) > MAX_NESTED) { skipped.add(name); return; }
                    out.write(b, 0, n);
                }
            }
            try (ZipFile inner = new ZipFile(f)) { inspect(inner, depth + 1, name + "!/"); }
        } catch (InterruptedIOException x) { throw x; }
        catch (IOException | IllegalArgumentException x) { skipped.add(name); }
        finally { f.delete(); }
    }

    private Finding verdict(String name) {
        int full = 0;
        for (String h : hits) if (h.codePoints().anyMatch(c -> c >= 0xFF10 && c <= 0xFF5A)) full++;
        ModVerdict v = ModVerdict.from(sig, hits, full, clients, cluster, cheatFolders);
        int score = v.score;
        List<String> why = new ArrayList<>();
        if (!v.certain.isEmpty()) why.add("Kesin iz: " + Text.join(v.certain, 12));
        if (v.blacklist) why.add("Çok sayıda farklı istemci adı yalnızca metin olarak geçiyor; anti-hile kara listesi olabilir, elle kontrol et.");
        else if (!v.mentions.isEmpty() && v.certain.isEmpty()) why.add("Bilinen istemcinin adı metin olarak geçiyor (uyumluluk kontrolü de olabilir): " + Text.join(v.mentions, 8));
        if (!v.clusterNote.isEmpty()) why.add(v.clusterNote);
        TreeSet<String> telling = new TreeSet<>(hits);
        telling.removeAll(v.generic);
        telling.removeAll(v.certain);
        telling.removeAll(v.mentions);
        if (!telling.isEmpty()) why.add("Hile adları (" + telling.size() + "): " + Text.join(telling, 15));
        if (!v.generic.isEmpty()) why.add((v.generic.size() >= 6 ? "Çok sayıda genel ad bir arada, elle kontrol et: " : "Genel adlar (puana katılmadı): ") + Text.join(v.generic, 10));
        if (full > 0) why.add("Adlar özel (tam genişlikli) harflerle gizlenmiş: " + full);

        String client = sig.clientInFileName(name);
        if (!client.isEmpty()) { score = Math.max(score, 70); why.add("Dosya adı bilinen bir istemcinin adını taşıyor: " + client); }

        int hidden = classes >= 10 ? obfuscated * 100 / classes : 0;
        List<String> risky = new ArrayList<>();
        if (download) risky.add("internetten dosya indiriyor");
        if (exfil) risky.add("sistem bilgisi gönderiyor olabilir");
        if (exec && hidden >= 25) risky.add("gizlenmiş kodda sistem komutu çalıştırıyor");
        if (hidden >= 25) risky.add("sınıfların %" + hidden + " kadarının adı gizlenmiş");
        if (!risky.isEmpty()) {
            why.add("Davranış: " + Text.join(risky, 4) + (score < 40 ? " (tek başına hile kanıtı değil)" : ""));
            if (POPULAR.contains(modId)) { score = Math.max(score, 70); why.add("Kendini \"" + modId + "\" olarak tanıtıyor ama o modda beklenmeyen davranışlar içeriyor."); }
            else if (score < 40) score = Math.max(score, 25);
        }
        if (!skipped.isEmpty()) { score = Math.max(score, 40); why.add("Açılamayan bölümler (şifreli, bozuk veya çok büyük): " + Text.join(skipped, 5)); }
        if (!where.isEmpty() && score >= 40) why.add("Bulunduğu yer: " + Text.join(where, 6));
        if (why.isEmpty()) why.add("Bilinen hile izi bulunmadı.");
        String[] r = why.toArray(new String[0]);
        return v.certain.isEmpty() ? Finding.of("Mod", name, score, r) : Finding.certain("Mod", name, r);
    }
}
