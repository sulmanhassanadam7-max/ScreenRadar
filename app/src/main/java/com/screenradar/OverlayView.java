package com.screenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    public static class Pass {
        public float x1, y1, x2, y2;
        public boolean best;
        public String label;
    }

    public static class Model {
        public List<RectF> enemy = new ArrayList<RectF>();
        public List<RectF> friend = new ArrayList<RectF>();
        public RectF carrier;
        public List<Pass> passes = new ArrayList<Pass>();
        public List<PointF> spaces = new ArrayList<PointF>();
        public float[] run;
        public float[] shoot;
        public int type = 0;
        public String advice;
        public String youLabel = "";
        public String spaceLabel = "";
        public String runLabel = "";
        public String shootLabel = "";
    }

    private volatile Model model;
    private final Paint enemyBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint friendBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint carrierBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bestPass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thinPass = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint runPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textY = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textM = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textB = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bannerBg = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        int yellow = Color.rgb(255, 255, 0);
        int cyan = Color.rgb(0, 255, 255);
        int magenta = Color.rgb(255, 0, 255);

        enemyBox.setStyle(Paint.Style.STROKE);
        enemyBox.setStrokeWidth(4);
        enemyBox.setColor(yellow);

        friendBox.setStyle(Paint.Style.STROKE);
        friendBox.setStrokeWidth(3);
        friendBox.setColor(cyan);

        carrierBox.setStyle(Paint.Style.STROKE);
        carrierBox.setStrokeWidth(8);
        carrierBox.setColor(cyan);

        bestPass.setStyle(Paint.Style.FILL_AND_STROKE);
        bestPass.setStrokeWidth(10);
        bestPass.setColor(yellow);

        thinPass.setStyle(Paint.Style.FILL_AND_STROKE);
        thinPass.setStrokeWidth(4);
        thinPass.setColor(magenta);

        runPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        runPaint.setStrokeWidth(12);
        runPaint.setColor(magenta);

        spacePaint.setStyle(Paint.Style.STROKE);
        spacePaint.setStrokeWidth(6);
        spacePaint.setColor(magenta);

        textY.setColor(yellow);
        textY.setTextSize(38);
        textY.setFakeBoldText(true);
        textY.setTextAlign(Paint.Align.CENTER);

        textM.setColor(magenta);
        textM.setTextSize(38);
        textM.setFakeBoldText(true);
        textM.setTextAlign(Paint.Align.CENTER);

        textB.setColor(yellow);
        textB.setTextSize(60);
        textB.setFakeBoldText(true);
        textB.setTextAlign(Paint.Align.CENTER);

        bannerBg.setStyle(Paint.Style.FILL);
        bannerBg.setColor(Color.argb(210, 0, 0, 0));
    }

    public void setModel(Model m) {
        model = m;
        postInvalidate();
    }

    private void drawArrow(Canvas c, float x1, float y1, float x2, float y2, Paint p) {
        c.drawLine(x1, y1, x2, y2, p);
        float ang = (float) Math.atan2(y2 - y1, x2 - x1);
        float hl = 40 + p.getStrokeWidth() * 1.5f;
        Path path = new Path();
        path.moveTo(x2, y2);
        path.lineTo(x2 - hl * (float) Math.cos(ang - 0.45f),
                    y2 - hl * (float) Math.sin(ang - 0.45f));
        path.lineTo(x2 - hl * (float) Math.cos(ang + 0.45f),
                    y2 - hl * (float) Math.sin(ang + 0.45f));
        path.close();
        c.drawPath(path, p);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Model m = model;
        if (m == null) return;
        for (RectF r : m.friend) canvas.drawRect(r, friendBox);
        for (RectF r : m.enemy) canvas.drawRect(r, enemyBox);
        if (m.carrier != null) {
            canvas.drawRect(m.carrier, carrierBox);
            canvas.drawText(m.youLabel, m.carrier.centerX(), m.carrier.top - 12, textY);
        }
        for (Pass p : m.passes) {
            if (!p.best) drawArrow(canvas, p.x1, p.y1, p.x2, p.y2, thinPass);
        }
        for (Pass p : m.passes) {
            if (p.best) {
                drawArrow(canvas, p.x1, p.y1, p.x2, p.y2, bestPass);
                if (p.label != null) canvas.drawText(p.label, p.x2, p.y2 - 60, textY);
            }
        }
        if (m.shoot != null) {
            drawArrow(canvas, m.shoot[0], m.shoot[1], m.shoot[2], m.shoot[3], bestPass);
            canvas.drawText(m.shootLabel, (m.shoot[0] + m.shoot[2]) / 2f,
                m.shoot[1] - 70, textY);
        }
        for (PointF s : m.spaces) {
            canvas.drawCircle(s.x, s.y, 44, spacePaint);
            canvas.drawText(m.spaceLabel, s.x, s.y - 58, textM);
        }
        if (m.run != null) {
            drawArrow(canvas, m.run[0], m.run[1], m.run[2], m.run[3], runPaint);
            canvas.drawText(m.runLabel, m.run[2], m.run[3] - 50, textM);
        }
        if (m.advice != null) {
            float bh = getHeight() * 0.1f;
            canvas.drawRect(0, 0, getWidth(), bh, bannerBg);
            float ts = 60;
            textB.setTextSize(ts);
            while (textB.measureText(m.advice) > getWidth() * 0.94f && ts > 24) {
                ts -= 2;
                textB.setTextSize(ts);
            }
            canvas.drawText(m.advice, getWidth() / 2f, bh / 2f + ts / 3f, textB);
        }
    }
}
