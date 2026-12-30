package com.litusscanner.mobil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** imzalar-mod.txt (PC surumunden aktarilir) ve imzalar-mobil.txt listeleri. */
final class Signatures {
    final Set<String> moduleNames, genericNames, clusterNames, clusterCheat, clientNames;
    /** Yalnizca enjektor/hile arayuzunde gecen cumleler: metin olarak gecmesi yeterli kanittir. */
    final Set<String> injectorTexts = new HashSet<>();
    /** Istemci paketleri ve adlari: metin olarak gecmesi uyumluluk kontrolu de olabilir. */
    final Set<String> clientMentions = new HashSet<>();
    /** paket yolu (net/wurstclient) -> istemci adi */
    final Map<String, String> javaPackages = new LinkedHashMap<>();
    final Map<String, Map<String, String>> apps = new HashMap<>();
    final Map<String, String> cheatDescriptors = new LinkedHashMap<>();
    final Set<String> relayDescriptors = new HashSet<>();
    final Matcher mods, dex;
    final Pattern brand, fileTerm, cheatLabel, macroLabel, clientName;

    static final String CHEAT = "hile-uygulamasi", TOOL = "hile-araci", GAME = "oyun-araci", ROOT = "root-araci",
        CLONE = "klon-araci", NETWORK = "ag-araci", JAVA = "java-baslatici", OFFICIAL = "resmi-minecraft";

    Signatures(String modText, String mobileText) {
        Map<String, List<String>> m = sections(modText, "##"), a = sections(mobileText, "[");
        moduleNames = new HashSet<>(need(m, "mmModuleNames"));
        genericNames = new HashSet<>(need(m, "mmGenericNames"));
        clusterNames = new HashSet<>(need(m, "mmClusterNames"));
        clusterCheat = new HashSet<>(need(m, "mmClusterCheat"));
        clientNames = new HashSet<>(need(m, "StrongNames"));
        clientName = regex(need(m, "ClientNames").get(0));
        brand = regex(need(m, "BrandRx").get(0) + "|" + need(m, "ExtraRx").get(0));
        fileTerm = regex(need(m, "SubRx").get(0));
        for (String p : need(m, "Packages")) { String[] kv = pair(p); javaPackages.put(kv[1], kv[0]); }
        for (String s : need(m, "mmCertain"))
            (s.indexOf('/') >= 0 || clientName.matcher(s).find() || s.contains("krypton") ? clientMentions : injectorTexts).add(s);
        for (String p : javaPackages.keySet()) { clientMentions.add(p + "/"); clientMentions.add(p.replace('/', '.') + "."); }

        Set<String> names = new HashSet<>(injectorTexts);
        names.addAll(clientMentions);
        names.addAll(moduleNames);
        names.addAll(genericNames);
        names.addAll(need(m, "mmPlainExtra"));
        for (String s : need(m, "mmBoth")) { names.add(s); names.add(fullwidth(s)); }
        for (String s : need(m, "mmFwOnly")) names.add(fullwidth(s));
        mods = new Matcher(names, need(m, "mmPatList"));

        for (String k : Arrays.asList(CHEAT, TOOL, GAME, ROOT, CLONE, NETWORK, JAVA, OFFICIAL)) {
            Map<String, String> list = new LinkedHashMap<>();
            for (String line : need(a, k)) { String[] kv = pair(line); list.put(kv[1], kv[0]); }
            apps.put(k, list);
        }
        cheatLabel = regex(need(a, "uygulama-adi-hile").get(0));
        macroLabel = regex(need(a, "uygulama-adi-makro").get(0));

        // APK icindeki siniflar "Ldev/sora/protohax/..." biciminde gecer
        for (Map.Entry<String, String> e : apps.get(CHEAT).entrySet()) cheatDescriptors.put("L" + e.getKey().replace('.', '/') + "/", e.getValue());
        for (String p : need(a, "bedrock-ag-kutuphanesi")) relayDescriptors.add("L" + p.replace('.', '/') + "/");
        Set<String> inDex = new HashSet<>(cheatDescriptors.keySet());
        inDex.addAll(relayDescriptors);
        inDex.addAll(moduleNames);
        inDex.addAll(need(m, "mmBoth"));
        dex = new Matcher(inDex, new HashSet<String>());
    }

    /** Listedeki paketin kendisi veya alt paketi ise adi, degilse null. "com.ornekbaska", "com.ornek" ile eslesmez. */
    String app(String kind, String pkg) {
        for (Map.Entry<String, String> e : apps.get(kind).entrySet())
            if (pkg.equals(e.getKey()) || pkg.startsWith(e.getKey() + ".")) return e.getValue();
        return null;
    }

    /** Sinif yolu bilinen bir istemcinin paketindeyse istemci adi, degilse null. */
    String clientOfClass(String entry) {
        String e = entry.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> p : javaPackages.entrySet()) if (e.startsWith(p.getKey() + "/")) return p.getValue();
        return null;
    }

    /** Dosya adinda bagimsiz kelime olarak gecen istemci adi ("wurst-1.21.jar"), yoksa "". */
    String clientInFileName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        java.util.regex.Matcher b = brand.matcher(n);
        if (b.find()) return b.group();
        for (String c : clientNames) {
            int i = n.indexOf(c);
            while (i >= 0) {
                int end = i + c.length();
                if ((i == 0 || !Character.isLetterOrDigit(n.charAt(i - 1))) && (end == n.length() || !Character.isLetter(n.charAt(end)))) return c;
                i = n.indexOf(c, i + 1);
            }
        }
        return "";
    }

    static String fullwidth(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray())
            b.append((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') ? (char) (c + 0xFEE0) : c == '-' ? '\uFF0D' : c == ',' ? '\uFF0C' : c);
        return b.toString();
    }

    private static Pattern regex(String p) { return Pattern.compile(p, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE); }

    private static String[] pair(String line) {
        int i = line.indexOf('=');
        if (i < 1) throw new IllegalArgumentException("Imza satiri hatali: " + line);
        return new String[] { line.substring(0, i).trim(), line.substring(i + 1).trim() };
    }

    private static List<String> need(Map<String, List<String>> all, String name) {
        List<String> l = all.get(name);
        if (l == null || l.isEmpty()) throw new IllegalArgumentException("Imza bolumu eksik: " + name);
        return l;
    }

    private static Map<String, List<String>> sections(String text, String mark) {
        Map<String, List<String>> all = new HashMap<>();
        List<String> current = new ArrayList<>();
        boolean comments = mark.equals("[");
        for (String raw : text.split("\n")) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            if (line.startsWith(mark)) {
                current = new ArrayList<>();
                all.put(comments ? line.substring(1, line.indexOf(']')) : line.substring(mark.length()), current);
            } else if (!line.isEmpty() && !(comments && line.startsWith("#"))) current.add(line);
        }
        return all;
    }
}
