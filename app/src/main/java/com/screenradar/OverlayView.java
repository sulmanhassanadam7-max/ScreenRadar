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
        // علامات الزملاء: x, y, النوع (0 = تمريرة آمنة، 1 = خطر)
        public List<float[]> marks = new ArrayList<float[]>();
        public float[] ball;
        public float[] path;
        // المستلم المتوقع: x, y, النوع (0 = لاعبك، 1 = الخصم، ما بيترسم)
        public float[] recv;
        // الشوت: x1, y1, x2, y2, الفريق (0 = شوتك، 1 = شوت الخصم)
        public float[] shot;
    }

    private volatile Model model;
    private final Paint safe = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint recvPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint danger = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dangerEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint head = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shootMine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shootEnemy = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        int magenta = Color.rgb(255, 0, 255);
        int yellow = Color.rgb(255, 255, 0);
        int red = Color.rgb(255, 40, 40);
        int cyan = Color.rgb(0, 255, 255);
        safe.setStyle(Paint.Style.FILL);
        safe.setColor(yellow);
        recvPaint.setStyle(Paint.Style.FILL);
        recvPaint.setColor(cyan);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(4);
        edge.setColor(Color.BLACK);
        danger.setStyle(Paint.Style.STROKE);
        danger.setStrokeWidth(10);
        danger.setStrokeCap(Paint.Cap.ROUND);
        danger.setColor(red);
        dangerEdge.setStyle(Paint.Style.STROKE);
        dangerEdge.setStrokeWidth(17);
        dangerEdge.setStrokeCap(Paint.Cap.ROUND);
        dangerEdge.setColor(Color.BLACK);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(5);
        ring.setColor(magenta);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(5);
        line.setColor(magenta);
        line.setPathEffect(new DashPathEffect(new float[]{18, 14}, 0));
        head.setStyle(Paint.Style.FILL);
        head.setColor(magenta);
        shootMine.setStyle(Paint.Style.FILL_AND_STROKE);
        shootMine.setStrokeWidth(14);
        shootMine.setColor(yellow);
        shootEnemy.setStyle(Paint.Style.FILL_AND_STROKE);
        shootEnemy.setStrokeWidth(14);
        shootEnemy.setColor(magenta);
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

    private void cross(Canvas c, float x, float y) {
        float cy = y - 30;
        c.drawLine(x - 20, cy - 20, x + 20, cy + 20, dangerEdge);
        c.drawLine(x - 20, cy + 20, x + 20, cy - 20, dangerEdge);
        c.drawLine(x - 20, cy - 20, x + 20, cy + 20, danger);
        c.drawLine(x - 20, cy + 20, x + 20, cy - 20, danger);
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
            if (p[2] < 0.5f) triangle(canvas, p[0], p[1], safe);
            else cross(canvas, p[0], p[1]);
        }
        if (m.recv != null && m.recv[2] < 0.5f) {
            triangle(canvas, m.recv[0], m.recv[1] - 56, recvPaint);
        }
        if (m.shot != null) {
            Paint sp = m.shot[4] < 0.5f ? shootMine : shootEnemy;
            canvas.drawLine(m.shot[0], m.shot[1], m.shot[2], m.shot[3], sp);
            arrowHead(canvas, m.shot[0], m.shot[1], m.shot[2], m.shot[3], 70, sp);
        }
    }
}
