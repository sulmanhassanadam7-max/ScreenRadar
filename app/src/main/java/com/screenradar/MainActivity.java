package com.screenradar;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private RadioGroup enemyGroup;
    private RadioGroup friendGroup;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets ins) {
                v.setPadding(40, 40 + ins.getSystemWindowInsetTop(),
                    40, 40 + ins.getSystemWindowInsetBottom());
                return ins;
            }
        });

        TextView t1 = new TextView(this);
        t1.setText("ScreenRadar\nلون فريق الكمبيوتر (مربع وسهم أصفر):");
        t1.setTextSize(20);
        root.addView(t1);

        enemyGroup = new RadioGroup(this);
        String[] names = {"أحمر", "أخضر", "أزرق"};
        for (int i = 0; i < names.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(names[i]);
            rb.setId(i + 1);
            enemyGroup.addView(rb);
        }
        enemyGroup.check(1);
        root.addView(enemyGroup);

        TextView t2 = new TextView(this);
        t2.setText("لون فريقك (مربع سماوي):");
        t2.setTextSize(20);
        root.addView(t2);

        friendGroup = new RadioGroup(this);
        String[] fnames = {"بدون", "أحمر", "أخضر", "أزرق"};
        for (int i = 0; i < fnames.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(fnames[i]);
            rb.setId(10 + i);
            friendGroup.addView(rb);
        }
        friendGroup.check(10);
        root.addView(friendGroup);

        Button start = new Button(this);
        start.setText("ابدأ المراقبة");
        start.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                int enemy = enemyGroup.getCheckedRadioButtonId() - 1;
                int friend = friendGroup.getCheckedRadioButtonId() - 11;
                if (friend == enemy) {
                    Toast.makeText(MainActivity.this,
                        "لون فريقك لازم يختلف عن لون الكمبيوتر",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(MainActivity.this)) {
                    Toast.makeText(MainActivity.this,
                        "فعّل إذن العرض فوق التطبيقات ثم ارجع واضغط ابدأ",
                        Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                }
                MediaProjectionManager m =
                    (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
                startActivityForResult(m.createScreenCaptureIntent(), 100);
            }
        });
        root.addView(start);

        Button stop = new Button(this);
        stop.setText("إيقاف");
        stop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, RadarService.class));
            }
        });
        root.addView(stop);

        setContentView(root);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 100 && resultCode == RESULT_OK) {
            Intent i = new Intent(this, RadarService.class);
            i.putExtra("code", resultCode);
            i.putExtra("data", data);
            i.putExtra("target", enemyGroup.getCheckedRadioButtonId() - 1);
            i.putExtra("friend", friendGroup.getCheckedRadioButtonId() - 11);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        }
    }
}
