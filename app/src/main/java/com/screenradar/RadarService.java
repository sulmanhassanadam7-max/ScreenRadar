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

    // حساسية الحركة: لو العلامات ما بتظهر وانت بتلعب نزّل الرقم، لو بتظهر والشاشة واقفة زوّده
    private static final int MOVE_T = 4;
    private static final long SHOW_MS = 1500;
    private static final long GAP_MS = 3500;

    private MediaProjection projection;
    private ImageReader reader;
    private VirtualDisplay display;
    private WindowManager wm;
    private OverlayView overlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int target = 0;
    private int friendColor = -1;
    private int attackDir = 1;
    private int w, h;

    private int[] prev = null;
    private int moveCount = 0;
    private int stillCount = 0;
    private boolean live = false;
    private long marksUntil = 0;
    private long nextAt = 0;
    private List<float[]> shown = new ArrayList<float[]>();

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

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        target = intent.getIntExtra("target", 0);
        friendColor = intent.getIntExtra("friend", -1);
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

    // مناطق الأزرار والجويستيك والخريطة والشريط العلوي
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
                // لازم يكون محاط بعشب (لاعب مش لوحة إعلانات)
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

    private List<float[]> analyze(List<RectF> enemy, List<RectF> friend) {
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

        // صاحب الكورة: أقرب لاعب من فريقك لنص الشاشة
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
        float cx = friend.get(ci).centerX();
        float cy = friend.get(ci).centerY();

        // أحسن زميل مفتوح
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
                bestMate = new float[]{tx, fr.top - 8};
            }
        }
        if (bestMate != null) marks.add(bestMate);

        // أحسن مساحة فاضية
        float bestSpace = -1e9f;
        float[] space = null;
        for (int gx = 1; gx < 12; gx++) {
            for (int gy = 1; gy < 6; gy++) {
                float px = W * gx / 12f;
                float py = H * (0.15f + 0.7f * gy / 6f);
                if (inUi(px / W, py / H)) continue;
                float dxc = px - cx;
                float dyc = py - cy;
                float dc = (float) Math.sqrt(dxc * dxc + dyc * dyc);
                if (dc < 0.1f * W || dc > 0.4f * W) continue;
                float clear = nearest(ex, ey, px, py, 500f);
                if (clear < 0.1f * W) continue;
                float score = clear + 0.35f * dxc * attackDir;
                if (score > bestSpace) {
                    bestSpace = score;
                    space = new float[]{px, py};
                }
            }
        }
        if (space != null) marks.add(space);
        return marks;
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
            updateLive(sampleLuma(buf, rowStride, pixelStride));
            if (live) {
                boolean[][] green = computeGreen(buf, rowStride, pixelStride);
                enemy = findBlobs(buf, rowStride, pixelStride, target, green);
                if (friendColor >= 0 && friendColor != target) {
                    friend = findBlobs(buf, rowStride, pixelStride, friendColor, green);
                }
            }
        } catch (Exception e) {
            // تجاهل
        } finally {
            img.close();
        }

        long now = System.currentTimeMillis();
        OverlayView.Model model = new OverlayView.Model();
        if (!live) {
            shown = new ArrayList<float[]>();
            marksUntil = 0;
        } else {
            if (now >= nextAt && now >= marksUntil) {
                try {
                    List<float[]> fresh = analyze(enemy, friend);
                    if (!fresh.isEmpty()) {
                        shown = fresh;
                        marksUntil = now + SHOW_MS;
                        nextAt = now + GAP_MS;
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
