package com.litusscanner.mobil;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Uygulama bilgilerinden bulgu uretir. */
final class AppJudge {
    private static final Set<String> STORES = new HashSet<>(Arrays.asList("com.android.vending", "com.amazon.venezia", "com.sec.android.app.samsungapps", "com.huawei.appmarket", "com.xiaomi.mipicks"));
    static final long HOUR = 3600000L;

    private final Signatures sig;
    private final long now;

    AppJudge(Signatures sig, long now) { this.sig = sig; this.now = now; }

    boolean official(String pkg) { return sig.app(Signatures.OFFICIAL, pkg) != null; }

    /** Adi, izinleri veya kaynagi yuzunden icerigi Hizli taramada da okunmali mi? */
    boolean worthReading(AppFacts a) {
        return !a.system && (!STORES.contains(a.installer) || a.vpnService || a.accessibilityService || official(a.pkg)
            || (a.label + " " + a.pkg).toLowerCase(Locale.ROOT).matches(".*(minecraft|mcpe|bedrock).*"));
    }

    /** c: APK icerigi okunmadiysa null */
    Finding judge(AppFacts a, ApkFacts c) {
        String area = a.installed ? "Uygulama" : "APK dosyası", title = a.label.isEmpty() ? a.pkg : a.label;
        List<String> why = new ArrayList<>();
        int score = 0;

        String cheat = sig.app(Signatures.CHEAT, a.pkg);
        if (cheat != null) return details(Finding.certain(area, title, "Bilinen hile istemcisi: " + cheat), a);
        if (c != null)
            for (Map.Entry<String, String> e : sig.cheatDescriptors.entrySet())
                if (c.hits.contains(e.getKey())) return details(Finding.certain(area, title, "İçinde bilinen hile istemcisinin kodu var: " + e.getValue(), "Paket adı değiştirilmiş: " + a.pkg), a);

        boolean official = official(a.pkg);
        if (official) {
            boolean publicKey = a.certSubject.contains("android@android.com") || a.certSubject.contains("CN=Android Debug");
            if (publicKey) { score = 84; why.add("Minecraft, Mojang yerine herkese açık bir test anahtarıyla imzalanmış: APK değiştirilmiş."); }
            else if (!a.system && a.installed && !STORES.contains(a.installer)) { score = 45; why.add("Minecraft uygulama mağazasından kurulmamış; değiştirilmiş bir sürüm olabilir."); }
            else if (!a.installed) { score = 30; why.add("Mağaza dışından indirilmiş Minecraft kurulum dosyası."); }
            if (a.installed && a.lastUpdate > 0 && now - a.lastUpdate < 6 * HOUR && now >= a.lastUpdate) { score = Math.max(score, 45); why.add("Taramadan kısa süre önce kurulmuş veya güncellenmiş: " + date(a.lastUpdate)); }
            why.add("İmza SHA-256: " + a.certSha256);
        } else if (c != null && c.minecraftEngine) {
            score = 84;
            why.add("Başka bir ad altında Minecraft'ın oyun motorunu içeriyor: değiştirilmiş oyun kopyası.");
        }

        score = known(a, score, why);

        String name = a.label + " " + a.pkg;
        if (!official && score < 60 && sig.cheatLabel.matcher(a.label).find()) { score = 60; why.add("Uygulama adı Minecraft hilesine benziyor."); }
        else if (!official && !a.system && score < 60 && sig.brand.matcher(a.label).find()) { score = 60; why.add("Uygulama adı bilinen bir hile istemcisiyle aynı."); }
        if (sig.macroLabel.matcher(a.label).find() || (a.accessibilityService && sig.macroLabel.matcher(name).find())) {
            score = Math.max(score, a.accessibilityEnabled ? 75 : a.accessibilityService ? 50 : 30);
            why.add(a.accessibilityEnabled ? "Otomatik tıklama/makro uygulaması ve erişilebilirlik izni ŞU AN AÇIK." : a.accessibilityService ? "Otomatik tıklama/makro uygulaması (şu an kapalı)." : "Adı otomatik tıklama/makro uygulamasına benziyor.");
        }

        if (c != null) {
            if (!c.readable) { why.add("APK içeriği tamamen okunamadı."); if (score > 0) score = Math.max(score, 40); }
            TreeSet<String> names = new TreeSet<>(c.hits);
            names.removeAll(sig.relayDescriptors);
            boolean relay = names.size() < c.hits.size();
            if (relay && !official) { score = Math.max(score, a.vpnService ? 75 : 60); why.add("Bedrock ağ trafiğini okuyup değiştirebilen kütüphane içeriyor" + (a.vpnService ? " ve VPN açabiliyor" : "") + "."); }
            int n = names.size();
            // tek bir ad her uygulamada rastlanti olabilir
            if (n >= 2) {
                score = Math.max(score, n >= 6 ? 84 : n >= 4 ? 75 : n == 3 ? 60 : 30);
                why.add("İçinde hile modülü adları geçiyor (" + n + "): " + Text.join(names, 12));
            }
        }
        if (why.isEmpty()) return null;
        return details(Finding.of(area, title, score, why.toArray(new String[0])), a);
    }

    private int known(AppFacts a, int score, List<String> why) {
        String[][] kinds = {
            { Signatures.TOOL, "80", "Oyun belleğini veya uygulamaları değiştirebilen araç: " },
            { Signatures.GAME, "60", "Minecraft Bedrock'a mod veya menü ekleyebilen başlatıcı: " },
            { Signatures.ROOT, "45", "Root/hook aracı; diğer uygulamaları gizleyebilir: " },
            { Signatures.CLONE, "40", "Uygulamaları ayrı bir alanda çalıştırır, oradaki oyun bu taramada görünmez: " },
            { Signatures.NETWORK, "35", "Ağ trafiğini izleyen araç: " },
            { Signatures.JAVA, "10", "Java Edition başlatıcısı; \"mods klasörü seç\" ile modları da tara: " }
        };
        for (String[] k : kinds) {
            String n = sig.app(k[0], a.pkg);
            if (n == null) continue;
            why.add(k[2] + n);
            score = Math.max(score, Integer.parseInt(k[1]));
        }
        return score;
    }

    private Finding details(Finding f, AppFacts a) {
        if (a.installed) {
            f.because("Kaynak: " + (a.installer.isEmpty() ? "bilinmiyor (dosyadan kurulmuş olabilir)" : a.installer) + (a.firstInstall > 0 ? ", kurulum: " + date(a.firstInstall) : ""));
            if (a.lastUsed > 0) f.because("Son kullanım: " + date(a.lastUsed));
        }
        return f.at(a.pkg + (a.version.isEmpty() ? "" : "  v" + a.version) + (a.installed || a.path.isEmpty() ? "" : "\n" + a.path));
    }

    /** Kullanim gecmisinde olup artik kurulu olmayan paket. Bilinen bir sey degilse null. */
    Finding removed(String pkg, long lastUsed) {
        String name = sig.app(Signatures.CHEAT, pkg);
        int score = 84;
        if (name == null) { name = sig.app(Signatures.TOOL, pkg); score = 70; }
        if (name == null) { name = sig.app(Signatures.GAME, pkg); score = 60; }
        return name == null ? null : Finding.of("Kullanım geçmişi", name, score, "Kullanılmış ama artık kurulu görünmüyor: kaldırılmış veya gizlenmiş.", "Son kullanım: " + date(lastUsed)).at(pkg);
    }

    static String date(long t) { return new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.ROOT).format(new Date(t)); }
}
