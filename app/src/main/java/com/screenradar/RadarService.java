package com.screenradar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioManager;
import android.media.Image;
import android.media.ImageReader;
import android.media.ToneGenerator;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Vibrator;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public class RadarService extends Service {
    private static final int SCALE = 2;
    private static final int CELL = 8;
    private static final int MIN_CELLS = 3;
    private static final int[] DR = {1, -1, 0, 0};
    private static final int[] DC = {0, 0, 1, -1};
    private static final int[][] OFF = {{2, 2}, {5, 2}, {2, 5}, {5, 5}};

    private MediaProjection projection;
    private ImageReader reader;
    private VirtualDisplay display;
    private ToneGenerator tone;
    private WindowManager wm;
    private OverlayView overlay;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int target = 0;
    private int friendColor = -1;
    private long lastAlert = 0;
    private int w, h;

    private final Runnable loop = new Runnable() {
        public void run() {
            check();
            handler.postDelayed(this, 400);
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
        tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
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
        if (color == 0) return r > 200 && g < 60 && b < 60;
        if (color == 1) return g > 200 && r < 60 && b < 60;
        return b > 200 && r < 60 && g < 60;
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
                if (count >= MIN_CELLS && found.size() < 12) {
                    found.add(new RectF(minC * s, minR * s, (maxC + 1) * s, (maxR + 1) * s));
                }
            }
        }
        return found;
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
        } catch (Exception e) {
            // تجاهل
        } finally {
            img.close();
        }
        if (overlay != null) overlay.setBoxes(enemy, friend);
        long now = System.currentTimeMillis();
        if (!enemy.isEmpty() && now - lastAlert > 3000) {
            lastAlert = now;
            alert();
        }
    }

    private void alert() {
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null) v.vibrate(300);
        if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 200);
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
        if (tone != null) tone.release();
        reader = null;
        super.onDestroy();
    }
            }
