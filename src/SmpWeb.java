package smp.web;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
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
    // Discord alohida oynada: telefon yopilsa ham ovozli suhbat uzilmasligi uchun faqat yashiriladi
    private static Dialog discord;
    private static WebView discordWeb;
    private static boolean discordShown, discordFull;
    private static final String DISCORD = "https://discord.com/app";
    private static final String DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";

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
        if (activity != now) { closeVoiceWindows(); }
        activity = now;
        View root = now.getWindow().getDecorView();
        final SurfaceView surface = findSurface(root);
        if (surface != null && mic == null && root.getWindowToken() != null) showMicButton();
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

    /** {turi (1 YouTube, 2 brauzer, 3 Discord, 4 qo'ng'iroq boshlandi, 5 tugadi), x, y, eni} yoki null */
    private static int[] marker(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] row = new int[w];
        for (int y = 0; y < h; y += 2) {
            b.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x++) {
                int first = kind(row[x]);
                if (first == 0) continue;
                int a = x;
                while (a < w && kind(row[a]) == first) a++;
                int second = a < w ? kind(row[a]) : 0;
                int m = a;
                while (m < w && second != 0 && kind(row[m]) == second) m++;
                int third = m < w ? kind(row[m]) : 0;
                int z = m;
                while (z < w && third != 0 && kind(row[z]) == third) z++;
                int p = a - x, q = m - a, r = z - m;
                int order = first * 100 + second * 10 + third;
                int type = order == 123 ? 1 : order == 321 ? 2 : order == 132 ? 3 : order == 213 ? 4 : order == 231 ? 5 : 0;
                if (type != 0 && p >= 6 && Math.abs(p - q) <= 3 && Math.abs(p - r) <= 3) {
                    int top = y;
                    while (top > 0 && kind(b.getPixel(x + p / 2, top - 1)) == first) top--;
                    return new int[] { type, x, top, z - x };
                }
                x = a - 1;
            }
        }
        return null;
    }

    private static void look(Bitmap bmp, View source) {
        int[] m = marker(bmp);
        if (m == null) {
            if (++missing >= 3) { armed = true; lastCall = 0; close(); if (!discordFull) hideDiscord(); }
            return;
        }
        missing = 0;
        if (m[0] >= 4) {                       // telefondagi qo'ng'iroq: ovozni ulash yoki uzish
            if (lastCall != m[0]) { lastCall = m[0]; if (m[0] == 4) callStarted(); else callEnded(); }
            return;
        }
        if (!armed || dialog != null) return;
        armed = false;
        float k = source.getWidth() / (float) bmp.getWidth();
        int[] at = new int[2];
        source.getLocationOnScreen(at);
        float s = m[3] * k / 60f;               // bitta o'yin pikseli
        float center = at[0] + (m[1] + m[3] / 2f) * k;
        float top = at[1] + m[2] * k - 24 * s;  // telefonning tepasi
        box = new int[] { Math.round(center - 69 * s), Math.round(top + 8 * s), Math.round(138 * s), Math.round(192 * s) };
        if (m[0] == 3) showDiscord();
        else open(m[0] == 1 ? "https://m.youtube.com" : "https://www.google.com");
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

    private static void place() { place(dialog, full); }

    private static void place(Dialog d, boolean whole) {
        Window window = d.getWindow();
        WindowManager.LayoutParams p = window.getAttributes();
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = whole ? 0 : box[0];
        p.y = whole ? 0 : box[1];
        p.width = whole ? WindowManager.LayoutParams.MATCH_PARENT : box[2];
        p.height = whole ? WindowManager.LayoutParams.MATCH_PARENT : box[3];
        window.setAttributes(p);
    }

    private static void style(Dialog d) {
        Window window = d.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.getDecorView().setPadding(0, 0, 0, 0);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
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

        style(dialog);
        dialog.show();
        place();
        web.loadUrl(home);
    }

    private static void toast(String text) { Toast.makeText(activity, text, Toast.LENGTH_LONG).show(); }

    /** Mikrofon faqat discord.com so'raganda va ilovada ruxsat bo'lsa beriladi. */
    private static void microphone(PermissionRequest request) {
        String host = request.getOrigin().getHost();
        boolean ours = host != null && (host.equals("discord.com") || host.endsWith(".discord.com") || host.equals("smp.voice"));
        boolean audio = false;
        for (String r : request.getResources()) if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio = true;
        if (!ours || !audio) { request.deny(); return; }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            request.grant(new String[] { PermissionRequest.RESOURCE_AUDIO_CAPTURE });
            return;
        }
        request.deny();
        boolean declared = false;
        try {
            String[] all = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), PackageManager.GET_PERMISSIONS).requestedPermissions;
            if (all != null) for (String p : all) if (Manifest.permission.RECORD_AUDIO.equals(p)) declared = true;
        } catch (PackageManager.NameNotFoundException e) { Log.e(TAG, "permissions", e); }
        if (declared) {
            activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7301);
            toast("Mikrofonga ruxsat bering, keyin qayta ulaning");
        } else {
            toast("Bu launcherda mikrofon ruxsati yo'q: ovozli chatda gapirib bo'lmaydi");
        }
    }

    // ---------- Ovozli suhbat: ikki o'yinchi bir xil kod bilan ulanadi (WebRTC) ----------
    private static Dialog mic, voicePanel;
    private static TextView micButton, voiceStatus, muteButton;
    private static WebView voiceWeb;
    private static boolean muted;
    private static int lastCall;
    private static String voiceState = "off", voiceText = "Ulanmagan";

    private static final String VOICE_PAGE = "<!doctype html><meta charset='utf-8'><audio id='a' autoplay></audio>"
            + "<script src='https://cdn.jsdelivr.net/npm/peerjs@1.5.4/dist/peerjs.min.js'></script>\n"
            + "<script>\n"
            + "var peer=null,call=null,stream=null,key='',gen=0,isMuted=false;\n"
            + "function say(s,t){Smp.status(s,t)}\n"
            + "function mute(m){isMuted=m;if(stream)stream.getAudioTracks().forEach(function(x){x.enabled=!m})}\n"
            + "function start(k){\n"
            + " key='smpvoice-'+k+'-';var g=++gen;\n"
            + " if(typeof Peer==='undefined'){say('off','Internet yo\\u2019q yoki ulanish kutubxonasi yuklanmadi');return}\n"
            + " navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true}})\n"
            + " .then(function(s){if(g!==gen)return;stream=s;mute(isMuted);join('a',g)})\n"
            + " .catch(function(e){if(g!==gen)return;if(e.name==='NotReadableError')own(g);else say('off','Mikrofon ishlamadi: '+e.name)})}\n"
            + "var ctx=null,out=null,next=0;\n"
            + "function own(g){\n"
            + " try{ctx=new AudioContext({sampleRate:16000});ctx.resume();out=ctx.createMediaStreamDestination();stream=out.stream;mute(isMuted);Smp.record();join('a',g)}\n"
            + " catch(e){say('off','Mikrofon ishlamadi: '+e.name)}}\n"
            + "function pcm(d){\n"
            + " if(!ctx)return;var raw=atob(d),n=raw.length>>1,buf=ctx.createBuffer(1,n,16000),f=buf.getChannelData(0);\n"
            + " for(var i=0;i<n;i++){var v=raw.charCodeAt(2*i)|(raw.charCodeAt(2*i+1)<<8);f[i]=(v>32767?v-65536:v)/32768}\n"
            + " var src=ctx.createBufferSource();src.buffer=buf;src.connect(out);\n"
            + " var now=ctx.currentTime;if(next<now||next>now+0.6)next=now+0.1;src.start(next);next+=buf.duration}\n"
            + "function join(role,g){\n"
            + " var p=new Peer(key+role);peer=p;\n"
            + " p.on('open',function(){if(g!==gen)return;if(role==='a')say('wait','Do\\u2019stingiz kutilmoqda...');else dial(g)});\n"
            + " p.on('call',function(c){if(call){c.close();return}c.answer(stream);attach(c,role,g)});\n"
            + " p.on('disconnected',function(){setTimeout(function(){if(g===gen&&peer===p&&!p.destroyed)p.reconnect()},3000)});\n"
            + " p.on('error',function(e){if(g!==gen)return;\n"
            + "  if(e.type==='unavailable-id'){p.destroy();if(role==='a')join('b',g);else setTimeout(function(){if(g===gen)join('a',g)},3000)}\n"
            + "  else if(e.type==='peer-unavailable'){call=null;say('wait','Do\\u2019stingiz kutilmoqda...');setTimeout(function(){dial(g)},3000)}\n"
            + "  else say('wait','Ulanish xatosi: '+e.type)})}\n"
            + "function dial(g){if(g!==gen||call||!peer||peer.destroyed||peer.disconnected)return;attach(peer.call(key+'a',stream),'b',g)}\n"
            + "function attach(c,role,g){\n"
            + " call=c;\n"
            + " function lost(){if(call!==c||g!==gen)return;call=null;c.close();say('wait','Uzildi, qayta kutilmoqda...');if(role==='b')setTimeout(function(){dial(g)},3000)}\n"
            + " var got=false;c.on('stream',function(r){got=true;document.getElementById('a').srcObject=r;say('ok','Ulandi, gapiravering')});\n"
            + " if(role==='b')setTimeout(function(){if(g!==gen||got||call!==c)return;call=null;c.close();peer.destroy();join('a',g)},10000);\n"
            + " c.on('close',lost);c.on('error',lost);\n"
            + " if(c.peerConnection)c.peerConnection.addEventListener('connectionstatechange',function(){var s=c.peerConnection&&c.peerConnection.connectionState;if(s==='failed'||s==='closed')lost()})}\n"
            + "</script>\n"
            ;

    private static volatile int recording;     // har yangi yozuvda oshadi; eski oqim o'zi to'xtaydi
    private static volatile int discordRecording;

    /** Brauzer mikrofonni ocholmasa (NotReadableError), ovozni ilovaning o'zi yozib sahifaga beradi. */
    private static void record() {
        final int mine = ++recording;
        new Thread("smp-mic") {
            @Override public void run() {
                AudioRecord r = null;
                try {
                    int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 6400));
                    r.startRecording();
                    if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("mic band");
                    byte[] buf = new byte[3200];           // 0.1 soniya
                    while (recording == mine) {
                        int n = r.read(buf, 0, buf.length);
                        if (n <= 0) throw new IllegalStateException("read " + n);
                        final String data = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP);
                        UI.post(new Runnable() {
                            @Override public void run() {
                                if (recording == mine && voiceWeb != null) voiceWeb.evaluateJavascript("pcm('" + data + "')", null);
                            }
                        });
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "record", t);
                    UI.post(new Runnable() {
                        @Override public void run() {
                            voiceState = "off";
                            voiceText = "Mikrofon band: boshqa ilovalarni yopib, telefonni qayta yoqing";
                            paintVoice();
                        }
                    });
                } finally {
                    if (r != null) r.release();
                }
            }
        }.start();
    }

    /** Discord sahifasi mikrofonni ocholmasa, ovozni shu yerdan oladi. */
    private static void discordRecord() {
        final int mine = ++discordRecording;
        new Thread("smp-discord-mic") {
            @Override public void run() {
                AudioRecord r = null;
                try {
                    int min = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 6400));
                    r.startRecording();
                    if (r.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IllegalStateException("mic band");
                    byte[] buf = new byte[3200];
                    while (discordRecording == mine) {
                        int n = r.read(buf, 0, buf.length);
                        if (n <= 0) throw new IllegalStateException("read " + n);
                        final String data = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP);
                        UI.post(new Runnable() {
                            @Override public void run() {
                                if (discordRecording == mine && discordWeb != null)
                                    discordWeb.evaluateJavascript("window.smpPcm&&smpPcm('" + data + "')", null);
                            }
                        });
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "discordRecord", t);
                    UI.post(new Runnable() {
                        @Override public void run() { toast("Mikrofon ochilmadi: boshqa ilovalarni yopib, telefonni qayta yoqing"); }
                    });
                } finally {
                    if (r != null) r.release();
                }
            }
        }.start();
    }

    /** Faqat mikrofonni boshlash va to'xtatish; discord.com sahifasidagina ishlaydi. */
    public static final class DiscordBridge {
        @JavascriptInterface public void start() {
            UI.post(new Runnable() {
                @Override public void run() {
                    String url = discordWeb == null ? null : discordWeb.getUrl();
                    if (url == null || !url.startsWith("https://discord.com/")) return;
                    if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7301);
                        toast("Mikrofonga ruxsat bering, keyin kanalga qayta kiring");
                        return;
                    }
                    discordRecord();
                }
            });
        }
        @JavascriptInterface public void stop() { discordRecording++; }
    }

    private static final String DISCORD_MIC = ""
            + "(function(){\n"
            + "if(window.__smp||!navigator.mediaDevices)return;window.__smp=1;\n"
            + "var ctx=null,dest=null,next=0,tracks=[],timer=null;\n"
            + "var md=navigator.mediaDevices,orig=md.getUserMedia.bind(md);\n"
            + "function own(){\n"
            + " if(!ctx){ctx=new AudioContext({sampleRate:16000});dest=ctx.createMediaStreamDestination()}\n"
            + " ctx.resume();var t=dest.stream.getAudioTracks()[0].clone();tracks.push(t);SmpMic.start();\n"
            + " if(!timer)timer=setInterval(function(){tracks=tracks.filter(function(x){return x.readyState!=='ended'});\n"
            + "  if(!tracks.length){clearInterval(timer);timer=null;SmpMic.stop()}},1000);\n"
            + " return new MediaStream([t])}\n"
            + "md.getUserMedia=function(c){return orig(c).catch(function(e){\n"
            + " if(c&&c.audio&&!c.video&&(e.name==='NotReadableError'||e.name==='AbortError'))return own();throw e})};\n"
            + "window.smpPcm=function(d){\n"
            + " if(!ctx)return;var raw=atob(d),n=raw.length>>1,buf=ctx.createBuffer(1,n,16000),f=buf.getChannelData(0);\n"
            + " for(var i=0;i<n;i++){var v=raw.charCodeAt(2*i)|(raw.charCodeAt(2*i+1)<<8);f[i]=(v>32767?v-65536:v)/32768}\n"
            + " var src=ctx.createBufferSource();src.buffer=buf;src.connect(dest);\n"
            + " var now=ctx.currentTime;if(next<now||next>now+0.6)next=now+0.1;src.start(next);next+=buf.duration};\n"
            + "var inVoice=false,tries=0;\n"
            + "setInterval(function(){\n"
            + " var v=!!document.querySelector('[aria-label=\"Disconnect\"]');\n"
            + " if(v&&!inVoice)tries=20;inVoice=v;\n"
            + " if(!v||tries<=0)return;tries--;\n"
            + " var b=document.querySelector('button[aria-label=\"Unmute\"],button[aria-label=\"Mute\"][aria-checked=\"true\"]');\n"
            + " if(b){b.click();tries=0}},700);\n"
            + "})();\n"
            ;

    /** Sahifadan holatni qabul qiladi. */
    public static final class Bridge {
        @JavascriptInterface public void record() {
            UI.post(new Runnable() {
                @Override public void run() { SmpWeb.record(); }
            });
        }
        @JavascriptInterface public void status(final String state, final String text) {
            UI.post(new Runnable() {
                @Override public void run() { voiceState = state; voiceText = text; paintVoice(); }
            });
        }
    }

    private static void showMicButton() {
        micButton = new TextView(activity);
        micButton.setText("\uD83C\uDFA4");
        micButton.setTextSize(18);
        micButton.setGravity(Gravity.CENTER);
        micButton.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openVoice(); } });
        mic = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        mic.setContentView(micButton);
        Window window = mic.getWindow();
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        window.getDecorView().setPadding(0, 0, 0, 0);
        paintVoice();
        mic.show();
        WindowManager.LayoutParams p = window.getAttributes();
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = 0;
        p.y = activity.getResources().getDisplayMetrics().heightPixels * 3 / 10;
        p.width = dp(40);
        p.height = dp(40);
        window.setAttributes(p);
    }

    private static void paintVoice() {
        if (micButton != null) {
            int color = muted && !voiceState.equals("off") ? 0xCCC62828
                    : voiceState.equals("ok") ? 0xCC2E7D32
                    : voiceState.equals("wait") ? 0xCCB28704 : 0x88333333;
            micButton.setBackgroundColor(color);
        }
        if (voiceStatus != null) voiceStatus.setText(voiceText);
        if (muteButton != null) muteButton.setText(muted ? "Mikrofonni yoqish" : "Mikrofonni o'chirish");
    }

    private static TextView row(LinearLayout page, String text, View.OnClickListener click) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextColor(Color.WHITE);
        t.setTextSize(16);
        t.setGravity(Gravity.CENTER);
        if (click != null) t.setOnClickListener(click);
        page.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)));
        return t;
    }

    private static void openVoice() {
        if (voicePanel == null) makeVoicePanel();
        paintVoice();
        voicePanel.show();
    }

    private static void makeVoicePanel() {
        final SharedPreferences prefs = activity.getSharedPreferences("smpvoice", 0);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xFF1E1F22);
        voiceStatus = row(page, voiceText, null);

        final EditText code = new EditText(activity);
        code.setSingleLine(true);
        code.setTextColor(Color.WHITE);
        code.setHintTextColor(0xFF888888);
        code.setHint("Maxfiy kod (kamida 6 ta harf/raqam)");
        code.setGravity(Gravity.CENTER);
        code.setText(prefs.getString("code", ""));
        page.addView(code, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        row(page, "Ulanish", new View.OnClickListener() {
            @Override public void onClick(View v) {
                String key = code.getText().toString().toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
                if (key.length() < 6) { toast("Kod kamida 6 ta harf yoki raqam bo'lsin"); return; }
                prefs.edit().putString("code", key).apply();
                muted = false;
                if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7301);
                    toast("Mikrofonga ruxsat bering, keyin Ulanish'ni yana bosing");
                    return;
                }
                startVoice(key);
            }
        });
        muteButton = row(page, "", new View.OnClickListener() {
            @Override public void onClick(View v) {
                muted = !muted;
                if (voiceWeb != null) voiceWeb.evaluateJavascript("mute(" + muted + ")", null);
                paintVoice();
            }
        });
        row(page, "Uzish", new View.OnClickListener() { @Override public void onClick(View v) { stopVoice(); paintVoice(); } });
        row(page, "Yopish (suhbat davom etadi)", new View.OnClickListener() { @Override public void onClick(View v) { voicePanel.hide(); } });

        final FrameLayout keep = new FrameLayout(activity);
        page.addView(keep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
        voicePanel = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        voicePanel.setContentView(page);
        voicePanel.setCancelable(false);
        voiceWeb = new WebView(activity);
        keep.addView(voiceWeb);
        Window window = voicePanel.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(0xFF1E1F22));
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        voicePanel.show();
        window.setLayout(dp(300), ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static void startVoice(final String key) {
        recording++;
        voiceState = "wait";
        voiceText = "Ulanmoqda...";
        paintVoice();
        WebSettings set = voiceWeb.getSettings();
        set.setJavaScriptEnabled(true);
        set.setMediaPlaybackRequiresUserGesture(false);
        voiceWeb.addJavascriptInterface(new Bridge(), "Smp");
        voiceWeb.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) { microphone(request); }
        });
        voiceWeb.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
            @Override public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript("start('" + key + "')", null);
            }
        });
        voiceWeb.loadDataWithBaseURL("https://smp.voice/", VOICE_PAGE, "text/html", "utf-8", null);
    }

    private static void callStarted() {
        if (!voiceState.equals("off")) return;
        openVoice();
        String key = activity.getSharedPreferences("smpvoice", 0).getString("code", "");
        if (key.length() < 6) { toast("Bir marta maxfiy kod yozib, Ulanish'ni bosing (do'stingiz ham shu kodni yozsin)"); return; }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[] { Manifest.permission.RECORD_AUDIO }, 7301);
            toast("Mikrofonga ruxsat bering, keyin Ulanish'ni bosing");
            return;
        }
        muted = false;
        startVoice(key);
        voicePanel.hide();
        toast("Qo'ng'iroq: ovoz ulanmoqda, mikrofon yoqildi");
    }

    private static void callEnded() {
        if (voiceState.equals("off")) return;
        stopVoice();
        paintVoice();
        toast("Qo'ng'iroq tugadi, mikrofon o'chdi");
    }

    private static void stopVoice() {
        recording++;                        // o'zimizning yozuv oqimi ham to'xtaydi
        if (voiceWeb != null) voiceWeb.loadUrl("about:blank");   // mikrofon va ulanish to'xtaydi
        voiceState = "off";
        voiceText = "Ulanmagan";
        muted = false;
    }

    private static void closeVoiceWindows() {
        try {
            stopVoice();
            if (voicePanel != null) voicePanel.dismiss();
            if (voiceWeb != null) voiceWeb.destroy();
            if (mic != null) mic.dismiss();
        } catch (Throwable t) { Log.e(TAG, "closeVoiceWindows", t); }
        voicePanel = null; voiceWeb = null; mic = null; micButton = null; voiceStatus = null; muteButton = null;
    }

    private static void showDiscord() {
        if (discord == null) makeDiscord();
        discordShown = true;
        discord.show();
        place(discord, discordFull);
    }

    private static void makeDiscord() {
        discordFull = true;                    // kompyuter ko'rinishi kichik oynaga sig'maydi
        discord = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        discord.setCancelable(false);
        LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        LinearLayout bar = new LinearLayout(activity);

        discordWeb = new WebView(activity);
        WebSettings set = discordWeb.getSettings();
        set.setJavaScriptEnabled(true);
        set.setDomStorageEnabled(true);
        set.setUseWideViewPort(true);
        set.setLoadWithOverviewMode(true);
        set.setBuiltInZoomControls(true);
        set.setDisplayZoomControls(false);
        set.setMediaPlaybackRequiresUserGesture(false);
        set.setUserAgentString(DESKTOP);
        discordWeb.addJavascriptInterface(new DiscordBridge(), "SmpMic");
        discordWeb.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, Bitmap icon) { inject(view, url); }
            @Override public void onPageFinished(WebView view, String url) { inject(view, url); }
            private void inject(WebView view, String url) {
                if (url.startsWith("https://discord.com/")) view.evaluateJavascript(DISCORD_MIC, null);
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return !url.startsWith("http://") && !url.startsWith("https://");
            }
        });
        discordWeb.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) { microphone(request); }
        });

        button(bar, "\u2715", new View.OnClickListener() { @Override public void onClick(View v) { closeDiscord(); } });
        button(bar, "\u25C0", new View.OnClickListener() { @Override public void onClick(View v) { if (discordWeb.canGoBack()) discordWeb.goBack(); } });
        button(bar, "\u2581", new View.OnClickListener() { @Override public void onClick(View v) { hideDiscord(); } });
        button(bar, "\u26F6", new View.OnClickListener() { @Override public void onClick(View v) { discordFull = !discordFull; place(discord, discordFull); } });

        page.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)));
        page.addView(discordWeb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        discord.setContentView(page);
        style(discord);
        discordWeb.loadUrl(DISCORD);
    }

    private static void hideDiscord() {
        if (discord == null || !discordShown) return;
        discordShown = false;
        discord.hide();
        toast("Discord orqa fonda ishlayapti. To'liq o'chirish: Discord'ni ochib \u2715 ni bosing");
    }

    private static void closeDiscord() {
        if (discord == null) return;
        discordRecording++;                      // yozuv to'xtaydi
        try {
            discordWeb.loadUrl("about:blank");   // suhbat va mikrofon to'xtaydi
            discord.dismiss();
            discordWeb.destroy();
        } catch (Throwable t) { Log.e(TAG, "closeDiscord", t); }
        discord = null;
        discordWeb = null;
        discordShown = false;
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
