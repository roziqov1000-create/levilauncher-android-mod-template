package uz.yordamchi.ai;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView web;
    private ValueCallback<Uri[]> picking;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        WebSettings set = web.getSettings();
        set.setJavaScriptEnabled(true);
        set.setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebViewClient(new WebViewClient() {
            // ilova ichida faqat o'z sahifamiz; havolalar brauzerda ochiladi
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri url = request.getUrl();
                if ("https".equals(url.getScheme())) startActivity(new Intent(Intent.ACTION_VIEW, url));
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (picking != null) picking.onReceiveValue(null);
                picking = callback;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                startActivityForResult(i, 1);
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 1 || picking == null) return;
        Uri[] uris = null;
        if (result == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                uris = new Uri[data.getClipData().getItemCount()];
                for (int i = 0; i < uris.length; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                uris = new Uri[] { data.getData() };
            }
        }
        picking.onReceiveValue(uris);
        picking = null;
    }

    private void js(final String code) {
        runOnUiThread(new Runnable() {
            @Override public void run() { web.evaluateJavascript(code, null); }
        });
    }

    private void toast(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() { Toast.makeText(MainActivity.this, text, Toast.LENGTH_LONG).show(); }
        });
    }

    public class Bridge {
        /** AI xizmatiga so'rov (brauzerning CORS cheklovisiz). body bo'sh bo'lsa GET. */
        @JavascriptInterface public void request(final int id, final String url, final String key, final String body) {
            new Thread() {
                @Override public void run() {
                    int status = 0;
                    String text;
                    try {
                        if (!url.startsWith("https://")) throw new Exception("faqat https manzil");
                        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(30000);
                        c.setReadTimeout(300000);
                        c.setRequestProperty("Authorization", "Bearer " + key);
                        if (body.length() > 0) {
                            c.setDoOutput(true);
                            c.setRequestMethod("POST");
                            c.setRequestProperty("Content-Type", "application/json");
                            OutputStream out = c.getOutputStream();
                            out.write(body.getBytes("UTF-8"));
                            out.close();
                        }
                        status = c.getResponseCode();
                        InputStream in = status < 400 ? c.getInputStream() : c.getErrorStream();
                        ByteArrayOutputStream all = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        for (int n; in != null && (n = in.read(buf)) > 0; ) all.write(buf, 0, n);
                        text = all.toString("UTF-8");
                    } catch (Exception e) {
                        text = "Ulanib bo'lmadi: " + e.getMessage();
                    }
                    js("onReply(" + id + "," + status + "," + JSONObject.quote(text) + ")");
                }
            }.start();
        }

        /** Faylni Yuklanmalar/YordamchiAI papkasiga saqlaydi. */
        @JavascriptInterface public void save(String name, String base64) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name.replaceAll("[\\\\/:*?\"<>|]", "_"));
                v.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/YordamchiAI");
                Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                OutputStream out = getContentResolver().openOutputStream(uri);
                out.write(Base64.decode(base64, Base64.DEFAULT));
                out.close();
                toast("Saqlandi: Yuklanmalar/YordamchiAI/" + name);
            } catch (Exception e) {
                toast("Saqlanmadi: " + e.getMessage());
            }
        }
    }
}
