package com.screenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    public static class Model {
        public List<RectF> enemy = new ArrayList<RectF>();
        public List<RectF> friend = new ArrayList<RectF>();
        public RectF carrier;
        public float[] pass;
        public String passLabel = "";
        public int type = 0;
    }

    private volatile Model model;
    private final Paint enemyBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint friendBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint carrierBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        int yellow = Color.rgb(255, 255, 0);
        int cyan = Color.rgb(0, 255, 255);

        enemyBox.setStyle(Paint.Style.STROKE);
        enemyBox.setStrokeWidth(3);
        enemyBox.setColor(yellow);

        friendBox.setStyle(Paint.Style.STROKE);
        friendBox.setStrokeWidth(3);
        friendBox.setColor(cyan);

        carrierBox.setStyle(Paint.Style.STROKE);
        carrierBox.setStrokeWidth(7);
        carrierBox.setColor(cyan);

        arrow.setStyle(Paint.Style.FILL_AND_STROKE);
        arrow.setStrokeWidth(8);
        arrow.setColor(yellow);

        text.setColor(yellow);
        text.setTextSize(44);
        text.setFakeBoldText(true);
        text.setTextAlign(Paint.Align.CENTER);
    }

    public void setModel(Model m) {
        model = m;
        postInvalidate();
    }

    private void drawArrow(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, arrow);
        float ang = (float) Math.atan2(y2 - y1, x2 - x1);
        float hl = 50;
        Path path = new Path();
        path.moveTo(x2, y2);
        path.lineTo(x2 - hl * (float) Math.cos(ang - 0.45f),
                    y2 - hl * (float) Math.sin(ang - 0.45f));
        path.lineTo(x2 - hl * (float) Math.cos(ang + 0.45f),
                    y2 - hl * (float) Math.sin(ang + 0.45f));
        path.close();
        c.drawPath(path, arrow);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Model m = model;
        if (m == null) return;
        for (RectF r : m.friend) canvas.drawRect(r, friendBox);
        for (RectF r : m.enemy) canvas.drawRect(r, enemyBox);
        if (m.carrier != null) canvas.drawRect(m.carrier, carrierBox);
        if (m.pass != null) {
            drawArrow(canvas, m.pass[0], m.pass[1], m.pass[2], m.pass[3]);
            canvas.drawText(m.passLabel, m.pass[2], m.pass[3] - 50, text);
        }
    }
}
