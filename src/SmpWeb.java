package smp.web;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.reflect.Field;
import java.util.Map;

/** SMP telefon ekranidagi rangli belgini ko'rib, o'sha joyda brauzer ochadi. */
public final class SmpWeb {
    private static final String TAG = "SmpWeb";
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Activity activity;
    private static Dialog dialog;
    private static WebView web;
    private static boolean armed = true;   // belgi yo'qolgach qayta ochish mumkin
    private static boolean busy, started, full;
    private static int missing;
    private static int[] box;              // chap, yuqori, eni, bo'yi

    public static void start() {
        if (started) return;
        started = true;
        UI.postDelayed(LOOP, 3000);
    }

    private static final Runnable LOOP = new Runnable() {
        @Override public void run() {
            try { tick(); } catch (Throwable t) { Log.e(TAG, "tick", t); busy = false; }
            UI.postDelayed(this, 400);
        }
    };

    private static Activity findActivity() throws Exception {
        Class<?> type = Class.forName("android.app.ActivityThread");
        Object thread = type.getMethod("currentActivityThread").invoke(null);
        Field list = type.getDeclaredField("mActivities");
        list.setAccessible(true);
        for (Object record : ((Map<?, ?>) list.get(thread)).values()) {
            Field paused = record.getClass().getDeclaredField("paused");
            paused.setAccessible(true);
            if (paused.getBoolean(record)) continue;
            Field field = record.getClass().getDeclaredField("activity");
            field.setAccessible(true);
            return (Activity) field.get(record);
        }
        return null;
    }

    private static SurfaceView findSurface(View v) {
        if (v instanceof SurfaceView) return (SurfaceView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                SurfaceView s = findSurface(g.getChildAt(i));
                if (s != null) return s;
            }
        }
        return null;
    }

    private static void tick() throws Exception {
        if (busy) return;
        Activity now = findActivity();
        if (now == null) return;
        if (activity == null) Toast.makeText(now, "SMP Web mod yoqildi", Toast.LENGTH_LONG).show();
        activity = now;
        View root = now.getWindow().getDecorView();
        final SurfaceView surface = findSurface(root);
        final View source = surface != null ? surface : root;
        if (source.getWidth() < 2 || source.getHeight() < 2) return;
        if (surface != null && !surface.getHolder().getSurface().isValid()) return;
        final Bitmap bmp = Bitmap.createBitmap(640, Math.max(1, 640 * source.getHeight() / source.getWidth()), Bitmap.Config.ARGB_8888);
        PixelCopy.OnPixelCopyFinishedListener done = new PixelCopy.OnPixelCopyFinishedListener() {
            @Override public void onPixelCopyFinished(int result) {
                busy = false;
                try { if (result == PixelCopy.SUCCESS) look(bmp, source); }
                catch (Throwable t) { Log.e(TAG, "look", t); }
                bmp.recycle();
            }
        };
        busy = true;
        if (surface != null) PixelCopy.request(surface, bmp, done, UI);
        else PixelCopy.request(now.getWindow(), bmp, done, UI);
    }

    // 1 = binafsha, 2 = havorang, 3 = yashil
    private static int kind(int c) {
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        if (r > 190 && g < 80 && b > 190) return 1;
        if (r < 80 && g > 190 && b > 190) return 2;
        if (r < 80 && g > 190 && b < 80) return 3;
        return 0;
    }

    /** {turi (1 YouTube, 2 brauzer), x, y, eni} yoki null */
    private static int[] marker(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] row = new int[w];
        for (int y = 0; y < h; y += 2) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int first = kind(row[x]);
                if (first != 1 && first != 3) continue;
                int a = x;
                while (a < w && kind(row[a]) == first) a++;
                int m = a;
                while (m < w && kind(row[m]) == 2) m++;
                int z = m;
                while (z < w && kind(row[z]) == 4 - first) z++;
                int p = a - x, q = m - a, r = z - m;
                if (p >= 6 && Math.abs(p - q) <= 3 && Math.abs(p - r) <= 3) {
                    int top = y;
                    while (top > 0 && kind(b.getPixel(x + p / 2, top - 1)) == first) top--;
                    return new int[] { first == 1 ? 1 : 2, x, top, z - x };
                }
                x = a - 1;
            }
        }
        return null;
    }

    private static void look(Bitmap bmp, View source) {
        int[] m = marker(bmp);
        if (m == null) {
            if (++missing >= 3) { armed = true; close(); }
            return;
        }
        missing = 0;
        if (!armed || dialog != null) return;
        armed = false;
        float k = source.getWidth() / (float) bmp.getWidth();
        int[] at = new int[2];
        source.getLocationOnScreen(at);
        float s = m[3] * k / 60f;               // bitta o'yin pikseli
        float center = at[0] + (m[1] + m[3] / 2f) * k;
        float top = at[1] + m[2] * k - 24 * s;  // telefonning tepasi
        box = new int[] { Math.round(center - 69 * s), Math.round(top + 8 * s), Math.round(138 * s), Math.round(192 * s) };
        open(m[0] == 1 ? "https://m.youtube.com" : "https://www.google.com");
    }

    private static int dp(int v) { return Math.round(v * activity.getResources().getDisplayMetrics().density); }

    private static TextView button(LinearLayout bar, String text, View.OnClickListener click) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        t.setOnClickListener(click);
        bar.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        return t;
    }

    private static void place() {
        Window window = dialog.getWindow();
        WindowManager.LayoutParams p = window.getAttributes();
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = full ? 0 : box[0];
        p.y = full ? 0 : box[1];
        p.width = full ? WindowManager.LayoutParams.MATCH_PARENT : box[2];
        p.height = full ? WindowManager.LayoutParams.MATCH_PARENT : box[3];
        window.setAttributes(p);
    }

    private static void open(final String home) {
        full = false;
        dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        dialog.setCancelable(false);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        LinearLayout bar = new LinearLayout(activity);
        final FrameLayout holder = new FrameLayout(activity);

        web = new WebView(activity);
        WebSettings set = web.getSettings();
        set.setJavaScriptEnabled(true);
        set.setDomStorageEnabled(true);
        set.setUseWideViewPort(true);
        set.setLoadWithOverviewMode(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !url.startsWith("http://") && !url.startsWith("https://"); // boshqa ilovalarga chiqmaydi
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            private View video;
            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                video = view;
                holder.addView(view);
                full = true;
                place();
            }
            @Override public void onHideCustomView() {
                if (video != null) holder.removeView(video);
                video = null;
                full = false;
                if (dialog != null) place();
            }
        });
        holder.addView(web);

        button(bar, "\u2715", new View.OnClickListener() { @Override public void onClick(View v) { close(); } });
        button(bar, "\u25C0", new View.OnClickListener() { @Override public void onClick(View v) { if (web.canGoBack()) web.goBack(); } });
        button(bar, "\u2302", new View.OnClickListener() { @Override public void onClick(View v) { web.loadUrl(home); } });
        button(bar, "\u26F6", new View.OnClickListener() { @Override public void onClick(View v) { full = !full; place(); } });

        page.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));
        page.addView(holder, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        dialog.setContentView(page);

        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.getDecorView().setPadding(0, 0, 0, 0);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        dialog.show();
        place();
        web.loadUrl(home);
    }

    private static void close() {
        if (dialog == null) return;
        try {
            web.loadUrl("about:blank"); // ovoz to'xtashi uchun
            dialog.dismiss();
            web.destroy();
        } catch (Throwable t) { Log.e(TAG, "close", t); }
        dialog = null;
        web = null;
    }
}
