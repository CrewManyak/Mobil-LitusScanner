package com.litusscanner.mobil;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Tek ekran: onay, ilerleme, sonuc. */
public final class MainActivity extends Activity {
    private static final int PICK_FOLDER = 1, SAVE = 2, FILES = 3;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Uri> folders = new ArrayList<>();
    private Scanner shown;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.main);
        if (saved != null) for (String s : saved.getStringArrayList("folders")) folders.add(Uri.parse(s));

        CheckBox consent = findViewById(R.id.consent);
        Button start = findViewById(R.id.start);
        consent.setOnCheckedChangeListener((v, on) -> start.setEnabled(on));
        start.setOnClickListener(v -> {
            String code = ((EditText) findViewById(R.id.code)).getText().toString().trim();
            Scanner.begin(new Scanner(this, ((RadioButton) findViewById(R.id.mode_deep)).isChecked(), code, folders));
            refresh();
        });
        findViewById(R.id.files_grant).setOnClickListener(v -> askFiles());
        findViewById(R.id.usage_grant).setOnClickListener(v -> openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        findViewById(R.id.folder_pick).setOnClickListener(v -> open(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).putExtra("android.content.extra.SHOW_ADVANCED", true), PICK_FOLDER));
        findViewById(R.id.cancel).setOnClickListener(v -> { Cancel.requested = true; v.setEnabled(false); });
        findViewById(R.id.share).setOnClickListener(v -> share());
        findViewById(R.id.save).setOnClickListener(v -> open(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/html")
            .putExtra(Intent.EXTRA_TITLE, "litus-rapor-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(new Date()) + ".html"), SAVE));
        findViewById(R.id.again).setOnClickListener(v -> new AlertDialog.Builder(this).setMessage(R.string.again_question)
            .setPositiveButton(R.string.again, (d, w) -> { Scanner.current = null; consent.setChecked(false); refresh(); }).setNegativeButton(R.string.dismiss, null).show());
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        ArrayList<String> l = new ArrayList<>();
        for (Uri u : folders) l.add(u.toString());
        out.putStringArrayList("folders", l);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacksAndMessages(null); }

    private void refresh() {
        ui.removeCallbacksAndMessages(null);
        Scanner s = Scanner.current;
        show(R.id.page_start, s == null);
        show(R.id.page_scan, s != null && !s.done);
        show(R.id.page_result, s != null && s.done);
        if (s == null) { shown = null; access(); }
        else if (s.done) { getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (shown != s) { shown = s; result(s); } }
        else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            findViewById(R.id.cancel).setEnabled(!Cancel.requested);
            ((ProgressBar) findViewById(R.id.progress)).setProgress(s.percent);
            text(R.id.scan_step, Cancel.requested ? getString(R.string.cancelling) : s.step);
            text(R.id.scan_detail, s.detail);
            ui.postDelayed(this::refresh, 200);
        }
    }

    private void access() {
        status(R.id.files_status, R.id.files_grant, Access.files(this));
        status(R.id.usage_status, R.id.usage_grant, Access.usage(this));
        TextView f = findViewById(R.id.folder_status);
        f.setText(folders.isEmpty() ? getString(R.string.folder_none) : getString(R.string.folder_count, folders.size()));
        f.setTextColor(getColor(folders.isEmpty() ? R.color.muted : R.color.good));
    }

    private void status(int text, int button, boolean on) {
        TextView t = findViewById(text);
        t.setText(on ? R.string.granted : R.string.not_granted);
        t.setTextColor(getColor(on ? R.color.good : R.color.muted));
        show(button, !on);
    }

    private void askFiles() {
        if (Build.VERSION.SDK_INT < 30) requestPermissions(new String[] { Manifest.permission.READ_EXTERNAL_STORAGE }, FILES);
        else openSettings(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
    }

    /** Once bu uygulamanin satirini, olmazsa genel listeyi acar. */
    private void openSettings(String action) {
        try { startActivity(new Intent(action, Uri.parse("package:" + getPackageName()))); }
        catch (ActivityNotFoundException e) {
            open(new Intent(action.equals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION) ? Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION : action), 0);
        }
    }

    private void open(Intent i, int request) {
        try { startActivityForResult(i, request); }
        catch (ActivityNotFoundException e) { toast(R.string.no_app); }
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] results) {
        access();
        // "Bir daha sorma" secildiyse Android pencere acmaz: ayar sayfasina gotur
        if (request == FILES && !Access.files(this) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE)) openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (request == PICK_FOLDER) {
            if (!folders.contains(u)) folders.add(u);
            access();
        } else if (request == SAVE && Scanner.current != null) {
            try (OutputStream out = getContentResolver().openOutputStream(u, "w")) { out.write(Scanner.current.report.html().getBytes(StandardCharsets.UTF_8)); toast(R.string.saved); }
            catch (IOException | RuntimeException e) { toast(R.string.save_failed); }
        }
    }

    private void share() {
        if (Scanner.current == null) return;
        try (OutputStream out = new FileOutputStream(ReportProvider.file(this))) { out.write(Scanner.current.report.html().getBytes(StandardCharsets.UTF_8)); }
        catch (IOException e) { toast(R.string.save_failed); return; }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/html").putExtra(Intent.EXTRA_STREAM, ReportProvider.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("", ReportProvider.uri()));
        open(Intent.createChooser(i, getString(R.string.share)), 0);
    }

    // ---------------- sonuc ----------------

    private void result(Scanner s) {
        Report r = s.report;
        int certain = r.count(Finding.CERTAIN), suspicious = r.count(Finding.SUSPICIOUS);
        TextView title = findViewById(R.id.result_title);
        title.setText(r.summary());
        title.setTextColor(getColor(certain > 0 ? R.color.bad : suspicious > 0 || r.cancelled ? R.color.warn : R.color.good));
        StringBuilder h = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : r.header.entrySet())
            if (!e.getKey().equals("Uygulama") && !e.getKey().equals("İmza listesi")) h.append(h.length() > 0 ? "\n" : "").append(e.getKey()).append(": ").append(e.getValue());
        text(R.id.result_info, h.toString());

        LinearLayout main = findViewById(R.id.findings), info = findViewById(R.id.info_list);
        main.removeAllViews();
        info.removeAllViews();
        for (Finding f : r.sorted()) row(f.level() == Finding.INFO ? info : main, f);
        show(R.id.no_findings, main.getChildCount() == 0);
        TextView toggle = findViewById(R.id.info_toggle);
        show(R.id.info_toggle, info.getChildCount() > 0);
        info.setVisibility(View.GONE);
        toggle.setText(getString(R.string.info_show, info.getChildCount()));
        toggle.setOnClickListener(v -> {
            boolean open = info.getVisibility() != View.VISIBLE;
            info.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setText(getString(open ? R.string.info_hide : R.string.info_show, info.getChildCount()));
        });
        text(R.id.not_checked, bullets(r.notChecked));
        text(R.id.checked, bullets(r.checked));
        findViewById(R.id.result_scroll).scrollTo(0, 0);

        // Tam log metnini olustur
        StringBuilder logBuilder = new StringBuilder();
        logBuilder.append("=== LitusScanner Mobil Tarama Logu ===\n");
        for (java.util.Map.Entry<String, String> e : r.header.entrySet()) {
            logBuilder.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
        }
        logBuilder.append("\n--- Ozet ---\n").append(r.summary()).append("\n");
        logBuilder.append("\n--- Bulgular (").append(r.findings.size()).append(") ---\n");
        for (Finding f : r.sorted()) {
            logBuilder.append("[").append(Finding.levelName(f.level())).append(" · ").append(f.score).append("] ")
                .append(f.area).append(" - ").append(f.title).append("\n");
            if (!f.where.isEmpty()) logBuilder.append("  Konum: ").append(f.where).append("\n");
            for (String rs : f.reasons) logBuilder.append("  * ").append(rs).append("\n");
        }
        logBuilder.append("\n--- Kontrol Edilenler ---\n").append(bullets(r.checked)).append("\n");
        logBuilder.append("\n--- Kontrol Edilemeyenler ---\n").append(bullets(r.notChecked)).append("\n");

        // Tarama bittiginde raporu ve loglari Discord webhook'una gonder
        DiscordWebhook.DiscordReport dr = new DiscordWebhook.DiscordReport();
        dr.player = r.header.get("Tarama kodu");
        dr.percent = r.percent();
        dr.mode = "Mobil Tarama";
        dr.duration = r.header.get("Süre");
        dr.files = r.checked.size();
        dr.cancelled = r.cancelled;
        dr.verdict = r.summary();
        dr.top = r.topFindingsText();
        dr.htmlName = "rapor.html";
        dr.html = r.html();
        dr.logName = "log.txt";
        dr.log = logBuilder.toString();

        DiscordWebhook.sendReportAsync(dr, new DiscordCallback(this));
    }

    private void row(LinearLayout parent, Finding f) {
        View v = getLayoutInflater().inflate(R.layout.finding, parent, false);
        TextView level = v.findViewById(R.id.level);
        level.setText(Finding.levelName(f.level()) + " · " + f.score);
        level.setTextColor(getColor(f.level() == Finding.CERTAIN ? R.color.bad : f.level() == Finding.SUSPICIOUS ? R.color.warn : R.color.muted));
        ((TextView) v.findViewById(R.id.area)).setText(f.area);
        ((TextView) v.findViewById(R.id.title)).setText(f.title);
        TextView where = v.findViewById(R.id.where);
        where.setText(f.where);
        where.setVisibility(f.where.isEmpty() ? View.GONE : View.VISIBLE);
        ((TextView) v.findViewById(R.id.reasons)).setText(bullets(f.reasons));
        parent.addView(v);
    }

    private static String bullets(List<String> items) {
        StringBuilder b = new StringBuilder();
        for (String s : items) b.append(b.length() > 0 ? "\n" : "").append("• ").append(s);
        return b.toString();
    }

    private void text(int id, String s) { ((TextView) findViewById(id)).setText(s); }
    private void show(int id, boolean on) { findViewById(id).setVisibility(on ? View.VISIBLE : View.GONE); }
    private void toast(int text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    private static final class DiscordCallback implements DiscordWebhook.Callback {
        private final android.content.Context ctx;
        DiscordCallback(android.content.Context ctx) { this.ctx = ctx; }

        @Override public void onSuccess() {
            Toast.makeText(ctx, "Rapor ve loglar Discord'a gonderildi.", Toast.LENGTH_SHORT).show();
        }

        @Override public void onError(String error) {
            Toast.makeText(ctx, "Discord hata: " + error, Toast.LENGTH_LONG).show();
        }
    }
}
