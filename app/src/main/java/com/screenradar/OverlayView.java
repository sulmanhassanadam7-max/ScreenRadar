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
    private List<RectF> boxes = new ArrayList<RectF>();
    private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(6);
        boxPaint.setColor(Color.rgb(255, 255, 0));
        arrowPaint.setStyle(Paint.Style.FILL);
        arrowPaint.setColor(Color.rgb(255, 255, 0));
    }

    public void setBoxes(List<RectF> b) {
        boxes = b;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (RectF r : boxes) {
            canvas.drawRect(r, boxPaint);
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
