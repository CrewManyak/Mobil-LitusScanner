package com.litusscanner.mobil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/** Yuzlerce adi veri uzerinden tek geciste arar (Aho-Corasick). Buyuk/kucuk harf duyarli. */
final class Matcher {
    private static final int WINDOW = 1 << 18;
    // en uzun desen 60 bayti gecmez; pencere sinirina denk gelen esleme bir sonraki pencerede tam gorunur
    private static final int OVERLAP = 512, SAFE = 128;

    private final List<String> words = new ArrayList<>();
    private final boolean[] wholeWord;
    private final int[] lengths;
    private final int[] table;
    private final int[][] output;

    /** wholeWordOnly: baska bir kelimenin parcasiysa sayilmaz. Yalnizca harften olusan adlar her zaman boyledir. */
    Matcher(Collection<String> names, Collection<String> wholeWordOnly) {
        LinkedHashSet<String> all = new LinkedHashSet<>(names);
        all.addAll(wholeWordOnly);
        all.remove("");
        words.addAll(all);
        wholeWord = new boolean[words.size()];
        lengths = new int[words.size()];

        List<int[]> next = new ArrayList<>();
        List<List<Integer>> outs = new ArrayList<>();
        next.add(newState());
        outs.add(null);
        for (int id = 0; id < words.size(); id++) {
            String w = words.get(id);
            wholeWord[id] = !names.contains(w) || w.matches("[A-Za-z]+");
            byte[] p = w.getBytes(StandardCharsets.UTF_8);
            if (p.length > SAFE) throw new IllegalArgumentException("Imza cok uzun: " + w);
            lengths[id] = p.length;
            int s = 0;
            for (byte b : p) {
                int c = b & 255;
                if (next.get(s)[c] < 0) {
                    next.get(s)[c] = next.size();
                    next.add(newState());
                    outs.add(null);
                }
                s = next.get(s)[c];
            }
            if (outs.get(s) == null) outs.set(s, new ArrayList<Integer>());
            outs.get(s).add(id);
        }
        int[] fail = new int[next.size()];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int c = 0; c < 256; c++) {
            int t = next.get(0)[c];
            if (t < 0) next.get(0)[c] = 0; else queue.add(t);
        }
        while (!queue.isEmpty()) {
            int s = queue.remove();
            List<Integer> inherited = outs.get(fail[s]);
            if (inherited != null) {
                if (outs.get(s) == null) outs.set(s, new ArrayList<Integer>());
                outs.get(s).addAll(inherited);
            }
            for (int c = 0; c < 256; c++) {
                int t = next.get(s)[c], f = next.get(fail[s])[c];
                if (t < 0) next.get(s)[c] = f;
                else { fail[t] = f; queue.add(t); }
            }
        }
        table = new int[next.size() * 256];
        output = new int[next.size()][];
        for (int s = 0; s < next.size(); s++) {
            for (int c = 0; c < 256; c++) table[(s << 8) | c] = next.get(s)[c] << 8;
            List<Integer> o = outs.get(s);
            if (o == null) continue;
            output[s] = new int[o.size()];
            for (int i = 0; i < o.size(); i++) output[s][i] = o.get(i);
        }
    }

    private static int[] newState() { int[] a = new int[256]; Arrays.fill(a, -1); return a; }

    private static boolean letter(byte b) { return (b >= 'a' && b <= 'z') || (b >= 'A' && b <= 'Z'); }

    void find(String text, Collection<String> hits) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        window(b, b.length, true, true, hits);
    }

    /** Akisi sonuna (veya limite) kadar okur; tamami bellege alinmaz. */
    void find(InputStream in, long limit, Collection<String> hits) throws IOException {
        byte[] buf = new byte[WINDOW];
        int have = 0;
        boolean first = true;
        long total = 0;
        while (true) {
            Cancel.check();
            int n = 0;
            while (have < buf.length && (n = in.read(buf, have, buf.length - have)) >= 0) { have += n; total += n; }
            boolean last = n < 0 || total >= limit;
            window(buf, have, first, last, hits);
            if (last) return;
            System.arraycopy(buf, have - OVERLAP, buf, 0, OVERLAP);
            have = OVERLAP;
            first = false;
        }
    }

    private void window(byte[] data, int length, boolean first, boolean last, Collection<String> hits) {
        List<int[]> found = null;
        int s = 0;
        for (int i = 0; i < length; i++) {
            s = table[s | (data[i] & 255)];
            int[] o = output[s >> 8];
            if (o == null) continue;
            for (int id : o) {
                int start = i - lengths[id] + 1, end = i + 1;
                if (!first && start < SAFE) continue;           // onceki pencerede goruldu
                if (!last && end >= length) continue;           // sonraki pencerede tam gorunecek
                if (wholeWord[id] && ((start > 0 && letter(data[start - 1])) || (end < length && letter(data[end])))) continue;
                if (found == null) found = new ArrayList<>();
                found.add(new int[] { start, end, id });
            }
        }
        if (found == null) return;
        // ayni yerde ic ice eslesmelerden yalnizca en uzunu
        found.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(b[1], a[1]));
        int lastEnd = 0;
        for (int[] f : found) {
            if (f[0] < lastEnd) continue;
            lastEnd = f[1];
            hits.add(words.get(f[2]));
        }
    }
}
