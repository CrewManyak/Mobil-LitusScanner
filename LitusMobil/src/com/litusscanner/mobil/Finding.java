package com.litusscanner.mobil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Tek bir bulgu. Karar degil, kanit bildirir. */
final class Finding {
    static final int INFO = 0, SUSPICIOUS = 1, CERTAIN = 2;
    /** Somut kanit yoksa bir bulgu en fazla bu puani alir (PC surumuyle ayni). */
    static final int MAX_WITHOUT_PROOF = 84;

    final String area, title;
    final int score;
    final boolean certain;
    final List<String> reasons = new ArrayList<>();
    String where = "";

    private Finding(String area, String title, int score, boolean certain, String... reasons) {
        this.area = area;
        this.title = title;
        this.score = certain ? 100 : Math.max(0, Math.min(MAX_WITHOUT_PROOF, score));
        this.certain = certain;
        this.reasons.addAll(Arrays.asList(reasons));
    }

    static Finding certain(String area, String title, String... reasons) { return new Finding(area, title, 100, true, reasons); }

    static Finding of(String area, String title, int score, String... reasons) { return new Finding(area, title, score, false, reasons); }

    Finding at(String where) { this.where = where == null ? "" : where; return this; }

    Finding because(String reason) { if (!reason.isEmpty()) reasons.add(reason); return this; }

    int level() { return certain ? CERTAIN : score >= 40 ? SUSPICIOUS : INFO; }

    static String levelName(int level) { return level == CERTAIN ? "KESİN" : level == SUSPICIOUS ? "ŞÜPHELİ" : "BİLGİ"; }
}
