package com.screenradar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class RadarService extends Service {
    private static final int SCALE = 2;
    private static final int CELL = 9;
    private static final int MIN_CELLS = 3;
    private static final int MAX_CELLS = 400;
    private static final int OCR_UP = 2;
    private static final int[] DR = {1, -1, 0, 0};
    private static final int[] DC = {0, 0, 1, -1};
    private static final int[][] OFF = {{2, 2}, {6, 2}, {2, 6}, {6, 6}};

    private static final String[][] WORD = {
        {"مرر", "شوت", "قلب", "اجري", "امسك"},
        {"Pass", "Shoot", "Cross", "Run", "Hold"}};
    private static final String[][] BAN = {
        {"مرر! للاعب المفتوح", "شوت!", "قلب! للاعب في المنطقة", "اجري بالكرة", "امسك الكرة"},
        {"PASS to the open man", "SHOOT!", "CROSS to the man in the box",
         "RUN with the ball", "HOLD the ball"}};
    private static final String[] YOU = {"معك", "YOU"};
    private static final String[] SPACE = {"مساحة", "SPACE"};
    private static final String[] GO = {"امشي", "GO"};
    private static final String[] PAUSED = {
        "التحكم متوقف: أزرار الهجوم غير ظاهرة", "Auto paused: attack buttons not seen"};

    private MediaProjection projection;
    private ImageReader reader;
    private VirtualDisplay display;
    private WindowManager wm;
    private OverlayView overlay;
    private TextToSpeech tts;
    private TextRecognizer recognizer;
    private boolean ttsReady = false;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int target = 0;
    private int friendColor = -1;
    private int attackDir = 1;
    private int lang = 0;
    private boolean voice = true;
    private boolean auto = false;
    private float joyX = 0.14f, joyY = 0.72f;
    private float aimX = 0, aimY = 0;
    private long lastAct = 0;
    private boolean ocrBusy = false;
    private long lastOcr = 0;
    private long ocrSeen = 0;
    private float[] ocrPass, ocrShoot, ocrLob;
    private int pendingType = 0;
    private int stable = 0;
    private int curType = 0;
    private int lastSpokenType = 0;
    private long lastSpeak = 0;
    private int w, h;

    private final Runnable loop = new Runnable() {
        public void run() {
            check();
            handler.postDelayed(this, 150);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void initTts() {
        tts = new TextToSpeech(this, new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    int r = tts.setLanguage(lang == 0 ? new Locale("ar") : Locale.ENGLISH);
                    ttsReady = (r != TextToSpeech.LANG_MISSING_DATA
                        && r != TextToSpeech.LANG_NOT_SUPPORTED);
                }
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        target = intent.getIntExtra("target", 0);
        friendColor = intent.getIntExtra("friend", -1);
        attackDir = intent.getIntExtra("dir", 1);
        lang = intent.getIntExtra("lang", 0);
        voice = intent.getBooleanExtra("voice", true);
        auto = intent.getBooleanExtra("auto", false);
        float[] cfg = intent.getFloatArrayExtra("cfg");
        if (cfg != null && cfg.length == 8) {
            joyX = cfg[0];
            joyY = cfg[1];
        }
        int code = intent.getIntExtra("code", 0);
        Intent data = intent.getParcelableExtra("data");

        Notification.Builder nb;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                "radar", "ScreenRadar", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .createNotificationChannel(ch);
            nb = new Notification.Builder(this, "radar");
        } else {
            nb = new Notification.Builder(this);
        }
        Notification n = nb.setContentTitle("ScreenRadar يراقب الشاشة")
            .setSmallIcon(android.R.drawable.ic_menu_view).build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, n);
        }

        MediaProjectionManager m =
            (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        projection = m.getMediaProjection(code, data);
        projection.registerCallback(new MediaProjection.Callback() {
            public void onStop() {
                stopSelf();
            }
        }, handler);

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new OverlayView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        wm.addView(overlay, lp);

        if (voice) initTts();
        if (auto) {
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
        rebuildCapture();
        handler.post(loop);
        return START_NOT_STICKY;
    }

    private void rebuildCapture() {
        if (projection == null) return;
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        int nw = dm.widthPixels / SCALE;
        int nh = dm.heightPixels / SCALE;
        if (reader != null && nw == w && nh == h) return;
        w = nw;
        h = nh;
        ImageReader old = reader;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        if (display == null) {
            display = projection.createVirtualDisplay("radar", w, h, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);
        } else {
            display.resize(w, h, dm.densityDpi);
            display.setSurface(reader.getSurface());
        }
        if (old != null) old.close();
    }

    private boolean isHit(ByteBuffer buf, int o, int color) {
        int r = buf.get(o) & 0xff;
        int g = buf.get(o + 1) & 0xff;
        int b = buf.get(o + 2) & 0xff;
        if (color == 0) return r > 140 && r * 10 > g * 18 && r * 10 > b * 18;
        if (color == 1) return g > 110 && g * 10 > r * 15 && g * 10 > b * 15;
        if (color == 2) return b > 110 && b * 10 > r * 15 && b * 10 > g * 15;
        int mx = Math.max(r, Math.max(g, b));
        int mn = Math.min(r, Math.min(g, b));
        return mn > 190 && mx - mn < 45;
    }

    private List<RectF> findBlobs(ByteBuffer buf, int rowStride, int pixelStride, int color) {
        List<RectF> found = new ArrayList<RectF>();
        int cols = w / CELL;
        int rows = h / CELL;
        boolean[][] hit = new boolean[rows][cols];
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                int c = 0;
                for (int k = 0; k < 4; k++) {
                    int px = col * CELL + OFF[k][0];
                    int py = row * CELL + OFF[k][1];
                    if (isHit(buf, py * rowStride + px * pixelStride, color)) c++;
                }
                hit[row][col] = c >= 2;
            }
        }
        boolean[][] seen = new boolean[rows][cols];
        int[] stack = new int[rows * cols];
        float s = SCALE * CELL;
        int topSkip = (int) (rows * 0.11f);
        for (int r0 = topSkip; r0 < rows; r0++) {
            for (int c0 = 0; c0 < cols; c0++) {
                if (!hit[r0][c0] || seen[r0][c0]) continue;
                int sp = 0;
                stack[sp++] = r0 * cols + c0;
                seen[r0][c0] = true;
                int minR = r0, maxR = r0, minC = c0, maxC = c0, count = 0;
                while (sp > 0) {
                    int v = stack[--sp];
                    int rr = v / cols;
                    int cc = v % cols;
                    count++;
                    if (rr < minR) minR = rr;
                    if (rr > maxR) maxR = rr;
                    if (cc < minC) minC = cc;
                    if (cc > maxC) maxC = cc;
                    for (int d = 0; d < 4; d++) {
                        int nr = rr + DR[d];
                        int nc = cc + DC[d];
                        if (nr < 0 || nc < 0 || nr >= rows || nc >= cols) continue;
                        if (!hit[nr][nc] || seen[nr][nc]) continue;
                        seen[nr][nc] = true;
                        stack[sp++] = nr * cols + nc;
                    }
                }
                if (count >= MIN_CELLS && count <= MAX_CELLS && found.size() < 14) {
                    found.add(new RectF(minC * s, minR * s, (maxC + 1) * s, (maxR + 1) * s));
                }
            }
        }
        return found;
    }

    private static float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float dx = bx - ax;
        float dy = by - ay;
        float len2 = dx * dx + dy * dy;
        float t = len2 == 0 ? 0 : ((px - ax) * dx + (py - ay) * dy) / len2;
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        float qx = ax + t * dx;
        float qy = ay + t * dy;
        float ex = px - qx;
        float ey = py - qy;
        return (float) Math.sqrt(ex * ex + ey * ey);
    }

    private static float nearest(float[] ex, float[] ey, float px, float py, float cap) {
        float best = cap;
        for (int i = 0; i < ex.length; i++) {
            float dx = ex[i] - px;
            float dy = ey[i] - py;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < best) best = d;
        }
        return best;
    }

    private OverlayView.Model analyze(List<RectF> enemy, List<RectF> friend) {
        OverlayView.Model m = new OverlayView.Model();
        m.enemy = enemy;
        m.friend = friend;
        m.youLabel = YOU[lang];
        m.spaceLabel = SPACE[lang];
        m.runLabel = GO[lang];
        m.shootLabel = WORD[lang][1];
        aimX = 0;
        aimY = 0;
        if (friend.isEmpty()) return m;

        float W = w * SCALE;
        float H = h * SCALE;
        int ne = enemy.size();
        float[] ex = new float[ne];
        float[] ey = new float[ne];
        for (int i = 0; i < ne; i++) {
            ex[i] = enemy.get(i).centerX();
            ey[i] = enemy.get(i).centerY();
        }

        int ci = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < friend.size(); i++) {
            float dx = friend.get(i).centerX() - W / 2;
            float dy = friend.get(i).centerY() - H / 2;
            float d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                ci = i;
            }
        }
        RectF car = friend.get(ci);
        m.carrier = car;
        float cx = car.centerX();
        float cy = car.centerY();

        float lane = 0.06f * W;
        float bestScore = -1e9f;
        OverlayView.Pass bestPass = null;
        for (int i = 0; i < friend.size(); i++) {
            if (i == ci) continue;
            float tx = friend.get(i).centerX();
            float ty = friend.get(i).centerY();
            float ddx = tx - cx;
            float ddy = ty - cy;
            float len = (float) Math.sqrt(ddx * ddx + ddy * ddy);
            if (len < 0.08f * W) continue;
            boolean blocked = false;
            for (int j = 0; j < ne; j++) {
                if (segDist(ex[j], ey[j], cx, cy, tx, ty) < lane) {
                    blocked = true;
                    break;
                }
            }
            if (blocked) continue;
            float mark = nearest(ex, ey, tx, ty, 600f);
            float score = mark + 0.4f * ddx * attackDir;
            OverlayView.Pass p = new OverlayView.Pass();
            p.x1 = cx;
            p.y1 = cy;
            p.x2 = tx;
            p.y2 = ty;
            m.passes.add(p);
            if (score > bestScore) {
                bestScore = score;
                bestPass = p;
            }
        }

        float step = 0.16f * W;
        float bestRun = -1e9f;
        for (int k = 0; k < 8; k++) {
            float ang = k * (float) Math.PI / 4f;
            float dx = (float) Math.cos(ang);
            float dy = (float) Math.sin(ang);
            float px = cx + dx * step;
            float py = cy + dy * step;
            if (px < 0.04f * W || px > 0.96f * W || py < 0.1f * H || py > 0.95f * H) continue;
            float clear = nearest(ex, ey, px, py, 500f);
            if (clear < 0.07f * W) continue;
            float score = clear + 0.35f * dx * step * attackDir;
            if (score > bestRun) {
                bestRun = score;
                m.run = new float[]{cx, cy, px, py};
            }
        }

        float progress = attackDir > 0 ? cx / W : 1f - cx / W;
        float nearE = nearest(ex, ey, cx, cy, 5000f);
        boolean pressured = nearE < 0.11f * W;
        int type;
        if (progress > 0.74f && cy > 0.22f * H && cy < 0.78f * H) {
            type = 2;
            m.shoot = new float[]{cx, cy, attackDir > 0 ? W * 0.97f : W * 0.03f, H * 0.5f};
        } else {
            int xi = -1;
            float xbest = -1e9f;
            if (progress > 0.55f && (cy < 0.3f * H || cy > 0.7f * H)) {
                for (int i = 0; i < friend.size(); i++) {
                    if (i == ci) continue;
                    float tx = friend.get(i).centerX();
                    float ty = friend.get(i).centerY();
                    float pr = attackDir > 0 ? tx / W : 1f - tx / W;
                    if (pr < progress - 0.05f) continue;
                    if (ty < 0.3f * H || ty > 0.7f * H) continue;
                    float open = nearest(ex, ey, tx, ty, 600f);
                    if (open > xbest) {
                        xbest = open;
                        xi = i;
                    }
                }
            }
            if (xi >= 0) {
                type = 3;
                OverlayView.Pass cp = new OverlayView.Pass();
                cp.x1 = cx;
                cp.y1 = cy;
                cp.x2 = friend.get(xi).centerX();
                cp.y2 = friend.get(xi).centerY();
                cp.best = true;
                cp.label = WORD[lang][2];
                m.passes.clear();
                m.passes.add(cp);
                bestPass = null;
            } else {
                boolean fwd = bestPass != null && (bestPass.x2 - cx) * attackDir > 0.05f * W;
                if (bestPass != null && (pressured || fwd)) type = 1;
                else if (m.run != null) type = 4;
                else if (bestPass != null) type = 1;
                else type = 5;
            }
        }
        if (bestPass != null) {
            if (type == 1) {
                bestPass.best = true;
                bestPass.label = WORD[lang][0];
            } else {
                bestPass.best = false;
            }
        }

        if (type == 1 && bestPass != null) {
            aimX = bestPass.x2 - cx;
            aimY = bestPass.y2 - cy;
        } else if (type == 2) {
            aimX = attackDir;
            aimY = 0;
        } else if (type == 3 && !m.passes.isEmpty()) {
            aimX = m.passes.get(0).x2 - cx;
            aimY = m.passes.get(0).y2 - cy;
        } else if (type == 4 && m.run != null) {
            aimX = m.run[2] - cx;
            aimY = m.run[3] - cy;
        }

        if (type != 4) m.run = null;
        m.type = type;

        List<float[]> cands = new ArrayList<float[]>();
        for (int gx = 1; gx < 12; gx++) {
            for (int gy = 1; gy < 6; gy++) {
                float px = W * gx / 12f;
                float py = H * (0.12f + 0.8f * gy / 6f);
                float dxc = px - cx;
                float dyc = py - cy;
                float dc = (float) Math.sqrt(dxc * dxc + dyc * dyc);
                if (dc < 0.1f * W || dc > 0.5f * W) continue;
                float clear = nearest(ex, ey, px, py, 500f);
                if (clear < 0.1f * W) continue;
                float score = clear + 0.35f * dxc * attackDir;
                cands.add(new float[]{px, py, score});
            }
        }
        for (int pick = 0; pick < 3; pick++) {
            int bi = -1;
            float bs = -1e9f;
            for (int i = 0; i < cands.size(); i++) {
                float[] c = cands.get(i);
                if (c[2] <= bs) continue;
                boolean near = false;
                for (PointF q : m.spaces) {
                    float dx = q.x - c[0];
                    float dy = q.y - c[1];
                    if (Math.sqrt(dx * dx + dy * dy) < 0.12f * W) {
                        near = true;
                        break;
                    }
                }
                if (near) continue;
                bs = c[2];
                bi = i;
            }
            if (bi < 0) break;
            m.spaces.add(new PointF(cands.get(bi)[0], cands.get(bi)[1]));
        }
        return m;
    }

    private void startOcr(ByteBuffer buf, int rowStride, int pixelStride) {
        try {
            int bw = rowStride / pixelStride;
            Bitmap full = Bitmap.createBitmap(bw, h, Bitmap.Config.ARGB_8888);
            buf.rewind();
            full.copyPixelsFromBuffer(buf);
            final int x0 = (int) (w * 0.55f);
            int cw = w - x0;
            Bitmap crop = Bitmap.createBitmap(full, x0, 0, cw, h);
            full.recycle();
            final Bitmap up = Bitmap.createScaledBitmap(crop, cw * OCR_UP, h * OCR_UP, true);
            crop.recycle();
            final int fw = w;
            final int fh = h;
            ocrBusy = true;
            recognizer.process(InputImage.fromBitmap(up, 0))
                .addOnSuccessListener(new OnSuccessListener<Text>() {
                    public void onSuccess(Text t) {
                        try {
                            readButtons(t, x0, fw, fh);
                        } catch (Exception e) {
                            // تجاهل
                        }
                        up.recycle();
                        ocrBusy = false;
                    }
                })
                .addOnFailureListener(new OnFailureListener() {
                    public void onFailure(Exception e) {
                        up.recycle();
                        ocrBusy = false;
                    }
                });
        } catch (Exception e) {
            ocrBusy = false;
        }
    }

    private void readButtons(Text t, int x0, int fw, int fh) {
        float[] pass = null;
        float[] shoot = null;
        float[] lob = null;
        for (Text.TextBlock b : t.getTextBlocks()) {
            String s = b.getText().toLowerCase(Locale.ROOT).replace('\n', ' ');
            Rect r = b.getBoundingBox();
            if (r == null) continue;
            if (s.contains("through")) continue;
            float fx = (x0 + r.centerX() / (float) OCR_UP) / fw;
            float fy = (r.centerY() / (float) OCR_UP) / fh;
            if (s.contains("shoot") || s.contains("shot")) {
                shoot = new float[]{fx, fy};
            } else if (s.contains("lob") || s.contains("cross") || s.contains("loft")) {
                lob = new float[]{fx, fy};
            } else if (s.contains("pass")) {
                pass = new float[]{fx, fy};
            }
        }
        if (pass != null || shoot != null) {
            ocrPass = pass;
            ocrShoot = shoot;
            ocrLob = lob;
            ocrSeen = System.currentTimeMillis();
        }
    }

    private void autoAct() {
        if (!auto || curType == 0 || curType == 5) return;
        long now = System.currentTimeMillis();
        if (now - ocrSeen > 1500) return;
        AutoPlayService s = AutoPlayService.instance;
        if (s == null) return;
        float len = (float) Math.sqrt(aimX * aimX + aimY * aimY);
        float dx = 0;
        float dy = 0;
        if (len > 1) {
            dx = aimX / len;
            dy = aimY / len;
        }
        float[] btn = null;
        if (now - lastAct > 900) {
            if (curType == 1) btn = ocrPass;
            else if (curType == 2) btn = ocrShoot;
            else if (curType == 3) btn = ocrLob;
            if (btn != null) lastAct = now;
        }
        s.play(joyX, joyY, dx, dy, btn);
    }

    private void check() {
        rebuildCapture();
        if (reader == null) return;
        Image img = reader.acquireLatestImage();
        if (img == null) return;
        List<RectF> enemy = new ArrayList<RectF>();
        List<RectF> friend = new ArrayList<RectF>();
        try {
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rowStride = p.getRowStride();
            int pixelStride = p.getPixelStride();
            enemy = findBlobs(buf, rowStride, pixelStride, target);
            if (friendColor >= 0 && friendColor != target) {
                friend = findBlobs(buf, rowStride, pixelStride, friendColor);
            }
            long t0 = System.currentTimeMillis();
            if (auto && recognizer != null && !ocrBusy && t0 - lastOcr > 700) {
                lastOcr = t0;
                startOcr(buf, rowStride, pixelStride);
            }
        } catch (Exception e) {
            // تجاهل
        } finally {
            img.close();
        }
        OverlayView.Model model;
        try {
            model = analyze(enemy, friend);
        } catch (Exception e) {
            aimX = 0;
            aimY = 0;
            model = new OverlayView.Model();
            model.enemy = enemy;
            model.friend = friend;
        }

        if (model.type == pendingType) {
            stable++;
        } else {
            pendingType = model.type;
            stable = 1;
        }
        if (stable >= 2) curType = pendingType;
        if (curType != 0) {
            model.advice = BAN[lang][curType - 1];
        } else {
            model.advice = null;
            lastSpokenType = 0;
        }

        long now = System.currentTimeMillis();
        if (auto && now - ocrSeen > 1500) {
            model.advice = PAUSED[lang];
        }
        if (voice && ttsReady && tts != null && curType != 0
                && now - lastSpeak > 1500
                && (curType != lastSpokenType || now - lastSpeak > 5000)) {
            lastSpeak = now;
            lastSpokenType = curType;
            tts.speak(WORD[lang][curType - 1], TextToSpeech.QUEUE_FLUSH, null, "radar");
        }

        if (overlay != null) overlay.setModel(model);
        try {
            autoAct();
        } catch (Exception e) {
            // تجاهل
        }
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(loop);
        try {
            if (wm != null && overlay != null) wm.removeView(overlay);
        } catch (Exception e) {
            // تجاهل
        }
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        reader = null;
        super.onDestroy();
    }
    }
