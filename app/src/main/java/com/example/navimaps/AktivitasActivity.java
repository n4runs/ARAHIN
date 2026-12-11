package com.example.navimaps;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.CustomZoomButtonsController;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Ringkasan satu aktivitas Rekam Jalan: peta jejak GPS, 6 angka utama (jarak, waktu, pace, langkah,
 * kadens, panjang langkah), dan split per km. Dibuka setelah rekaman disimpan dan dari Riwayat.
 */
public class AktivitasActivity extends AppCompatActivity {

    /** true jika layar ini dibuka tepat setelah rekaman disimpan. */
    public static final String EXTRA_BARU = "AKTIVITAS_BARU";

    private static final Locale ID = Locale.forLanguageTag("id-ID");

    private DbHelper db;
    private Aktivitas a;
    private MapView map;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MainActivity.setupOsm(this);
        setContentView(R.layout.activity_aktivitas);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        db = new DbHelper(this);
        a = db.getAktivitas(getIntent().getLongExtra(Extras.AKTIVITAS_ID, -1));
        if (a == null) {
            finish();
            return;
        }
        boolean baru = getIntent().getBooleanExtra(EXTRA_BARU, false);
        toolbar.setTitle(baru ? "Aktivitas tersimpan" : "Aktivitas");

        List<Aktivitas.Titik> pts = db.getTitik(a.id);
        isiJudul();
        isiStatistik();
        isiSplit(pts);
        setupMap(pts);
    }

    private void isiJudul() {
        ((TextView) findViewById(R.id.tvNama)).setText(a.nama);
        String tgl = new SimpleDateFormat("EEEE, d MMMM yyyy • HH.mm", ID).format(new Date(a.mulai))
                + "–" + new SimpleDateFormat("HH.mm", ID).format(new Date(a.selesai));
        ((TextView) findViewById(R.id.tvTanggal)).setText(tgl);
        String sumber = a.sumberLangkah == null ? "-" : a.sumberLangkah;
        ((TextView) findViewById(R.id.tvSumber)).setText("Jarak & jejak dari GPS (titik yang kabur atau melompat dibuang). "
                + "Langkah dari sensor: " + sumber + ". Waktu = waktu bergerak, tidak termasuk saat dijeda.");
    }

    private void isiStatistik() {
        GridLayout g = findViewById(R.id.gridStat);
        double stride = a.panjangLangkah();
        int kadens = a.kadens();
        String[][] cells = {
                {Aktivitas.formatKm(a.jarak), "km"},
                {Aktivitas.formatWaktu(a.durasi), "waktu"},
                {Aktivitas.formatPace(a.paceDetikPerKm()), "pace /km"},
                {String.format(ID, "%,d", a.langkah), "langkah"},
                {kadens > 0 ? String.valueOf(kadens) : "–", "kadens spm"},
                {stride > 0 ? String.format(ID, "%.2f", stride) : "–", "m / langkah"},
        };
        int pad = dp(12);
        for (int i = 0; i < cells.length; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setPadding(pad, pad, pad, pad);
            cell.setBackgroundColor(ContextCompat.getColor(this, R.color.cp_surface_mid));
            TextView v = new TextView(this);
            v.setTextAppearance(R.style.TextAppearance_Cyber_RekamValue);
            v.setTextSize(20);
            v.setTextColor(ContextCompat.getColor(this, i == 0 ? R.color.neon_green : R.color.cp_on_surface));
            v.setText(cells[i][0]);
            TextView l = new TextView(this);
            l.setTextAppearance(R.style.TextAppearance_Cyber_Hud);
            l.setTextColor(ContextCompat.getColor(this, R.color.cp_on_surface_var));
            l.setText(cells[i][1]);
            cell.addView(v);
            cell.addView(l);
            cell.setContentDescription(cells[i][1] + ": " + cells[i][0]);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / 3), GridLayout.spec(i % 3, 1f));
            lp.width = 0;
            lp.setGravity(Gravity.FILL); // sel sebaris sama tinggi
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            g.addView(cell, lp);
        }
    }

    /** Baris split: nomor km, bar kecepatan (makin panjang = makin cepat), dan pace-nya. */
    private void isiSplit(List<Aktivitas.Titik> pts) {
        LinearLayout box = findViewById(R.id.boxSplit);
        List<Aktivitas.Split> splits = Aktivitas.splits(pts);
        if (splits.isEmpty()) {
            TextView t = new TextView(this);
            t.setText("Belum ada split: jarak tempuh kurang dari 50 m.");
            t.setTextColor(ContextCompat.getColor(this, R.color.cp_on_surface_var));
            box.addView(t);
            return;
        }
        long tercepat = Long.MAX_VALUE;
        for (Aktivitas.Split s : splits) if (s.pace() > 0) tercepat = Math.min(tercepat, s.pace());
        int cyan = ContextCompat.getColor(this, R.color.neon_cyan);
        int dim = ContextCompat.getColor(this, R.color.neon_cyan_dim);
        int track = ContextCompat.getColor(this, R.color.cp_surface_high);
        for (int i = 0; i < splits.size(); i++) {
            Aktivitas.Split s = splits.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(36));

            TextView km = new TextView(this);
            km.setTextAppearance(R.style.TextAppearance_Cyber_Hud);
            km.setTextSize(13);
            km.setTextColor(ContextCompat.getColor(this, R.color.cp_on_surface));
            km.setText(s.meter >= 999 ? String.valueOf(i + 1) : String.format(ID, "%.2f", s.meter / 1000));
            row.addView(km, new LinearLayout.LayoutParams(dp(48), LinearLayout.LayoutParams.WRAP_CONTENT));

            float frac = s.pace() > 0 && tercepat != Long.MAX_VALUE ? (float) tercepat / s.pace() : 0f;
            frac = Math.max(0.06f, Math.min(1f, frac));
            LinearLayout bar = new LinearLayout(this);
            bar.setBackgroundColor(track);
            View fill = new View(this);
            fill.setBackgroundColor(s.pace() == tercepat ? cyan : dim);
            bar.addView(fill, new LinearLayout.LayoutParams(0, dp(12), frac));
            bar.addView(new View(this), new LinearLayout.LayoutParams(0, dp(12), 1f - frac));
            row.addView(bar, new LinearLayout.LayoutParams(0, dp(12), 1f));

            TextView pace = new TextView(this);
            pace.setTextAppearance(R.style.TextAppearance_Cyber_RekamValue);
            pace.setTextSize(15);
            pace.setGravity(Gravity.END);
            pace.setText(Aktivitas.formatPace(s.pace()));
            row.addView(pace, new LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT));

            row.setContentDescription((s.meter >= 999 ? "Kilometer " + (i + 1)
                    : String.format(ID, "Sisa %.0f meter", s.meter)) + ", pace " + Aktivitas.formatPace(s.pace()) + " per km");
            row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            box.addView(row);
        }
    }

    // ---------------------------------------------------------------- peta

    @SuppressLint("ClickableViewAccessibility")
    private void setupMap(List<Aktivitas.Titik> pts) {
        map = findViewById(R.id.mapAktivitas);
        map.setTileSource(MainActivity.TILE_LIGHT);
        map.getOverlayManager().getTilesOverlay().setColorFilter(MainActivity.darkFilter());
        map.getOverlayManager().getTilesOverlay().setLoadingBackgroundColor(0xFF0B0B14);
        map.getOverlayManager().getTilesOverlay().setLoadingLineColor(0xFF121222);
        map.setTilesScaledToDpi(true);
        map.getZoomController().setVisibility(CustomZoomButtonsController.Visibility.NEVER);
        map.setMultiTouchControls(false);
        map.setOnTouchListener((v, e) -> true); // peta ringkasan diam (halaman tetap bisa digulir)
        ((TextView) findViewById(R.id.tvAttribution)).setText(MainActivity.TILE_LIGHT.getCopyrightNotice());

        if (pts.isEmpty()) {
            findViewById(R.id.tvTanpaJejak).setVisibility(View.VISIBLE);
            return;
        }
        List<GeoPoint> gp = new ArrayList<>();
        for (Aktivitas.Titik t : pts) gp.add(new GeoPoint(t.lat, t.lon));

        map.getOverlays().add(line(gp, R.color.route_casing, 8));
        map.getOverlays().add(line(gp, R.color.neon_green, 5));
        map.getOverlays().add(titikMarker(gp.get(0), R.color.neon_green, "Mulai"));
        map.getOverlays().add(titikMarker(gp.get(gp.size() - 1), R.color.neon_magenta, "Selesai"));

        if (gp.size() == 1) {
            map.getController().setZoom(17.0);
            map.getController().setCenter(gp.get(0));
        } else {
            BoundingBox bb = BoundingBox.fromGeoPointsSafe(gp);
            map.getController().setZoom(16.0);
            map.getController().setCenter(bb.getCenterWithDateLine());
            map.addOnFirstLayoutListener((v, l, t, r, b) ->
                    map.zoomToBoundingBox(bb.increaseByScale(1.3f), false, dp(24), 18.0, null));
        }
    }

    private Polyline line(List<GeoPoint> pts, int colorRes, int widthDp) {
        Polyline l = new Polyline();
        l.setPoints(pts);
        Paint p = l.getOutlinePaint();
        p.setColor(ContextCompat.getColor(this, colorRes));
        p.setStrokeWidth(dp(widthDp));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setAntiAlias(true);
        return l;
    }

    private Marker titikMarker(GeoPoint p, int colorRes, String judul) {
        int s = dp(16);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(ContextCompat.getColor(this, R.color.cp_bg));
        c.drawCircle(s / 2f, s / 2f, s / 2f, paint);
        paint.setColor(ContextCompat.getColor(this, colorRes));
        c.drawCircle(s / 2f, s / 2f, s / 2f - dp(3), paint);
        Marker m = new Marker(map);
        m.setPosition(p);
        m.setIcon(new BitmapDrawable(getResources(), b));
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
        m.setTitle(judul);
        m.setInfoWindow(null);
        return m;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (map != null) map.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (map != null) map.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        db.close();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (map != null) map.onDetach();
    }

    // ---------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_aktivitas, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_hapus) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Hapus aktivitas ini?")
                    .setMessage(a.nama + " (" + Aktivitas.formatKm(a.jarak) + " km) beserta jejak GPS-nya "
                            + "akan dihapus permanen.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus", (d, w) -> {
                        db.deleteAktivitas(a.id);
                        setResult(RESULT_OK, new Intent());
                        finish();
                    })
                    .show();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
