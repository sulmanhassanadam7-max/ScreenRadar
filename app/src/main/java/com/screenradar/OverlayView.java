package com.screenradar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

public class OverlayView extends View {

    public static class Model {
        public List<float[]> marks = new ArrayList<float[]>();
    }

    private volatile Model model;
    private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);

    public OverlayView(Context c) {
        super(c);
        mark.setStyle(Paint.Style.FILL);
        mark.setColor(Color.rgb(255, 255, 0));
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(4);
        edge.setColor(Color.BLACK);
    }

    public void setModel(Model m) {
        model = m;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Model m = model;
        if (m == null) return;
        for (float[] p : m.marks) {
            Path path = new Path();
            path.moveTo(p[0], p[1]);
            path.lineTo(p[0] - 24, p[1] - 48);
            path.lineTo(p[0] + 24, p[1] - 48);
            path.close();
            canvas.drawPath(path, mark);
            canvas.drawPath(path, edge);
        }
    }
}
