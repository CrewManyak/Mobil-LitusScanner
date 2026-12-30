package com.litusscanner.mobil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * PC surumundeki ModVerdict'in aynisi; tek fark: Modrinth sorgusu olmadigi icin (uygulamanin internet izni yok)
 * istemci adinin yalnizca metin olarak gecmesi KESIN degil "dogrula" sayilir. KESIN icin istemcinin siniflari gerekir.
 */
final class ModVerdict {
    int score;
    final List<String> certain = new ArrayList<>();
    final List<String> mentions = new ArrayList<>();
    final List<String> generic = new ArrayList<>();
    String clusterNote = "";
    boolean blacklist;

    static ModVerdict from(Signatures sig, Collection<String> hits, int fullwidth, Collection<String> clientsByClass, Collection<String> classNames, boolean cheatFolders) {
        ModVerdict v = new ModVerdict();
        int modules = 0;
        TreeSet<String> clients = new TreeSet<>();
        for (String h : new TreeSet<>(hits)) {
            if (sig.injectorTexts.contains(h)) v.certain.add(h);
            if (sig.clientMentions.contains(h)) v.mentions.add(h);
            if (sig.genericNames.contains(h)) v.generic.add(h);
            if (sig.moduleNames.contains(h)) modules++;
            java.util.regex.Matcher m = sig.clientName.matcher(h);
            if (m.find()) clients.add(m.group().toLowerCase(java.util.Locale.ROOT).replace("-", ""));
        }
        int other = hits.size() - v.generic.size();
        v.score = other >= 6 ? 70 : other >= 4 ? 55 : other == 3 ? 45 : other == 2 ? 35 : other == 1 ? 20 : 0;
        if (fullwidth > 0) v.atLeast(50);
        if (fullwidth >= 2) v.score += 10;
        v.atLeast(modules >= 6 ? 84 : modules >= 4 ? 75 : modules == 3 ? 70 : modules == 2 ? 55 : modules == 1 ? 25 : 0);
        if (v.generic.size() >= 6) v.atLeast(45);
        if (!v.mentions.isEmpty()) v.atLeast(75);
        for (String c : clientsByClass) v.certain.add(c + " sınıfları");

        int cheat = 0;
        for (String n : classNames) if (sig.clusterCheat.contains(n)) cheat++;
        String text = "(" + classNames.size() + "): " + Text.join(classNames, 12) + (cheatFolders ? ", modules/combat dizilimi" : "");
        if (cheat >= 4 || (cheatFolders && cheat >= 3)) v.certain.add("hile modülü sınıfları " + text);
        else if (cheat >= 2 || (cheatFolders && cheat >= 1)) { v.atLeast(70); v.clusterNote = "olası hile modülü sınıfları " + text; }
        else if (classNames.size() >= 4 || (cheatFolders && !classNames.isEmpty()) || (classNames.size() >= 2 && other > 0)) { v.atLeast(45); v.clusterNote = "hilelerde de görülen sınıf adları " + text; }

        // cok sayida farkli istemci adi yalnizca metin olarak geciyorsa bu genelde bir anti-hile kara listesidir
        if (clients.size() >= 4 && v.certain.isEmpty()) { v.blacklist = true; v.score = 45; }
        if (!v.certain.isEmpty()) v.score = 100;
        v.score = Math.min(v.score, v.certain.isEmpty() ? Finding.MAX_WITHOUT_PROOF : 100);
        return v;
    }

    private void atLeast(int s) { if (s > score) score = s; }
}
