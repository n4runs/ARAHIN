package com.example.navimaps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

/**
 * Pratinjau bentuk rute aktivitas tanpa tile peta (ringan untuk daftar): garis neon dari jejak ringkas,
 * titik hijau = mulai, titik magenta = selesai. Proyeksi equirectangular, cukup untuk jarak jalan kaki.
 */
public class TrackView extends View {

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private List<double[]> pts = new ArrayList<>();
    private final int start, end;

    public TrackView(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        float d = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.5f * d);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setColor(ContextCompat.getColor(c, R.color.neon_green));
        start = ContextCompat.getColor(c, R.color.neon_green);
        end = ContextCompat.getColor(c, R.color.neon_magenta);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setJejak(String jejak) {
        pts = Aktivitas.decodeJejak(jejak);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (pts.size() < 2) return;
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (double[] p : pts) {
            minLat = Math.min(minLat, p[0]);
            maxLat = Math.max(maxLat, p[0]);
            minLon = Math.min(minLon, p[1]);
            maxLon = Math.max(maxLon, p[1]);
        }
        double k = Math.cos(Math.toRadians((minLat + maxLat) / 2)); // 1° bujur lebih pendek dari 1° lintang
        double w = Math.max((maxLon - minLon) * k, 1e-6), h = Math.max(maxLat - minLat, 1e-6);
        float pad = 6 * getResources().getDisplayMetrics().density;
        float aw = getWidth() - 2 * pad, ah = getHeight() - 2 * pad;
        double scale = Math.min(aw / w, ah / h);
        float ox = (float) (pad + (aw - w * scale) / 2), oy = (float) (pad + (ah - h * scale) / 2);

        path.reset();
        float[] first = null, last = null;
        for (double[] p : pts) {
            float x = (float) (ox + (p[1] - minLon) * k * scale);
            float y = (float) (oy + (maxLat - p[0]) * scale);
            if (first == null) {
                path.moveTo(x, y);
                first = new float[]{x, y};
            } else {
                path.lineTo(x, y);
            }
            last = new float[]{x, y};
        }
        c.drawPath(path, line);
        float r = 3.5f * getResources().getDisplayMetrics().density;
        dot.setColor(start);
        c.drawCircle(first[0], first[1], r, dot);
        dot.setColor(end);
        c.drawCircle(last[0], last[1], r, dot);
    }
}
