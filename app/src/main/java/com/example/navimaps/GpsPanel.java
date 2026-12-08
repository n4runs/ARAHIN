package com.example.navimaps;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.android.material.color.MaterialColors;

import java.util.Locale;

/**
 * Panel info GPS: koordinat, akurasi, kecepatan, ketinggian, arah, dan jumlah satelit (GNSS).
 * Data posisi diambil dari fix terakhir MyLocationNewOverlay; data satelit dari GnssStatus.
 */
final class GpsPanel {

    interface FixSource {
        Location lastFix();
    }

    private final Context ctx;
    private final View card, dot;
    private final TextView tvStatus, tvUpdated;
    private final TextView vLat, vLon, vAcc, vSpeed, vAlt, vSat;
    private final FixSource source;
    private final LocationManager lm;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private int satUsed, satVisible;
    private boolean gnssRegistered;

    private final GnssStatus.Callback gnssCb = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int used = 0;
            for (int i = 0; i < status.getSatelliteCount(); i++) if (status.usedInFix(i)) used++;
            satUsed = used;
            satVisible = status.getSatelliteCount();
        }

        @Override
        public void onStopped() {
            satUsed = satVisible = 0;
        }
    };

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            render();
            ui.postDelayed(this, 1000);
        }
    };

    GpsPanel(Context ctx, View card, FixSource source) {
        this.ctx = ctx;
        this.card = card;
        this.source = source;
        this.lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
        dot = card.findViewById(R.id.vGpsDot);
        tvStatus = card.findViewById(R.id.tvGpsStatus);
        tvUpdated = card.findViewById(R.id.tvGpsUpdated);
        GridLayout grid = card.findViewById(R.id.gridGps);
        vLat = cell(grid, "Latitude");
        vLon = cell(grid, "Longitude");
        vAcc = cell(grid, "Akurasi");
        vSpeed = cell(grid, "Kecepatan");
        vAlt = cell(grid, "Ketinggian");
        vSat = cell(grid, "Satelit");
    }

    boolean isShown() {
        return card.getVisibility() == View.VISIBLE;
    }

    void toggle() {
        if (isShown()) hide();
        else show();
    }

    void show() {
        card.setVisibility(View.VISIBLE);
        ui.removeCallbacks(refresh);
        ui.post(refresh);
    }

    void hide() {
        card.setVisibility(View.GONE);
        ui.removeCallbacks(refresh);
    }

    /** Mulai memantau satelit (butuh izin lokasi). */
    @SuppressLint("MissingPermission")
    void startGnss() {
        if (gnssRegistered || lm == null) return;
        try {
            lm.registerGnssStatusCallback(gnssCb, ui);
            gnssRegistered = true;
        } catch (SecurityException ignored) {
        }
    }

    void stopGnss() {
        if (!gnssRegistered || lm == null) return;
        lm.unregisterGnssStatusCallback(gnssCb);
        gnssRegistered = false;
    }

    int satellitesUsed() {
        return satUsed;
    }

    int satellitesVisible() {
        return satVisible;
    }

    boolean gpsEnabled() {
        return lm != null && lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
    }

    /** Label kualitas sinyal berdasarkan akurasi. */
    static String quality(Location f) {
        if (f == null || !f.hasAccuracy()) return "Mencari sinyal…";
        float a = f.getAccuracy();
        if (a <= 10) return "Sinyal sangat baik";
        if (a <= 25) return "Sinyal baik";
        if (a <= 60) return "Sinyal sedang";
        return "Sinyal lemah";
    }

    private void render() {
        Location f = source.lastFix();
        int color;
        if (!gpsEnabled()) {
            tvStatus.setText("GPS mati — aktifkan Lokasi di pengaturan");
            color = 0xFFFF3864;
        } else if (f == null) {
            tvStatus.setText("GPS • Mencari sinyal…");
            color = 0xFFFCEE0A;
        } else {
            String q = quality(f);
            tvStatus.setText("GPS • " + q);
            color = q.contains("baik") ? 0xFF00FF9F : q.contains("sedang") ? 0xFFFCEE0A : 0xFFFF3864;
        }
        dot.setBackgroundTintList(ColorStateList.valueOf(color));

        if (f == null) {
            vLat.setText("–");
            vLon.setText("–");
            vAcc.setText("–");
            vSpeed.setText("–");
            vAlt.setText("–");
            tvUpdated.setText("");
        } else {
            vLat.setText(String.format(Locale.US, "%.6f", f.getLatitude()));
            vLon.setText(String.format(Locale.US, "%.6f", f.getLongitude()));
            vAcc.setText(f.hasAccuracy() ? String.format(Locale.US, "±%.0f m", f.getAccuracy()) : "–");
            vSpeed.setText(f.hasSpeed() ? String.format(Locale.US, "%.0f km/j", f.getSpeed() * 3.6) : "–");
            vAlt.setText(f.hasAltitude() ? String.format(Locale.US, "%.0f m", f.getAltitude()) : "–");
            long ageSec = (SystemClock.elapsedRealtimeNanos() - f.getElapsedRealtimeNanos()) / 1_000_000_000L;
            String bearing = f.hasBearing() && f.hasSpeed() && f.getSpeed() > 0.5f
                    ? " • " + compass(f.getBearing()) : "";
            tvUpdated.setText(f.getProvider() + bearing + " • " + Math.max(0, ageSec) + " dtk lalu");
        }
        vSat.setText(satVisible > 0 ? satUsed + " / " + satVisible : "–");
    }

    static String compass(float deg) {
        String[] d = {"Utara", "Timur Laut", "Timur", "Tenggara", "Selatan", "Barat Daya", "Barat", "Barat Laut"};
        return d[Math.round(((deg % 360) + 360) % 360 / 45f) % 8];
    }

    private TextView cell(GridLayout grid, String label) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        lp.width = 0;
        lp.bottomMargin = dp(8);
        box.setLayoutParams(lp);

        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        l.setTextColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorOnSurfaceVariant));
        TextView v = new TextView(ctx);
        v.setText("–");
        v.setGravity(Gravity.START);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        v.setTextColor(MaterialColors.getColor(card, com.google.android.material.R.attr.colorOnSurface));
        v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        box.addView(l);
        box.addView(v);
        grid.addView(box);
        return v;
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
