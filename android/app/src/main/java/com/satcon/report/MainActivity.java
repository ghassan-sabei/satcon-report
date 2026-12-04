package com.satcon.report;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.core.content.FileProvider;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    static final String HOST = "app.satcon.local";
    static final boolean PORTAL = "com.satcon.portal".equals(BuildConfig.APPLICATION_ID);
    boolean homeClear = false;
    static final String ORIGIN = "https://" + HOST + "/";
    static final String REMOTE = BuildConfig.REMOTE;
    static final String[] UPDATABLE = {"index.html"};
    WebView web;
    ValueCallback<Uri[]> fileCb;

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 42 && fileCb != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
            fileCb.onReceiveValue(r);
            fileCb = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor("#2b3a67"));
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setMinimumFontSize(1);
        s.setMinimumLogicalFontSize(1);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "AndroidBridge");
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "اختار الملف"), 42); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                // the management portal shows our web apps inside itself (for apps not installed on this phone)
                if (PORTAL && "ghassan-sabei.github.io".equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
            @Override
            public void onPageFinished(WebView v, String url) {
                if (!PORTAL) return;
                Uri u = Uri.parse(url);
                if (HOST.equals(u.getHost())) {
                    // back on the portal page: forget the app we came from, so Back now leaves the program
                    if (homeClear) { homeClear = false; v.clearHistory(); }
                } else if ("ghassan-sabei.github.io".equals(u.getHost())) {
                    // inside one of our apps: show a small button that goes straight back to the portal
                    v.evaluateJavascript("(function(){if(document.getElementById('__home'))return;" +
                        "var b=document.createElement('button');b.id='__home';b.textContent='\uD83C\uDFE0';b.title='\u0627\u0644\u0625\u062F\u0627\u0631\u0629';" +
                        "b.style.cssText='position:fixed;left:12px;bottom:12px;z-index:2147483647;width:48px;height:48px;border-radius:50%;border:0;background:#2b3a67;color:#fff;font-size:22px;box-shadow:0 2px 8px rgba(0,0,0,.35);opacity:.9';" +
                        "b.onclick=function(e){e.stopPropagation();AndroidBridge.goHome()};document.body.appendChild(b)})()", null);
                }
            }
        });
        if (b != null) web.restoreState(b); else web.loadUrl(ORIGIN + "index.html");
    }

    long lastCheck = 0;
    @Override protected void onResume() {
        super.onResume();
        if (System.currentTimeMillis() - lastCheck > 60000) { lastCheck = System.currentTimeMillis(); checkUpdate(); }
    }

    byte[] current(String n) {
        try {
            File f = new File(new File(getFilesDir(), "web"), n);
            InputStream in = f.isFile() ? new FileInputStream(f) : getAssets().open("web/" + n);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int k;
            while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
            in.close(); return bo.toByteArray();
        } catch (Exception e) { return new byte[0]; }
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }

    static final Map<String, String> MIME = new HashMap<>();
    static {
        MIME.put("html", "text/html"); MIME.put("js", "application/javascript");
        MIME.put("json", "application/json"); MIME.put("png", "image/png"); MIME.put("wasm", "application/wasm"); MIME.put("mjs", "application/javascript"); MIME.put("css", "text/css");
    }

    WebResourceResponse serve(Uri u) {
        try {
            String host = u.getHost(), path = u.getPath() == null ? "" : u.getPath();
            if ("cdnjs.cloudflare.com".equals(host)) {
                String name = path.substring(path.lastIndexOf('/') + 1);
                return resp("lib/" + name, null);
            }
            if (!HOST.equals(host)) return null;
            String name = path.replaceFirst("^/+", "");
            if (name.isEmpty()) name = "index.html";
            if (name.equals("sw.js")) return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(), null);
            File f = new File(new File(getFilesDir(), "web"), name);
            return resp("web/" + name, f.isFile() ? f : null);
        } catch (Exception e) { return null; }
    }

    WebResourceResponse resp(String asset, File override) throws Exception {
        String ext = asset.substring(asset.lastIndexOf('.') + 1);
        String mime = MIME.containsKey(ext) ? MIME.get(ext) : "application/octet-stream";
        InputStream in = override != null ? new FileInputStream(override) : getAssets().open(asset);
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "utf-8", 200, "OK", h, in);
    }

    /* download the latest page in the background; used from the next launch */
    void checkUpdate() {
        new Thread(() -> {
            for (String n : UPDATABLE) {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(REMOTE + n + "?t=" + System.currentTimeMillis()).openConnection();
                    c.setConnectTimeout(8000); c.setReadTimeout(15000);
                    if (c.getResponseCode() != 200) continue;
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192]; int k;
                    while ((k = in.read(buf)) > 0) bo.write(buf, 0, k);
                    in.close();
                    byte[] data = bo.toByteArray();
                    String txt = new String(data, "UTF-8");
                    if (!txt.contains(BuildConfig.MARKER) || !txt.contains("</html>")) continue;
                    if (java.util.Arrays.equals(data, current(n))) continue;
                    File dir = new File(getFilesDir(), "web"); dir.mkdirs();
                    File tmp = new File(dir, n + ".tmp");
                    FileOutputStream fo = new FileOutputStream(tmp); fo.write(data); fo.close();
                    if (tmp.renameTo(new File(dir, n)))
                        runOnUiThread(() -> web.evaluateJavascript("window.__updateReady&&window.__updateReady()", null));
                } catch (Exception ignored) {}
            }
        }).start();
    }

    class Bridge {
        @JavascriptInterface public boolean isNative() { return true; }
        @JavascriptInterface public String appId() { return BuildConfig.APPLICATION_ID; }
        @JavascriptInterface public void checkUpdate() { MainActivity.this.checkUpdate(); }

        /* used by the management portal: the home button inside an app returns to the portal page */
        @JavascriptInterface public void goHome() {
            runOnUiThread(() -> { homeClear = true; web.loadUrl(ORIGIN + "index.html"); });
        }

        /* used by the management portal: open another of our apps if it is installed */
        @JavascriptInterface public boolean openApp(String pkg) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i == null) return false;
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return true;
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void print(String title) {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                PrintDocumentAdapter ad = web.createPrintDocumentAdapter(title);
                PrintAttributes attrs = new PrintAttributes.Builder()
                        .setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape())
                        .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build();
                pm.print(title, ad, attrs);
            });
        }

        @JavascriptInterface public void printSized(String title, String size) {
            runOnUiThread(() -> {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                PrintDocumentAdapter ad = web.createPrintDocumentAdapter(title);
                PrintAttributes.MediaSize ms = size.startsWith("A3") ? PrintAttributes.MediaSize.ISO_A3 : PrintAttributes.MediaSize.ISO_A4;
                ms = size.endsWith("P") ? ms.asPortrait() : ms.asLandscape();
                PrintAttributes attrs = new PrintAttributes.Builder()
                        .setMediaSize(ms)
                        .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                        .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build();
                pm.print(title, ad, attrs);
            });
        }

        @JavascriptInterface public String shareFile(String b64, String name, String mime) {
            try {
                File dir = new File(getCacheDir(), "pdf"); dir.mkdirs();
                File f = new File(dir, name.replaceAll("[^\\w.\\-]", "_"));
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(Base64.decode(b64, Base64.DEFAULT)); fo.close();
                Uri uri = FileProvider.getUriForFile(MainActivity.this, BuildConfig.APPLICATION_ID + ".files", f);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType(mime);
                i.putExtra(Intent.EXTRA_STREAM, uri);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent ch = Intent.createChooser(i, "إرسال الملف");
                ch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                runOnUiThread(() -> { try { startActivity(ch); } catch (Exception e) { web.evaluateJavascript("window.__shareFailed&&window.__shareFailed()", null); } });
                return "";
            } catch (Exception e) { return "ERR " + e.getMessage(); }
        }

        /* save into the public Downloads folder (Android 10+) */
        @JavascriptInterface public String saveDownload(String b64, String name, String mime) {
            try {
                byte[] data = Base64.decode(b64, Base64.DEFAULT);
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                    Uri u = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    if (u == null) return "ERR insert";
                    java.io.OutputStream o = getContentResolver().openOutputStream(u);
                    o.write(data); o.close();
                    return "OK";
                }
                return "ERR old";
            } catch (Exception e) { return "ERR " + e.getMessage(); }
        }

        @JavascriptInterface public void sharePdf(String b64, String name) {
            try {
                File dir = new File(getCacheDir(), "pdf"); dir.mkdirs();
                File f = new File(dir, name.replaceAll("[^\\w.\\-]", "_"));
                FileOutputStream fo = new FileOutputStream(f);
                fo.write(Base64.decode(b64, Base64.DEFAULT)); fo.close();
                Uri uri = FileProvider.getUriForFile(MainActivity.this, BuildConfig.APPLICATION_ID + ".files", f);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("application/pdf");
                i.putExtra(Intent.EXTRA_STREAM, uri);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                runOnUiThread(() -> startActivity(Intent.createChooser(i, "إرسال التقرير")));
            } catch (Exception ignored) {}
        }
    }
}
