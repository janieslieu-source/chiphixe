package com.quanganhaudio.chiphixe;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * App "Chi phí xe": mở app web Chi phí xe trong khung app Android.
 * Cầu nối "AndroidApp" cho trang web: nói bằng giọng (Google), lưu / chia sẻ file Excel sang Zalo,
 * mở link ngoài (Google Maps), nhận vị trí chia sẻ từ Google Maps (tự đọc link rút gọn ra tọa độ).
 */
public class MainActivity extends Activity {
    static final String APP_URL = "https://janieslieu-source.github.io/chiphixe/";
    static final int REQ_FILE = 2, REQ_SPEECH = 3;

    WebView web;
    ValueCallback<Uri[]> fileCb;
    boolean loaded = false;
    String pendingShare = null;
    final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        android.os.StrictMode.setVmPolicy(new android.os.StrictMode.VmPolicy.Builder().build());
        getWindow().setStatusBarColor(Color.parseColor("#1d4ed8"));
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " ChiPhiXe-Android/1.0");

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String h = u.getHost() == null ? "" : u.getHost();
                if (h.endsWith("github.io") || h.endsWith("firebaseapp.com") || h.endsWith("googleapis.com") || h.endsWith("gstatic.com")) return false;
                openExternal(u.toString());
                return true;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                loaded = true;
                if (pendingShare != null) { deliverShare(pendingShare); pendingShare = null; }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try { startActivityForResult(p.createIntent(), REQ_FILE); }
                catch (Exception e) { fileCb = null; toast("Không mở được trình chọn file"); return false; }
                return true;
            }
        });

        if (b != null) web.restoreState(b); else web.loadUrl(APP_URL);
        handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        handleShare(i);
    }

    /* ----- Nhận vị trí chia sẻ từ Google Maps / Zalo ----- */
    void handleShare(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        final String text = i.getStringExtra(Intent.EXTRA_TEXT);
        if (text == null || text.trim().isEmpty()) return;
        toast("Đang đọc vị trí được chia sẻ…");
        new Thread(new Runnable() { public void run() {
            String out = text;
            Matcher m = Pattern.compile("https?://\\S+").matcher(text);
            if (m.find()) {
                String full = resolve(m.group());
                if (full != null && !full.equals(m.group())) out = text + "\n" + full;
            }
            final String o = out;
            ui.post(new Runnable() { public void run() { if (loaded) deliverShare(o); else pendingShare = o; } });
        }}).start();
    }

    /** Mở link rút gọn (maps.app.goo.gl…) để lấy link đầy đủ có tọa độ. */
    String resolve(String url) {
        try {
            String cur = url;
            for (int n = 0; n < 6; n++) {
                HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(8000); c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36");
                int code = c.getResponseCode();
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (code >= 300 && code < 400 && loc != null) { cur = new URL(new URL(cur), loc).toString(); continue; }
                break;
            }
            return Uri.decode(cur);
        } catch (Exception e) { return null; }
    }

    void deliverShare(String t) {
        web.evaluateJavascript("window.__onShared && window.__onShared(" + JSONObject.quote(t) + ")", null);
    }

    void openExternal(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { toast("Không mở được link"); }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_SPEECH) {
            String t = "";
            if (result == RESULT_OK && data != null) { ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS); if (r != null && !r.isEmpty()) t = r.get(0); }
            final String js = "window.__onSpeech && window.__onSpeech(" + JSONObject.quote(t) + ")";
            ui.post(new Runnable() { public void run() { web.evaluateJavascript(js, null); } });
            return;
        }
        if (code == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCb = null;
            return;
        }
        super.onActivityResult(code, result, data);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    void toast(final String m) {
        ui.post(new Runnable() { public void run() { Toast.makeText(MainActivity.this, m, Toast.LENGTH_LONG).show(); } });
    }

    /** Cầu nối với trang web. */
    class Bridge {
        @JavascriptInterface public void speech(String prompt) { startSpeech(prompt); }
        @JavascriptInterface public void saveFile(String name, String b64, boolean share, String text) { doSave(name, b64, share, text); }
        @JavascriptInterface public void openUrl(String url) { openExternal(url); }
        @JavascriptInterface public String version() { return "1.0"; }
    }

    void startSpeech(final String prompt) {
        ui.post(new Runnable() { public void run() {
            try {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
                i.putExtra(RecognizerIntent.EXTRA_PROMPT, prompt == null || prompt.isEmpty() ? "Mời nói" : prompt);
                startActivityForResult(i, REQ_SPEECH);
            } catch (Exception e) {
                toast("Máy chưa có dịch vụ nhận giọng nói của Google – dùng nút micro trên bàn phím");
                web.evaluateJavascript("window.__onSpeech && window.__onSpeech(null)", null);
            }
        }});
    }

    void doSave(final String name, final String b64, final boolean share, final String text) {
        try {
            byte[] data = Base64.decode(b64.contains(",") ? b64.substring(b64.indexOf(',') + 1) : b64, Base64.DEFAULT);
            final String mime = name.endsWith(".xlsx") ? "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                : name.endsWith(".xls") ? "application/vnd.ms-excel" : name.endsWith(".csv") ? "text/csv" : name.endsWith(".pdf") ? "application/pdf" : "application/octet-stream";
            Uri uri;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver cr = getContentResolver();
                ContentValues v = new ContentValues();
                v.put("_display_name", name); v.put("mime_type", mime); v.put("relative_path", "Download/ChiPhiXe"); v.put("is_pending", 1);
                uri = cr.insert(Uri.parse("content://media/external/downloads"), v);
                OutputStream os = cr.openOutputStream(uri); os.write(data); os.close();
                ContentValues done = new ContentValues(); done.put("is_pending", 0); cr.update(uri, done, null, null);
            } else {
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "ChiPhiXe");
                dir.mkdirs();
                File f = new File(dir, name);
                FileOutputStream fo = new FileOutputStream(f); fo.write(data); fo.close();
                uri = Uri.fromFile(f);
            }
            final Uri u = uri;
            ui.post(new Runnable() { public void run() {
                if (share) { shareFile(u, mime, text); return; }
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Đã lưu file")
                    .setMessage(name + "\n\nThư mục: Tải xuống / ChiPhiXe")
                    .setPositiveButton("Chia sẻ (Zalo…)", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { shareFile(u, mime, text); }})
                    .setNegativeButton("Đóng", null).show();
            }});
        } catch (Exception e) { toast("Không lưu được file: " + e.getMessage()); }
    }

    void shareFile(Uri u, String mime, String text) {
        Intent sh = new Intent(Intent.ACTION_SEND);
        sh.setType(mime);
        sh.putExtra(Intent.EXTRA_STREAM, u);
        if (text != null && !text.isEmpty()) sh.putExtra(Intent.EXTRA_TEXT, text);
        sh.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(Intent.createChooser(sh, "Gửi file qua Zalo…")); } catch (Exception e) { toast("Không có app để chia sẻ"); }
    }
}
