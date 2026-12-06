package com.screenradar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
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
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class RadarService extends Service {
    private static final int SCALE = 3;
    private static final int CELL = 6;
    private static final int MIN_CELLS = 3;
    private static final int MAX_W_CELLS = 8;
    private static final int MAX_H_CELLS = 14;
    private static final int[] DR = {1, -1, 0, 0};
    private static final int[] DC = {0, 0, 1, -1};
    private static final int[][] OFF = {{1, 1}, {4, 1}, {1, 4}, {4, 4}};
    private static final int[] COLORS = {0, 2, 3};

    private static final long LOOP_MS = 40;
    private static final long HEAVY_MS = 120;
    private static final long HOLD_MS = 500;
    private static final int MOVE_T = 4;
    private static final long PREDICT_MS = 350;
    private static final long RECV_MS = 900;
    private static final float MIN_PATH = 0.03f;
    private static final int MISS_MAX = 12;
    // الشوت: أقل سرعة للكورة (بكسل لكل ملي ثانية كنسبة من عرض الشاشة) عشان نعتبرها شوت
    // لو الشوتات ما بتظهر نزّل الرقم، لو التمريرات بتطلع شوت زوّده
    private static final float SHOT_SPEED = 0.0010f;
    private static final long SHOT_MS = 1200;

    private MediaProjection projection;
    private ImageReader reader;
    private VirtualDisplay display;
    private WindowManager wm;
    private OverlayView overlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int attackDir = 1;
    private int w, h;

    private int[] prev = null;
    private int moveCount = 0;
    private int stillCount = 0;
    private boolean live = false;
    private long lastLiveAt = 0;
    private long heavyAt = 0;
    private long marksUntil = 0;
    private List<float[]> shown = new ArrayList<float[]>();

    private boolean[] seenPx;
    private int[] stk;
    private float[] ball = null;
    private List<float[]> hist = new ArrayList<float[]>();
    private int miss = 0;
    private int myColor = -1;
    private List<RectF> enemyCache = new ArrayList<RectF>();
    private List<RectF> friendCache = new ArrayList<RectF>();
    private float[] shotPt = null;
    private long shotUntil = 0;

    private final Runnable loop = new Runnable() {
        public void run() {
            check();
            handler.postDelayed(this, LOOP_MS);
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        attackDir = intent.getIntExtra("dir", 1);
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
        prev = null;
        ball = null;
        hist.clear();
        seenPx = new boolean[w * h];
        stk = new int[w * h];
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

    private boolean isGrass(ByteBuffer buf, int o) {
        int r = buf.get(o) & 0xff;
        int g = buf.get(o + 1) & 0xff;
        int b = buf.get(o + 2) & 0xff;
        return g > 70 && g > r + 12 && g > b + 12;
    }

    // kind 0 = أبيض (الكورة)، kind 1 = سماوي (علامة اللاعب اللي بتتحكم فيه)
    private boolean pix(ByteBuffer buf, int o, int kind) {
        int r = buf.get(o) & 0xff;
        int g = buf.get(o + 1) & 0xff;
        int b = buf.get(o + 2) & 0xff;
        if (kind == 0) {
            int mx = Math.max(r, Math.max(g, b));
            int mn = Math.min(r, Math.min(g, b));
            return mn > 195 && mx - mn < 40;
        }
        return r < 120 && g > 150 && b > 150 && Math.abs(g - b) < 60;
    }

    private boolean ringGrass(ByteBuffer buf, int rs, int ps,
                              int minx, int miny, int maxx, int maxy, int need) {
        int m = 3;
        int[][] pts = {
            {minx - m, miny - m}, {(minx + maxx) / 2, miny - m}, {maxx + m, miny - m},
            {minx - m, (miny + maxy) / 2}, {maxx + m, (miny + maxy) / 2},
            {minx - m, maxy + m}, {(minx + maxx) / 2, maxy + m}, {maxx + m, maxy + m}};
        int g = 0;
        for (int[] p : pts) {
            if (p[0] < 0 || p[1] < 0 || p[0] >= w || p[1] >= h) continue;
            if (isGrass(buf, p[1] * rs + p[0] * ps)) g++;
        }
        return g >= need;
    }

    private List<int[]> findSmall(ByteBuffer buf, int rs, int ps, int kind,
                                  int wx0, int wx1, int wy0, int wy1) {
        List<int[]> out = new ArrayList<int[]>();
        int x0 = Math.max(0, wx0);
        int x1 = Math.min(w, wx1);
        int y0 = Math.max((int) (h * 0.12f), wy0);
        int y1 = Math.min((int) (h * 0.95f), wy1);
        if (x0 >= x1 || y0 >= y1) return out;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) seenPx[y * w + x] = false;
        }
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int idx = y * w + x;
                if (seenPx[idx]) continue;
                if (!pix(buf, y * rs + x * ps, kind)) continue;
                int sp = 0;
                stk[sp++] = idx;
                seenPx[idx] = true;
                int minx = x, maxx = x, miny = y, maxy = y, cnt = 0;
                while (sp > 0) {
                    int v = stk[--sp];
                    int vy = v / w;
                    int vx = v % w;
                    cnt++;
                    if (vx < minx) minx = vx;
                    if (vx > maxx) maxx = vx;
                    if (vy < miny) miny = vy;
                    if (vy > maxy) maxy = vy;
                    for (int d = 0; d < 4; d++) {
                        int ny = vy + DR[d];
                        int nx = vx + DC[d];
                        if (ny < y0 || ny >= y1 || nx < x0 || nx >= x1) continue;
                        int ni = ny * w + nx;
                        if (seenPx[ni]) continue;
                        if (!pix(buf, ny * rs + nx * ps, kind)) continue;
                        seenPx[ni] = true;
                        stk[sp++] = ni;
                    }
                }
                int bw = maxx - minx + 1;
                int bh = maxy - miny + 1;
                int maxS = kind == 0 ? 14 : 24;
                int maxC = kind == 0 ? 100 : 220;
                if (cnt < 3 || cnt > maxC || bw > maxS || bh > maxS) continue;
                if (kind == 0) {
                    if (cnt * 10 < bw * bh * 5) continue;
                    if (bw > 2 * bh || bh > 2 * bw) continue;
                }
                float fx = (minx + maxx) / 2f / w;
                float fy = (miny + maxy) / 2f / h;
                if (inUi(fx, fy)) continue;
                if (!ringGrass(buf, rs, ps, minx, miny, maxx, maxy, kind == 0 ? 4 : 2)) continue;
                if (out.size() < 30) {
                    out.add(new int[]{(minx + maxx) / 2, (miny + maxy) / 2});
                }
            }
        }
        return out;
    }

    private boolean[][] computeGreen(ByteBuffer buf, int rowStride, int pixelStride) {
        int cols = w / CELL;
        int rows = h / CELL;
        boolean[][] green = new boolean[rows][cols];
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                int c = 0;
                for (int k = 0; k < 4; k++) {
                    int px = col * CELL + OFF[k][0];
                    int py = row * CELL + OFF[k][1];
                    if (isGrass(buf, py * rowStride + px * pixelStride)) c++;
                }
                green[row][col] = c >= 2;
            }
        }
        return green;
    }

    private int[] sampleLuma(ByteBuffer buf, int rowStride, int pixelStride) {
        int gx = 16;
        int gy = 8;
        int[] out = new int[gx * gy];
        for (int j = 0; j < gy; j++) {
            for (int i = 0; i < gx; i++) {
                int px = (int) (w * (0.15f + 0.7f * (i + 0.5f) / gx));
                int py = (int) (h * (0.2f + 0.55f * (j + 0.5f) / gy));
                int o = py * rowStride + px * pixelStride;
                int r = buf.get(o) & 0xff;
                int g = buf.get(o + 1) & 0xff;
                int b = buf.get(o + 2) & 0xff;
                out[j * gx + i] = (r + g + b) / 3;
            }
        }
        return out;
    }

    private void updateLive(int[] cur) {
        if (prev != null && prev.length == cur.length) {
            int sum = 0;
            for (int i = 0; i < cur.length; i++) sum += Math.abs(cur[i] - prev[i]);
            int avg = sum / cur.length;
            if (avg > MOVE_T) {
                moveCount++;
                stillCount = 0;
                if (moveCount >= 6) live = true;
            } else {
                stillCount++;
                if (moveCount > 0) moveCount--;
                if (stillCount >= 25) {
                    live = false;
                    moveCount = 0;
                }
            }
        }
        prev = cur;
    }

    private static boolean inUi(float fx, float fy) {
        if (fy < 0.12f) return true;
        if (fx < 0.22f && fy > 0.6f) return true;
        if (fx > 0.70f && fy > 0.42f) return true;
        if (fx > 0.38f && fx < 0.62f && fy > 0.78f) return true;
        return false;
    }

    private List<RectF> findBlobs(ByteBuffer buf, int rowStride, int pixelStride,
                                  int color, boolean[][] green) {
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
        for (int r0 = 0; r0 < rows; r0++) {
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
                int bw = maxC - minC + 1;
                int bh = maxR - minR + 1;
                if (count < MIN_CELLS || bw > MAX_W_CELLS || bh > MAX_H_CELLS) continue;
                if (found.size() >= 14) continue;
                float fx = (minC + maxC + 1) / 2f / cols;
                float fy = (minR + maxR + 1) / 2f / rows;
                if (inUi(fx, fy)) continue;
                int x0 = Math.max(0, minC - 1);
                int x1 = Math.min(cols - 1, maxC + 1);
                int y0 = Math.max(0, minR - 1);
                int y1 = Math.min(rows - 1, maxR + 1);
                int total = 0;
                int gr = 0;
                for (int yy = y0; yy <= y1; yy++) {
                    for (int xx = x0; xx <= x1; xx++) {
                        if (xx >= minC && xx <= maxC && yy >= minR && yy <= maxR) continue;
                        total++;
                        if (green[yy][xx]) gr++;
                    }
                }
                if (total == 0 || gr * 2 < total) continue;
                found.add(new RectF(minC * s, minR * s, (maxC + 1) * s, (maxR + 1) * s));
            }
        }
        return found;
    }

    private static List<RectF> pick(int c, List<RectF> red, List<RectF> blue, List<RectF> white) {
        if (c == 0) return red;
        if (c == 2) return blue;
        return white;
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

    // علامة التمرير: أحسن زميل مفتوح
    private List<float[]> analyze(List<RectF> enemy, List<RectF> friend, float[] ballPt) {
        List<float[]> marks = new ArrayList<float[]>();
        if (friend.isEmpty()) return marks;

        float W = w * SCALE;
        float H = h * SCALE;
        int ne = enemy.size();
        float[] ex = new float[ne];
        float[] ey = new float[ne];
        for (int i = 0; i < ne; i++) {
            ex[i] = enemy.get(i).centerX();
            ey[i] = enemy.get(i).centerY();
        }

        float refX = W / 2;
        float refY = H / 2;
        if (ballPt != null) {
            refX = ballPt[0];
            refY = ballPt[1];
        }
        int ci = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < friend.size(); i++) {
            float dx = friend.get(i).centerX() - refX;
            float dy = friend.get(i).centerY() - refY;
            float d = dx * dx + dy * dy;
            if (d < bestD) {
                bestD = d;
                ci = i;
            }
        }
        float cx = friend.get(ci).centerX();
        float cy = friend.get(ci).centerY();

        float lane = 0.06f * W;
        float bestScore = -1e9f;
        float[] bestMate = null;
        for (int i = 0; i < friend.size(); i++) {
            if (i == ci) continue;
            RectF fr = friend.get(i);
            float tx = fr.centerX();
            float ty = fr.centerY();
            float ddx = tx - cx;
            float ddy = ty - cy;
            float len = (float) Math.sqrt(ddx * ddx + ddy * ddy);
            if (len < 0.08f * W) continue;
            float open = nearest(ex, ey, tx, ty, 600f);
            if (open < 0.07f * W) continue;
            boolean blocked = false;
            for (int j = 0; j < ne; j++) {
                if (segDist(ex[j], ey[j], cx, cy, tx, ty) < lane) {
                    blocked = true;
                    break;
                }
            }
            if (blocked) continue;
            float score = open + 0.4f * ddx * attackDir;
            if (score > bestScore) {
                bestScore = score;
                bestMate = new float[]{tx, fr.top - 8, 0};
            }
        }
        if (bestMate != null) marks.add(bestMate);
        return marks;
    }

    private float[] velocity() {
        int n = hist.size();
        if (n < 3) return null;
        float[] a = hist.get(0);
        float[] b = hist.get(n - 1);
        float dt = b[2] - a[2];
        if (dt <= 0) return null;
        return new float[]{(b[0] - a[0]) / dt, (b[1] - a[1]) / dt};
    }

    private float[] predictPath() {
        float[] v = velocity();
        if (v == null) return null;
        float[] b = hist.get(hist.size() - 1);
        float ex = v[0] * PREDICT_MS;
        float ey = v[1] * PREDICT_MS;
        float len = (float) Math.sqrt(ex * ex + ey * ey);
        if (len < MIN_PATH * w) return null;
        float x2 = Math.max(0, Math.min(w, b[0] + ex));
        float y2 = Math.max(0, Math.min(h, b[1] + ey));
        return new float[]{b[0] * SCALE, b[1] * SCALE, x2 * SCALE, y2 * SCALE};
    }

    private float[] receiver() {
        float[] v = velocity();
        if (v == null || ball == null) return null;
        float ex = v[0] * RECV_MS;
        float ey = v[1] * RECV_MS;
        float len = (float) Math.sqrt(ex * ex + ey * ey);
        if (len < MIN_PATH * w) return null;
        float bx = ball[0] * SCALE;
        float by = ball[1] * SCALE;
        float x2 = bx + ex * SCALE;
        float y2 = by + ey * SCALE;
        float W = w * SCALE;
        float lane = 0.07f * W;
        float carrier = 0.05f * W;
        float best = lane;
        float[] res = null;
        for (int t = 0; t < 2; t++) {
            List<RectF> list = t == 0 ? friendCache : enemyCache;
            for (RectF r : list) {
                float px = r.centerX();
                float py = r.centerY();
                float dball = (float) Math.sqrt((px - bx) * (px - bx) + (py - by) * (py - by));
                if (dball < carrier) continue;
                float d = segDist(px, py, bx, by, x2, y2);
                if (d < best) {
                    best = d;
                    res = new float[]{px, r.top - 8, t};
                }
            }
        }
        return res;
    }

    // شوت حقيقي: الكورة سريعة جداً، بدت من قرب لاعب، وبتتجه ناحية مرمى
    // لاعبك: ناحية مرمى الخصم. لاعب الخصم: ناحية مرماك.
    private void detectShot(long now) {
        if (now < shotUntil) return;
        if (ball == null || miss > 0 || hist.size() < 3) return;
        float[] v = velocity();
        if (v == null) return;
        float spd = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1]);
        if (spd < SHOT_SPEED * w) return;
        if (Math.abs(v[0]) < Math.abs(v[1]) * 0.5f) return;

        float W = w * SCALE;
        float[] a = hist.get(0);
        float ax = a[0] * SCALE;
        float ay = a[1] * SCALE;
        float best = 0.12f * W;
        int team = -1;
        for (int t = 0; t < 2; t++) {
            List<RectF> list = t == 0 ? friendCache : enemyCache;
            for (RectF r : list) {
                float dx = r.centerX() - ax;
                float dy = r.centerY() - ay;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (d < best) {
                    best = d;
                    team = t;
                }
            }
        }
        if (team < 0) return;

        boolean right = v[0] > 0;
        boolean toTheirGoal = right == (attackDir > 0);
        if (team == 0 && !toTheirGoal) return;
        if (team == 1 && toTheirGoal) return;

        float[] b = hist.get(hist.size() - 1);
        float x2 = Math.max(0, Math.min(w, b[0] + v[0] * 700));
        float y2 = Math.max(0, Math.min(h, b[1] + v[1] * 700));
        shotPt = new float[]{b[0] * SCALE, b[1] * SCALE, x2 * SCALE, y2 * SCALE, team};
        shotUntil = now + SHOT_MS;
    }

    private void trackBall(ByteBuffer buf, int rs, int ps, long now) {
        List<int[]> cs;
        float cxp;
        float cyp;
        float lim;
        boolean local = ball != null && miss < MISS_MAX;
        if (local) {
            cxp = ball[0];
            cyp = ball[1];
            float spd = 0;
            float[] v = velocity();
            if (v != null) {
                float[] last = hist.get(hist.size() - 1);
                float dt = now - last[2];
                cxp = last[0] + v[0] * dt;
                cyp = last[1] + v[1] * dt;
                spd = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1]) * LOOP_MS;
            }
            cxp = Math.max(0, Math.min(w, cxp));
            cyp = Math.max(0, Math.min(h, cyp));
            lim = 0.08f * w + spd * 3f + miss * 0.01f * w;
            if (lim > 0.35f * w) lim = 0.35f * w;
            int r = (int) lim;
            cs = findSmall(buf, rs, ps, 0, (int) cxp - r, (int) cxp + r,
                (int) cyp - r, (int) cyp + r);
        } else {
            cxp = w / 2f;
            cyp = h / 2f;
            lim = 0.45f * w;
            cs = findSmall(buf, rs, ps, 0, 0, w, 0, h);
        }
        int[] chosen = null;
        float bd = lim;
        for (int[] c : cs) {
            float dx = c[0] - cxp;
            float dy = c[1] - cyp;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < bd) {
                bd = d;
                chosen = c;
            }
        }
        if (chosen != null) {
            ball = new float[]{chosen[0], chosen[1]};
            miss = 0;
            hist.add(new float[]{chosen[0], chosen[1], now});
            if (hist.size() > 5) hist.remove(0);
        } else if (local) {
            miss++;
            ball = new float[]{cxp, cyp};
        } else {
            ball = null;
            hist.clear();
        }
        if (miss >= MISS_MAX) {
            ball = null;
            hist.clear();
            miss = 0;
        }
    }

    private void findTeams(ByteBuffer buf, int rs, int ps) {
        boolean[][] green = computeGreen(buf, rs, ps);
        List<RectF> red = findBlobs(buf, rs, ps, 0, green);
        List<RectF> blue = findBlobs(buf, rs, ps, 2, green);
        List<RectF> white = findBlobs(buf, rs, ps, 3, green);

        List<int[]> tris = findSmall(buf, rs, ps, 1, 0, w, 0, h);
        if (!tris.isEmpty()) {
            float tx = tris.get(0)[0] * SCALE;
            float ty = tris.get(0)[1] * SCALE;
            float bd = 0.15f * w * SCALE;
            int bc = -1;
            for (int c : COLORS) {
                for (RectF r : pick(c, red, blue, white)) {
                    if (r.centerY() < ty) continue;
                    float dx = r.centerX() - tx;
                    float dy = r.centerY() - ty;
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d < bd) {
                        bd = d;
                        bc = c;
                    }
                }
            }
            if (bc >= 0) myColor = bc;
        }

        if (myColor >= 0) {
            friendCache = pick(myColor, red, blue, white);
            int ec = -1;
            int most = 0;
            for (int c : COLORS) {
                if (c == myColor) continue;
                int n = pick(c, red, blue, white).size();
                if (n > most) {
                    most = n;
                    ec = c;
                }
            }
            enemyCache = ec >= 0 ? pick(ec, red, blue, white) : new ArrayList<RectF>();
        }
    }

    private void check() {
        rebuildCapture();
        if (reader == null) return;
        Image img = reader.acquireLatestImage();
        if (img == null) return;
        long now = System.currentTimeMillis();
        float[] ballPt = null;
        float[] pathPt = null;
        float[] recvPt = null;
        boolean heavy = false;
        try {
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rs = p.getRowStride();
            int ps = p.getPixelStride();
            if (now - lastLiveAt >= 150) {
                lastLiveAt = now;
                updateLive(sampleLuma(buf, rs, ps));
            }
            if (live) {
                trackBall(buf, rs, ps, now);
                if (ball != null) {
                    ballPt = new float[]{ball[0] * SCALE, ball[1] * SCALE};
                    pathPt = predictPath();
                    recvPt = receiver();
                    detectShot(now);
                }
                if (now >= heavyAt) {
                    heavyAt = now + HEAVY_MS;
                    findTeams(buf, rs, ps);
                    heavy = true;
                }
            }
        } catch (Exception e) {
            // تجاهل
        } finally {
            img.close();
        }

        OverlayView.Model model = new OverlayView.Model();
        if (!live) {
            shown = new ArrayList<float[]>();
            marksUntil = 0;
            shotPt = null;
            shotUntil = 0;
            ball = null;
            hist.clear();
        } else {
            model.ball = ballPt;
            model.path = pathPt;
            model.recv = recvPt;
            if (now < shotUntil) model.shot = shotPt;
            if (heavy && !friendCache.isEmpty()) {
                try {
                    List<float[]> fresh = analyze(enemyCache, friendCache, ballPt);
                    if (!fresh.isEmpty()) {
                        shown = fresh;
                        marksUntil = now + HOLD_MS;
                    }
                } catch (Exception e) {
                    // تجاهل
                }
            }
            if (now < marksUntil) model.marks = shown;
        }
        if (overlay != null) overlay.setModel(model);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(loop);
        try {
            if (wm != null && overlay != null) wm.removeView(overlay);
        } catch (Exception e) {
            // تجاهل
        }
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        reader = null;
        super.onDestroy();
    }
                                        }
