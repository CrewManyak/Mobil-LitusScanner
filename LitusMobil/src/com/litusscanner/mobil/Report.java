package com.litusscanner.mobil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Tarama sonucu ve HTML ciktisi. */
final class Report {
    final Map<String, String> header = new LinkedHashMap<>();
    final List<Finding> findings = Collections.synchronizedList(new ArrayList<Finding>());
    /** Neyin kontrol edildigi / edilemedigi. "Bulgu yok" ile "bakilamadi" karismasin. */
    final List<String> checked = Collections.synchronizedList(new ArrayList<String>());
    final List<String> notChecked = Collections.synchronizedList(new ArrayList<String>());
    boolean cancelled;

    int count(int level) {
        int n = 0;
        synchronized (findings) { for (Finding f : findings) if (f.level() == level) n++; }
        return n;
    }

    List<Finding> sorted() {
        List<Finding> l;
        synchronized (findings) { l = new ArrayList<>(findings); }
        l.sort((a, b) -> a.level() != b.level() ? b.level() - a.level() : b.score - a.score);
        return l;
    }

    String summary() {
        int c = count(Finding.CERTAIN), s = count(Finding.SUSPICIOUS);
        String t = c > 0 ? c + " kesin iz bulundu" : s > 0 ? s + " şüpheli bulgu var, doğrulanmalı" : "Bilinen hile izi bulunmadı";
        return cancelled ? "Tarama yarıda kesildi. " + t : t;
    }

    /** En yuksek skordan yuzdelik skor tahmini (0-100). */
    int percent() {
        List<Finding> all = sorted();
        if (all.isEmpty()) return 0;
        int c = count(Finding.CERTAIN);
        int s = count(Finding.SUSPICIOUS);
        if (c > 0) return Math.min(100, 85 + Math.min(15, c * 5));
        if (s > 0) return Math.min(80, 45 + Math.min(35, s * 10));
        return Math.min(25, all.get(0).score);
    }

    /** En supheli ilk 5 bulguyu Discord embed alani olarak hazirlar. */
    String topFindingsText() {
        List<Finding> all = sorted();
        if (all.isEmpty()) return "Bulgu yok.";
        StringBuilder sb = new StringBuilder();
        int limit = Math.min(5, all.size());
        for (int i = 0; i < limit; i++) {
            Finding f = all.get(i);
            if (i > 0) sb.append("\n");
            sb.append("• **").append(Finding.levelName(f.level())).append("** (").append(f.score).append(") ")
              .append(f.title);
            if (f.area != null && !f.area.isEmpty()) {
                sb.append(" — *").append(f.area).append("*");
            }
        }
        return sb.toString();
    }

    String html() {
        StringBuilder b = new StringBuilder("<!DOCTYPE html><html lang=\"tr\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>LitusScanner Mobil raporu</title><style>"
            + "body{background:#09090D;color:#ECECF2;font:15px/1.5 sans-serif;max-width:760px;margin:0 auto;padding:20px}h1{font-size:22px}h2{font-size:16px;margin-top:28px}"
            + "table{border-collapse:collapse;width:100%}td{padding:4px 12px 4px 0;vertical-align:top;overflow-wrap:anywhere}td:first-child{color:#8B8B9D;white-space:nowrap}"
            + ".f{background:#16161F;border:1px solid #272735;border-radius:10px;padding:12px 14px;margin:10px 0;overflow-wrap:anywhere}.f b{font-size:16px}.p{float:right;font-weight:700}"
            + ".l2 .p{color:#FF7A87}.l1 .p{color:#FFC266}.l0 .p,.w,.a{color:#8B8B9D}.w{font-family:monospace;font-size:13px;white-space:pre-line}ul{margin:6px 0 0;padding-left:20px}</style></head><body><h1>LitusScanner Mobil</h1><p><b>");
        b.append(Text.html(summary())).append("</b></p><table>");
        for (Map.Entry<String, String> e : header.entrySet()) b.append("<tr><td>").append(Text.html(e.getKey())).append("</td><td>").append(Text.html(e.getValue())).append("</td></tr>");
        b.append("</table><p class=\"a\">KESİN: bilinen hilenin kendisi. ŞÜPHELİ: elle doğrulanmalı, tek başına ban sebebi değil. BİLGİ: yalnızca bağlam.</p><h2>Bulgular</h2>");
        List<Finding> all = sorted();
        if (all.isEmpty()) b.append("<p>Bulgu yok.</p>");
        for (Finding f : all) {
            b.append("<div class=\"f l").append(f.level()).append("\"><span class=\"p\">").append(Finding.levelName(f.level())).append(" · ").append(f.score).append("</span><span class=\"a\">").append(Text.html(f.area))
                .append("</span><br><b>").append(Text.html(f.title)).append("</b><div class=\"w\">").append(Text.html(f.where)).append("</div><ul>");
            for (String r : f.reasons) b.append("<li>").append(Text.html(r)).append("</li>");
            b.append("</ul></div>");
        }
        list(b, "Kontrol edilemeyenler", notChecked);
        list(b, "Kontrol edilenler", checked);
        return b.append("</body></html>").toString();
    }

    private static void list(StringBuilder b, String title, List<String> items) {
        b.append("<h2>").append(title).append("</h2><ul>");
        synchronized (items) { for (String s : items) b.append("<li>").append(Text.html(s)).append("</li>"); }
        b.append("</ul>");
    }
}
