package com.screenradar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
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
import java.nio.ByteBuffer;

public class RadarService extends Service {
    private MediaProjection projection;
    private ImageReader reader;
    private VirtualDisplay display;
    private ToneGenerator tone;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int target = 0;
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

        w = getResources().getDisplayMetrics().widthPixels / 2;
        h = getResources().getDisplayMetrics().heightPixels / 2;
        int dpi = getResources().getDisplayMetrics().densityDpi;
        reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        display = projection.createVirtualDisplay("radar", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
        tone = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
        handler.post(loop);
        return START_NOT_STICKY;
    }

    private void check() {
        if (reader == null) return;
        Image img = reader.acquireLatestImage();
        if (img == null) return;
        try {
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rowStride = p.getRowStride();
            int pixelStride = p.getPixelStride();
            int count = 0;
            for (int y = 0; y < h; y += 6) {
                for (int x = 0; x < w; x += 6) {
                    int o = y * rowStride + x * pixelStride;
                    int r = buf.get(o) & 0xff;
                    int g = buf.get(o + 1) & 0xff;
                    int b = buf.get(o + 2) & 0xff;
                    boolean hit;
                    if (target == 0) hit = r > 200 && g < 60 && b < 60;
                    else if (target == 1) hit = g > 200 && r < 60 && b < 60;
                    else hit = b > 200 && r < 60 && g < 60;
                    if (hit) count++;
                }
            }
            long now = System.currentTimeMillis();
            if (count > 25 && now - lastAlert > 3000) {
                lastAlert = now;
                alert();
            }
        } catch (Exception e) {
            // تجاهل
        } finally {
            img.close();
        }
    }

    private void alert() {
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v != null) v.vibrate(500);
        if (tone != null) tone.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 300);
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(loop);
        if (display != null) display.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        if (tone != null) tone.release();
        reader = null;
        super.onDestroy();
    }
}
