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
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private RadioGroup enemyGroup;
    private RadioGroup friendGroup;
    private RadioGroup dirGroup;
    private RadioGroup langGroup;
    private CheckBox voiceBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView sv = new ScrollView(this);
        sv.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets ins) {
                v.setPadding(0, ins.getSystemWindowInsetTop(),
                    0, ins.getSystemWindowInsetBottom());
                return ins;
            }
        });

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);

        TextView t1 = new TextView(this);
        t1.setText("ScreenRadar\nلون فريق الكمبيوتر (مربع أصفر):");
        t1.setTextSize(20);
        root.addView(t1);

        enemyGroup = new RadioGroup(this);
        String[] names = {"أحمر", "أخضر", "أزرق", "أبيض"};
        for (int i = 0; i < names.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(names[i]);
            rb.setId(i + 1);
            enemyGroup.addView(rb);
        }
        enemyGroup.check(1);
        root.addView(enemyGroup);

        TextView t2 = new TextView(this);
        t2.setText("لون فريقك (مربع سماوي، ومنه التمريرات):");
        t2.setTextSize(20);
        root.addView(t2);

        friendGroup = new RadioGroup(this);
        String[] fnames = {"بدون", "أحمر", "أخضر", "أزرق", "أبيض"};
        for (int i = 0; i < fnames.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(fnames[i]);
            rb.setId(10 + i);
            friendGroup.addView(rb);
        }
        friendGroup.check(13);
        root.addView(friendGroup);

        TextView t3 = new TextView(this);
        t3.setText("اتجاه هجوم فريقك:");
        t3.setTextSize(20);
        root.addView(t3);

        dirGroup = new RadioGroup(this);
        dirGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton right = new RadioButton(this);
        right.setText("يمين");
        right.setId(20);
        dirGroup.addView(right);
        RadioButton left = new RadioButton(this);
        left.setText("يسار");
        left.setId(21);
        dirGroup.addView(left);
        dirGroup.check(20);
        root.addView(dirGroup);

        TextView t4 = new TextView(this);
        t4.setText("لغة الإرشادات:");
        t4.setTextSize(20);
        root.addView(t4);

        langGroup = new RadioGroup(this);
        langGroup.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton ar = new RadioButton(this);
        ar.setText("عربي");
        ar.setId(30);
        langGroup.addView(ar);
        RadioButton en = new RadioButton(this);
        en.setText("English");
        en.setId(31);
        langGroup.addView(en);
        langGroup.check(30);
        root.addView(langGroup);

        voiceBox = new CheckBox(this);
        voiceBox.setText("نطق الإرشادات بالصوت");
        voiceBox.setChecked(true);
        root.addView(voiceBox);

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

        sv.addView(root);
        setContentView(sv);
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
            i.putExtra("dir", dirGroup.getCheckedRadioButtonId() == 20 ? 1 : -1);
            i.putExtra("lang", langGroup.getCheckedRadioButtonId() == 30 ? 0 : 1);
            i.putExtra("voice", voiceBox.isChecked());
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(i);
            } else {
                startService(i);
            }
        }
    }
            }
