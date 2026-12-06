package com.screenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    public static class Model {
        // كل علامة: x, y, النوع (0 = مرر، 2 = شوت)
        public List<float[]> marks = new ArrayList<float[]>();
        public float[] ball;
        public float[] path;
        // المستلم المتوقع: x, y, النوع (0 = لاعبك، 1 = الخصم)
        public float[] recv;
    }

    private volatile Model model;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markEnemy = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shoot = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        int magenta = Color.rgb(255, 0, 255);
        int yellow = Color.rgb(255, 255, 0);
        mark.setStyle(Paint.Style.FILL);
        mark.setColor(yellow);
        markEnemy.setStyle(Paint.Style.FILL);
        markEnemy.setColor(magenta);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(4);
        edge.setColor(Color.BLACK);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5);
        ring.setColor(magenta);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(5);
        line.setColor(magenta);
        line.setPathEffect(new DashPathEffect(new float[]{18, 14}, 0));
        head.setStyle(Paint.Style.FILL);
        head.setColor(magenta);
        shoot.setStyle(Paint.Style.FILL_AND_STROKE);
        shoot.setStrokeWidth(12);
        shoot.setColor(yellow);
    }

    public void setModel(Model m) {
        model = m;
        postInvalidate();
    }

    private void arrowHead(Canvas c, float x1, float y1, float x2, float y2, float hl, Paint p) {
        float ang = (float) Math.atan2(y2 - y1, x2 - x1);
        Path hp = new Path();
        hp.moveTo(x2, y2);
        hp.lineTo(x2 - hl * (float) Math.cos(ang - 0.45f),
                  y2 - hl * (float) Math.sin(ang - 0.45f));
        hp.lineTo(x2 - hl * (float) Math.cos(ang + 0.45f),
                  y2 - hl * (float) Math.sin(ang + 0.45f));
        hp.close();
        c.drawPath(hp, p);
    }

    private void triangle(Canvas c, float x, float y, Paint fill) {
        Path path = new Path();
        path.moveTo(x, y);
        path.lineTo(x - 24, y - 48);
        path.lineTo(x + 24, y - 48);
        path.close();
        c.drawPath(path, fill);
        c.drawPath(path, edge);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Model m = model;
        if (m == null) return;
        if (m.ball != null) canvas.drawCircle(m.ball[0], m.ball[1], 30, ring);
        if (m.path != null) {
            float x1 = m.path[0], y1 = m.path[1], x2 = m.path[2], y2 = m.path[3];
            canvas.drawLine(x1, y1, x2, y2, line);
            arrowHead(canvas, x1, y1, x2, y2, 36, head);
        }
        for (float[] p : m.marks) {
            if (p[2] < 0.5f) {
                triangle(canvas, p[0], p[1], mark);
            } else if (p[2] > 1.5f && m.ball != null) {
                float dx = p[0] - m.ball[0];
                float dy = p[1] - m.ball[1];
                float len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len > 1) {
                    float L = Math.min(len, 260f);
                    float x2 = m.ball[0] + dx / len * L;
                    float y2 = m.ball[1] + dy / len * L;
                    canvas.drawLine(m.ball[0], m.ball[1], x2, y2, shoot);
                    arrowHead(canvas, m.ball[0], m.ball[1], x2, y2, 60, shoot);
                }
            }
        }
        if (m.recv != null) {
            triangle(canvas, m.recv[0], m.recv[1], m.recv[2] < 0.5f ? mark : markEnemy);
        }
    }
}
