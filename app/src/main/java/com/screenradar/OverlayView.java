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
    private List<RectF> enemy = new ArrayList<RectF>();
    private List<RectF> friend = new ArrayList<RectF>();
    private final Paint enemyBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint friendBox = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        enemyBox.setStyle(Paint.Style.STROKE);
        enemyBox.setStrokeWidth(6);
        enemyBox.setColor(Color.rgb(255, 255, 0));
        friendBox.setStyle(Paint.Style.STROKE);
        friendBox.setStrokeWidth(5);
        friendBox.setColor(Color.rgb(0, 255, 255));
        arrowPaint.setStyle(Paint.Style.FILL);
        arrowPaint.setColor(Color.rgb(255, 255, 0));
    }

    public void setBoxes(List<RectF> e, List<RectF> f) {
        enemy = e;
        friend = f;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (RectF r : friend) {
            canvas.drawRect(r, friendBox);
        }
        for (RectF r : enemy) {
            canvas.drawRect(r, enemyBox);
            float cx = r.centerX();
            float dir = 1;
            float y0 = r.top - 6;
            if (r.top < 110) {
                dir = -1;
                y0 = r.bottom + 6;
            }
            Path p = new Path();
            p.moveTo(cx, y0);
            p.lineTo(cx - 26, y0 - dir * 38);
            p.lineTo(cx - 9, y0 - dir * 38);
            p.lineTo(cx - 9, y0 - dir * 90);
            p.lineTo(cx + 9, y0 - dir * 90);
            p.lineTo(cx + 9, y0 - dir * 38);
            p.lineTo(cx + 26, y0 - dir * 38);
            p.close();
            canvas.drawPath(p, arrowPaint);
        }
    }
}
